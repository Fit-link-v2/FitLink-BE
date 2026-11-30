package com.fitlink.bff.dto;

import com.fitlink.bff.model.MemberHome;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 회원 화면 응답 { member: { name }, entitlements: [카드], days: [날짜 칩], classes: [수업] }. 카드는 강사 회원 상세의 카드와
 * 같은 모양이다. 날짜 칩의 period는 카드 currentPeriod와 같은 모양이고 없으면 null이다. 수업 시각은 +09:00로 준다.
 */
public record MemberHomeResponse(Member member, List<CardResponse> entitlements, List<Day> days, List<Slot> classes) {

	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	public static MemberHomeResponse of(MemberHome home) {
		return new MemberHomeResponse(new Member(home.name()), home.cards().stream().map(CardResponse::of).toList(),
				home.days().stream().map(MemberHomeResponse::day).toList(),
				home.slots().stream().map(MemberHomeResponse::slot).toList());
	}

	private static Day day(MemberHome.Day day) {
		return new Day(day.date(), day.openClassCount(), day.remaining(), CardResponse.period(day.period()));
	}

	private static Slot slot(MemberHome.Slot slot) {
		String startsAt = slot.startsAt().atZoneSameInstant(SEOUL).toOffsetDateTime()
			.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
		return new Slot(slot.id(), slot.date(), startsAt, slot.remaining(), slot.started());
	}

	// 강사가 쓴 메모와 회원 상태는 주지 않는다
	public record Member(String name) {
	}

	public record Day(LocalDate date, int openClassCount, int remaining, CardResponse.Period period) {
	}

	public record Slot(long id, LocalDate date, String startsAt, int remaining, boolean started) {
	}

}
