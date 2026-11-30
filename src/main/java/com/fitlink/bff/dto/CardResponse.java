package com.fitlink.bff.dto;

import com.fitlink.bff.model.Card;
import java.time.LocalDate;

/**
 * 수강권 카드 응답. 수강권 등록 응답 카드와 같은 모양이다. 횟수권은 { kind: "PASS", id, startsOn, endsOn, maxCount,
 * remaining, state }, 월 정액은 { kind: "SUBSCRIPTION", id, limit: { per, count }, startsOn, endsOn, state, currentPeriod }이고
 * currentPeriod가 없으면 null로 준다.
 */
public sealed interface CardResponse {

	static CardResponse of(Card card) {
		return switch (card) {
			case Card.Pass pass -> new Pass("PASS", pass.id(), pass.startsOn(), pass.endsOn(), pass.maxCount(),
					pass.remaining(), pass.state());
			case Card.Subscription subscription -> new Subscription("SUBSCRIPTION", subscription.id(),
					new Limit(subscription.per(), subscription.count()), subscription.startsOn(), subscription.endsOn(),
					subscription.state(), period(subscription.currentPeriod()));
		};
	}

	// 카드의 지금 주기와 회원 화면 날짜 칩의 주기가 같은 모양이다
	static Period period(Card.Period current) {
		return (current == null) ? null : new Period(current.entitlementId(), current.startsOn(), current.endsOn(),
				current.maxCount(), current.remaining());
	}

	record Pass(String kind, long id, LocalDate startsOn, LocalDate endsOn, int maxCount, int remaining, String state)
			implements CardResponse {
	}

	record Subscription(String kind, long id, Limit limit, LocalDate startsOn, LocalDate endsOn, String state,
			Period currentPeriod) implements CardResponse {
	}

	record Limit(String per, int count) {
	}

	record Period(long entitlementId, LocalDate startsOn, LocalDate endsOn, int maxCount, int remaining) {
	}

}
