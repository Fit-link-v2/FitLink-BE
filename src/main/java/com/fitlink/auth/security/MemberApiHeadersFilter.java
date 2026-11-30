package com.fitlink.auth.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 회원 API 응답에 캐시 금지 · 유출 방지 헤더를 붙인다. 주소에 든 링크 토큰이 캐시 · Referer · 검색으로 새지 않게 한다.
 * 요청을 넘기기 전에 붙여 예외 응답과 CORS 거절에도 남는다. Security 기본 Cache-Control 작성기는 Cache-Control이 이미
 * 있으면 Pragma · Expires까지 쓰지 않으므로 값이 정확히 no-store로 남는다.
 */
class MemberApiHeadersFilter extends OncePerRequestFilter {

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !MemberApi.PATHS.matches(request);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
		response.setHeader("Referrer-Policy", "no-referrer");
		response.setHeader("X-Robots-Tag", "noindex, nofollow");
		chain.doFilter(request, response);
	}

}
