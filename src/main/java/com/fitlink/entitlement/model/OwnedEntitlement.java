package com.fitlink.entitlement.model;

import java.time.LocalDate;

// 강사가 가진(그 강사 회원의) entitlement 행 하나. 잔여 수정이 응답 카드를 찾고, 고치지 못한 까닭을 가릴 때 쓴다.
// sourceId는 월 정액 주기면 그 등록의 id이고 횟수권이면 null이다
public record OwnedEntitlement(long memberId, LocalDate windowStart, LocalDate windowEnd, Long sourceId) {

	public boolean pass() {
		return sourceId == null;
	}

}
