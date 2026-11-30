package com.fitlink.membership.model;

// 링크를 연 회원과 그 회원의 강사
public record LinkOwner(long memberId, long instructorId) {
}
