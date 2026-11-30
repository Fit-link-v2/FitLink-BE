package com.fitlink.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LinkTokenMaskTests {

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"GET \"/m/AbC_-0123456789abcdefgh/home\", parameters={} | GET \"/m/***/home\", parameters={}",
			"uri=/m/AbC_-0123456789abcdefgh/nothing | uri=/m/***/nothing",
			"No static resource m/AbC_-0123456789abcdefgh/nothing. | No static resource m/***/nothing.",
			"https://app.fitlink.test/m/AbC_-0123456789abcdefg | https://app.fitlink.test/m/***",
			"/m/short+=?x=1 | /m/***?x=1",
			"[/m/AbC_-0123456789abcdefgh] | [/m/***]" })
	void 회원_화면_주소의_토큰을_가린다(String text, String masked) {
		assertThat(LinkTokenMask.mask(text)).isEqualTo(masked);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "속도 100m/s | 속도 100m/s", "/instructor/members/7 | /instructor/members/7",
			"room/12 | room/12", "/m/ | /m/" })
	void 회원_화면_주소가_아니면_그대로_둔다(String text, String same) {
		assertThat(LinkTokenMask.mask(text)).isEqualTo(same);
	}

}
