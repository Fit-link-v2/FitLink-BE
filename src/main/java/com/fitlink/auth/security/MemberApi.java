package com.fitlink.auth.security;

import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

// 회원 API 경로. 세션 쿠키가 아니라 경로의 링크 토큰으로 회원을 찾으므로 로그인 없이 열고, 세션을 읽지 않는다
final class MemberApi {

	static final RequestMatcher PATHS = PathPatternRequestMatcher.withDefaults().matcher("/m/**");

	private MemberApi() {
	}

}
