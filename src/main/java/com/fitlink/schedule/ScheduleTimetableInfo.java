package com.fitlink.schedule;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 회원 화면의 시간표. days는 오늘부터 오픈 범위 끝까지 하루씩이고, 날마다 시작 전인 휴강 아닌 수업의 수와 그 수업들의 남은
 * 자리 합이다. slots는 그 범위의 휴강 아닌 수업을 시각순으로 담고, 오늘 이미 시작한 수업도 started로 넣는다.
 * 다른 회원의 정보 없이 남은 자리 수만 준다. 시각은 서울(+09:00)이다.
 */
public record ScheduleTimetableInfo(List<Day> days, List<Slot> slots) {

	public record Day(LocalDate date, int openClassCount, int remaining) {
	}

	public record Slot(long id, LocalDate date, OffsetDateTime startsAt, int remaining, boolean started) {
	}

}
