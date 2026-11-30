package com.fitlink.bff.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fitlink.IntegrationTest;
import com.fitlink.auth.repository.SessionRepository;
import com.fitlink.membership.MembershipFixtures;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// 회원이 개인 링크로 화면을 여는 입구. 토큰으로 회원을 찾고, 연 기록을 남기고, 쿠키 · 세션을 쓰지 않는다
class MemberHomeLinkApiTests extends IntegrationTest {

	static final String LINK_BASE = "http://localhost:5173/m/";

	@Autowired
	SessionRepository sessions;

	@Autowired
	PlatformTransactionManager transactions;

	Cookie session;

	String sessionId;

	long memberId;

	String token;

	@BeforeEach
	void 링크를_받은_회원() throws Exception {
		long instructorId = new MembershipFixtures(jdbc).instructor("1001");
		sessionId = sessions.issue(instructorId);
		session = new Cookie("SESSION", sessionId);
		String body = mockMvc
			.perform(post("/instructor/members").header("X-CSRF", "1")
				.cookie(session)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{ \"name\": \"김OO\", \"memo\": \"목요반 무릎 조심\" }"))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		memberId = ((Number) JsonPath.read(body, "$.member.id")).longValue();
		token = JsonPath.<String>read(body, "$.linkUrl").substring(LINK_BASE.length());
	}

	@Test
	void 살아_있는_링크로_열면_그_회원의_이름과_화면_칸을_준다() throws Exception {
		home(token).andExpect(status().isOk())
			.andExpect(jsonPath("$.member.name").value("김OO"))
			.andExpect(jsonPath("$.entitlements").isArray())
			.andExpect(jsonPath("$.days").isArray())
			.andExpect(jsonPath("$.classes").isArray());
	}

	@Test
	void 강사가_쓴_메모와_회원_상태는_응답에_없다() throws Exception {
		String body = body(home(token).andExpect(status().isOk()));

		assertThat(body).doesNotContain("memo", "목요반", "status", "ACTIVE");
		assertThat(JsonPath.<Map<String, Object>>read(body, "$.member")).containsOnlyKeys("name");
	}

	@Test
	void 수강_종료한_회원의_링크도_열린다() throws Exception {
		mockMvc
			.perform(patch("/instructor/members/{id}", memberId).header("X-CSRF", "1")
				.cookie(session)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{ \"status\": \"ENDED\" }"))
			.andExpect(status().isOk());

		home(token).andExpect(status().isOk()).andExpect(jsonPath("$.member.name").value("김OO"));
	}

	@Test
	void 끊긴_토큰_없는_토큰_형식이_틀린_토큰은_모두_같은_404_LINK_INVALID다() throws Exception {
		mockMvc.perform(post("/instructor/members/{id}/link", memberId).header("X-CSRF", "1").cookie(session))
			.andExpect(status().isCreated());
		String revoked = token;
		String neverIssued = "AAAAAAAAAAAAAAAAAAAAAA";
		List<String> invalid = List.of(revoked, neverIssued, revoked.substring(1), revoked + "A",
				revoked.substring(1) + "+", revoked.substring(1) + "=");

		List<String> bodies = new ArrayList<>();
		for (String each : invalid) {
			bodies.add(body(home(each).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LINK_INVALID"))));
		}

		assertThat(bodies).as("어느 경우인지 응답으로 구분할 수 없다").containsOnly(bodies.get(0));
	}

	@Test
	void 링크가_무효인_요청은_링크_행을_바꾸지_않는다() throws Exception {
		home(token).andExpect(status().isOk());
		mockMvc.perform(post("/instructor/members/{id}/link", memberId).header("X-CSRF", "1").cookie(session))
			.andExpect(status().isCreated());
		List<Map<String, Object>> before = links();

		home(token).andExpect(status().isNotFound());
		home("AAAAAAAAAAAAAAAAAAAAAA").andExpect(status().isNotFound());

		assertThat(links()).isEqualTo(before);
	}

	@Test
	void 처음_열면_두_시각을_채우고_다시_열면_처음_연_시각은_그대로다() throws Exception {
		home(token).andExpect(status().isOk());
		Map<String, Object> first = liveLink();
		assertThat(first.get("first_opened_at")).isNotNull();
		assertThat(first.get("last_used_at")).isNotNull();

		home(token).andExpect(status().isOk());
		Map<String, Object> second = liveLink();

		assertThat(second.get("first_opened_at")).isEqualTo(first.get("first_opened_at"));
		assertThat(time(second, "last_used_at")).isAfterOrEqualTo(time(first, "last_used_at"));
	}

	// 화면이 두 번 마운트되며 home을 연달아 부르는 경우. 링크 행을 다른 트랜잭션이 잡고 있는 동안 요청을 모두
	// 보내 잠금을 기다리게 한 뒤 놓는다. 앞 요청의 기록을 기다린 뒤에 실패하지 않아야 한다
	@Test
	void 같은_링크를_동시에_여러_번_열어도_모두_200이고_처음_연_시각은_하나다() throws Exception {
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(7);
		try {
			Future<?> holder = pool.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
				jdbc.sql("SELECT id FROM member_link WHERE member_id = :id AND revoked_at IS NULL FOR UPDATE")
					.param("id", memberId)
					.query(Long.class)
					.single();
				locked.countDown();
				await(release);
			}));
			await(locked);
			List<Future<Integer>> statuses = new ArrayList<>();
			for (int i = 0; i < 6; i++) {
				statuses.add(pool.submit(() -> home(token).andReturn().getResponse().getStatus()));
			}
			awaitLockWaiters(6);
			release.countDown();
			holder.get(10, TimeUnit.SECONDS);
			for (Future<Integer> each : statuses) {
				assertThat(each.get(10, TimeUnit.SECONDS)).isEqualTo(200);
			}
		}
		finally {
			release.countDown();
			pool.shutdownNow();
		}

		assertThat(liveLink().get("first_opened_at")).isNotNull();
	}

	@Test
	void 연_뒤에는_강사_회원_목록에서_링크를_연_회원이_된다() throws Exception {
		mockMvc.perform(get("/instructor/members").cookie(session))
			.andExpect(jsonPath("$.unopenedCount").value(1))
			.andExpect(jsonPath("$.items[0].linkOpened").value(false));

		home(token).andExpect(status().isOk());

		mockMvc.perform(get("/instructor/members").cookie(session))
			.andExpect(jsonPath("$.unopenedCount").value(0))
			.andExpect(jsonPath("$.items[0].linkOpened").value(true));
	}

	@Test
	void 쿠키_없이_열면_Set_Cookie가_없다() throws Exception {
		home(token).andExpect(status().isOk()).andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
		home("AAAAAAAAAAAAAAAAAAAAAA").andExpect(status().isNotFound())
			.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
	}

	// 강사가 같은 브라우저로 회원 링크를 열면 세션 쿠키가 함께 온다. 그 세션을 연장하거나 쿠키를 다시 내리지 않는다
	@Test
	void 강사_세션_쿠키를_붙여도_세션을_읽지_않는다() throws Exception {
		jdbc.sql("UPDATE auth_session SET expires_at = now() + interval '1 day'").update();
		Object expiresBefore = jdbc.sql("SELECT expires_at FROM auth_session").query().singleValue();
		String withoutCookie = body(home(token).andExpect(status().isOk()));

		String withCookie = body(mockMvc.perform(get("/m/{token}/home", token).cookie(session))
			.andExpect(status().isOk())
			.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE)));
		mockMvc.perform(get("/m/{token}/home", "AAAAAAAAAAAAAAAAAAAAAA").cookie(session))
			.andExpect(status().isNotFound())
			.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));

		assertThat(withCookie).isEqualTo(withoutCookie);
		assertThat(jdbc.sql("SELECT expires_at FROM auth_session").query().singleValue()).isEqualTo(expiresBefore);
	}

	private ResultActions home(String linkToken) throws Exception {
		return mockMvc.perform(get("/m/{token}/home", linkToken));
	}

	private static String body(ResultActions result) throws Exception {
		return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	private Map<String, Object> liveLink() {
		return jdbc.sql("SELECT first_opened_at, last_used_at FROM member_link WHERE revoked_at IS NULL")
			.query()
			.singleRow();
	}

	private List<Map<String, Object>> links() {
		return jdbc.sql("""
				SELECT id, member_id, encode(token_hash, 'hex') AS token_hash, issued_at, first_opened_at, last_used_at, revoked_at
				  FROM member_link ORDER BY id""").query().listOfRows();
	}

	private static OffsetDateTime time(Map<String, Object> row, String column) {
		return ((Timestamp) row.get(column)).toInstant().atOffset(ZoneOffset.UTC);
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
