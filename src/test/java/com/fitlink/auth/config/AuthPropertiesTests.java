package com.fitlink.auth.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

// application.yml을 실제로 읽어 카카오 키가 비었을 때 앱이 뜨지 않는지 본다.
// 키가 없으면 로그인을 누른 뒤에야 카카오가 거절해 원인을 찾기 어렵기 때문이다.
// CORS 허용 출처는 기본값이 없다. 운영 허용 목록에 개발 주소가 남지 않게 하려는 것이다
class AuthPropertiesTests {

	static final String ORIGIN = "fitlink.auth.cors.allowed-origin=https://app.fitlink.test";

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withInitializer(new ConfigDataApplicationContextInitializer())
		.withUserConfiguration(Config.class);

	@Test
	void 카카오_키가_있으면_뜬다() {
		runner.withPropertyValues("KAKAO_CLIENT_ID=id", "KAKAO_CLIENT_SECRET=secret", ORIGIN)
			.run(context -> assertThat(context).hasNotFailed()
				.getBean(AuthProperties.class)
				.extracting(p -> p.kakao().clientId())
				.isEqualTo("id"));
	}

	@Test
	void 카카오_REST_API_키가_비어_있으면_뜨지_않는다() {
		runner.withPropertyValues("KAKAO_CLIENT_ID=", "KAKAO_CLIENT_SECRET=secret", ORIGIN)
			.run(context -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("kakao.clientId")
				.hasMessageContaining("KAKAO_CLIENT_ID"));
	}

	@Test
	void 카카오_client_secret이_비어_있으면_뜨지_않는다() {
		runner.withPropertyValues("KAKAO_CLIENT_ID=id", "KAKAO_CLIENT_SECRET=", ORIGIN)
			.run(context -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("kakao.clientSecret")
				.hasMessageContaining("KAKAO_CLIENT_SECRET"));
	}

	@Test
	void 카카오_설정_묶음이_통째로_없으면_뜨지_않는다() {
		new ApplicationContextRunner().withUserConfiguration(Config.class)
			.withPropertyValues("fitlink.auth.cookie.session=SESSION", "fitlink.auth.cookie.state=KAKAO-STATE",
					"fitlink.auth.success-url=http://localhost/", "fitlink.auth.failure-url=http://localhost/?f", ORIGIN)
			.run(context -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("field 'kakao'"));
	}

	@Test
	void 기본_설정에는_CORS_허용_출처가_없어_값을_주지_않으면_뜨지_않는다() {
		runner.withPropertyValues("KAKAO_CLIENT_ID=id", "KAKAO_CLIENT_SECRET=secret")
			.run(context -> assertThat(context).hasFailed().getFailure().rootCause().hasMessageContaining("cors"));
	}

	@Test
	void local_프로필은_개발_화면_주소를_허용한다() {
		runner.withPropertyValues("KAKAO_CLIENT_ID=id", "KAKAO_CLIENT_SECRET=secret", "spring.profiles.active=local")
			.run(context -> assertThat(context).hasNotFailed()
				.getBean(AuthProperties.class)
				.extracting(p -> p.cors().allowedOrigin())
				.isEqualTo("http://localhost:5173"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "*", "https://app.fitlink.test,https://other.fitlink.test",
			"https://app.fitlink.test/", "https://app.fitlink.test/path", "https://*.fitlink.test", "app.fitlink.test" })
	void CORS_허용_출처가_스킴_호스트_포트_하나가_아니면_뜨지_않는다(String origin) {
		runner.withPropertyValues("KAKAO_CLIENT_ID=id", "KAKAO_CLIENT_SECRET=secret",
				"fitlink.auth.cors.allowed-origin=" + origin)
			.run(context -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("cors.allowedOrigin"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://app.fitlink.test", "http://localhost:5173" })
	void CORS_허용_출처는_스킴_호스트_포트_하나다(String origin) {
		runner.withPropertyValues("KAKAO_CLIENT_ID=id", "KAKAO_CLIENT_SECRET=secret",
				"fitlink.auth.cors.allowed-origin=" + origin)
			.run(context -> assertThat(context).hasNotFailed());
	}

	@EnableConfigurationProperties(AuthProperties.class)
	static class Config {

	}

}
