package com.fitlink.auth.security;

import com.fitlink.auth.config.AuthProperties;
import com.fitlink.auth.exception.AuthErrorCode;
import com.fitlink.common.exception.ErrorResponseWriter;
import jakarta.servlet.DispatcherType;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

/**
 * 로그인 · 세션은 카카오 로그인과 DB 세션 테이블로 직접 구현한다. Spring Security의 폼 로그인 · HTTP Basic ·
 * HttpSession · 기본 CSRF 토큰은 끄고, 인증되지 않은 요청에는 401 {@code UNAUTHENTICATED}를 돌려준다.
 * 화면(app.)이 출처가 다른 이 서버(api.)를 직접 부르므로 CORS는 설정한 화면 주소 하나만 허용한다.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, SessionAuthenticationFilter sessionFilter,
			ErrorResponseWriter errors, AuthProperties properties) throws Exception {
		return http
			// 사전 확인 요청(OPTIONS)에는 쿠키가 없으므로 인증 검사보다 먼저 답한다
			.cors(cors -> cors.configurationSource(cors(properties.cors().allowedOrigin())))
			.addFilterBefore(new MemberApiHeadersFilter(), CorsFilter.class)
			.csrf(csrf -> csrf.disable())
			.formLogin(form -> form.disable())
			.httpBasic(basic -> basic.disable())
			.logout(logout -> logout.disable())
			.requestCache(cache -> cache.disable())
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.addFilterBefore(sessionFilter, AnonymousAuthenticationFilter.class)
			.addFilterAfter(new CsrfHeaderFilter(errors), AuthorizationFilter.class)
			.authorizeHttpRequests(auth -> auth
				// 처리되지 않은 예외가 /error로 다시 들어올 때는 세션 필터가 돌지 않는다. 막으면 500이 401로 바뀐다
				.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
				.requestMatchers("/actuator/health").permitAll()
				.requestMatchers(HttpMethod.GET, "/auth/kakao", "/auth/kakao/callback").permitAll()
				.requestMatchers(HttpMethod.POST, "/auth/logout").permitAll()
				.requestMatchers(MemberApi.PATHS).permitAll()
				.anyRequest().authenticated())
			.exceptionHandling(ex -> ex.authenticationEntryPoint((request, response, e) -> errors.write(response,
					AuthErrorCode.UNAUTHENTICATED)))
			.build();
	}

	// 허용 출처가 곧 X-CSRF 헤더 방어의 조건이다. 다른 출처는 X-CSRF를 붙인 요청의 사전 확인에서 막힌다.
	// 그래서 출처는 하나만, 메서드 · 헤더는 쓰는 것만 나열한다. 쿠키를 싣는 요청이라 *를 쓸 수 없다
	private static CorsConfigurationSource cors(String allowedOrigin) {
		CorsConfiguration config = new CorsConfiguration();
		config.setAllowedOrigins(List.of(allowedOrigin));
		config.setAllowCredentials(true);
		config.setAllowedMethods(List.of("GET", "POST", "PATCH"));
		config.setAllowedHeaders(List.of("Content-Type", "X-CSRF"));
		config.setMaxAge(Duration.ofHours(1));
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", config);
		return source;
	}

	// Filter Bean은 Spring Boot가 서블릿 필터로도 자동 등록한다. Security 체인 안에서만 돌도록 자동 등록을 끈다
	@Bean
	FilterRegistrationBean<SessionAuthenticationFilter> sessionFilterRegistration(SessionAuthenticationFilter filter) {
		FilterRegistrationBean<SessionAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
		registration.setEnabled(false);
		return registration;
	}

}
