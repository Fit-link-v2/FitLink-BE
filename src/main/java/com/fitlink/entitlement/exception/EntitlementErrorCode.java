package com.fitlink.entitlement.exception;

import com.fitlink.common.exception.ErrorCode;
import org.springframework.http.HttpStatus;

// 수강권 모듈의 에러 코드. 응답 code는 상수 이름이다
public enum EntitlementErrorCode implements ErrorCode {

	// 수강 종료(ENDED) 회원에게는 등록하지 않는다. 다시 활성화한 뒤 등록한다
	MEMBER_ENDED(HttpStatus.UNPROCESSABLE_CONTENT, "수강을 종료한 회원이다"),

	// 만료된 다른 종류와 기간이 겹친다
	ENTITLEMENT_PERIOD_OVERLAP(HttpStatus.UNPROCESSABLE_CONTENT, "다른 종류의 수강권과 기간이 겹친다"),

	// 만료되지 않은 다른 종류가 있다. 기간이 겹치든 아니든 막고, 등록할 수 있는 첫날을 details의 availableFrom으로 준다
	ENTITLEMENT_OTHER_KIND_ACTIVE(HttpStatus.UNPROCESSABLE_CONTENT, "다른 종류의 수강권이 아직 끝나지 않았다"),

	// 종료일이 지난 횟수권은 남은 횟수를 고치지 않는다. 시작 전 횟수권은 고칠 수 있다
	ENTITLEMENT_EXPIRED(HttpStatus.UNPROCESSABLE_CONTENT, "종료일이 지난 수강권이다"),

	// 월 정액은 오늘을 덮는 주기만 고친다. 지난 주기 · 다음 주기는 고치지 않는다
	PERIOD_NOT_CURRENT(HttpStatus.UNPROCESSABLE_CONTENT, "지금 주기가 아니다"),

	// 고친 뒤의 남은 횟수가 0 ~ 최대 횟수 밖이다
	REMAINING_OUT_OF_RANGE(HttpStatus.UNPROCESSABLE_CONTENT, "남은 횟수는 0 ~ 최대 횟수다");

	private final HttpStatus status;

	private final String message;

	EntitlementErrorCode(HttpStatus status, String message) {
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
