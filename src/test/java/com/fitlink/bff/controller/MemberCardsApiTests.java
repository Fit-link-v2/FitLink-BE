package com.fitlink.bff.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fitlink.IntegrationTest;
import com.fitlink.auth.repository.SessionRepository;
import com.fitlink.entitlement.EntitlementFixtures;
import com.fitlink.membership.MembershipFixtures;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

// 오늘은 테스트 시계의 기본값 2026-11-12(목)이다. 카드 모양 · 순서의 세부 규칙은 EntitlementFacadeTests가 본다.
// 여기서는 목록 · 상세 응답에 카드가 어떻게 붙는지를 본다
@ExtendWith(OutputCaptureExtension.class)
class MemberCardsApiTests extends IntegrationTest {

	// 카드 SQL 횟수(JdbcTemplate), 트랜잭션 시작 · 커밋(JdbcTransactionManager), 연결의 읽기 전용 · 격리 수준 설정
	// (DataSourceUtils)을 로그로 본다. 모두 org.springframework.jdbc 아래에 있다
	static final List<String> DEBUG_LOGGERS = List.of("org.springframework.jdbc");

	@Autowired
	SessionRepository sessions;

	@Autowired
	LoggingSystem logging;

	MembershipFixtures members;

	EntitlementFixtures given;

	long instructorId;

	Cookie session;

	@BeforeEach
	void 로그인한_강사() {
		members = new MembershipFixtures(jdbc);
		given = new EntitlementFixtures(jdbc);
		instructorId = members.instructor("1001");
		session = new Cookie("SESSION", sessions.issue(instructorId));
	}

	@AfterEach
	void 로그_수준_되돌리기() {
		DEBUG_LOGGERS.forEach(name -> logging.setLogLevel(name, null));
	}

	@Test
	void 목록_줄의_frontCard는_다음에_차감될_카드다() throws Exception {
		long memberId = members.member(instructorId, "김OO", "ACTIVE");
		pass(memberId, "2026-11-01", "2026-11-30", 10, 3);
		long front = pass(memberId, "2026-11-01", "2026-11-20", 5, 0);

		list().andExpect(jsonPath("$.items[0].frontCard.kind").value("PASS"))
			.andExpect(jsonPath("$.items[0].frontCard.id").value(front))
			.andExpect(jsonPath("$.items[0].frontCard.startsOn").value("2026-11-01"))
			.andExpect(jsonPath("$.items[0].frontCard.endsOn").value("2026-11-20"))
			.andExpect(jsonPath("$.items[0].frontCard.maxCount").value(5))
			.andExpect(jsonPath("$.items[0].frontCard.remaining").value(5))
			.andExpect(jsonPath("$.items[0].frontCard.state").value("ACTIVE"));
	}

	@Test
	void 월_정액_카드는_limit과_currentPeriod를_싣고_지금_주기가_없으면_null로_싣는다() throws Exception {
		long withPeriod = members.member(instructorId, "가OO", "ACTIVE");
		long subscription = given.subscription(withPeriod, "WEEK", 2, "2026-11-05", 8);
		long current = given.entitlement(withPeriod, "SUBSCRIPTION", "2026-11-12", "2026-11-18", 2, 1, subscription);
		long withoutPeriod = members.member(instructorId, "나OO", "ACTIVE");
		given.subscription(withoutPeriod, "FOUR_WEEKS", 8, "2026-11-05", 2);

		String body = body(list().andExpect(jsonPath("$.items[0].frontCard.kind").value("SUBSCRIPTION"))
			.andExpect(jsonPath("$.items[0].frontCard.id").value(subscription))
			.andExpect(jsonPath("$.items[0].frontCard.limit.per").value("WEEK"))
			.andExpect(jsonPath("$.items[0].frontCard.limit.count").value(2))
			.andExpect(jsonPath("$.items[0].frontCard.startsOn").value("2026-11-05"))
			.andExpect(jsonPath("$.items[0].frontCard.endsOn").value("2026-12-30"))
			.andExpect(jsonPath("$.items[0].frontCard.state").value("ACTIVE"))
			.andExpect(jsonPath("$.items[0].frontCard.currentPeriod.entitlementId").value(current))
			.andExpect(jsonPath("$.items[0].frontCard.currentPeriod.startsOn").value("2026-11-12"))
			.andExpect(jsonPath("$.items[0].frontCard.currentPeriod.endsOn").value("2026-11-18"))
			.andExpect(jsonPath("$.items[0].frontCard.currentPeriod.maxCount").value(2))
			.andExpect(jsonPath("$.items[0].frontCard.currentPeriod.remaining").value(1))
			.andExpect(jsonPath("$.items[1].frontCard.limit.per").value("FOUR_WEEKS")));

		Map<String, Object> second = JsonPath.read(body, "$.items[1].frontCard");
		assertThat(second).containsEntry("currentPeriod", null);
	}

	@Test
	void 만료된_카드가_섞여_있어도_frontCard는_살아_있는_카드다() throws Exception {
		long memberId = members.member(instructorId, "김OO", "ACTIVE");
		pass(memberId, "2026-10-01", "2026-11-11", 10, 0);
		long active = pass(memberId, "2026-11-01", "2026-11-30", 10, 0);

		list().andExpect(jsonPath("$.items[0].frontCard.id").value(active))
			.andExpect(jsonPath("$.items[0].frontCard.state").value("ACTIVE"));
	}

	// 등록 응답과 같은 모양이어야 FE가 카드 하나를 같은 컴포넌트로 그린다. 두 모듈이 응답 record를 따로 두므로 직접 비교한다
	@Test
	void 카드_모양은_수강권_등록_응답과_같다() throws Exception {
		long passMember = members.member(instructorId, "가OO", "ACTIVE");
		long subscriptionMember = members.member(instructorId, "나OO", "ACTIVE");
		Map<String, Object> pass = JsonPath.read(register(passMember, """
				{ "kind": "PASS", "startsOn": "2026-11-01", "endsOn": "2026-12-31", "maxCount": 10 }"""), "$");
		Map<String, Object> subscription = JsonPath.read(register(subscriptionMember, """
				{ "kind": "SUBSCRIPTION", "limit": { "per": "WEEK", "count": 2 }, "startsOn": "2026-11-05", "weeks": 8 }"""),
				"$");

		Map<String, Object> passCard = JsonPath.read(body(detail(passMember)), "$.cards[0]");
		Map<String, Object> subscriptionCard = JsonPath.read(body(detail(subscriptionMember)), "$.cards[0]");

		assertThat(passCard).isEqualTo(pass);
		assertThat(subscriptionCard).isEqualTo(subscription);
	}

	// 맨 앞이 만료면 뒤도 모두 만료다(만료가 맨 뒤 묶음). 시작 전 카드만 있으면 그 카드가 맨 앞이다
	@Test
	void 수강권이_없거나_만료된_것만_있으면_frontCard는_null이다() throws Exception {
		members.member(instructorId, "가OO", "ACTIVE");
		long expiredOnly = members.member(instructorId, "나OO", "ACTIVE");
		pass(expiredOnly, "2026-10-01", "2026-10-31", 10, 0);
		pass(expiredOnly, "2026-10-01", "2026-11-11", 10, 0);
		long notStartedOnly = members.member(instructorId, "다OO", "ACTIVE");
		long notStarted = pass(notStartedOnly, "2026-11-20", "2026-12-31", 10, 0);

		String body = body(list().andExpect(jsonPath("$.items[2].frontCard.id").value(notStarted))
			.andExpect(jsonPath("$.items[2].frontCard.state").value("NOT_STARTED")));

		List<Map<String, Object>> items = JsonPath.read(body, "$.items");
		assertThat(items.get(0)).containsEntry("frontCard", null);
		assertThat(items.get(1)).containsEntry("frontCard", null);
	}

	@Test
	void 상세_cards는_전부이고_만료된_카드는_맨_뒤다() throws Exception {
		long memberId = members.member(instructorId, "김OO", "ACTIVE");
		long expired = pass(memberId, "2026-10-01", "2026-11-11", 10, 0);
		long notStarted = pass(memberId, "2026-11-20", "2026-12-31", 10, 0);
		long active = pass(memberId, "2026-11-01", "2026-11-30", 10, 4);

		detail(memberId).andExpect(jsonPath("$.cards.length()").value(3))
			.andExpect(jsonPath("$.cards[0].id").value(active))
			.andExpect(jsonPath("$.cards[0].remaining").value(6))
			.andExpect(jsonPath("$.cards[1].id").value(notStarted))
			.andExpect(jsonPath("$.cards[1].state").value("NOT_STARTED"))
			.andExpect(jsonPath("$.cards[2].id").value(expired))
			.andExpect(jsonPath("$.cards[2].state").value("EXPIRED"));
	}

	@Test
	void 상세에_수강권이_없으면_cards는_빈_배열이다() throws Exception {
		long memberId = members.member(instructorId, "김OO", "ACTIVE");

		detail(memberId).andExpect(jsonPath("$.cards").isArray()).andExpect(jsonPath("$.cards").isEmpty());
	}

	@Test
	void 회원이_몇_명이든_목록의_카드_SQL은_한_번이다(CapturedOutput output) throws Exception {
		for (String name : List.of("가OO", "나OO", "다OO")) {
			long memberId = members.member(instructorId, name, "ACTIVE");
			pass(memberId, "2026-11-01", "2026-11-30", 10, 0);
		}
		debugLogs();

		List<String> kinds = JsonPath.read(body(list()), "$.items[*].frontCard.kind");

		assertThat(kinds).containsExactly("PASS", "PASS", "PASS");
		assertThat(countOf(output.getAll(), "/* member cards */")).isEqualTo(1);
	}

	@Test
	void 목록은_읽기_전용_REPEATABLE_READ_트랜잭션_하나_안에서_회원과_카드를_읽는다(CapturedOutput output) throws Exception {
		pass(members.member(instructorId, "김OO", "ACTIVE"), "2026-11-01", "2026-11-30", 10, 0);
		debugLogs();

		list().andExpect(status().isOk());

		assertInsideReadOnlyRepeatableRead(output.getAll(), "InstructorMemberView.members");
	}

	@Test
	void 상세는_읽기_전용_REPEATABLE_READ_트랜잭션_하나_안에서_회원과_카드를_읽는다(CapturedOutput output) throws Exception {
		long memberId = members.member(instructorId, "김OO", "ACTIVE");
		pass(memberId, "2026-11-01", "2026-11-30", 10, 0);
		debugLogs();

		detail(memberId).andExpect(status().isOk());

		assertInsideReadOnlyRepeatableRead(output.getAll(), "InstructorMemberView.member");
	}

	// 트랜잭션 시작(설정 포함) → 연결을 읽기 전용 · REPEATABLE READ(JDBC 격리 수준 4)로 바꿈 → 회원 SQL → 카드 SQL → 커밋
	// 순서인지 본다. 그 사이에 트랜잭션을 멈추거나(Suspending) 새로 만들면 카드를 다른 연결 · 다른 시점으로 읽은 것이다
	private static void assertInsideReadOnlyRepeatableRead(String log, String method) {
		int begin = log.indexOf("Creating new transaction with name [com.fitlink.bff.service." + method + "]");
		assertThat(begin).as("트랜잭션 시작").isNotNegative();
		String beginLine = log.substring(begin, log.indexOf('\n', begin));
		assertThat(beginLine).contains("ISOLATION_REPEATABLE_READ").contains("readOnly");
		int member = log.indexOf("FROM member m", begin);
		int cards = log.indexOf("/* member cards */", begin);
		int commit = log.indexOf("Initiating transaction commit", begin);
		assertThat(member).as("회원 SQL").isGreaterThan(begin);
		assertThat(cards).as("카드 SQL").isGreaterThan(member);
		assertThat(commit).as("커밋").isGreaterThan(cards);
		String setup = log.substring(begin, member);
		assertThat(setup).as("연결 설정").containsPattern("Setting JDBC Connection \\[.*\\] read-only")
			.containsPattern("Changing isolation level of JDBC Connection \\[.*\\] to 4");
		String inside = log.substring(begin + beginLine.length(), commit);
		assertThat(inside).as("트랜잭션 안").doesNotContain("Suspending current transaction")
			.doesNotContainIgnoringCase("creating new transaction");
	}

	private void debugLogs() {
		DEBUG_LOGGERS.forEach(name -> logging.setLogLevel(name, LogLevel.DEBUG));
	}

	private static int countOf(String text, String token) {
		int count = 0;
		for (int i = text.indexOf(token); i >= 0; i = text.indexOf(token, i + token.length())) {
			count++;
		}
		return count;
	}

	private long pass(long memberId, String startsOn, String endsOn, int maxCount, int usedCount) {
		return given.entitlement(memberId, "PASS", startsOn, endsOn, maxCount, usedCount, null);
	}

	private String register(long memberId, String body) throws Exception {
		return body(mockMvc
			.perform(post("/instructor/members/{id}/entitlements", memberId).header("X-CSRF", "1")
				.cookie(session)
				.contentType(MediaType.APPLICATION_JSON)
				.content(body))
			.andExpect(status().isCreated()));
	}

	private ResultActions list() throws Exception {
		return mockMvc.perform(get("/instructor/members").cookie(session)).andExpect(status().isOk());
	}

	private ResultActions detail(long memberId) throws Exception {
		return mockMvc.perform(get("/instructor/members/{id}", memberId).cookie(session)).andExpect(status().isOk());
	}

	private static String body(ResultActions result) throws Exception {
		return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

}
