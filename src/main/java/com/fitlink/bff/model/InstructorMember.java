package com.fitlink.bff.model;

import java.util.List;

// 강사 화면에 보여 줄 회원 한 명. 다른 모듈의 Info는 service에서만 받으므로 service가 이 모양으로 바꿔 넘긴다.
// unopened(미개봉 수에 들어가는지)는 membership이 정한 값을 그대로 옮긴다.
// cards는 entitlement가 정한 순서(다음에 차감될 순서, 만료된 카드는 맨 뒤) 그대로다
public record InstructorMember(long id, String name, String memo, String status, boolean linkOpened,
		boolean unopened, List<Card> cards) {

	// 회원 목록 줄의 카드. 만료된 카드가 맨 뒤 묶음이라 맨 앞이 만료면 모두 만료다. 카드가 없거나 모두 만료면 null
	public Card frontCard() {
		if (cards.isEmpty() || Card.EXPIRED.equals(cards.getFirst().state())) {
			return null;
		}
		return cards.getFirst();
	}

}
