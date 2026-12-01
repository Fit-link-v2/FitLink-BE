package com.fitlink.bff.service;

import com.fitlink.bff.model.MemberHome;
import com.fitlink.membership.MembershipFacade;
import com.fitlink.membership.MembershipLinkInfo;
import com.fitlink.membership.MembershipMemberInfo;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

// 회원이 개인 링크로 여는 화면을 모은다. 링크 확인 · 기록을 먼저 커밋하고, 화면 데이터는 그 뒤 읽기 전용 REPEATABLE READ
// 트랜잭션 하나에서 읽어 같은 시점의 데이터를 본다. 기록을 읽기 트랜잭션 안에 넣으면 같은 링크를 동시에 연 요청이
// 직렬화 실패로 끝나므로, 이 메서드 자체는 트랜잭션을 열지 않는다
@Service
public class MemberHomeView {

	private final MembershipFacade membership;

	private final TransactionTemplate snapshot;

	MemberHomeView(MembershipFacade membership, PlatformTransactionManager transactions) {
		this.membership = membership;
		this.snapshot = new TransactionTemplate(transactions);
		this.snapshot.setReadOnly(true);
		this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
	}

	// 링크가 없거나 끊겼으면 membership이 LINK_INVALID 예외를 던진다
	public MemberHome home(String token) {
		MembershipLinkInfo link = membership.openLink(token);
		return snapshot.execute(status -> read(link));
	}

	private MemberHome read(MembershipLinkInfo link) {
		MembershipMemberInfo member = membership.member(link.instructorId(), link.memberId());
		return new MemberHome(member.name(), List.of(), List.of(), List.of());
	}

}
