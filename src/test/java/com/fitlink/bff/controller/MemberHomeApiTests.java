package com.fitlink.bff.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fitlink.IntegrationTest;
import com.fitlink.auth.repository.SessionRepository;
import com.fitlink.bff.service.MemberHomeView;
import com.fitlink.entitlement.EntitlementFixtures;
import com.fitlink.membership.MembershipFixtures;
import com.fitlink.membership.model.LinkToken;
import com.fitlink.schedule.ScheduleFixtures;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// 회원 화면 한 장: 만료되지 않은 카드, 오늘부터 오픈 범위(기본 14일)의 날짜 칩, 그 범위의 수업, 날짜별 월 정액 주기.
// 오늘은 테스트 시계의 기본값 2026-11-12(목) 12:00이다. 카드 순서 · 주기 고르기의 세부 규칙은 entitlement 테스트가 본다
@ExtendWith(OutputCaptureExtension.class)
class MemberHomeApiTests extends IntegrationTest {

	@Autowired
	SessionRepository sessions;

	@Autowired
	LoggingSystem logging;

	@Autowired
	MemberHomeView view;

	@Autowired
	PlatformTransactionManager transactions;

	MembershipFixtures members;

	EntitlementFixtures given;

	ScheduleFixtures schedule;

	long instructorId;

	@BeforeEach
	void 강사() {
		members = new MembershipFixtures(jdbc);
		given = new EntitlementFixtures(jdbc);
		schedule = new ScheduleFixtures(jdbc);
		instructorId = members.instructor("1001");
	}

	@AfterEach
	void 로그_수준_되돌리기() {
		logging.setLogLevel("org.springframework.jdbc", null);
	}

	@Test
	void 카드는_강사_회원_상세의_카드에서_만료된_것을_뺀_목록과_같다() throws Exception {
		long memberId = members.member(instructorId, "김OO", "ACTIVE");
		pass(memberId, "2026-11-01", "2026-11-30", 10, 7);
		pass(memberId, "2026-11-01", "2026-11-20", 5, 5);
		pass(memberId, "2026-11-20", "2026-12-31", 10, 0);
		pass(memberId, "2026-11-01", "2026-11-11", 10, 0);

		List<Map<String, Object>> home = JsonPath.read(home(link(memberId)), "$.entitlements");
		List<Map<String, Object>> detail = JsonPath.read(detail(memberId), "$.cards");

		assertThat(home).hasSize(3)
			.isEqualTo(detail.stream().filter(card -> !"EXPIRED".equals(card.get("state"))).toList());
	}

	// 11-12에 끝나는 등록(지금 주기 잔여 0)은 있고, 11-11에 끝난 등록은 없다
	@Test
	void 월_정액은_등록_종료일이_오늘이면_있고_어제면_없다() throws Exception {
		long memberId = members.member(instructorId, "김OO", "ACTIVE");
		long endsToday = given.subscription(memberId, "WEEK", 2, "2026-10-16", 4);
		period(endsToday, "2026-11-06", "2026-11-12", 0);
		given.subscription(memberId, "WEEK", 2, "2026-10-15", 4);

		String body = home(link(memberId));

		assertThat(JsonPath.<List<Integer>>read(body, "$.entitlements[*].id")).containsExactly((int) endsToday);
		assertThat(JsonPath.<Integer>read(body, "$.entitlements[0].currentPeriod.remaining")).isZero();
	}

	@Test
	void 만료되지_않은_수강권이_없어도_200이고_날짜와_수업은_같다() throws Exception {
		schedule.slot(instructorId, null, "2026-11-12", "2026-11-12T19:00:00+09:00", null);
		long withPass = members.member(instructorId, "김OO", "ACTIVE");
		pass(withPass, "2026-11-01", "2026-11-30", 10, 0);
		long none = members.member(instructorId, "이OO", "ACTIVE");
		long expiredOnly = members.member(instructorId, "박OO", "ACTIVE");
		pass(expiredOnly, "2026-10-01", "2026-11-11", 10, 0);
		long ended = members.member(instructorId, "최OO", "ENDED");
		long endedsPass = pass(ended, "2026-11-01", "2026-11-30", 10, 0);

		String reference = home(link(withPass));
		for (long memberId : List.of(none, expiredOnly)) {
			String body = home(link(memberId));
			assertThat(JsonPath.<List<Object>>read(body, "$.entitlements")).isEmpty();
			assertThat(JsonPath.<Object>read(body, "$.days")).isEqualTo(JsonPath.read(reference, "$.days"));
			assertThat(JsonPath.<Object>read(body, "$.classes")).isEqualTo(JsonPath.read(reference, "$.classes"));
		}
		assertThat(JsonPath.<List<Integer>>read(home(link(ended)), "$.entitlements[*].id"))
			.containsExactly((int) endedsPass);
	}

	// 오픈 범위 14일(11-12 ~ 11-25). 오늘 10:00 수업은 시작했고, 시작 전인 19:00 · 21:00 수업은 정원 8에 5명 · 2명이 예약했다
	@Test
	void 날짜_칩과_수업은_시간표를_그대로_준다() throws Exception {
		long memberId = members.member(instructorId, "김OO", "ACTIVE");
		long morning = slot("2026-11-12", "10:00", 0);
		long evening = slot("2026-11-12", "19:00", 5);
		long night = slot("2026-11-12", "21:00", 2);

		String body = home(link(memberId));

		assertThat(JsonPath.<List<String>>read(body, "$.days[*].date")).hasSize(14)
			.startsWith("2026-11-12", "2026-11-13")
			.endsWith("2026-11-25");
		assertThat(JsonPath.<Map<String, Object>>read(body, "$.days[0]"))
			.containsOnlyKeys("date", "openClassCount", "remaining", "period")
			.containsEntry("date", "2026-11-12")
			.containsEntry("openClassCount", 2)
			.containsEntry("remaining", 9)
			.containsEntry("period", null);
		assertThat(JsonPath.<List<Map<String, Object>>>read(body, "$.classes")).containsExactly(
				Map.of("id", (int) morning, "date", "2026-11-12", "startsAt", "2026-11-12T10:00:00+09:00",
						"remaining", 8, "started", true),
				Map.of("id", (int) evening, "date", "2026-11-12", "startsAt", "2026-11-12T19:00:00+09:00",
						"remaining", 3, "started", false),
				Map.of("id", (int) night, "date", "2026-11-12", "startsAt", "2026-11-12T21:00:00+09:00",
						"remaining", 6, "started", false));
	}

	// 오픈 범위 7일이면 날짜 칩 · 수업 · 날짜별 주기 모두 11-12 ~ 11-18이다
	@Test
	void 날짜_칩_수업_날짜별_주기는_강사의_오픈_범위_일수만큼이다() throws Exception {
		jdbc.sql("UPDATE setting SET open_range_days = 7 WHERE instructor_id = :id").param("id", instructorId).update();
		long memberId = members.member(instructorId, "김OO", "ACTIVE");
		long id = given.subscription(memberId, "WEEK", 2, "2026-10-26", 4);
		period(id, "2026-11-09", "2026-11-15", 1);
		long second = period(id, "2026-11-16", "2026-11-22", 2);
		long lastDay = slot("2026-11-18", "19:00", 0);
		slot("2026-11-19", "19:00", 0);

		String body = home(link(memberId));

		assertThat(JsonPath.<List<String>>read(body, "$.days[*].date")).hasSize(7).endsWith("2026-11-18");
		assertThat(JsonPath.<Integer>read(body, "$.days[6].openClassCount")).isEqualTo(1);
		assertThat(JsonPath.<Integer>read(body, "$.days[6].period.entitlementId")).isEqualTo((int) second);
		assertThat(JsonPath.<List<Integer>>read(body, "$.classes[*].id")).containsExactly((int) lastDay);
	}

	// 주당 2회, 10-26부터 4주(11-22까지). 11-09 주기에서 1회 썼다
	@Test
	void 날짜_칩마다_그_날짜를_덮는_월_정액_주기와_잔여를_준다() throws Exception {
		long memberId = members.member(instructorId, "김OO", "ACTIVE");
		long id = given.subscription(memberId, "WEEK", 2, "2026-10-26", 4);
		long first = period(id, "2026-11-09", "2026-11-15", 1);
		long second = period(id, "2026-11-16", "2026-11-22", 2);

		String body = home(link(memberId));

		assertThat(JsonPath.<Map<String, Object>>read(body, "$.days[0].period")).isEqualTo(Map.of("entitlementId",
				(int) first, "startsOn", "2026-11-09", "endsOn", "2026-11-15", "maxCount", 2, "remaining", 1));
		assertThat(JsonPath.<Integer>read(body, "$.days[4].period.entitlementId")).isEqualTo((int) second);
		assertThat(JsonPath.<Integer>read(body, "$.days[4].period.remaining")).isEqualTo(2);
		assertThat(JsonPath.<Integer>read(body, "$.days[10].period.entitlementId")).isEqualTo((int) second);
		assertThat(JsonPath.<List<Object>>read(body, "$.days[11:].period")).hasSize(3).containsOnlyNulls();
	}

	@Test
	void 횟수권만_있으면_날짜_칩의_주기는_모두_null이다() throws Exception {
		long memberId = members.member(instructorId, "김OO", "ACTIVE");
		pass(memberId, "2026-11-01", "2026-11-30", 10, 0);

		assertThat(JsonPath.<List<Object>>read(home(link(memberId)), "$.days[*].period")).hasSize(14)
			.containsOnlyNulls();
	}

	// 응답의 키 이름 전체와 숫자 값 전체를 모아, 다른 회원을 가리킬 수 있는 것이 없는지 본다
	@Test
	void 응답에_다른_회원의_정보와_예약자_명단이_없다() throws Exception {
		long memberId = members.member(instructorId, "김OO", "ACTIVE");
		pass(memberId, "2026-11-01", "2026-11-30", 10, 0);
		long other = members.member(instructorId, "이OO", "ACTIVE");
		jdbc.sql("UPDATE member SET memo = '다른 회원 메모' WHERE id = :id").param("id", other).update();
		long othersPass = pass(other, "2026-11-01", "2026-11-30", 10, 3);
		slot("2026-11-13", "19:00", 5);

		String body = home(link(memberId));

		Set<String> keys = new HashSet<>();
		List<Object> numbers = new ArrayList<>();
		walk(JsonPath.read(body, "$"), keys, numbers);
		assertThat(body).doesNotContain("이OO", "다른 회원 메모");
		assertThat(numbers).doesNotContain((int) other, (int) othersPass);
		assertThat(keys).doesNotContain("memberId", "members", "bookings", "reservations", "memo", "status", "taken");
	}

	// 처음 읽기는 11-12 23:59:59.999이고 그 뒤로는 11-13이다. 시계를 두 번 읽으면 카드가 만료로 빠지거나,
	// 날짜 칩이 11-13부터 시작하거나, 0시 수업이 시작한 것이 되거나, 11-12의 주기가 사라진다
	@Test
	void 오늘과_지금은_한_번_읽은_값으로_모든_데이터를_맞춘다() throws Exception {
		long memberId = members.member(instructorId, "김OO", "ACTIVE");
		long endsToday = given.subscription(memberId, "WEEK", 2, "2026-10-16", 4);
		long last = period(endsToday, "2026-11-06", "2026-11-12", 2);
		long midnight = slot("2026-11-13", "00:00", 0);
		String token = link(memberId);
		testClock.set("2026-11-12T23:59:59.999+09:00");
		testClock.tickOnEachRead(Duration.ofMillis(1));

		String body = home(token);

		assertThat(JsonPath.<List<Integer>>read(body, "$.entitlements[*].id")).containsExactly((int) endsToday);
		assertThat(JsonPath.<String>read(body, "$.entitlements[0].state")).isEqualTo("ACTIVE");
		assertThat(JsonPath.<String>read(body, "$.days[0].date")).isEqualTo("2026-11-12");
		assertThat(JsonPath.<Integer>read(body, "$.days[0].period.entitlementId")).isEqualTo((int) last);
		assertThat(JsonPath.<List<Boolean>>read(body, "$.classes[?(@.id == " + midnight + ")].started"))
			.containsExactly(false);
	}

	// 링크 기록은 앞선 트랜잭션에서 커밋한다. 화면 데이터 SQL은 그 뒤의 읽기 전용 REPEATABLE READ 하나 안에서 돈다
	@Test
	void 화면_데이터는_읽기_전용_REPEATABLE_READ_트랜잭션_하나_안에서_읽는다(CapturedOutput output) throws Exception {
		long memberId = members.member(instructorId, "김OO", "ACTIVE");
		pass(memberId, "2026-11-01", "2026-11-30", 10, 0);
		slot("2026-11-13", "19:00", 0);
		String token = link(memberId);
		logging.setLogLevel("org.springframework.jdbc", LogLevel.DEBUG);

		home(token);

		String log = output.getAll();
		int begin = log.indexOf("Creating new transaction with name [com.fitlink.bff.service.MemberHomeView.home]");
		assertThat(begin).as("트랜잭션 시작").isNotNegative();
		String beginLine = log.substring(begin, log.indexOf('\n', begin));
		assertThat(beginLine).contains("ISOLATION_REPEATABLE_READ").contains("readOnly");
		int commit = log.indexOf("Initiating transaction commit", begin);
		assertThat(commit).as("커밋").isGreaterThan(begin);
		String inside = log.substring(begin + beginLine.length(), commit);
		assertThat(inside).as("이름 · 오픈 범위 · 카드 · 날짜별 주기 · 수업 SQL")
			.contains("FROM member m", "FROM setting", "/* member cards */", "JOIN subscription s ON s.id = e.source_id",
					"FROM class_slot c")
			.doesNotContain("Suspending current transaction")
			.doesNotContainIgnoringCase("creating new transaction");
		assertThat(log.substring(0, begin)).as("링크 기록은 먼저").contains("UPDATE member_link l");
	}

	// 지금 경로(컨트롤러)에는 바깥 트랜잭션이 없다. 나중에 트랜잭션 안에서 불러도 읽기 설정이 무시되지 않는지 본다
	@Test
	void 부르는_쪽에_트랜잭션이_있어도_화면_데이터는_새_읽기_트랜잭션에서_읽는다(CapturedOutput output) {
		String token = link(members.member(instructorId, "김OO", "ACTIVE"));
		logging.setLogLevel("org.springframework.jdbc", LogLevel.DEBUG);

		new TransactionTemplate(transactions).executeWithoutResult(status -> view.home(token));

		assertThat(output.getAll()).contains(
				"Suspending current transaction, creating new transaction with name [com.fitlink.bff.service.MemberHomeView.home]");
	}

	// 오픈 범위 설정 행은 가입 때 만든다. 없으면 데이터가 깨진 것이라 500이고, 응답 헤더와 로그 규칙은 그대로다
	@Test
	void 처리_중_예외로_난_500에도_헤더가_있고_ERROR_로그에_토큰이_없다(CapturedOutput output) throws Exception {
		long broken = jdbc.sql("INSERT INTO instructor (provider, provider_user_id) VALUES ('KAKAO', '1002') RETURNING id")
			.query(Long.class)
			.single();
		String token = link(members.member(broken, "김OO", "ACTIVE"));

		mockMvc.perform(get("/m/{token}/home", token))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
			.andExpect(header().stringValues(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andExpect(header().stringValues("Referrer-Policy", "no-referrer"))
			.andExpect(header().stringValues("X-Robots-Tag", "noindex, nofollow"))
			.andExpect(header().doesNotExist(HttpHeaders.PRAGMA))
			.andExpect(header().doesNotExist(HttpHeaders.EXPIRES));

		assertThat(output.getAll()).contains(" ERROR ", "m/***").doesNotContain(token);
	}

	private String link(long memberId) {
		LinkToken token = LinkToken.generate();
		members.link(memberId, token.hash(), null, null);
		return token.raw();
	}

	private String home(String token) throws Exception {
		return mockMvc.perform(get("/m/{token}/home", token))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
	}

	private String detail(long memberId) throws Exception {
		return mockMvc
			.perform(get("/instructor/members/{id}", memberId)
				.cookie(new Cookie("SESSION", sessions.issue(instructorId))))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
	}

	private long pass(long memberId, String startsOn, String endsOn, int maxCount, int usedCount) {
		return given.entitlement(memberId, "PASS", startsOn, endsOn, maxCount, usedCount, null);
	}

	// 주당 2회 주기. remaining을 정하려고 used_count를 넣는다
	private long period(long subscriptionId, String windowStart, String windowEnd, int remaining) {
		long memberId = jdbc.sql("SELECT member_id FROM subscription WHERE id = :id")
			.param("id", subscriptionId)
			.query(Long.class)
			.single();
		return given.entitlement(memberId, "SUBSCRIPTION", windowStart, windowEnd, 2, 2 - remaining, subscriptionId);
	}

	// 정원 8에서 taken만큼 예약된 수업
	private long slot(String date, String time, int taken) {
		long id = schedule.slot(instructorId, null, date, date + "T" + time + ":00+09:00", null);
		jdbc.sql("UPDATE class_slot SET taken = :taken WHERE id = :id").param("taken", taken).param("id", id).update();
		return id;
	}

	private static void walk(Object node, Set<String> keys, List<Object> numbers) {
		if (node instanceof Map<?, ?> map) {
			map.forEach((key, value) -> {
				keys.add((String) key);
				walk(value, keys, numbers);
			});
		}
		else if (node instanceof List<?> list) {
			list.forEach(item -> walk(item, keys, numbers));
		}
		else if (node instanceof Number number) {
			numbers.add(number);
		}
	}

}
