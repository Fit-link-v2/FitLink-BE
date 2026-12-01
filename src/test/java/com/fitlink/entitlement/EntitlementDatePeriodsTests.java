package com.fitlink.entitlement;

import static org.assertj.core.api.Assertions.assertThat;

import com.fitlink.IntegrationTest;
import com.fitlink.entitlement.EntitlementCardInfo.Period;
import com.fitlink.membership.MembershipFixtures;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

// 회원 화면의 날짜마다 그 날짜를 덮는 월 정액 주기와 잔여. 오늘은 2026-11-12(목)이고 14일(11-12 ~ 11-25)을 본다
class EntitlementDatePeriodsTests extends IntegrationTest {

	static final LocalDate TODAY = LocalDate.parse("2026-11-12");

	@Autowired
	EntitlementFacade facade;

	MembershipFixtures members;

	EntitlementFixtures given;

	long instructorId;

	long memberId;

	@BeforeEach
	void 강사와_회원() {
		members = new MembershipFixtures(jdbc);
		given = new EntitlementFixtures(jdbc);
		instructorId = members.instructor("1001");
		memberId = members.member(instructorId, "김OO", "ACTIVE");
	}

	// 주당 2회, 10-26부터 4주(11-22까지). 11-09 주기에서 1회 썼다
	@Test
	void 날짜마다_그_날짜를_덮는_주기와_잔여를_주고_등록이_끝난_뒤_날짜는_없다() {
		long id = given.subscription(memberId, "WEEK", 2, "2026-10-26", 4);
		long first = period(id, "2026-11-09", "2026-11-15", 1);
		long second = period(id, "2026-11-16", "2026-11-22", 2);

		Map<LocalDate, Period> periods = facade.datePeriods(instructorId, memberId, TODAY, 14);

		Period one = new Period(first, d("2026-11-09"), d("2026-11-15"), 2, 1);
		Period two = new Period(second, d("2026-11-16"), d("2026-11-22"), 2, 2);
		assertThat(periods).hasSize(11)
			.containsEntry(d("2026-11-12"), one)
			.containsEntry(d("2026-11-15"), one)
			.containsEntry(d("2026-11-16"), two)
			.containsEntry(d("2026-11-22"), two)
			.doesNotContainKeys(d("2026-11-11"), d("2026-11-23"), d("2026-11-25"));
	}

	@Test
	void 횟수권만_있으면_없다() {
		given.pass(memberId, "2026-11-01", "2026-11-30", 10);

		assertThat(facade.datePeriods(instructorId, memberId, TODAY, 14)).isEmpty();
	}

	// 월 정액 등록이 둘이라 같은 날짜를 덮는 주기가 둘이다. 그 날짜에 다음에 차감될 주기(카드 순서의 맨 앞)를 준다
	@Test
	void 같은_날짜에_주기가_둘이면_잔여가_있고_끝_날짜가_이른_것을_준다() {
		long weekly = given.subscription(memberId, "WEEK", 2, "2026-11-12", 4);
		long early = period(weekly, "2026-11-12", "2026-11-18", 1);
		long fourWeeks = given.subscription(memberId, "FOUR_WEEKS", 8, "2026-11-12", 1);
		period(fourWeeks, "2026-11-12", "2026-12-09", 8);

		assertThat(facade.datePeriods(instructorId, memberId, TODAY, 7).values()).hasSize(7)
			.allSatisfy(period -> assertThat(period.entitlementId()).isEqualTo(early));
	}

	@Test
	void 같은_날짜에_주기가_둘이면_잔여_0인_주기는_끝_날짜가_일러도_뒤다() {
		long weekly = given.subscription(memberId, "WEEK", 2, "2026-11-12", 4);
		period(weekly, "2026-11-12", "2026-11-18", 0);
		long fourWeeks = given.subscription(memberId, "FOUR_WEEKS", 8, "2026-11-12", 1);
		long late = period(fourWeeks, "2026-11-12", "2026-12-09", 1);

		assertThat(facade.datePeriods(instructorId, memberId, TODAY, 7).values()).hasSize(7)
			.allSatisfy(period -> assertThat(period.entitlementId()).isEqualTo(late));
	}

	// 11-19에 시작하는 등록은 오늘(11-12) 기준으로 시작 전이지만, 11-19 이후 날짜에서는 그 날짜를 오늘로 봐 ACTIVE로 줄을 선다
	@Test
	void 오늘_기준으로_시작_전인_등록도_그_날짜에는_ACTIVE로_줄을_선다() {
		long fourWeeks = given.subscription(memberId, "FOUR_WEEKS", 8, "2026-11-12", 1);
		long late = period(fourWeeks, "2026-11-12", "2026-12-09", 1);
		long weekly = given.subscription(memberId, "WEEK", 2, "2026-11-19", 4);
		long early = period(weekly, "2026-11-19", "2026-11-25", 1);

		Map<LocalDate, Period> periods = facade.datePeriods(instructorId, memberId, TODAY, 14);

		assertThat(periods.get(d("2026-11-18")).entitlementId()).isEqualTo(late);
		assertThat(periods.get(d("2026-11-19")).entitlementId()).isEqualTo(early);
		assertThat(periods.get(d("2026-11-25")).entitlementId()).isEqualTo(early);
	}

	// 카드 순서처럼 등록 id로 가른다. 주기 행은 나중 등록 것을 먼저 넣어 주기 id 순서와 반대로 만든다
	@Test
	void 잔여와_끝_날짜가_같으면_먼저_등록한_월_정액의_주기다() {
		long older = given.subscription(memberId, "WEEK", 2, "2026-11-12", 4);
		long newer = given.subscription(memberId, "WEEK", 2, "2026-11-12", 4);
		period(newer, "2026-11-12", "2026-11-18", 2);
		long olders = period(older, "2026-11-12", "2026-11-18", 2);

		assertThat(facade.datePeriods(instructorId, memberId, TODAY, 7).values()).hasSize(7)
			.allSatisfy(period -> assertThat(period.entitlementId()).isEqualTo(olders));
	}

	@Test
	void 다른_회원과_다른_강사_회원의_주기는_주지_않는다() {
		long sibling = members.member(instructorId, "이OO", "ACTIVE");
		period(given.subscription(sibling, "WEEK", 2, "2026-11-12", 4), "2026-11-12", "2026-11-18", 2);
		long othersMember = members.member(members.instructor("1002"), "박OO", "ACTIVE");
		period(given.subscription(othersMember, "WEEK", 2, "2026-11-12", 4), "2026-11-12", "2026-11-18", 2);

		assertThat(facade.datePeriods(instructorId, memberId, TODAY, 14)).isEmpty();
		assertThat(facade.datePeriods(instructorId, othersMember, TODAY, 14)).isEmpty();
	}

	// remaining을 정하려고 used_count를 넣는다. 최대 횟수는 등록의 주기당 횟수다
	private long period(long subscriptionId, String windowStart, String windowEnd, int remaining) {
		Map<String, Object> s = jdbc.sql("SELECT member_id, count_per_period FROM subscription WHERE id = :id")
			.param("id", subscriptionId)
			.query()
			.singleRow();
		int max = (Integer) s.get("count_per_period");
		return given.entitlement((Long) s.get("member_id"), "SUBSCRIPTION", windowStart, windowEnd, max,
				max - remaining, subscriptionId);
	}

	private static LocalDate d(String date) {
		return LocalDate.parse(date);
	}

}
