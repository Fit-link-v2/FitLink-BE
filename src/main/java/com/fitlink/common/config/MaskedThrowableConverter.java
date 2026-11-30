package com.fitlink.common.config;

import ch.qos.logback.classic.spi.IThrowableProxy;
import org.springframework.boot.logging.logback.ExtendedWhitespaceThrowableProxyConverter;

// logback-spring.xml이 예외 출력(%wEx)의 변환기를 이것으로 바꾼다. 예외 메시지에 요청 주소가 들어가는 경우(없는 경로 등)를 가린다
public class MaskedThrowableConverter extends ExtendedWhitespaceThrowableProxyConverter {

	@Override
	protected String throwableProxyToString(IThrowableProxy proxy) {
		return LinkTokenMask.mask(super.throwableProxyToString(proxy));
	}

}
