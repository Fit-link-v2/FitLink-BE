package com.fitlink.auth.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * {@code fitlink.auth.*} 설정. auth 모듈의 controller(쿠키 · 카카오 주소)와 client(카카오 API 호출)가 같이 쓰므로 config에 둔다.
 * 값이 비어 있으면 앱이 뜨지 않는다. 카카오 키는 환경변수로만 받는다. CORS 허용 출처는 기본값이 없다.
 */
// @Valid는 null인 묶음을 건너뛰므로 묶음 자체가 빠진 경우는 @NotNull이 막는다
@Validated
@ConfigurationProperties("fitlink.auth")
public record AuthProperties(@NotNull @Valid Kakao kakao, @NotNull @Valid Cookie cookie,
		@NotBlank String successUrl, @NotBlank String failureUrl, @NotNull @Valid Cors cors) {

	public record Kakao(@NotBlank(message = "환경변수 KAKAO_CLIENT_ID를 채운다(.env.example 참고)") String clientId,
			@NotBlank(message = "환경변수 KAKAO_CLIENT_SECRET을 채운다(.env.example 참고)") String clientSecret,
			@NotBlank String redirectUri) {
	}

	// 브라우저가 이 서버를 부를 수 있는 화면 주소 하나(https://app.{도메인}). 허용 출처가 곧 X-CSRF 헤더 방어의 조건이라
	// * · 여러 개 · 경로가 붙은 값을 받지 않는다. 기본 설정에 두지 않아 운영 허용 목록에 개발 주소가 남지 않게 한다
	public record Cors(@NotNull(message = "화면 주소 하나를 채운다(local 프로필은 application-local.yml)") @Pattern(
			regexp = "https?://[A-Za-z0-9.-]+(:[0-9]{1,5})?",
			message = "스킴://호스트[:포트] 하나만 쓴다(*, 쉼표, 경로 없음)") String allowedOrigin) {
	}

	// local은 SESSION · KAKAO-STATE, https 환경은 __Host-Http- 접두사를 붙인다
	public record Cookie(@NotBlank String session, @NotBlank String state) {
	}

}
