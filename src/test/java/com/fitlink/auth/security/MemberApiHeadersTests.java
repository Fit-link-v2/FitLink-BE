package com.fitlink.auth.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fitlink.IntegrationTest;
import com.fitlink.membership.MembershipFixtures;
import com.fitlink.membership.model.LinkToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

// 회원 API 주소에는 링크 토큰이 들어 있다. 응답이 캐시되거나, 다른 사이트로 Referer에 실려 가거나, 검색에 잡히지 않게
// 성공이든 에러든 같은 헤더를 붙인다
class MemberApiHeadersTests extends IntegrationTest {

	static final String OTHER_ORIGIN = "https://other.fitlink.test";

	String token;

	@BeforeEach
	void 링크를_받은_회원() {
		MembershipFixtures given = new MembershipFixtures(jdbc);
		LinkToken link = LinkToken.generate();
		given.link(given.member(given.instructor("1001"), "김OO", "ACTIVE"), link.hash(), null, null);
		token = link.raw();
	}

	@Test
	void 화면_응답에_캐시_금지와_유출_방지_헤더가_있다() throws Exception {
		protectedHeaders(mockMvc.perform(get("/m/{token}/home", token)).andExpect(status().isOk()));
	}

	@Test
	void 링크가_무효인_응답에도_있다() throws Exception {
		protectedHeaders(mockMvc.perform(get("/m/{token}/home", "AAAAAAAAAAAAAAAAAAAAAA"))
			.andExpect(status().isNotFound()));
	}

	@Test
	void GET이_아닌_요청과_없는_하위_경로의_에러에도_있다() throws Exception {
		protectedHeaders(mockMvc.perform(post("/m/{token}/home", token).header("X-CSRF", "1"))
			.andExpect(status().isMethodNotAllowed()));
		protectedHeaders(mockMvc.perform(get("/m/{token}/nothing", token)).andExpect(status().isNotFound()));
	}

	@Test
	void 허용하지_않은_출처의_거절에도_있다() throws Exception {
		protectedHeaders(mockMvc.perform(get("/m/{token}/home", token).header(HttpHeaders.ORIGIN, OTHER_ORIGIN))
			.andExpect(status().isForbidden()));
	}

	@Test
	void 강사_API에는_붙이지_않는다() throws Exception {
		mockMvc.perform(get("/actuator/health"))
			.andExpect(status().isOk())
			.andExpect(header().doesNotExist("X-Robots-Tag"))
			.andExpect(header().doesNotExist("Referrer-Policy"));
	}

	private static void protectedHeaders(ResultActions result) throws Exception {
		result.andExpect(header().stringValues(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andExpect(header().stringValues("Referrer-Policy", "no-referrer"))
			.andExpect(header().stringValues("X-Robots-Tag", "noindex, nofollow"))
			.andExpect(header().doesNotExist(HttpHeaders.PRAGMA))
			.andExpect(header().doesNotExist(HttpHeaders.EXPIRES));
	}

}
