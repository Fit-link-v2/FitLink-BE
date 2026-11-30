package com.fitlink.schedule.model;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

// 회원 화면의 시간표. 날짜 칩은 오늘부터 days일, 수업은 그 범위의 휴강 아닌 수업이다.
// 날짜 칩의 수업 수 · 남은 자리 합은 시작 전 수업만 센다. 회원이 아직 예약할 수 있는 수업의 자리다
public record Timetable(List<Day> days, List<TimetableSlot> slots) {

	public static Timetable of(LocalDate today, int days, OffsetDateTime now, List<Slot> openSlots) {
		List<TimetableSlot> slots = openSlots.stream()
			.map(slot -> new TimetableSlot(slot.id(), slot.occursOn(),
					slot.startsAt().atZoneSameInstant(ScheduleZone.SEOUL).toOffsetDateTime(),
					slot.capacity() - slot.taken(), slot.startedAt(now)))
			.toList();
		Map<LocalDate, List<TimetableSlot>> upcoming = slots.stream()
			.filter(slot -> !slot.started())
			.collect(Collectors.groupingBy(TimetableSlot::date));
		return new Timetable(IntStream.range(0, days)
			.mapToObj(today::plusDays)
			.map(date -> Day.of(date, upcoming.getOrDefault(date, List.of())))
			.toList(), slots);
	}

	public record Day(LocalDate date, int openClassCount, int remaining) {

		static Day of(LocalDate date, List<TimetableSlot> upcoming) {
			return new Day(date, upcoming.size(), upcoming.stream().mapToInt(TimetableSlot::remaining).sum());
		}

	}

	public record TimetableSlot(long id, LocalDate date, OffsetDateTime startsAt, int remaining, boolean started) {
	}

}
