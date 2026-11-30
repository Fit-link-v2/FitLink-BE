package com.fitlink.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fitlink.IntegrationTest;
import com.fitlink.auth.repository.SessionRepository;
import com.fitlink.membership.MembershipFixtures;
import com.fitlink.membership.model.LinkToken;
import jakarta.servlet.http.Cookie;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;

// 화면(app.)과 API(api.)는 출처가 달라 브라우저가 CORS 허용을 확인한다. 허용 출처는 설정한 화면 주소 하나뿐이다.
// 허용 출처가 곧 X-CSRF 헤더 방어의 조건이라(다른 출처는 사전 확인에서 막힌다) 넓히지 않는다
class CorsTests extends IntegrationTest {

	// IntegrationTest가 설정한 허용 출처
	static final String APP = "https://app.fitlink.test";

	static final String OTHER = "https://other.fitlink.test";

	@Autowired
	SessionRepository sessions;

	MembershipFixtures given;

	long instructorId;

	String token;

	@BeforeEach
	void 링크를_받은_회원() {
		given = new MembershipFixtures(jdbc);
		instructorId = given.instructor("1001");
		LinkToken link = LinkToken.generate();
		given.link(given.member(instructorId, "김OO", "ACTIVE"), link.hash(), null, null);
		token = link.raw();
	}

	@Test
	void 허용_출처의_회원_API_요청에는_허용_헤더가_붙는다() throws Exception {
		mockMvc.perform(get("/m/{token}/home", token).header(HttpHeaders.ORIGIN, APP))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, APP))
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
	}

	// 허용 헤더가 없으면 브라우저가 응답을 막아 FE가 LINK_INVALID 코드를 읽지 못한다
	@Test
	void 에러_응답에도_허용_헤더가_붙는다() throws Exception {
		mockMvc.perform(get("/m/{token}/home", "AAAAAAAAAAAAAAAAAAAAAA").header(HttpHeaders.ORIGIN, APP))
			.andExpect(status().isNotFound())
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, APP))
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
	}

	@Test
	void 다른_출처의_요청은_403이고_허용_헤더가_없다() throws Exception {
		mockMvc.perform(get("/m/{token}/home", token).header(HttpHeaders.ORIGIN, OTHER))
			.andExpect(status().isForbidden())
			.andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
	}

	// 사전 확인 요청에는 쿠키가 실리지 않는다. 인증 검사보다 먼저 답해야 401이 나지 않는다
	@Test
	void 사전_확인은_로그인_없이_200이고_쓰는_메서드와_헤더만_허용한다() throws Exception {
		MockHttpServletResponse response = mockMvc
			.perform(options("/instructor/members").header(HttpHeaders.ORIGIN, APP)
				.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
				.header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type,x-csrf"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, APP))
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"))
			.andReturn()
			.getResponse();

		assertThat(values(response, HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS)).containsExactlyInAnyOrder("get", "post",
				"patch");
		assertThat(values(response, HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS)).containsExactlyInAnyOrder("content-type",
				"x-csrf");
	}

	@Test
	void 사전_확인은_쓰지_않는_메서드와_헤더를_거절한다() throws Exception {
		mockMvc
			.perform(options("/instructor/members").header(HttpHeaders.ORIGIN, APP)
				.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "DELETE"))
			.andExpect(status().isForbidden());
		mockMvc
			.perform(options("/instructor/members").header(HttpHeaders.ORIGIN, APP)
				.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
				.header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization"))
			.andExpect(status().isForbidden());
	}

	@Test
	void 로그인한_강사의_API에도_같은_허용이_적용된다() throws Exception {
		mockMvc
			.perform(get("/instructor/members").header(HttpHeaders.ORIGIN, APP)
				.cookie(new Cookie("SESSION", sessions.issue(instructorId))))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, APP))
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
	}

	// 쉼표로 이은 값과 여러 줄을 모두 펼쳐 소문자로. 헤더 이름 · 메서드 비교는 대소문자를 보지 않는다
	private static List<String> values(MockHttpServletResponse response, String name) {
		return response.getHeaders(name)
			.stream()
			.flatMap(value -> Arrays.stream(value.split(",")))
			.map(value -> value.trim().toLowerCase())
			.toList();
	}

}
