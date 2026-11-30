package com.fitlink.schedule;

import static org.assertj.core.api.Assertions.assertThat;

import com.fitlink.IntegrationTest;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// 회원 화면의 시간표. 오늘부터 오픈 범위 끝까지 날짜마다 시작 전 수업 수와 남은 자리 합, 그 범위의 휴강 아닌 수업
class ScheduleFacadeTests extends IntegrationTest {

	static final LocalDate TODAY = LocalDate.parse("2026-11-12");

	static final OffsetDateTime SIX_PM = OffsetDateTime.parse("2026-11-12T18:00:00+09:00");

	@Autowired
	ScheduleFacade facade;

	@Autowired
	PlatformTransactionManager transactions;

	ScheduleFixtures given;

	long instructorId;

	long morning;

	long evening;

	long tomorrow;

	@BeforeEach
	void 오늘_내일_수업() {
		given = new ScheduleFixtures(jdbc);
		instructorId = given.instructor("1001");
		morning = slot("2026-11-12", "10:00", 6, null);
		evening = slot("2026-11-12", "19:00", 5, null);
		slot("2026-11-12", "20:00", 0, "2026-11-11T09:00:00+09:00");
		tomorrow = slot("2026-11-13", "19:00", 8, null);
	}

	@Test
	void 날짜는_오늘부터_N일이고_날마다_시작_전_수업_수와_남은_자리_합이다() {
		ScheduleTimetableInfo timetable = facade.timetable(instructorId, TODAY, SIX_PM, 7);

		assertThat(timetable.days()).hasSize(7)
			.extracting(ScheduleTimetableInfo.Day::date)
			.containsExactly(TODAY, TODAY.plusDays(1), TODAY.plusDays(2), TODAY.plusDays(3), TODAY.plusDays(4),
					TODAY.plusDays(5), TODAY.plusDays(6));
		assertThat(timetable.days().get(0)).isEqualTo(new ScheduleTimetableInfo.Day(TODAY, 1, 3));
		assertThat(timetable.days().get(1)).isEqualTo(new ScheduleTimetableInfo.Day(TODAY.plusDays(1), 1, 0));
		assertThat(timetable.days().subList(2, 7)).allSatisfy(day -> {
			assertThat(day.openClassCount()).isZero();
			assertThat(day.remaining()).isZero();
		});
	}

	@Test
	void 오픈_범위가_길면_날짜도_길다() {
		long lastDay = slot("2026-11-25", "19:00", 0, null);

		ScheduleTimetableInfo timetable = facade.timetable(instructorId, TODAY, SIX_PM, 14);

		assertThat(timetable.days()).hasSize(14);
		assertThat(timetable.days().get(13)).isEqualTo(new ScheduleTimetableInfo.Day(LocalDate.parse("2026-11-25"), 1, 8));
		assertThat(timetable.slots()).extracting(ScheduleTimetableInfo.Slot::id).endsWith(lastDay);
	}

	// 범위는 [오늘 0시, 오늘 + 7일 0시)(서울). 오늘 0시 수업은 나중에 넣어도 시각순으로 맨 앞이다
	@Test
	void 수업은_오픈_범위_안의_휴강_아닌_이_강사의_수업을_시각순으로_준다() {
		slot("2026-11-11", "23:59", 0, null);
		slot("2026-11-19", "00:00", 0, null);
		long midnight = slot("2026-11-12", "00:00", 0, null);
		long other = new ScheduleFixtures(jdbc).instructor("1002");
		given.slot(other, null, "2026-11-12", "2026-11-12T19:30:00+09:00", null);

		ScheduleTimetableInfo timetable = facade.timetable(instructorId, TODAY, SIX_PM, 7);

		assertThat(timetable.slots()).containsExactly(
				new ScheduleTimetableInfo.Slot(midnight, TODAY, at("2026-11-12", "00:00"), 8, true),
				new ScheduleTimetableInfo.Slot(morning, TODAY, at("2026-11-12", "10:00"), 2, true),
				new ScheduleTimetableInfo.Slot(evening, TODAY, at("2026-11-12", "19:00"), 3, false),
				new ScheduleTimetableInfo.Slot(tomorrow, TODAY.plusDays(1), at("2026-11-13", "19:00"), 0, false));
	}

	// 작은 표에서는 인덱스 순서로 읽혀 정렬이 없어도 시각순일 수 있다. 인덱스를 끄고 넣은 순서와 시각이 다를 때를 본다
	@Test
	void 인덱스로_읽지_않아도_시각순이다() {
		long midnight = slot("2026-11-12", "00:00", 0, null);

		ScheduleTimetableInfo timetable = new TransactionTemplate(transactions).execute(status -> {
			jdbc.sql("SET LOCAL enable_indexscan = off").update();
			jdbc.sql("SET LOCAL enable_bitmapscan = off").update();
			return facade.timetable(instructorId, TODAY, SIX_PM, 7);
		});

		assertThat(timetable.slots()).extracting(ScheduleTimetableInfo.Slot::id)
			.containsExactly(midnight, morning, evening, tomorrow);
	}

	@Test
	void 시작_시각과_지금이_같으면_시작한_수업이고_날짜_요약에서_빠진다() {
		ScheduleTimetableInfo timetable = facade.timetable(instructorId, TODAY, at("2026-11-12", "19:00"), 7);

		assertThat(timetable.slots()).filteredOn(slot -> slot.id() == evening)
			.singleElement()
			.extracting(ScheduleTimetableInfo.Slot::started)
			.isEqualTo(true);
		assertThat(timetable.days().get(0)).isEqualTo(new ScheduleTimetableInfo.Day(TODAY, 0, 0));
	}

	// 정원 8에서 taken만큼 예약된 수업. canceledAt이 있으면 휴강
	private long slot(String date, String time, int taken, String canceledAt) {
		long id = given.slot(instructorId, null, date, date + "T" + time + ":00+09:00", canceledAt);
		jdbc.sql("UPDATE class_slot SET taken = :taken WHERE id = :id").param("taken", taken).param("id", id).update();
		return id;
	}

	private static OffsetDateTime at(String date, String time) {
		return OffsetDateTime.parse(date + "T" + time + ":00+09:00");
	}

}
