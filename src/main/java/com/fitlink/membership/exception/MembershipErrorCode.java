package com.fitlink.membership.exception;

import com.fitlink.common.exception.ErrorCode;
import org.springframework.http.HttpStatus;

// 회원 모듈의 에러 코드. 응답 code는 상수 이름이다
public enum MembershipErrorCode implements ErrorCode {

	// 회원 화면의 링크가 없거나, 재발급으로 끊겼거나, 토큰 모양이 아니다. 어느 경우인지 응답으로 알려 주지 않는다.
	// 401이 아닌 이유: 화면은 401을 받으면 강사 로그인으로 보낸다
	LINK_INVALID(HttpStatus.NOT_FOUND, "링크가 없거나 다시 발급됐다");

	private final HttpStatus status;

	private final String message;

	MembershipErrorCode(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
	}

	@Override
	public HttpStatus status() {
		return status;
	}

	@Override
	public String message() {
		return message;
	}

}
