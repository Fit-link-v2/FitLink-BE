package com.fitlink.bff.service;

import com.fitlink.bff.model.Card;
import com.fitlink.bff.model.InstructorMember;
import com.fitlink.entitlement.EntitlementCardInfo;
import com.fitlink.entitlement.EntitlementFacade;
import com.fitlink.membership.MembershipFacade;
import com.fitlink.membership.MembershipMemberInfo;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 강사 화면의 회원 목록 · 상세를 모은다. 회원과 카드를 따로 읽으므로, 그 사이에 등록 · 차감이 끼어도 같은 시점의
// 데이터를 보도록 메서드 하나를 읽기 전용 REPEATABLE READ 트랜잭션 하나로 묶는다
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class InstructorMemberView {

	private final MembershipFacade membership;

	private final EntitlementFacade entitlement;

	InstructorMemberView(MembershipFacade membership, EntitlementFacade entitlement) {
		this.membership = membership;
		this.entitlement = entitlement;
	}

	// 순서는 membership이 정한 회원 목록 순서 그대로다. 카드는 회원 수와 상관없이 한 번에 읽는다
	public List<InstructorMember> members(long instructorId) {
		List<MembershipMemberInfo> infos = membership.members(instructorId);
		Map<Long, List<EntitlementCardInfo>> cards = entitlement.cards(instructorId,
				infos.stream().map(MembershipMemberInfo::id).toList());
		return infos.stream().map(info -> member(info, cards.getOrDefault(info.id(), List.of()))).toList();
	}

	public InstructorMember member(long instructorId, long memberId) {
		MembershipMemberInfo info = membership.member(instructorId, memberId);
		return member(info, entitlement.cards(instructorId, List.of(memberId)).getOrDefault(memberId, List.of()));
	}

	private static InstructorMember member(MembershipMemberInfo info, List<EntitlementCardInfo> cards) {
		return new InstructorMember(info.id(), info.name(), info.memo(), info.status(), info.linkOpened(),
				info.unopened(), cards.stream().map(InstructorMemberView::card).toList());
	}

	private static Card card(EntitlementCardInfo info) {
		return switch (info) {
			case EntitlementCardInfo.Pass pass -> new Card.Pass(pass.id(), pass.startsOn(), pass.endsOn(),
					pass.maxCount(), pass.remaining(), pass.state());
			case EntitlementCardInfo.Subscription subscription -> new Card.Subscription(subscription.id(),
					subscription.per(), subscription.count(), subscription.startsOn(), subscription.endsOn(),
					subscription.state(), period(subscription.currentPeriod()));
		};
	}

	private static Card.Period period(EntitlementCardInfo.Period period) {
		return (period == null) ? null : new Card.Period(period.entitlementId(), period.startsOn(), period.endsOn(),
				period.maxCount(), period.remaining());
	}

}
