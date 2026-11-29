package com.fitlink.bff.dto;

import com.fitlink.bff.model.Card;
import com.fitlink.bff.model.InstructorMember;

// 회원 목록의 한 줄. frontCard는 다음에 차감될 순서의 맨 앞 카드다(시작 전 · 잔여 0일 수도 있다).
// 수강권이 없거나 만료된 것만 있으면 null이다
public record MemberSummaryResponse(long id, String name, String memo, String status, boolean linkOpened,
		CardResponse frontCard) {

	public static MemberSummaryResponse of(InstructorMember member) {
		Card front = member.frontCard();
		return new MemberSummaryResponse(member.id(), member.name(), member.memo(), member.status(),
				member.linkOpened(), (front == null) ? null : CardResponse.of(front));
	}

}
