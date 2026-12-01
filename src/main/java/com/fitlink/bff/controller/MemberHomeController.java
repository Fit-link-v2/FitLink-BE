package com.fitlink.bff.controller;

import com.fitlink.bff.dto.MemberHomeResponse;
import com.fitlink.bff.service.MemberHomeView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

// 회원 API. 세션 쿠키 대신 경로의 링크 토큰이 인증 수단이다. 토큰으로 회원을 찾는 일은 membership 한 곳에서 한다
@RestController
class MemberHomeController {

	private final MemberHomeView view;

	MemberHomeController(MemberHomeView view) {
		this.view = view;
	}

	// GET이지만 링크를 연 기록을 남긴다. 세션 쿠키로 인증하는 API가 아니라 다른 사이트의 링크 이동으로 위조될 쿠키가 없다
	@GetMapping("/m/{token}/home")
	MemberHomeResponse home(@PathVariable String token) {
		return MemberHomeResponse.of(view.home(token));
	}

}
