package com.fitlink.membership.repository;

import com.fitlink.membership.model.LinkOwner;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// 토큰 원본은 받지 않는다. 저장하는 것은 SHA-256 해시뿐이다
@Repository
public class MemberLinkRepository {

	private final JdbcClient jdbc;

	public MemberLinkRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void insert(long memberId, byte[] tokenHash) {
		jdbc.sql("INSERT INTO member_link (member_id, token_hash) VALUES (:memberId, :tokenHash)")
			.param("memberId", memberId)
			.param("tokenHash", tokenHash)
			.update();
	}

	// 끊기지 않은 링크를 찾으면서 연 기록을 남긴다. 처음 연 시각은 비어 있을 때만 채운다.
	// 찾기와 기록을 한 문장으로 해서, 그 사이에 재발급이 끼어들면 행 잠금을 기다린 뒤 끊긴 링크로 보고 0행이 된다
	public Optional<LinkOwner> open(byte[] tokenHash) {
		return jdbc.sql("""
				UPDATE member_link l
				   SET first_opened_at = COALESCE(l.first_opened_at, now()),
				       last_used_at    = now()
				  FROM member m
				 WHERE l.token_hash = :tokenHash
				   AND l.revoked_at IS NULL
				   AND m.id = l.member_id
				RETURNING l.member_id, m.instructor_id""")
			.param("tokenHash", tokenHash)
			.query((rs, row) -> new LinkOwner(rs.getLong("member_id"), rs.getLong("instructor_id")))
			.optional();
	}

	// 살아 있는 링크를 끊는다. 행은 지우지 않고 끊은 시각을 남긴다
	public void revokeLive(long memberId) {
		jdbc.sql("UPDATE member_link SET revoked_at = now() WHERE member_id = :memberId AND revoked_at IS NULL")
			.param("memberId", memberId)
			.update();
	}

}
