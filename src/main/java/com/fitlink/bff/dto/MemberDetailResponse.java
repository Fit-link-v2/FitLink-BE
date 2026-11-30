package com.fitlink.bff.dto;

import com.fitlink.bff.model.InstructorMember;
import java.util.List;

// 회원 상세. cards는 수강권 카드 전부이고 다음에 차감될 순서다. 만료된 카드도 맨 뒤에 들어 있다
public record MemberDetailResponse(long id, String name, String memo, String status, boolean linkOpened,
		List<CardResponse> cards) {

	public static MemberDetailResponse of(InstructorMember member) {
		return new MemberDetailResponse(member.id(), member.name(), member.memo(), member.status(),
				member.linkOpened(), member.cards().stream().map(CardResponse::of).toList());
	}

}
