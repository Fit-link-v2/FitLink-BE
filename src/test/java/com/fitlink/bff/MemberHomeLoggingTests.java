package com.fitlink.bff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fitlink.IntegrationTest;
import com.fitlink.membership.MembershipFixtures;
import com.fitlink.membership.model.LinkToken;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

// 회원 API는 주소에 링크 토큰이 들어 있다. 주소를 남기는 로그가 토큰을 그대로 쓰면 로그를 읽을 수 있는 사람이 그 회원의
// 화면을 열 수 있다. 기본 수준의 에러 로그와, 장애를 보려고 TRACE까지 낮춘 로그를 모두 본다
@ExtendWith(OutputCaptureExtension.class)
class MemberHomeLoggingTests extends IntegrationTest {

	static final List<String> TRACE_LOGGERS = List.of("com.fitlink", "org.springframework.web",
			"org.springframework.security", "org.springframework.jdbc", "org.apache",
			// MockMvc의 DispatcherServlet. 운영의 org.springframework.web.servlet.DispatcherServlet처럼 요청 주소를 DEBUG에 남긴다
			"org.springframework.test.web.servlet");

	@Autowired
	LoggingSystem logging;

	String live;

	String revoked;

	@BeforeEach
	void 살아_있는_링크와_끊긴_링크() {
		MembershipFixtures given = new MembershipFixtures(jdbc);
		long memberId = given.member(given.instructor("1001"), "김OO", "ACTIVE");
		LinkToken old = LinkToken.generate();
		LinkToken current = LinkToken.generate();
		given.link(memberId, old.hash(), "2026-11-10T09:00:00+09:00", null);
		given.link(memberId, current.hash(), null, null);
		revoked = old.raw();
		live = current.raw();
	}

	@AfterEach
	void 로그_수준_되돌리기() {
		TRACE_LOGGERS.forEach(name -> logging.setLogLevel(name, null));
	}

	@Test
	void 기본_수준의_에러_로그에_토큰이_없다(CapturedOutput output) throws Exception {
		mockMvc.perform(post("/m/{token}/home", live).header("X-CSRF", "1")).andExpect(status().isMethodNotAllowed());
		mockMvc.perform(get("/m/{token}/nothing", live)).andExpect(status().isNotFound());

		// 주소를 남기는 로그가 실제로 있고, 그 주소가 가려져 있다
		assertThat(output.getAll()).contains(" WARN ", "m/***").doesNotContain(live);
	}

	@Test
	void TRACE까지_낮춰도_화면을_여는_흐름의_로그에_토큰이_없다(CapturedOutput output) throws Exception {
		TRACE_LOGGERS.forEach(name -> logging.setLogLevel(name, LogLevel.TRACE));

		mockMvc.perform(get("/m/{token}/home", live)).andExpect(status().isOk());
		mockMvc.perform(get("/m/{token}/home", revoked)).andExpect(status().isNotFound());

		assertThat(output.getAll()).contains(" TRACE ", "m/***").doesNotContain(live, revoked);
	}


	// 예외 메시지에 요청 주소가 들어가도 예외 출력(스택 트레이스)에서 가린다
	@Test
	void 예외_출력에서도_토큰을_가린다(CapturedOutput output) {
		LoggerFactory.getLogger(MemberHomeLoggingTests.class)
			.error("요청 실패", new IllegalStateException("GET /m/" + live + "/home 처리 중"));

		assertThat(output.getAll()).contains("IllegalStateException: GET /m/***/home").doesNotContain(live);
	}

}
