package com.fitlink.bff.service;

import com.fitlink.bff.model.Card;
import com.fitlink.entitlement.EntitlementCardInfo;

// entitlement의 카드 Info를 bff 카드로 옮긴다. 강사 화면과 회원 화면이 같은 카드를 보이도록 한 곳에서 바꾼다
final class Cards {

	private Cards() {
	}

	static Card card(EntitlementCardInfo info) {
		return switch (info) {
			case EntitlementCardInfo.Pass pass -> new Card.Pass(pass.id(), pass.startsOn(), pass.endsOn(),
					pass.maxCount(), pass.remaining(), pass.state());
			case EntitlementCardInfo.Subscription subscription -> new Card.Subscription(subscription.id(),
					subscription.per(), subscription.count(), subscription.startsOn(), subscription.endsOn(),
					subscription.state(), period(subscription.currentPeriod()));
		};
	}

	static Card.Period period(EntitlementCardInfo.Period period) {
		return (period == null) ? null : new Card.Period(period.entitlementId(), period.startsOn(), period.endsOn(),
				period.maxCount(), period.remaining());
	}

}
