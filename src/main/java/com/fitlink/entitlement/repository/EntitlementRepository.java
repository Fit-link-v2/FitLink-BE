package com.fitlink.entitlement.repository;

import com.fitlink.entitlement.model.OtherKind;
import com.fitlink.entitlement.model.OwnedEntitlement;
import com.fitlink.entitlement.model.PassRegistration;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class EntitlementRepository {

	private final JdbcClient jdbc;

	public EntitlementRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	// 횟수권은 등록 1건에 행 1개이고 window가 유효 기간 전체다. 사용 횟수는 0(컬럼 기본값)으로 시작한다
	public long insertPass(long memberId, PassRegistration pass) {
		return jdbc.sql("""
				INSERT INTO entitlement (member_id, kind, window_start, window_end, max_count)
				VALUES (:memberId, 'PASS', :startsOn, :endsOn, :maxCount)
				RETURNING id""")
			.param("memberId", memberId)
			.param("startsOn", pass.startsOn())
			.param("endsOn", pass.endsOn())
			.param("maxCount", pass.maxCount())
			.query(Long.class)
			.single();
	}

	// 월 정액을 등록하려 할 때 그 회원의 횟수권을 본다. 만료는 종료일이 오늘 앞인 것이라 오늘 끝나는 것 · 시작 전인 것은 살아 있다
	public OtherKind passesAgainst(long memberId, LocalDate startsOn, LocalDate endsOn, LocalDate today) {
		return jdbc.sql("""
				SELECT max(window_end) FILTER (WHERE window_end >= :today) AS active_until,
				       coalesce(bool_or(daterange(window_start, window_end, '[]')
				                        && daterange(CAST(:startsOn AS date), CAST(:endsOn AS date), '[]')), false) AS overlaps
				  FROM entitlement
				 WHERE member_id = :memberId AND kind = 'PASS'
				""")
			.param("today", today)
			.param("startsOn", startsOn)
			.param("endsOn", endsOn)
			.param("memberId", memberId)
			.query((rs, row) -> new OtherKind(rs.getObject("active_until", LocalDate.class), rs.getBoolean("overlaps")))
			.single();
	}

	// 남은 횟수에 delta를 더한다(used_count에서 뺀다). 읽은 값이 아니라 지금 값에 상대로 바꾸므로 그 사이 예약 차감이
	// 끼어들어도 덮어쓰지 않는다. 그 강사의 회원 것이고, 바꾼 뒤 남은 횟수가 0 ~ max_count이고, 횟수권은 끝나지 않았고
	// 월 정액 주기는 오늘을 덮을 때만 바꾼다. 하나라도 아니면 빈 값이다. delta가 int 끝값이어도 넘치지 않게 bigint로 비교한다
	public Optional<OwnedEntitlement> adjust(long instructorId, long id, int delta, LocalDate today) {
		return jdbc.sql("""
				UPDATE entitlement
				   SET used_count = used_count - :delta
				 WHERE id = :id
				   AND member_id IN (SELECT m.id FROM member m WHERE m.instructor_id = :instructorId)
				   AND used_count - CAST(:delta AS bigint) BETWEEN 0 AND max_count
				   AND ((kind = 'PASS' AND CAST(:today AS date) <= window_end)
				        OR (window_start <= CAST(:today AS date) AND CAST(:today AS date) <= window_end))
				RETURNING member_id, window_start, window_end, source_id
				""")
			.param("delta", delta)
			.param("id", id)
			.param("instructorId", instructorId)
			.param("today", today)
			.query(EntitlementRepository::owned)
			.optional();
	}

	// 그 강사의 회원 것이 아니면 빈 값이다
	public Optional<OwnedEntitlement> findOwned(long instructorId, long id) {
		return jdbc.sql("""
				SELECT e.member_id, e.window_start, e.window_end, e.source_id
				  FROM entitlement e
				  JOIN member m ON m.id = e.member_id
				 WHERE e.id = :id AND m.instructor_id = :instructorId
				""").param("id", id).param("instructorId", instructorId).query(EntitlementRepository::owned).optional();
	}

	private static OwnedEntitlement owned(ResultSet rs, int row) throws SQLException {
		return new OwnedEntitlement(rs.getLong("member_id"), rs.getObject("window_start", LocalDate.class),
				rs.getObject("window_end", LocalDate.class), rs.getObject("source_id", Long.class));
	}

}
