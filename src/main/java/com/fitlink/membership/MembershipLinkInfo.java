package com.fitlink.membership;

// 회원 화면 링크로 찾은 회원. 회원 화면의 다른 데이터는 이 강사 · 회원으로 읽는다
public record MembershipLinkInfo(long memberId, long instructorId) {
}
