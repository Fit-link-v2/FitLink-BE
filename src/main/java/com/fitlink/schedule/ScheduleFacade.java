package com.fitlink.schedule;

import com.fitlink.schedule.model.Timetable;
import com.fitlink.schedule.service.SlotService;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Component;

// schedule 모듈이 다른 모듈에 여는 유일한 창구. 로직은 두지 않고 service에 넘긴다
@Component
public class ScheduleFacade {

	private final SlotService slots;

	ScheduleFacade(SlotService slots) {
		this.slots = slots;
	}

	// 회원 화면의 시간표. 오늘 · 지금은 부르는 쪽이 한 번 읽어 넘긴다. 같은 화면의 다른 데이터와 날짜 기준을 맞추기 위해서다.
	// days는 강사의 오픈 범위 일수다. 부르는 쪽의 트랜잭션 안에서 읽는다
	public ScheduleTimetableInfo timetable(long instructorId, LocalDate today, OffsetDateTime now, int days) {
		Timetable timetable = slots.timetable(instructorId, today, now, days);
		return new ScheduleTimetableInfo(
				timetable.days()
					.stream()
					.map(day -> new ScheduleTimetableInfo.Day(day.date(), day.openClassCount(), day.remaining()))
					.toList(),
				timetable.slots()
					.stream()
					.map(slot -> new ScheduleTimetableInfo.Slot(slot.id(), slot.date(), slot.startsAt(),
							slot.remaining(), slot.started()))
					.toList());
	}

}
