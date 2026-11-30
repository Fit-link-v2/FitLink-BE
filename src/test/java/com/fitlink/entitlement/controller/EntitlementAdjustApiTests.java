package com.fitlink.entitlement.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fitlink.IntegrationTest;
import com.fitlink.auth.repository.SessionRepository;
import com.fitlink.entitlement.EntitlementFixtures;
import com.fitlink.membership.MembershipFixtures;
import jakarta.servlet.http.Cookie;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// 오늘은 테스트 시계의 기본값 2026-11-12(목)이다. delta는 남은 횟수에 더하는 양이다(used_count에서 뺀다)
@ExtendWith(OutputCaptureExtension.class)
class EntitlementAdjustApiTests extends IntegrationTest {

	@Autowired
	SessionRepository sessions;

	@Autowired
	PlatformTransactionManager transactions;

	@Autowired
	LoggingSystem logging;

	MembershipFixtures members;

	EntitlementFixtures given;

	long instructorId;

	long memberId;

	Cookie session;

	@BeforeEach
	void 강사와_ACTIVE_회원() {
		members = new MembershipFixtures(jdbc);
		given = new EntitlementFixtures(jdbc);
		instructorId = members.instructor("1001");
		session = new Cookie("SESSION", sessions.issue(instructorId));
		memberId = members.member(instructorId, "김OO", "ACTIVE");
	}

	@Test
	void 사용_3회인_10회_횟수권에_1을_더하면_남은_횟수_8인_횟수권_카드를_준다() throws Exception {
		long id = pass("2026-11-01", "2026-11-30", 10, 3);

		adjust(id, 1).andExpect(status().isOk())
			.andExpect(jsonPath("$.kind").value("PASS"))
			.andExpect(jsonPath("$.id").value(id))
			.andExpect(jsonPath("$.maxCount").value(10))
			.andExpect(jsonPath("$.remaining").value(8))
			.andExpect(jsonPath("$.state").value("ACTIVE"));

		assertThat(usedCount(id)).isEqualTo(2);
	}

	@Test
	void 음수를_보내면_남은_횟수를_줄인다() throws Exception {
		long id = pass("2026-11-01", "2026-11-30", 10, 3);

		adjust(id, -2).andExpect(status().isOk()).andExpect(jsonPath("$.remaining").value(5));

		assertThat(usedCount(id)).isEqualTo(5);
	}

	static Stream<Arguments> 잘못된_입력() {
		return Stream.of(arguments("delta 없음", "{ }", "delta"), arguments("delta 0", "{ \"delta\": 0 }", "delta"),
				arguments("delta null", "{ \"delta\": null }", "delta"),
				arguments("delta 소수", "{ \"delta\": 1.5 }", "delta"),
				arguments("delta 문자열", "{ \"delta\": \"1\" }", "delta"),
				arguments("int 범위 밖", "{ \"delta\": 10000000000 }", "delta"),
				arguments("객체가 아님", "[ 1 ]", "body"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("잘못된_입력")
	void 잘못된_입력은_400이고_바꾸지_않는다(String name, String body, String field) throws Exception {
		long id = pass("2026-11-01", "2026-11-30", 10, 3);

		adjust(id, body).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.fields[0].name").value(field));

		assertThat(usedCount(id)).isEqualTo(3);
	}

	@Test
	void 입력이_틀리면_없는_수강권이어도_400이_먼저다() throws Exception {
		adjust(999, "{ \"delta\": 0 }").andExpect(status().isBadRequest());
	}

	@Test
	void 종료일이_지난_횟수권은_422_ENTITLEMENT_EXPIRED이고_바꾸지_않는다() throws Exception {
		long id = pass("2026-10-01", "2026-11-11", 10, 3);

		adjust(id, 1).andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("ENTITLEMENT_EXPIRED"));

		assertThat(usedCount(id)).isEqualTo(3);
	}

	@Test
	void 오늘_끝나는_횟수권은_고칠_수_있다() throws Exception {
		long id = pass("2026-11-01", "2026-11-12", 10, 3);

		adjust(id, 1).andExpect(status().isOk()).andExpect(jsonPath("$.remaining").value(8));
	}

	@Test
	void 시작_전_횟수권은_고칠_수_있다() throws Exception {
		long id = pass("2026-11-20", "2026-12-31", 10, 0);

		adjust(id, -1).andExpect(status().isOk())
			.andExpect(jsonPath("$.remaining").value(9))
			.andExpect(jsonPath("$.state").value("NOT_STARTED"));
	}

	@Test
	void 월_정액은_지금_주기를_고치고_월_정액_카드를_준다() throws Exception {
		long subscription = given.subscription(memberId, "WEEK", 2, "2026-11-05", 8);
		period(subscription, "2026-11-05", "2026-11-11", 2);
		long current = period(subscription, "2026-11-12", "2026-11-18", 2);

		adjust(current, 1).andExpect(status().isOk())
			.andExpect(jsonPath("$.kind").value("SUBSCRIPTION"))
			.andExpect(jsonPath("$.id").value(subscription))
			.andExpect(jsonPath("$.currentPeriod.entitlementId").value(current))
			.andExpect(jsonPath("$.currentPeriod.remaining").value(1));

		assertThat(usedCount(current)).isEqualTo(1);
	}

	// 11-06부터 시작한 월 정액의 첫 주기는 오늘(11-12) 끝난다
	@Test
	void 오늘_끝나는_주기도_지금_주기다() throws Exception {
		long subscription = given.subscription(memberId, "WEEK", 2, "2026-11-06", 4);
		long current = period(subscription, "2026-11-06", "2026-11-12", 2);

		adjust(current, 1).andExpect(status().isOk()).andExpect(jsonPath("$.currentPeriod.remaining").value(1));
	}

	@ParameterizedTest(name = "{0} ~ {1}")
	@CsvSource({ "2026-11-05, 2026-11-11", "2026-11-19, 2026-11-25" })
	void 지난_주기와_다음_주기는_422_PERIOD_NOT_CURRENT이고_바꾸지_않는다(String windowStart, String windowEnd)
			throws Exception {
		long subscription = given.subscription(memberId, "WEEK", 2, "2026-11-05", 8);
		long id = period(subscription, windowStart, windowEnd, 1);

		adjust(id, 1).andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PERIOD_NOT_CURRENT"));

		assertThat(usedCount(id)).isEqualTo(1);
	}

	@ParameterizedTest(name = "사용 {0}회에 {1}")
	@CsvSource({ "0, 1", "10, -1", "3, 999999", "3, -2147483648" })
	void 남은_횟수가_0에서_최대_횟수_밖이_되면_422_REMAINING_OUT_OF_RANGE이고_바꾸지_않는다(int used, int delta)
			throws Exception {
		long id = pass("2026-11-01", "2026-11-30", 10, used);

		adjust(id, delta).andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("REMAINING_OUT_OF_RANGE"));

		assertThat(usedCount(id)).isEqualTo(used);
	}

	// 고칠 수 있는 기간의 끝에 있는 수강권이 가득 찼을 때도 까닭은 남은 횟수다(종료일 지남 · 지금 주기 아님이 아니다)
	@ParameterizedTest(name = "{0} {1} ~ {2}")
	@CsvSource({ "PASS, 2026-11-01, 2026-11-12", "PASS, 2026-11-20, 2026-12-31", "SUBSCRIPTION, 2026-11-12, 2026-11-18",
			"SUBSCRIPTION, 2026-11-06, 2026-11-12" })
	void 고칠_수_있는_기간_끝의_가득_찬_수강권도_422_REMAINING_OUT_OF_RANGE다(String kind, String windowStart,
			String windowEnd) throws Exception {
		long id = "PASS".equals(kind) ? pass(windowStart, windowEnd, 10, 0)
				: period(given.subscription(memberId, "WEEK", 2, windowStart, 4), windowStart, windowEnd, 0);

		adjust(id, 1).andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("REMAINING_OUT_OF_RANGE"));
	}

	@ParameterizedTest(name = "사용 {0}회에 {1} → 남은 {2}")
	@CsvSource({ "1, 1, 10", "9, -1, 0" })
	void 남은_횟수는_0과_최대_횟수까지_된다(int used, int delta, int remaining) throws Exception {
		long id = pass("2026-11-01", "2026-11-30", 10, used);

		adjust(id, delta).andExpect(status().isOk()).andExpect(jsonPath("$.remaining").value(remaining));
	}

	// 운영에서는 횟수권(entitlement)과 월 정액(subscription) 번호가 둘 다 1부터 시작해 같은 번호가 생긴다. 번호가 같은
	// 시작 전 월 정액이 카드 순서상 앞에 있어도 고친 횟수권의 카드를 준다. 등록 규칙상 이 조합은 생기지 않지만 DB는 허용한다
	@Test
	void 횟수권과_월_정액의_번호가_같아도_고친_횟수권의_카드를_준다() throws Exception {
		jdbc.sql("SELECT setval('entitlement_id_seq', 9000, false), setval('subscription_id_seq', 9000, false)")
			.query()
			.singleRow();
		long subscription = given.subscription(memberId, "WEEK", 2, "2026-11-20", 4);
		long id = pass("2026-11-25", "2026-12-31", 10, 0);
		assertThat(id).isEqualTo(subscription);

		adjust(id, -1).andExpect(status().isOk())
			.andExpect(jsonPath("$.kind").value("PASS"))
			.andExpect(jsonPath("$.remaining").value(9));
	}

	// 수강 종료는 등록만 막는다. 이미 있는 수강권의 남은 횟수는 고칠 수 있다
	@Test
	void 수강_종료_회원의_수강권도_고칠_수_있다() throws Exception {
		long ended = members.member(instructorId, "박OO", "ENDED");
		long id = given.entitlement(ended, "PASS", "2026-11-01", "2026-11-30", 10, 3, null);

		adjust(id, 1).andExpect(status().isOk()).andExpect(jsonPath("$.remaining").value(8));
	}

	@Test
	void 다른_강사의_수강권과_없는_수강권은_404() throws Exception {
		long othersMember = members.member(members.instructor("1002"), "이OO", "ACTIVE");
		long others = given.entitlement(othersMember, "PASS", "2026-11-01", "2026-11-30", 10, 3, null);

		adjust(others, 1).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
		adjust(others + 100, 1).andExpect(status().isNotFound());

		assertThat(usedCount(others)).isEqualTo(3);
	}

	// 판정 순서는 404 → ENTITLEMENT_EXPIRED → PERIOD_NOT_CURRENT → REMAINING_OUT_OF_RANGE다
	@Test
	void 여러_판정에_걸리면_앞의_것으로_답한다() throws Exception {
		long othersMember = members.member(members.instructor("1002"), "이OO", "ACTIVE");
		long othersExpired = given.entitlement(othersMember, "PASS", "2026-10-01", "2026-11-11", 10, 0, null);
		long expiredAndFull = pass("2026-10-01", "2026-11-11", 10, 0);
		long subscription = given.subscription(memberId, "WEEK", 2, "2026-11-19", 4);
		long nextAndFull = period(subscription, "2026-11-19", "2026-11-25", 0);

		adjust(othersExpired, 1).andExpect(status().isNotFound());
		adjust(expiredAndFull, 1).andExpect(jsonPath("$.code").value("ENTITLEMENT_EXPIRED"));
		adjust(nextAndFull, 1).andExpect(jsonPath("$.code").value("PERIOD_NOT_CURRENT"));
	}

	// 테스트가 행을 먼저 잡고 사용 횟수를 3 → 5로 바꾼 채 기다린다(그 사이 예약 차감이 끼어든 경우).
	// 잔여 수정이 읽은 값으로 덮어쓰면 남은 횟수가 8이 되고, 바뀐 값에 상대로 더하면 6이 된다
	@Test
	void 다른_요청이_그_사이_사용_횟수를_바꿔도_덮어쓰지_않고_바뀐_값에_더한다() throws Exception {
		long id = pass("2026-11-01", "2026-11-30", 10, 3);

		MockHttpServletResponse response = adjustWhileChanged(id, 5, 1);

		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getContentAsString()).contains("\"remaining\":6");
		assertThat(usedCount(id)).isEqualTo(4);
	}

	// 끼어든 차감으로 다 쓴 수강권(사용 10/10)에서 1을 줄이면 범위 밖이다. 범위 검사를 먼저 읽은 값(3)으로 하면
	// UPDATE가 사용 횟수 11을 쓰려다 DB 검사 제약에 걸려 500이 된다
	@Test
	void 그_사이_바뀐_값으로_범위를_다시_보고_밖이면_422다() throws Exception {
		long id = pass("2026-11-01", "2026-11-30", 10, 3);

		MockHttpServletResponse response = adjustWhileChanged(id, 10, -1);

		assertThat(response.getStatus()).isEqualTo(422);
		assertThat(response.getContentAsString()).contains("REMAINING_OUT_OF_RANGE");
		assertThat(usedCount(id)).isEqualTo(10);
	}

	// 고친 행과 응답 카드를 한 트랜잭션에서 다룬다. 나뉘면 카드를 읽다 실패해도 변경이 커밋되고, 응답에 다른 요청의 변경이 섞인다
	@Test
	void 잔여_수정과_응답_카드_읽기는_한_트랜잭션이다(CapturedOutput output) throws Exception {
		long id = pass("2026-11-01", "2026-11-30", 10, 3);
		logging.setLogLevel("org.springframework.jdbc", LogLevel.DEBUG);
		try {
			adjust(id, 1).andExpect(status().isOk());
		}
		finally {
			logging.setLogLevel("org.springframework.jdbc", null);
		}

		String log = output.getAll();
		int begin = log.indexOf("Creating new transaction with name [com.fitlink.entitlement.service.EntitlementService.adjust]");
		int update = log.indexOf("UPDATE entitlement", begin);
		int cards = log.indexOf("/* member cards */", begin);
		int commit = log.indexOf("Initiating transaction commit", begin);
		assertThat(begin).as("트랜잭션 시작").isNotNegative();
		assertThat(update).as("조건부 UPDATE").isGreaterThan(begin);
		assertThat(cards).as("카드 SQL").isGreaterThan(update);
		assertThat(commit).as("커밋").isGreaterThan(cards);
	}

	// 다른 트랜잭션이 행을 잡고 사용 횟수를 usedCount로 바꾼 채 기다리는 동안 잔여 수정을 보낸다. 잔여 수정이 그 잠금을
	// 기다리는 것을 확인한 뒤 놓는다
	private MockHttpServletResponse adjustWhileChanged(long id, int usedCount, int delta) throws Exception {
		CountDownLatch changed = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<?> holder = pool.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
				jdbc.sql("UPDATE entitlement SET used_count = :used WHERE id = :id")
					.param("used", usedCount)
					.param("id", id)
					.update();
				changed.countDown();
				await(release);
			}));
			await(changed);
			Future<MockHttpServletResponse> result = pool.submit(() -> adjust(id, delta).andReturn().getResponse());
			awaitLockWaiters(1);
			release.countDown();
			holder.get(10, TimeUnit.SECONDS);
			return result.get(10, TimeUnit.SECONDS);
		}
		finally {
			release.countDown();
			pool.shutdownNow();
		}
	}

	private long pass(String startsOn, String endsOn, int maxCount, int usedCount) {
		return given.entitlement(memberId, "PASS", startsOn, endsOn, maxCount, usedCount, null);
	}

	// 주당 2회 월 정액의 한 주기
	private long period(long subscriptionId, String windowStart, String windowEnd, int usedCount) {
		return given.entitlement(memberId, "SUBSCRIPTION", windowStart, windowEnd, 2, usedCount, subscriptionId);
	}

	private int usedCount(long id) {
		return jdbc.sql("SELECT used_count FROM entitlement WHERE id = :id").param("id", id).query(Integer.class).single();
	}

	private ResultActions adjust(long id, int delta) throws Exception {
		return adjust(id, "{ \"delta\": " + delta + " }");
	}

	private ResultActions adjust(long id, String body) throws Exception {
		return mockMvc.perform(post("/instructor/entitlements/{id}/adjust", id).header("X-CSRF", "1")
			.cookie(session)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	// 잠금을 기다리는 DB 연결이 count개가 될 때까지 기다린다
	private void awaitLockWaiters(int count) throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (jdbc.sql("""
				SELECT count(*) FROM pg_stat_activity
				 WHERE datname = current_database() AND wait_event_type = 'Lock'""").query(Integer.class).single() < count) {
			assertThat(System.nanoTime()).as("잠금 대기 %d개", count).isLessThan(deadline);
			Thread.sleep(20);
		}
	}

	private static void await(CountDownLatch latch) {
		try {
			assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
	}

}
