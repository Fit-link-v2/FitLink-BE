# BE-0002 개발 PRD · 회원 조회

## 근거

- 제품 PRD: [PRD-0002](https://github.com/Fit-link-v2/Fit-link-PRD/tree/main/prd/0002-member-view)
- 관련 결정: [DEC-0008](https://github.com/Fit-link-v2/Fit-link-PRD/blob/main/decisions/0008-react-spa-backend-cookie.md) SPA · 회원 API · CORS · [DEC-0010](https://github.com/Fit-link-v2/Fit-link-PRD/blob/main/decisions/0010-entitlement-display-by-class-date.md) 수강권 표시 · [DEC-0012](https://github.com/Fit-link-v2/Fit-link-PRD/blob/main/decisions/0012-one-off-class-and-schedule-member-rules.md) 수강 종료 회원 · [BE-ADR-0006](../../../decisions/0006-time-and-timezone.md) 시각 · [BE-ADR-0020](../../../decisions/0020-bff-module.md) bff 모듈. 나머지는 `feature.yaml`의 `decisions`
- PRD-0002 AC 1.1.5 · 1.1.6 · 4.1.4 · 4.2.2와 AC 1.1.1 · 1.1.2 · 4.2.1 · 4.3 폐기는 DEC-0008을 반영하는 기획 레포 PR(#6, 이 문서를 쓸 때 머지 전)의 번호다. BE-0001도 같은 내용을 근거로 썼다

## 1. 개요

| 구분 | 내용 |
|---|---|
| 목적 | 회원이 개인 링크로 연 화면 한 장에 필요한 데이터(이름 · 수강권 카드 · 날짜별 남은 자리 · 수업 · 날짜별 월 정액 주기)를 `GET /m/{token}/home` 한 번으로 준다. 링크를 연 기록이 강사 회원 목록의 개봉 상태(BE-0001 AC-25)를 채운다 |
| 담당 도메인 | membership |
| 참여 도메인 | schedule · entitlement. 기술 모듈 `bff`(응답 조립) · `auth`(경로 허용 · CORS · 응답 헤더)도 바뀐다 |
| 범위 밖 | 예약 · 취소 버튼과 수업별 예약 가능 여부(0003), 대기(0004), 실시간 자리 갱신, 프록시(Caddy) · 에러 리포팅의 토큰 마스킹 설정(배포 구성, Q40) |

### 진행 단위

| Phase | 제품 User Story | 개발 AC | 상태 |
|---|---|---|---|
| 1 | US 1 링크 진입(AC 1.1) · US 4 토큰 보호 | AC-1 ~ AC-7 | 이 문서에서 확정 |
| 2 | US 1 응답(AC 1.2) · US 2 수강권 표시 · US 3 날짜 스트립 · 수업 리스트 | AC-8 ~ AC-14 | 이 문서에서 확정 |

Phase 1은 응답 모양(`member` · `entitlements` · `days` · `classes`)을 먼저 고정하고 `member`만 채운다. 나머지 세 칸은 빈 목록이다. Phase 2가 세 칸을 채운다. FE는 Phase 1부터 같은 모양으로 화면을 붙일 수 있다.

```mermaid
flowchart LR
    P1["Phase 1<br/>링크 확인 · 기록 · 쿠키 없음<br/>헤더 · CORS · 로그<br/>membership · auth · bff"] --> P2["Phase 2<br/>카드 · 날짜 스트립 · 수업 · 날짜별 주기<br/>entitlement · schedule · bff"]
    Q["보류: Q40 프록시 · 에러 리포팅 마스킹<br/>Q41 허용 출처 값"] -.->|"실제 회원에게 첫 링크를 보내기 전"| P2
```

## 2. 인수 조건

기계용 계약은 [`ac.yml`](ac.yml)이 원본이다. `{token}`은 BE-0001 AC-24의 22자 링크 토큰이다.

### Phase 1. 링크 진입 · 토큰 보호

근거는 PRD-0002 US 1(AC 1.1), US 4다. 회원 API는 세션 쿠키를 쓰지 않고 경로의 토큰으로 회원을 찾는다(DEC-0008).

### AC-1. 살아 있는 링크의 토큰으로 home을 부르면 그 회원의 화면을 준다

근거: PRD-0002 AC 1.1.5 · 2.1.11, DEC-0012

- [ ] `GET /m/{token}/home`은 토큰의 SHA-256으로 끊기지 않은(`revoked_at IS NULL`) 링크를 찾아 200을 준다. 응답은 `{ member, entitlements, days, classes }`이고 `member.name`은 링크 주인의 이름이다
- [ ] 강사가 쓴 메모와 회원 상태는 응답에 없다
- [ ] 수강 종료(ENDED) 회원의 링크도 열린다

### AC-2. 없거나 끊긴 링크는 404 LINK_INVALID다

근거: PRD-0002 AC 1.1.6, DEC-0008

- [ ] 재발급으로 끊긴 토큰, 발급한 적 없는 토큰, 22자 base64url이 아닌 문자열(21자 · 23자, `+` · `=`가 든 것)은 모두 404 `{ "code": "LINK_INVALID" }`이고 본문이 같다. 응답으로 어느 경우인지 구분할 수 없다
- [ ] 경로 구분자가 든 토큰(`%2F` · `;`)과 빈 토큰은 컨트롤러에 닿기 전에 Spring Security 방화벽이 400으로 거절한다. 이 AC의 범위 밖이다
- [ ] 401이 아니다. FE는 401을 받으면 강사 로그인 화면으로 보낸다(DEC-0008)
- [ ] 이 요청은 어떤 링크 행도 바꾸지 않는다

### AC-3. 링크를 열면 처음 한 번 `first_opened_at`, 매번 `last_used_at`을 기록한다

근거: PRD-0002 AC 1.1.3, PRD-0002 3절 목표(PRD-0001 배지)

- [ ] home이 200이면 그 링크의 `first_opened_at`이 비어 있을 때만 채우고, `last_used_at`은 매번 그 요청의 시각으로 바꾼다
- [ ] 같은 링크로 home을 동시에 여러 번 불러도 모두 200이다. 링크 행을 다른 트랜잭션이 잠근 동안 요청을 보내 모두 잠금을 기다리게 한 뒤 놓아도 같다
- [ ] 연 뒤 강사 회원 목록에서 그 회원의 `linkOpened`가 `true`이고 `unopenedCount`가 하나 줄어 있다(ACTIVE 회원)

### AC-4. 회원 API는 쿠키 · 세션을 만들지도 읽지도 않는다

근거: PRD-0002 AC 1.1.4, DEC-0008 세션 쿠키 절

- [ ] 회원 API 응답에 `Set-Cookie`가 없다. 강사 세션 쿠키를 붙여 보내도 없고, 그 세션의 만료 시각이 늘지 않는다
- [ ] 쿠키 없이 부른 응답과 강사 세션 쿠키를 붙여 부른 응답이 같다

### AC-5. 회원 API 응답에는 캐시 금지 · 유출 방지 헤더가 붙는다

근거: PRD-0002 AC 4.1.1 ~ 4.1.4. 회원 페이지 문서 응답의 헤더(AC 4.1.4 앞부분)는 FE 호스팅 몫이다

- [ ] `/m/**` 응답은 `Cache-Control: no-store`(정확히 이 값), `Referrer-Policy: no-referrer`, `X-Robots-Tag: noindex, nofollow`를 갖고 `Pragma` · `Expires`가 없다. 200, 404 LINK_INVALID, 그 밖의 에러(GET이 아닌 메서드 405, 없는 하위 경로 404, 허용하지 않은 출처 403, 처리 중 예외 500)가 모두 같다

### AC-6. FE 출처에서 백엔드를 직접 부를 수 있다(CORS)

근거: PRD-0002 AC 1.1.5, DEC-0008 CORS 절

- [ ] 허용 출처는 설정값 하나다. 그 출처가 보낸 요청의 응답(에러 포함)에 `Access-Control-Allow-Origin: {그 출처}`와 `Access-Control-Allow-Credentials: true`가 붙는다
- [ ] 다른 출처가 보낸 요청은 403이고 `Access-Control-Allow-Origin`이 없다(Spring CORS 처리기의 거절. 본문은 우리 에러 모양이 아니다)
- [ ] 허용 출처 설정은 기본값이 없다. local 프로필 설정에만 개발 주소가 있고, 비었거나 `*`이거나 둘 이상이거나 `스킴://호스트[:포트]` 모양이 아니면 앱이 뜨지 않는다
- [ ] 사전 확인 요청(OPTIONS)은 인증 검사 전에 답한다. 허용 메서드는 쓰는 것(GET · POST · PATCH)만, 허용 헤더는 `Content-Type` · `X-CSRF`만 나열한다. `*`를 쓰지 않는다
- [ ] 회원 API와 강사 API 모두에 같은 설정이 적용된다

### AC-7. 회원 API 흐름의 로그에 토큰이 없다

근거: PRD-0002 AC 4.2.2(백엔드 로그)

- [ ] 기본 로그 수준에서 회원 API의 에러 로그(405 · 없는 하위 경로 404 · 500의 WARN · ERROR)에 토큰 원본이 없다. 공통 에러 처리기가 남기는 요청 주소는 `/m/` 뒤를 가린다
- [ ] 로그 수준을 TRACE까지 낮춰도 home 요청(200 · 404 LINK_INVALID)의 로그에 토큰 원본이 없다. 프록시 · 에러 리포팅은 Q40

### Phase 1 흐름

```mermaid
flowchart LR
    F["FE 회원 페이지<br/>app./m/token"] -->|"GET api./m/token/home<br/>(CORS, AC-6)"| B["백엔드"]
    B -->|"끊기지 않은 링크 없음"| E["404 LINK_INVALID<br/>(AC-2)"]
    B -->|"있음"| W["first_opened_at 처음 한 번<br/>last_used_at 매번 (AC-3)"]
    W --> R["200 member<br/>(AC-1)"]
    E --> H["no-store · no-referrer · noindex<br/>Set-Cookie 없음, 로그에 토큰 없음<br/>(AC-4 · AC-5 · AC-7)"]
    R --> H
```

### Phase 2. home 화면 데이터

근거는 PRD-0002 US 1(AC 1.2), US 2, US 3이다. 수강권 카드는 강사 회원 상세의 카드와 같은 모양 · 같은 계산이다(BE-0001 3.2 API 5절, DEC-0010).

### AC-8. home 한 번에 화면 데이터를 같은 시점으로 준다

근거: PRD-0002 AC 1.2.1 · 1.2.2

- [ ] 응답의 이름 · 오픈 범위 · 카드 · 날짜별 주기 · 수업은 하나의 REPEATABLE READ 읽기 전용 트랜잭션에서 읽는다
- [ ] 오늘 · 지금은 요청에서 한 번 읽어 카드 상태 · 날짜 범위 · 수업 시작 여부 · 날짜별 주기에 같은 값을 쓴다. 읽을 때마다 앞으로 가는 시계가 자정 직전에서 출발해도 모든 값이 첫 읽기의 날짜 기준이다

### AC-9. 응답에 다른 회원의 정보가 없다

근거: PRD-0002 AC 1.2.3

- [ ] 응답의 이름은 링크 주인의 이름 하나뿐이다. 같은 강사의 다른 회원 이름 · 메모 · 회원 id · 수강권 id와, 수업의 예약자 명단이 응답 어디에도 없다. 수업은 남은 자리 숫자만 준다

### AC-10. 수강권 카드는 만료되지 않은 것 전부를 다음에 차감될 순서로 준다

근거: PRD-0002 AC 2.1.5 ~ 2.1.9

- [ ] `entitlements`는 그 회원의 수강권 카드 중 상태가 EXPIRED가 아닌 것 전부다. 시작 전(NOT_STARTED)과 남은 횟수 0인 카드도 들어 있다. 월 정액은 등록 전체의 종료일로 만료를 판단한다
- [ ] 카드 모양과 순서는 강사 회원 상세의 `cards`와 같다. 맨 앞이 다음에 차감될 수강권이다

### AC-11. 만료되지 않은 수강권이 없어도 화면은 200이다

근거: PRD-0002 AC 2.1.10 · 2.1.11

- [ ] 수강권이 없거나 만료된 것만 있으면 `entitlements`가 빈 목록이고 나머지 칸은 정상이다. 배너는 FE가 빈 목록으로 그린다
- [ ] ENDED 회원도 같은 규칙이다. 만료되지 않은 수강권이 있으면 카드를 준다(Q42)

### AC-12. 날짜 스트립은 오늘부터 오픈 범위 끝까지 하루씩이다

근거: PRD-0002 AC 3.1.1 · 3.1.2 · 3.1.3 · 3.2.5, Q39

- [ ] `days`는 `[오늘, 오늘 + N일)`의 N개 날짜를 날짜순으로 준다. N은 그 강사의 오픈 범위(`open_range_days`)이고 첫 칸이 오늘이다
- [ ] 날마다 시작 전인 휴강 아닌 수업의 수(`openClassCount`)와 그 수업들의 남은 자리 합(`remaining`)을 준다. 수업이 없는 날은 둘 다 0이다

### AC-13. 수업 목록은 오픈 범위 안의 휴강 아닌 수업을 시각순으로 준다

근거: PRD-0002 AC 3.2.1 ~ 3.2.5. AC 3.2.4(버튼 자리 비움)는 FE 몫이다

- [ ] `classes`는 그 강사의 휴강하지 않은 슬롯 중 시작 시각이 `[오늘 0시, 오늘 + N일 0시)`(서울)인 것을 시각순으로 준다. 오픈 범위를 줄여 범위 밖에 남은 슬롯과 다른 강사의 슬롯은 없다
- [ ] 수업마다 `remaining`(정원 − 예약 수)과 `started`(시작 시각이 지금 이전이거나 같음)를 준다. 오늘 이미 시작한 수업도 `started: true`로 들어 있다

### AC-14. 날짜마다 그 날짜를 덮는 월 정액 주기와 잔여를 준다

근거: PRD-0002 AC 3.2.6, DEC-0010

- [ ] `days[].period`는 그 날짜를 덮는 월 정액 주기 수강권의 `{ entitlementId, startsOn, endsOn, maxCount, remaining }`이다. 그 날짜를 덮는 것이 횟수권뿐이거나 없으면 `null`이다
- [ ] 그 날짜를 덮는 주기가 여럿이면(월 정액 등록이 여럿) 카드 순서와 같은 기준으로 다음에 차감될 하나를 준다

### Phase 2 흐름

```mermaid
flowchart LR
    T["링크 확인 · 기록<br/>(Phase 1)"] --> S["읽기 전용 REPEATABLE READ<br/>오늘 · 지금 한 번 (AC-8)"]
    S --> M["membership<br/>이름"]
    S --> I["instructor<br/>오픈 범위 N일"]
    S --> E["entitlement<br/>카드 (AC-10 · AC-11)<br/>날짜별 주기 (AC-14)"]
    S --> C["schedule<br/>날짜 스트립 (AC-12)<br/>수업 (AC-13)"]
    M & I & E & C --> J["bff가 날짜로 짝지어<br/>home 응답 (AC-9)"]
```

## 3. 기술 설계

### 3.1 데이터 모델

테이블 · 컬럼 · 인덱스를 바꾸지 않는다. 쓰는 것은 `member_link`의 `first_opened_at` · `last_used_at` 두 칸이고(BE-0001 V5에 이미 있다), 나머지는 읽기다. 테이블 정의는 [회원 데이터 모델](../data-model.md) · [시간표 데이터 모델](../../schedule/data-model.md) · [수강권 데이터 모델](../../entitlement/data-model.md).

#### AC 대 제약

| PRD · AC | 요구 | 물리 제약 · 쿼리 |
|---|---|---|
| 2 · AC 1.1.3 | 최초 1회 기록 · 매 요청 갱신 | `first_opened_at = COALESCE(first_opened_at, now())`, `last_used_at = now()` |
| 2 · AC 1.1.5 · 1.1.6 | 페이지가 열릴 때마다 home API에서 검증, 무효면 에러 코드 | `member_link.token_hash` UNIQUE + `revoked_at IS NULL` 조건의 UPDATE. 0행이면 404 LINK_INVALID |
| 2 · AC 3.2.5 | 휴강 슬롯은 표시하지 않음 | `canceled_at IS NULL`. `class_slot_time_uidx (instructor_id, starts_at) WHERE canceled_at IS NULL`가 범위 조회 인덱스를 겸한다 |
| ~~2 · AC 2.1.2~~ | ~~월 정액이면 이번 주기 N회 중 M회~~ | 폐기. AC 2.1.5 ~ 2.1.9로 대체 |
| 2 · AC 2.1.5 · 2.1.8 | 수강권마다 카드, 합산하지 않음 | 응답은 BE-0001 API 5절의 `EntitlementCard` 목록 |
| 2 · AC 2.1.6 | 월 정액은 등록 하나가 카드 하나 | `subscription` 1행 + `source_id`가 그 등록이고 오늘을 덮는 `entitlement` |
| 2 · AC 2.1.7 · 2.1.9 | 시작 전도 표시, 잔여 0이어도 종료일까지 | 카드 상태가 EXPIRED(종료일 < 오늘)인 것만 뺀다. 월 정액은 `subscription.ends_on` |
| 2 · AC 3.2.6 | 고른 날짜의 주기와 잔여 | 날짜마다 그 날짜를 덮는 `kind = 'SUBSCRIPTION'` 수강권. 주기 수강권은 오픈 범위만큼 미리 있다(PRD-0001 AC 3.2.8) |

#### 쿼리

```sql
-- 링크 확인과 기록 (membership, 트랜잭션 1)
UPDATE member_link l
   SET first_opened_at = COALESCE(l.first_opened_at, now()),
       last_used_at    = now()
  FROM member m
 WHERE l.token_hash = $hash
   AND l.revoked_at IS NULL
   AND m.id = l.member_id
RETURNING l.member_id, m.instructor_id;

-- 수업 (schedule, 트랜잭션 2). $from = 오늘 0시, $to = 오늘 + N일 0시 (서울)
SELECT c.id, c.occurs_on, c.starts_at, c.capacity - c.taken AS remaining
  FROM class_slot c
 WHERE c.instructor_id = $instructorId
   AND c.canceled_at IS NULL
   AND c.starts_at >= $from AND c.starts_at < $to
 ORDER BY c.starts_at;

-- 날짜별 주기 후보 (entitlement, 트랜잭션 2). 날짜마다 고르는 것은 Java(카드 순서와 같은 Comparator)
SELECT s.id, s.period_unit, s.count_per_period, s.starts_on, s.ends_on,
       e.id AS period_id, e.window_start, e.window_end, e.max_count, e.max_count - e.used_count AS period_remaining
  FROM entitlement e
  JOIN subscription s ON s.id = e.source_id
  JOIN member m ON m.id = e.member_id
 WHERE e.member_id = $memberId AND m.instructor_id = $instructorId
   AND e.kind = 'SUBSCRIPTION'
   AND e.window_start < $rangeEnd AND e.window_end >= $today;
```

- 기록용 시각 두 칸은 DB `now()`다. 날짜 경계 판정에 쓰지 않는 기록이고, 링크의 `issued_at` · `revoked_at`과 같다(BE-0001 3.3 시각 절)
- 슬롯은 `starts_at` 범위로 찾고 날짜는 `occurs_on`을 준다. 슬롯의 `starts_at`은 `occurs_on`과 시각을 서울 기준으로 합친 값이라 서울 날짜가 같다
- 수강권 카드는 BE-0001의 카드 쿼리(`CardRepository`)를 그대로 쓴다
- 주기 수강권은 자정 작업 · 앱 시작 · 오픈 범위 늘리기가 미리 만든다. 그 작업이 실패했거나 아직 돌지 않은 틈(수강권 쓰기 경로의 "주기가 비는 경우")에는 그 날짜의 `period`가 `null`이다. 다음 실행이 채우므로 받아들인다. 슬롯도 같은 이유로 오픈 범위 마지막 날이 잠시 빌 수 있다

### 3.2 API

#### 회원 API 공통 규칙

| 항목 | 규칙 |
|---|---|
| 호스트 · 인증 | `https://api.{도메인}`. 경로의 `{token}`이 인증 수단이다. 세션 쿠키를 읽지 않고 `Set-Cookie`를 내리지 않는다(DEC-0008) |
| CORS | 허용 출처 하나(설정값, `https://app.{도메인}`), credentials 허용. 다른 출처는 403. 서버 전체 설정이라 강사 API도 같다 |
| 응답 헤더 | `Cache-Control: no-store`, `Referrer-Policy: no-referrer`, `X-Robots-Tag: noindex, nofollow`. 에러 응답 포함 |
| 형식 | BE-0001 3.2 API 공통 규칙과 같다. 날짜 `YYYY-MM-DD`, 순간은 `+09:00` ISO 8601, 날짜 경계는 `Asia/Seoul` |
| 판정 순서 | 토큰(404 LINK_INVALID) → 200. 형식이 틀린 토큰도 DB를 거치지 않고 같은 404 |
| 상태를 바꾸는 GET | home은 GET이지만 링크 기록을 쓴다. 세션 쿠키로 인증하지 않으므로 DEC-0008 CSRF 3번(쿠키 인증 API는 GET으로 상태를 바꾸지 않는다)의 대상이 아니다 |

#### home

| 메서드 | 경로 | 요청 | 응답 | 에러 |
|---|---|---|---|---|
| GET | `/m/{token}/home` | | 200 `MemberHome` | 404 LINK_INVALID |

```jsonc
// MemberHome
{
  "member": { "name": "김OO" },
  "entitlements": [EntitlementCard],            // 만료되지 않은 것, 다음에 차감될 순서. 없으면 []
  "days": [
    { "date": "2026-10-16", "openClassCount": 2, "remaining": 5,
      "period": { "entitlementId": 32, "startsOn": "2026-10-16", "endsOn": "2026-10-22",
                  "maxCount": 2, "remaining": 2 } }                 // 월 정액 주기. 없으면 null
  ],
  "classes": [
    { "id": 101, "date": "2026-10-16", "startsAt": "2026-10-16T19:00:00+09:00",
      "remaining": 3, "started": false }
  ]
}
```

- `EntitlementCard`는 BE-0001 3.2 API 5절과 같다. `period`는 카드 `currentPeriod`와 같은 모양이다
- `days`의 첫 칸이 오늘이다. FE는 기기 시각 대신 이 값으로 기본 선택 날짜를 정한다
- `openClassCount` · `remaining`은 시작 전 수업만 센다(Q39). FE는 `openClassCount`가 0이면 "휴무", `remaining`이 0이면 "만석"으로 쓴다
- `classes[].remaining`은 0 이상이다(`class_slot_taken_range`). `started`는 서버 시각으로 판정한다. 같은 강사의 휴강 아닌 수업은 같은 시각에 하나라 시각순이 곧 표시 순서다
- 예약 가능 여부 · 사유 · 내 예약은 0003에서 `classes[]`에 필드를 더한다
- 회원 상태(ENDED)는 주지 않는다. 이 기능의 화면은 ENDED를 따로 그리지 않는다. 0003에서 예약을 막는 사유로 필요해지면 더한다

#### 에러 코드 목록

BE-0001 3.2 API 에러 코드 목록에 한 줄을 더한다.

| HTTP | code | 나는 곳 | 더하는 필드 |
|---|---|---|---|
| 404 | LINK_INVALID | 회원 API. 토큰이 없거나 끊겼거나 형식이 틀림 | |

### 3.3 트랜잭션 · 동시성

#### 요청 처리 구조

```mermaid
flowchart TD
    R["GET /m/token/home"] --> C["CORS<br/>허용 출처면 허용 헤더"]
    C --> S["세션 확인 필터<br/>/m/** 는 건너뜀 (쿠키를 읽지 않음)"]
    S --> P["허용 규칙: /m/** 는 인증 없이 허용"]
    P --> H["회원 API 응답 헤더 필터<br/>no-store · no-referrer · noindex"]
    H --> K["컨트롤러 → bff MemberHomeView"]
    K --> T1["트랜잭션 1 (READ COMMITTED)<br/>membership: 형식 확인 → UPDATE … RETURNING"]
    T1 -->|"0행 · 형식 틀림"| E["404 LINK_INVALID"]
    T1 -->|"1행: memberId · instructorId"| T2["트랜잭션 2 (읽기 전용 REPEATABLE READ)<br/>오늘 · 지금 한 번<br/>이름 · 오픈 범위 · 카드 · 날짜별 주기 · 수업"]
    T2 --> OK["200 MemberHome"]
```

- **트랜잭션을 둘로 나눈다.** `MemberHomeView` 메서드 자체는 트랜잭션을 열지 않는다. 트랜잭션 1은 `MembershipFacade.openLink`의 `REQUIRES_NEW` · READ COMMITTED이고, 트랜잭션 2는 `MemberHomeView`가 `TransactionTemplate`(읽기 전용 · REPEATABLE READ)으로 연다. 같은 클래스의 `@Transactional` 메서드를 직접 부르면 프록시를 거치지 않아 설정이 무시되고, 클래스 전체에 읽기 전용을 걸면 트랜잭션 1의 UPDATE가 거부된다. 기록(UPDATE)을 REPEATABLE READ 트랜잭션 안에서 하면, 같은 링크를 동시에 연 두 요청 중 뒤 요청의 UPDATE가 앞 요청의 커밋을 기다린 뒤 직렬화 실패(SQLState 40001)로 끝난다. 화면이 두 번 마운트되며 home을 두 번 부르는 경우가 흔하다. 기록은 READ COMMITTED 트랜잭션에서 끝내 커밋하고, 읽기는 그 뒤 별도 읽기 전용 트랜잭션에서 한다(BE-ADR-0020 결정 5). READ COMMITTED의 UPDATE는 행 잠금을 기다린 뒤 최신 행으로 조건을 다시 보므로 `first_opened_at`은 먼저 커밋한 값이 남는다
- **확인과 기록을 UPDATE 한 문장으로 한다.** SELECT 뒤 UPDATE로 나누면 그 사이에 재발급이 끼어들 수 있다. 재발급(BE-0001 AC-28)이 링크 행을 먼저 바꾸면 이 UPDATE는 잠금을 기다린 뒤 `revoked_at IS NULL`을 다시 보고 0행이 된다
- 트랜잭션 1과 2 사이에 재발급이 커밋되면, 그 요청은 끊기기 직전 링크로 화면을 한 번 더 받는다. 요청을 시작할 때 살아 있던 링크라 막지 않는다. 다음 요청부터 404다
- 트랜잭션 2는 쓰기가 없다. 회원 · 강사 · 수강권 · 슬롯 행을 잠그지 않는다
- 트랜잭션 1이 커밋된 뒤 트랜잭션 2가 실패하면(500) 기록만 남는다. 기록은 "링크를 열었다"는 뜻이라 그대로 둔다

#### 쿠키 · 세션 · 헤더 · CORS

- 세션 확인 필터는 `/m/**`에서 돌지 않는다. 돌면 강사가 같은 브라우저로 회원 링크를 열 때 강사 세션을 연장하고 `Set-Cookie`를 내린다(AC-4)
- Spring Security는 이미 세션을 만들지 않는다(`STATELESS`)
- 응답 헤더는 Security 체인의 CORS 필터보다 앞에 둔 필터가 요청을 넘기기 전에 붙인다. Security 기본 `Cache-Control` 작성기는 이미 `Cache-Control`이 있으면 `Pragma` · `Expires`까지 쓰지 않는다. 헤더 작성기(`addHeaderWriter`)로 더하면 기본 작성기가 먼저 써서 값이 `no-cache, no-store, …`로 남는다. 필터가 CORS 필터 앞이라 CORS 거절(403)과 예외 응답에도 붙는다
- CORS는 `http.cors(...)`로 Security 체인 안에서 인증 검사보다 먼저 처리한다. 허용 메서드 GET · POST · PATCH, 허용 헤더 `Content-Type` · `X-CSRF`, credentials 허용
- 허용 출처 설정은 기본값을 두지 않는다. 운영 허용 목록에 개발 주소가 남지 않게 하려는 것이다(DEC-0008). 다른 주소 설정(로그인 뒤 이동 주소, 링크 주소)은 기본 설정에 개발 주소를 두지만, 이 값은 CSRF 방어 조건이라 다르게 다룬다

#### 로그

- 로그 출력 단계에서 `/m/` 뒤를 `***`로 가린다. `logback-spring.xml`이 Spring Boot 기본 콘솔 설정(`defaults.xml` · `console-appender.xml`)을 읽고 메시지(`%m`)와 예외(`%wEx`) 변환기만 가리는 것으로 바꾼다. 우리 코드와 프레임워크 로그를 수준과 상관없이 덮는다
- logger를 INFO로 고정하는 목록(회원 추가 · 재발급 때의 방식)으로 막지 않는 이유: 기본 수준에서도 공통 에러 처리기(405 · 404의 WARN)와 `PageNotFound` WARN이 요청 주소를 남긴다. 목록으로 막으려면 이 WARN까지 꺼야 한다
- 파일 로그 · 구조화 로그(JSON)는 쓰지 않는다. 켜게 되면 같은 변환기를 붙인다. 에러 리포팅(Sentry 등)은 로그 이벤트 원문을 보내므로 도입할 때 따로 가린다(Q40)

#### 시각

- 오늘 · 지금은 `bff`가 애플리케이션 `Clock`(서울)에서 한 번 읽어 각 Facade에 넘긴다. 카드 상태 · 오늘을 덮는 주기 · 날짜 범위 · `started`가 같은 값을 써야 자정 경계에서 화면이 자기 자신과 어긋나지 않고, 테스트가 `Clock`을 고정해 경계를 확인할 수 있다
- 링크 기록 시각 두 칸만 DB `now()`다(3.1 쿼리 절)

#### 요청이 지나는 모듈

새 모듈 · 새 역할 폴더 종류는 없다. BE-ADR-0017(역할 폴더 + 루트 Facade)과 BE-ADR-0020(bff)의 규칙 안에서 더한다.

```
auth/security/
  SecurityConfig                 /m/** 인증 없이 허용, CORS
  MemberApi                      (새) 회원 API 경로 /m/**
  MemberApiHeadersFilter         (새) 회원 API 응답 헤더. CorsFilter 앞
  SessionAuthenticationFilter    /m/** 에서 돌지 않음
auth/config/AuthProperties       + CORS 허용 출처 설정값(기본값 없음)
common/config/LinkTokenMask · MaskedMessageConverter · MaskedThrowableConverter
resources/logback-spring.xml     로그 출력에서 /m/ 뒤를 가림
membership/
  MembershipFacade               + openLink(token): 확인 · 기록. 없으면 404 LINK_INVALID
  MembershipLinkInfo             (새) memberId · instructorId
  exception/MembershipErrorCode  (새 폴더) LINK_INVALID
  repository/MemberLinkRepository  + open(hash)
schedule/
  ScheduleFacade                 (새) timetable(instructorId, today, now, days)
  ScheduleTimetableInfo          (새) 날짜별 요약 · 수업
  model/Timetable                (새) 날짜별 요약 · started 계산
  repository/SlotRepository      + findOpenBetween
entitlement/
  EntitlementFacade              + cards(…, today), + datePeriods → Map<날짜, EntitlementCardInfo.Period>
  service/CardReader             + datePeriods: 날짜마다 CardOrder의 맨 앞
  repository/CardRepository      + findPeriods
bff/
  controller/MemberHomeController  GET /m/{token}/home
  service/MemberHomeView         openLink 뒤 TransactionTemplate(읽기 전용 · REPEATABLE READ)
  service/Cards                  (새) 카드 변환. 강사 회원 목록 · 상세와 같이 씀
  model/MemberHome
  dto/MemberHomeResponse
```

- 모듈 의존이 둘 늘어난다: `bff → schedule`, `bff → instructor`. `bff`에 의존하는 모듈은 없어 순환이 생기지 않는다(`ModularityTests`가 확인)
- 토큰 → 회원 변환은 `MembershipFacade.openLink` 한 곳이다. 0003의 회원 예약 API도 이것을 부른다. 토큰을 헤더로 옮기게 되면 컨트롤러의 인자만 바뀐다
  - argument resolver(컨트롤러 인자를 만들어 넣는 Spring 확장점)로 모으지 않는 이유: 해석한 회원을 받을 타입이 다른 모듈의 컨트롤러에 보여야 하는데, 모듈 루트 타입은 service만 쓸 수 있다(`ArchitectureTests`). 강사처럼 `Long` 하나를 인증 주체로 넣으면 강사 id와 회원 id가 같은 타입이 되어 경로 규칙이 하나만 틀려도 서로 바뀐다
- `bff`는 쓰기 API를 두지 않는다(BE-ADR-0020 결정 3). home은 화면 데이터를 읽는 GET이고, 링크 기록은 그 링크를 소유한 `membership`이 `openLink` 안에서 한다. `bff`에는 SQL · 테이블이 없다. 결정 3의 "쓰기 API"를 화면 데이터를 바꾸는 POST · PATCH로 읽은 것이다
- 날짜별 요약(시작 전 수업만 세기)은 `schedule`이, 날짜를 덮는 주기 고르기는 `entitlement`가 계산한다. `bff`는 날짜로 짝짓기만 한다(BE-ADR-0020 결정 3)
- 만료 카드 빼기는 `bff`가 카드 `state`로 한다. 강사 회원 목록의 `frontCard`(맨 앞 카드가 EXPIRED면 null)와 같은 수준의 고르기다

### 3.4 마이그레이션

없다.

## 4. 영향 받는 도메인 문서

PR doc-sync에서 고칠 문서.

- [ ] `../POLICY.md` 규칙 절(회원 화면 · 링크 열기), 진행 중인 기능 표
- [ ] `../data-model.md` 회원 화면의 격리 쿼리(트랜잭션 1 UPDATE로)
- [ ] `../../schedule/POLICY.md` · `../../schedule/data-model.md` 회원 시간표 조회
- [ ] `../../entitlement/POLICY.md` 날짜별 주기, 회원 화면 카드
- [ ] `docs/architecture/overview.md` 요청 처리 그림의 회원 API(세션 필터 건너뜀 · CORS)
- [ ] `docs/SUMMARY.md` 0002 상태

## 5. 열린 질문

| # | 질문 | 영향 |
|---|---|---|
| ~~Q35~~ | ~~이번 주기 소진 화면(B안)에서 고른 날짜를 횟수권이 덮을 때 무엇을 보이나~~ | **해소.** 보이지 않는다(PRD-0002 AC 3.2.6 "횟수권이거나 그 날짜를 덮는 수강권이 없으면 표시하지 않는다"). `days[].period`가 `null` |
| Q39 | 날짜 칩의 수업 수 · 남은 자리 합에 오늘 이미 시작한 수업을 넣나 | BE 기본값은 넣지 않는다(제품 PRD 6절 쿼리 `starts_at >= now()`). 오늘 수업이 모두 시작했으면 오늘 칩은 "휴무"로 보인다. 수업 목록에는 시작한 수업도 `started: true`로 있다. FE와 다르게 정하면 `openClassCount` 정의만 바뀐다 |
| Q40 | 프록시(Caddy) access log · 에러 리포팅의 토큰 마스킹 | PRD-0002 AC 4.2.2. 이 레포에 Caddy 설정이 없다(BE-ADR-0015 배포 구성). 보류: 실제 회원에게 첫 링크를 보내기 전 배포 작업에서 켜고 로그를 직접 열어 확인한다. 에러 리포팅은 도입할 때 같은 확인을 한다 |
| Q41 | CORS 허용 출처 값 | 기본값 없이 local 프로필만 `http://localhost:5173`이다. 도메인을 사기 전이라(BE-0001 Q32와 같이) dev · 운영 값은 배포 때 환경변수로 넣는다. 운영에는 `https://app.{도메인}` 하나만 둔다(DEC-0008) |
| Q42 | 수강 종료(ENDED) 회원에게 만료되지 않은 수강권이 있으면 카드를 보이나 | PRD-0002 AC 2.1.11 "ENDED 회원도 AC 2.1.10과 동일하게 처리"는 "ENDED면 늘 배너"로도 읽힌다. BE 기본값은 수강권 기준으로 같은 규칙이다(카드를 준다). 0003에서 ENDED는 예약할 수 없으므로, 카드는 보이는데 예약이 막히는 이유를 보일지 함께 정한다. 근거인 DEC-0012는 기획 레포에서 아직 proposed다 |
