package com.fitlink.bff.model;

import java.time.LocalDate;

/**
 * 강사 화면에 보여 줄 수강권 카드 한 장. 다른 모듈의 Info는 service에서만 받으므로 service가 entitlement의 카드 Info를
 * 이 모양으로 바꿔 넘긴다. 상태 · 주기 단위는 entitlement가 준 이름 그대로다.
 */
public sealed interface Card {

	String EXPIRED = "EXPIRED";

	long id();

	String state();

	record Pass(long id, LocalDate startsOn, LocalDate endsOn, int maxCount, int remaining, String state)
			implements Card {
	}

	record Subscription(long id, String per, int count, LocalDate startsOn, LocalDate endsOn, String state,
			Period currentPeriod) implements Card {
	}

	record Period(long entitlementId, LocalDate startsOn, LocalDate endsOn, int maxCount, int remaining) {
	}

}
