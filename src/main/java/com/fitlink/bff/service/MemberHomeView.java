package com.fitlink.bff.service;

import com.fitlink.bff.model.Card;
import com.fitlink.bff.model.MemberHome;
import com.fitlink.entitlement.EntitlementCardInfo;
import com.fitlink.entitlement.EntitlementFacade;
import com.fitlink.instructor.InstructorFacade;
import com.fitlink.membership.MembershipFacade;
import com.fitlink.membership.MembershipLinkInfo;
import com.fitlink.membership.MembershipMemberInfo;
import com.fitlink.schedule.ScheduleFacade;
import com.fitlink.schedule.ScheduleTimetableInfo;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

// 회원이 개인 링크로 여는 화면을 모은다. 링크 확인 · 기록을 먼저 커밋하고, 화면 데이터는 그 뒤 읽기 전용 REPEATABLE READ
// 트랜잭션 하나에서 읽어 같은 시점의 데이터를 본다. 기록을 읽기 트랜잭션 안에 넣으면 같은 링크를 동시에 연 요청이
// 직렬화 실패로 끝나므로, 이 메서드 자체는 트랜잭션을 열지 않는다
@Service
public class MemberHomeView {

	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	private final MembershipFacade membership;

	private final InstructorFacade instructors;

	private final EntitlementFacade entitlement;

	private final ScheduleFacade schedule;

	private final Clock clock;

	private final TransactionTemplate snapshot;

	MemberHomeView(MembershipFacade membership, InstructorFacade instructors, EntitlementFacade entitlement,
			ScheduleFacade schedule, Clock clock, PlatformTransactionManager transactions) {
		this.membership = membership;
		this.instructors = instructors;
		this.entitlement = entitlement;
		this.schedule = schedule;
		this.clock = clock;
		this.snapshot = new TransactionTemplate(transactions);
		this.snapshot.setName(MemberHomeView.class.getName() + ".home");
		// 부르는 쪽에 트랜잭션이 있어도 끼지 않고 새로 연다. 끼면 아래의 읽기 전용 · REPEATABLE READ 설정이 무시된다
		this.snapshot.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.snapshot.setReadOnly(true);
		this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
	}

	// 링크가 없거나 끊겼으면 membership이 LINK_INVALID 예외를 던진다
	public MemberHome home(String token) {
		MembershipLinkInfo link = membership.openLink(token);
		return snapshot.execute(status -> read(link.instructorId(), link.memberId()));
	}

	// 시계는 여기서 한 번만 읽는다. 자정 경계에서 카드 상태 · 날짜 칩 · 시작 여부 · 날짜별 주기의 날짜가 어긋나지 않게 하려는 것이다
	private MemberHome read(long instructorId, long memberId) {
		OffsetDateTime now = OffsetDateTime.now(clock).atZoneSameInstant(SEOUL).toOffsetDateTime();
		LocalDate today = now.toLocalDate();
		MembershipMemberInfo member = membership.member(instructorId, memberId);
		int days = instructors.openRangeDays(instructorId);
		List<Card> cards = entitlement.cards(instructorId, List.of(memberId), today)
			.getOrDefault(memberId, List.of())
			.stream()
			.filter(card -> !Card.EXPIRED.equals(card.state()))
			.map(Cards::card)
			.toList();
		Map<LocalDate, EntitlementCardInfo.Period> periods = entitlement.datePeriods(instructorId, memberId, today,
				days);
		ScheduleTimetableInfo timetable = schedule.timetable(instructorId, today, now, days);
		return new MemberHome(member.name(), cards,
				timetable.days()
					.stream()
					.map(day -> new MemberHome.Day(day.date(), day.openClassCount(), day.remaining(),
							Cards.period(periods.get(day.date()))))
					.toList(),
				timetable.slots()
					.stream()
					.map(slot -> new MemberHome.Slot(slot.id(), slot.date(), slot.startsAt(), slot.remaining(),
							slot.started()))
					.toList());
	}

}
