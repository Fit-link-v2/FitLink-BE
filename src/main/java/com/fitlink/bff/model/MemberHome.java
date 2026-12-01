package com.fitlink.bff.model;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 회원이 개인 링크로 여는 화면 한 장. 이름, 만료되지 않은 수강권 카드, 오늘부터 오픈 범위 끝까지의 날짜, 그 범위의 수업이다.
 */
public record MemberHome(String name, List<Card> cards, List<Day> days, List<Slot> slots) {

	// 날짜 칩. openClassCount · remaining은 시작 전 수업만 센다. period는 그 날짜를 덮는 월 정액 주기이고 없으면 null이다
	public record Day(LocalDate date, int openClassCount, int remaining, Card.Period period) {
	}

	// 수업 한 줄. 다른 회원의 정보 없이 남은 자리 수만 담는다
	public record Slot(long id, LocalDate date, OffsetDateTime startsAt, int remaining, boolean started) {
	}

}
