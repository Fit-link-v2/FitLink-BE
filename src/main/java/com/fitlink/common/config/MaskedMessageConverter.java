package com.fitlink.common.config;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

// logback-spring.xml이 로그 메시지(%m)의 변환기를 이것으로 바꾼다. 우리 코드 · 프레임워크 로그 모두 회원 화면 토큰을 가린다
public class MaskedMessageConverter extends MessageConverter {

	@Override
	public String convert(ILoggingEvent event) {
		return LinkTokenMask.mask(super.convert(event));
	}

}
