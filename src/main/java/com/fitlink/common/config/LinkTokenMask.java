package com.fitlink.common.config;

import java.util.regex.Pattern;

/**
 * 회원 화면 주소 {@code /m/{token}}의 토큰을 가린다. 주소가 곧 인증 수단이라, 주소를 남기는 로그를 읽을 수 있는 사람은
 * 그 회원의 화면을 열 수 있다. 토큰 모양이 틀린 값(한 글자를 빠뜨린 링크 등)도 진짜 토큰에 가까우므로 같이 가린다.
 */
public final class LinkTokenMask {

	// "/m/" 또는 문장 속 "m/"(앞에 글자 · 숫자가 없을 때) 뒤의 경로 조각 하나
	private static final Pattern MEMBER_PATH_TOKEN = Pattern.compile("(?<![\\w.-])m/[^/\\s?#;\"'\\])]+");

	private LinkTokenMask() {
	}

	public static String mask(String text) {
		return (text == null || !text.contains("m/")) ? text : MEMBER_PATH_TOKEN.matcher(text).replaceAll("m/***");
	}

}
