package com.fitlink.entitlement.dto;

import com.fitlink.common.exception.InvalidRequestException;
import tools.jackson.databind.JsonNode;

// 잔여 수정 { delta }. 남은 횟수에 더할 양이고 0이 아닌 정수다(음수면 줄인다). 바꾼 뒤의 값이 아니라 바꿀 양을 받아,
// 그 사이 예약 차감이 끼어들어도 덮어쓰지 않는다. record로 받으면 1.5가 잘려 들어가므로 JSON 트리로 받는다.
// 남은 횟수가 0 ~ 최대 횟수 밖이 되는지는 조건부 UPDATE가 지금 DB 값으로 본다. int 범위 밖 정수는 등록처럼 400이다
public final class EntitlementAdjustRequest {

	private EntitlementAdjustRequest() {
	}

	public static int from(JsonNode body) {
		if (body == null || !body.isObject()) {
			throw new InvalidRequestException("body", "JSON 객체를 보낸다");
		}
		JsonNode delta = body.get("delta");
		if (delta == null || !delta.isInt() || delta.asInt() == 0) {
			throw new InvalidRequestException("delta", "0이 아닌 정수를 보낸다");
		}
		return delta.asInt();
	}

}
