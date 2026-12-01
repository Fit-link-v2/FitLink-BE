# BE-0002 구현 플랜 · 회원 조회

근거: [prd.md](prd.md) · [ac.yml](ac.yml)

## 개요

| Phase | User Story | AC | 상태 |
|---|---|---|---|
| 1 | PRD-0002 US 1 링크 진입(AC 1.1) · US 4 토큰 보호 | AC-1 ~ AC-7 | 계획 |
| 2 | US 1 응답(AC 1.2) · US 2 수강권 표시 · US 3 날짜 스트립 · 수업 | AC-8 ~ AC-14 | 계획 |

### PR 나누기

PR 하나는 변경 500줄 안팎이다. 앞 PR 위에 쌓는다(stacked).

| PR | 단위 | 모듈 |
|---|---|---|
| docs-1 | prd(prd 단계) | 문서 |
| docs-2 | ac · plan(ac · plan 단계) | 문서 |
| 1-a | 1.1 링크 확인 · 기록(`MembershipFacade.openLink`) | membership |
| 1-b | 1.1 경로 허용 · 세션 필터 건너뜀 · home 응답 모양 | auth · bff |
| 1-c | 1.2 응답 헤더 · 1.3 CORS | auth |
| 1-d | 1.4 로그 | common |
| 2-a | 2.1 회원 시간표 | schedule |
| 2-b | 2.2 오늘을 받는 카드 · 날짜별 주기 | entitlement |
| 2-c | 2.3 home 조립 | bff |
| 2-d | 2.4 doc-sync | 문서 |

### 테스트 방식

- DB가 닿는 테스트는 `IntegrationTest`(Testcontainers PostgreSQL, 매 테스트 전 전체 테이블 비우기 · 테이블마다 다른 id 시작값)를 상속한다. API는 MockMvc로 부른다
- 오늘 · 지금은 테스트용 `Clock`(`@Primary`)으로 고정한다. 링크 기록 시각만 DB `now()`라 "채워졌다 · 앞 값 이상이다"로 본다
- 토큰은 회원 추가 API 응답의 `linkUrl`에서 꺼낸다. 끊긴 토큰은 재발급 전 것을 쓴다
- 테스트 이름에는 AC 번호를 쓰지 않는다. 아래 체크박스의 `[BE-0002 AC-n]`이 테스트와 AC의 대응이다
- 구현 전에 RED를 먼저 돌려 새 테스트가 실패하는지 본다. 구현 뒤 변이(코드를 일부러 틀리게 바꿔 테스트가 잡는지 보기)로 테스트의 힘을 확인한다

## Phase 1: PRD-0002 US 1 · US 4 — 링크 진입 · 토큰 보호

### Phase 1 구조

```mermaid
flowchart TB
    subgraph auth["auth 모듈"]
        SC["security/SecurityConfig<br/>/m/** 허용 · CORS · 회원 API 헤더"]
        SF["security/SessionAuthenticationFilter<br/>/m/** 건너뜀"]
        CP["config/ CORS 허용 출처 설정값"]
    end
    subgraph bff["bff 모듈"]
        HC["controller/MemberHomeController<br/>GET /m/{token}/home"]
        HV["service/MemberHomeView<br/>트랜잭션 1 → 트랜잭션 2"]
        HM["model/MemberHome"]
        HR["dto/MemberHomeResponse"]
    end
    subgraph membership["membership 모듈"]
        MF["MembershipFacade.openLink(token)"]
        LI["MembershipLinkInfo<br/>memberId · instructorId"]
        EC["exception/MembershipErrorCode<br/>LINK_INVALID 404"]
        LR["repository/MemberLinkRepository.open(hash)<br/>UPDATE … RETURNING"]
    end
    HC --> HV --> MF --> LR
    HV -->|"이름 (트랜잭션 2)"| MF2["MembershipFacade.member"]
```

### 1.1 경로 허용 · 응답 모양 · 링크 확인 · 기록

- [x] RED: `[BE-0002 AC-1] 살아 있는 토큰 → 200 { member: { name }, entitlements: [], days: [], classes: [] }`, `memo · status 필드 없음`, `ENDED 회원도 200`
- [x] RED: `[BE-0002 AC-2] 재발급 전 토큰 · 없는 22자 토큰 · 21자 · 23자 · + · = → 404 LINK_INVALID, 본문 같음`, `요청 전후 member_link 행이 같다`
- [x] RED: `[BE-0002 AC-3] 처음 열면 first_opened_at · last_used_at 채움, 다시 열면 first_opened_at 그대로 · last_used_at 이상`, `링크 행을 잠근 동안 6번 보내 모두 잠금 대기 → 놓으면 모두 200`, `연 뒤 강사 목록 linkOpened true · unopenedCount 1 감소`
- [x] RED: `[BE-0002 AC-4] 쿠키 없이 · 강사 세션 쿠키를 붙여 → Set-Cookie 없음, 세션 expires_at 그대로, 본문 같음`, `404에도 Set-Cookie 없음`
- [x] GREEN: `SecurityConfig`에 `/m/**` 허용, `SessionAuthenticationFilter`가 `/m/**`를 건너뜀. `MembershipFacade.openLink(token)`: 22자 base64url이 아니면 DB 없이 LINK_INVALID, 맞으면 `LinkToken`의 SHA-256으로 prd 3.1의 UPDATE … RETURNING(READ COMMITTED 트랜잭션). 0행이면 LINK_INVALID. `MemberHomeView`가 openLink 뒤 읽기 전용 REPEATABLE READ 트랜잭션에서 `MembershipFacade.member`로 이름을 읽는다
- [x] REFACTOR: 토큰 해시 계산을 발급 · 확인이 같은 곳(`LinkToken`)에서 하게
- 정한 것: 트랜잭션 1은 `MemberService.open`의 `REQUIRES_NEW` · READ COMMITTED(부르는 쪽이 읽기 전용 트랜잭션을 열고 있어도 따로 커밋), 트랜잭션 2는 `MemberHomeView`의 `TransactionTemplate`(읽기 전용 · REPEATABLE READ). `MemberHomeView` 메서드 자체는 트랜잭션을 열지 않는다
- 정한 것: 동시 열기 테스트는 0001 동시 재발급 테스트와 같은 구성이다. 다른 트랜잭션이 링크 행을 `FOR UPDATE`로 잡은 동안 요청을 보내 `pg_stat_activity`의 잠금 대기 수를 확인한 뒤 놓는다
- 정한 것: 토큰 모양 검사(`[A-Za-z0-9_-]{22}`)와 해시는 발급과 같은 `LinkToken`(`hashOf`)에 두었다. 모양이 다르면 DB를 거치지 않는다. 확인 · 기록은 `MemberLinkRepository.open`의 UPDATE … RETURNING 한 문장이고, 결과는 `model/LinkOwner` → 루트 `MembershipLinkInfo`로 옮긴다. 에러 코드는 새 `membership/exception/MembershipErrorCode.LINK_INVALID`(404)다
- 정한 것: 회원 API 경로는 `auth/security/MemberApi.PATHS`(`/m/**`) 한 곳에 두고 허용 규칙과 세션 필터 `shouldNotFilter`가 같이 쓴다. home 응답은 Phase 1부터 네 칸(`member` · `entitlements` · `days` · `classes`)이고 뒤의 셋은 빈 목록이다. 날짜 칩 `period`는 카드 `currentPeriod`와 같은 `CardResponse.Period`를 쓴다
- 테스트: `MemberHomeLinkApiTests` 10개, `MembershipFacadeTests` +1(읽기 전용 트랜잭션 안에서 불러도 기록이 따로 커밋), `LinkTokenTests` +1. 전체 500개 통과. 구현 전 `MemberHomeLinkApiTests` 10개가 모두 실패했다(`/m/**`가 401). 1-a 커밋만으로도 전체 490개 통과
- 변이 11건을 모두 잡았다. 기록 트랜잭션을 REPEATABLE READ로, 기록을 읽기 트랜잭션 안으로 옮기는 변이는 동시 열기 테스트가 잡는다. 처음에 살아남은 2건(`REQUIRES_NEW` 제거, 토큰 모양 검사 제거)은 지금 부르는 경로에서 결과가 같아, Facade 테스트와 `LinkToken` 단위 테스트를 더해 잡았다

### 1.2 회원 API 응답 헤더

- [x] RED: `[BE-0002 AC-5] 200 · 404 LINK_INVALID · POST 405 · 없는 하위 경로 404 · 다른 출처 403 → Cache-Control 정확히 no-store, Referrer-Policy no-referrer, X-Robots-Tag noindex, nofollow, Pragma · Expires 없음`(500은 2.3)
- [x] GREEN: Security 체인의 CORS 필터 앞에 회원 API 헤더 필터. 요청을 넘기기 전에 세 헤더를 붙인다
- [x] REFACTOR: 없음 예상
- 정한 것: `auth/security/MemberApiHeadersFilter`(빈이 아닌 객체, `CsrfHeaderFilter`와 같다)를 Security 체인의 `CorsFilter` 앞에 둔다. 요청을 넘기기 전에 세 헤더를 붙여 예외 응답과 CORS 거절(403)에도 남는다. Security 기본 `Cache-Control` 작성기는 `Cache-Control`이 이미 있으면 `Pragma` · `Expires`까지 쓰지 않는다
- 정한 것: 500 응답의 헤더는 Phase 2(2.3)에서 오픈 범위 설정 행이 없는 강사로 확인한다. Phase 1의 home은 500을 만들 경로가 없다
- 테스트: `MemberApiHeadersTests` 5개(200 · 404 LINK_INVALID · POST 405 · 없는 하위 경로 404 · 다른 출처 403, 강사 API에는 붙지 않음)

### 1.3 CORS

- [x] RED: `[BE-0002 AC-6] 허용 출처의 home → Allow-Origin 그 출처 · Allow-Credentials true, 404에도`, `다른 출처 → 403, Allow-Origin 없음`, `허용 출처 OPTIONS /instructor/members (쿠키 없음) → 200, 메서드 GET · POST · PATCH, 헤더 content-type · x-csrf, * 없음`, `로그인 강사 GET /instructor/members → Allow-Origin`
- [x] RED: `[BE-0002 AC-6] 허용 출처 설정이 없음 · 빈 값 · * · 둘 이상 · 경로 붙음 → 앱이 뜨지 않음`, `기본 application.yml에 값이 없고 local 프로필에만 있다`
- [x] GREEN: `SecurityConfig`에 `http.cors(...)`. 허용 출처는 `AuthProperties`의 설정값 하나(기본값 없음, `application-local.yml`에 `http://localhost:5173`, 테스트는 `IntegrationTest` 속성, Q41)
- [x] REFACTOR: 설정 record 정리
- 정한 것: 설정 키는 `fitlink.auth.cors.allowed-origin`(`AuthProperties.Cors`)이다. 기본값 없이 `application-local.yml`에만 `http://localhost:5173`, 테스트는 `IntegrationTest` 속성의 `https://app.fitlink.test`다. 값은 `스킴://호스트[:포트]` 하나여야 하고(`*` · 쉼표 · 경로 거절) 아니면 앱이 뜨지 않는다. `Access-Control-Max-Age`는 1시간
- 정한 것: 다른 출처의 요청은 Spring CORS 처리기가 403(본문 `Invalid CORS request`)으로 거절한다. 우리 에러 모양이 아니지만 브라우저가 보는 것은 CORS 실패뿐이라 그대로 둔다
- 테스트: `CorsTests` 6개, `AuthPropertiesTests` +12(기본 설정에 값 없음, local 값, 거절 8 · 허용 2). `KakaoRestClientTests`는 설정 record 인자만 더했다. 설정 커밋만으로 전체 512개, 헤더 · CORS 커밋까지 523개 통과
- 변이 10건(헤더 필터 제거 · CORS 뒤로 · 경로 조건 반대 · Cache-Control 값 제거, CORS 제거 · credentials 끔 · DELETE 추가 · 헤더 `*`, 출처 패턴 느슨하게 · local 값 변경)을 모두 잡았다. 구현 전에는 새 테스트가 컴파일되지 않았고(설정 record 없음), 설정만 넣은 상태에서 헤더 4개 · CORS 6개가 실패했다

### 1.4 로그에 토큰 없음

- [x] RED: `[BE-0002 AC-7] 기본 수준에서 POST 405 · 없는 하위 경로 404 → 출력에 토큰 없음, WARN 줄 있음`, `TRACE에서 살아 있는 토큰 · 끊긴 토큰으로 home → 출력에 두 토큰 없음, TRACE 줄 있음`
- [x] GREEN: 로그 출력 단계에서 `/m/` 뒤를 `***`로 가린다(`logback-spring.xml`의 메시지 · 예외 변환기)
- [x] REFACTOR: 고정 목록 주석 정리
- 정한 것: logger INFO 고정 목록 대신 출력 단계 마스킹이다. RED에서 기본 수준의 `PageNotFound` WARN과 공통 에러 처리기 WARN이 `/m/{token}`을 남겼다. 목록으로는 이 WARN까지 꺼야 막을 수 있다. 변환기는 `common/config`(`LinkTokenMask` · `MaskedMessageConverter` · `MaskedThrowableConverter`)에 두고, 규칙은 Spring Boot `defaults.xml` 뒤에 둬야 기본 규칙을 덮는다. 공통 에러 처리기는 고치지 않았다
- 정한 것: 가리는 모양은 앞에 글자 · 숫자가 없는 `m/` 뒤의 경로 조각 하나다. 토큰 모양이 틀린 값(한 글자를 빠뜨린 링크)도 진짜 토큰에 가까워 같이 가린다. 예외 메시지의 `m/{token}`(앞에 `/`가 없는 "No static resource m/…")도 가린다
- 테스트에서 알게 된 것: MockMvc의 DispatcherServlet은 logger 이름이 `org.springframework.test.web.servlet…`이라 `org.springframework.web`을 TRACE로 내려도 요청 주소 로그가 나오지 않았다. 처음 TRACE 테스트가 구현 전에 통과한 이유다. 그 logger를 TRACE 목록에 더해 운영의 `DispatcherServlet` DEBUG를 재현하고, 출력에 `m/***`가 있는지도 본다
- 테스트: `MemberHomeLoggingTests` 3개(기본 수준 405 · 404, TRACE home, 예외 출력), `LinkTokenMaskTests` 10개. 전체 536개 통과
- 변이 4건(메시지 규칙 제거, 예외 규칙 제거, 규칙을 `defaults.xml` 앞으로, 앞 글자 조건 제거)을 모두 잡았다

## Phase 1 끝난 뒤 확인

- [x] `./gradlew test` 전체 통과(536개), `ModularityTests` · `ArchitectureTests` 통과. 1-a ~ 1-d 코드 커밋마다 전체 테스트를 따로 돌려 모두 통과(490 · 500 · 512 · 523 · 536)
- [x] local에서 앱을 띄워 curl로 확인 — 2026-11-30(월). 점검용 강사 · 세션은 DB에 직접 넣고 끝난 뒤 지웠다. 카카오 키는 쓰지 않아 `.env` 대신 점검용 값을 넘겼다. 회원 추가 → home 200 `{ member: { name }, … }`(메모 없음) · 세 헤더 · `Set-Cookie` 없음, 강사 세션 쿠키를 붙여도 `Set-Cookie` 없고 세션 만료 그대로, 허용 출처 `http://localhost:5173` → Allow-Origin · Allow-Credentials, 다른 출처 403(헤더 있음), POST 405 · 없는 하위 경로 404(헤더 있음), `first_opened_at` · `last_used_at` 기록, 강사 목록 `unopenedCount` 0 · `linkOpened` true, 재발급 뒤 이전 토큰 404 LINK_INVALID. 앱 로그 ERROR 0건, WARN 4건(보낸 405 · 404 · LINK_INVALID와 `PageNotFound`)에 토큰 없이 `/m/***`. 11개 항목 모두 기대대로

## Phase 2: PRD-0002 US 1 · US 2 · US 3 — home 화면 데이터

### Phase 2 구조

```mermaid
flowchart TB
    subgraph bff["bff 모듈"]
        HV["service/MemberHomeView<br/>트랜잭션 2: 읽기 전용 REPEATABLE READ<br/>Clock 한 번 → today · now"]
    end
    subgraph instructor["instructor 모듈"]
        IF["InstructorFacade.openRangeDays"]
    end
    subgraph schedule["schedule 모듈"]
        SF["ScheduleFacade (새)<br/>timetable(instructorId, today, now, days)"]
        TI["ScheduleTimetableInfo (새)<br/>날짜별 요약 · 수업"]
        SR["repository/SlotRepository<br/>범위 조회"]
    end
    subgraph entitlement["entitlement 모듈"]
        EF["EntitlementFacade<br/>cards(…, today) · datePeriods(…)"]
        PI["EntitlementCardInfo.Period (기존)<br/>날짜 → 주기 Map"]
        ER["repository<br/>주기 후보 조회"]
    end
    HV --> IF
    HV --> SF --> SR
    HV --> EF --> ER
```

### 2.1 회원 시간표 (ScheduleFacade)

- [x] RED: `[BE-0002 AC-12] 오픈 범위 7, 오늘 18:00 → 날짜 7개, 오늘 { openClassCount 1, remaining 3 }, 내일 만석 { 1, 0 }, 수업 없는 날 { 0, 0 }`, `휴강 · 시작한 수업은 세지 않음`, `open_range_days 14 → 14개`
- [x] RED: `[BE-0002 AC-13] 수업 = [오늘 10:00 started, 오늘 19:00, 내일 19:00 remaining 0], 어제 · 범위 밖 · 휴강 · 다른 강사 수업 없음`, `지금 = 19:00 정각이면 19:00 수업 started`, `date는 서울 날짜, startsAt +09:00`
- [x] GREEN: `ScheduleFacade.timetable(instructorId, today, now, days)` → `ScheduleTimetableInfo(List<Day>, List<Slot>)`. prd 3.1의 수업 쿼리(`class_slot_time_uidx` 범위), 날짜별 요약은 Java에서 시작 전 수업만 센다
- [x] REFACTOR: 범위 계산(`[오늘 0시, 오늘 + N일 0시)` 서울)을 슬롯 생성의 오픈 범위 계산과 맞춘다
- 정한 것: Facade 인자는 `days`(N)다. bff가 `InstructorFacade.openRangeDays`로 읽어 넘기고, schedule은 `setting`을 읽지 않는다. 오늘 · 지금도 bff가 한 번 읽어 넘긴다
- 정한 것: 날짜별 요약과 `started` 계산은 `schedule/model/Timetable`에 둔다. 범위는 `SlotService.timetable`이 `[오늘 0시, 오늘 + N일 0시)`(서울)로 만든다. 회차 생성(`generate_series(0, N - 1)`의 날짜)과 오픈 범위 검사(`[오늘, 오늘 + N일)`의 날짜)와 같은 경계다. 한쪽은 SQL이라 코드는 합치지 않았다
- 테스트: `ScheduleFacadeTests` 5개(날짜 7개 · 요약, 14일, 수업 목록과 범위 경계 · 휴강 · 다른 강사, 인덱스 없이 읽어도 시각순, 19:00 정각 started). 구현 전에는 Facade가 없어 컴파일되지 않았다. 전체 541개 통과
- 변이 12건(휴강 조건 · 강사 조건 제거, 시작 경계 `>` · 끝 경계 `<=`, 정렬 제거, 서울 시각 변환 제거, 남은 자리 = 정원, 시작한 수업도 셈, 날짜 하나 적게, 범위 시작을 지금으로, 범위 끝 하루 더, Facade가 remaining을 버림)을 모두 잡았다. 정렬 제거는 처음에 살았다. 작은 표에서 `class_slot_time_uidx`로 읽혀 정렬 없이도 시각순이었기 때문이라, 인덱스를 끈 트랜잭션에서 순서를 보는 테스트를 더했다

### 2.2 오늘을 받는 카드 · 날짜별 주기 (EntitlementFacade)

- [x] RED: `[BE-0002 AC-14] 주당 2회 · 주기 1 사용 1회 → 주기 1 날짜 remaining 1, 주기 2 날짜 remaining 2, 등록 종료일 뒤 날짜 없음`, `횟수권만 → 없음`, `같은 날짜에 주기 둘(잔여 0 · 끝 이른, 잔여 1 · 끝 늦음) → 잔여 1인 주기`, `다른 강사의 회원 → 없음`
- [x] RED: `[BE-0002 AC-10] cards(…, today)가 Clock이 아닌 넘긴 today로 상태 · 지금 주기를 계산한다`
- [x] GREEN: `EntitlementFacade.cards(instructorId, memberIds, today)`(기존 `CardReader` 오버로드를 연다), `EntitlementFacade.datePeriods(instructorId, memberId, today, days)` → 날짜별 `EntitlementDatePeriodInfo`. 후보는 prd 3.1의 주기 후보 쿼리, 날짜마다 고르기는 카드 순서와 같은 기준(잔여 1 이상 먼저, 끝 날짜 이른 순, 같으면 id 순)
- [x] REFACTOR: 고르기 기준을 `CardOrder`와 한 곳에서 정의할 수 있는지 본다
- 정한 것: 날짜별 결과는 `Map<LocalDate, EntitlementCardInfo.Period>`이고 덮는 주기가 없는 날짜는 키가 없다. 주기 모양이 카드의 `currentPeriod`와 같아 새 Info(`EntitlementDatePeriodInfo`)를 만들지 않았다
- 정한 것(REFACTOR): 날짜마다 고르는 기준을 따로 쓰지 않고 `CardOrder.NEXT_TO_DEDUCT`를 그대로 쓴다. 주기 후보 하나를 그 등록의 카드 한 장(`currentPeriod` = 그 주기)으로 읽고, 날짜마다 그 날짜를 오늘로 본 상태(`SubscriptionCard.asOf`)로 줄 세워 맨 앞을 고른다. 그래서 같은 끝 날짜면 주기 행 id가 아니라 등록 id 순이다(카드 순서와 같다)
- 정한 것: 후보 쿼리는 prd 3.1의 주기 후보 쿼리에 `subscription`을 붙여 카드 칸을 함께 읽는다(`CardRepository.findPeriods`). 범위 조건(`window_start < 끝`, `window_end >= 오늘`)은 읽는 행을 줄이는 조건이라 빼도 결과가 같다. 변이에서 뺐다
- 테스트: `EntitlementDatePeriodsTests` 7개(날짜별 주기 · 잔여와 등록 종료 뒤, 횟수권만, 잔여 있는 것끼리 끝 날짜, 잔여 0은 뒤, 오늘 기준 시작 전인 등록도 그날은 ACTIVE, 같으면 등록 id, 다른 회원 · 다른 강사), `EntitlementFacadeTests` +1(넘긴 오늘로 상태 · 지금 주기). 구현 전에는 메서드가 없어 컴파일되지 않았다. 전체 549개 통과
- 테스트에서 알게 된 것: 주 단위 월 정액은 주기 수가 4의 배수여야 하고(`subscription_four_week_multiple`), 횟수권과 월 정액 주기는 기간이 겹칠 수 없다(`entitlement_kind_no_overlap`). 테스트 데이터를 이 제약에 맞췄다
- 변이 11건(Facade가 넘긴 오늘을 버림, 주기 시작일 · 끝 날짜 당일 제외, 날짜마다 상태 다시 정하기 제거, `asOf`가 상태 유지, 맨 앞 대신 맨 뒤, 덮는지 거르기 제거, 날짜 하나 적게, 회원 조건 · 강사 조건 제거, 잔여를 최대 횟수로)을 모두 잡았다

### 2.3 home 조립 (MemberHomeView)

- [x] RED: `[BE-0002 AC-10] 횟수권 ACTIVE 잔여 3 · 잔여 0 · NOT_STARTED · 어제 끝난 EXPIRED → entitlements 3장, 강사 상세 cards에서 EXPIRED를 뺀 것과 같음`, `월 정액 등록 종료일 오늘 → 있음, 어제 → 없음`, `지금 주기 잔여 0 → 있음`
- [x] RED: `[BE-0002 AC-11] 수강권 없음 · 만료만 → entitlements [], days · classes 정상`, `ENDED 회원 → 카드 그대로`
- [x] RED: `[BE-0002 AC-14] days[].period = 그날의 주기, 없으면 null`
- [x] RED: `[BE-0002 AC-9] 다른 회원(이름 · 메모 · 수강권)과 taken > 0 수업이 있어도 응답에 다른 회원의 이름 · 메모 · 회원 id · 수강권 id, 예약자 명단 필드가 없음`
- [x] RED: `[BE-0002 AC-8] 트랜잭션 2 안에서 이름 · 오픈 범위 · 카드 · 주기 · 수업 SQL이 차례로 돌고 사이에 트랜잭션을 새로 열지 않는다`(0001 4.7처럼 `org.springframework.jdbc` DEBUG 로그로 확인), `읽을 때마다 1ms 가는 Clock이 23:59:59.999에서 출발 → 카드 상태 · days[0] · started · period가 모두 첫 읽기의 날짜`(TestClock에 읽을 때마다 가는 모드를 더한다)
- [x] RED: `[BE-0002 AC-5 · AC-7] 오픈 범위 설정 행이 없는 강사의 회원 → 500, 세 헤더 있음, ERROR 로그에 토큰 없음`
- [x] GREEN: `MemberHomeView`가 트랜잭션 2에서 Clock을 한 번 읽어 Facade들에 넘기고, 만료 카드를 빼고, 날짜로 주기를 짝짓는다. bff `model` · `dto`로 옮긴다(Info는 service만, dto는 controller만)
- [x] REFACTOR: 카드 변환을 강사 회원 상세와 같은 코드로(`bff/model/Card`, `dto/CardResponse`)
- 정한 것: 시계는 트랜잭션 2 안의 `read` 첫 줄에서 한 번 읽는다(링크 기록 커밋 뒤). 오늘 · 지금을 카드(`cards(…, today)`) · 날짜별 주기 · 시간표에 넘긴다. 오픈 범위 일수는 `InstructorFacade.openRangeDays`로 읽어 날짜별 주기와 시간표에 같이 넘긴다
- 정한 것: `TransactionTemplate`에 이름(`…MemberHomeView.home`)을 붙여 트랜잭션 로그에서 찾을 수 있게 했다. `@Transactional` 메서드의 로그 이름과 같은 모양이다
- 정한 것: 쿼리 수는 SQL 주석으로 세지 않는다. 회원 1명이라 이름 · 오픈 범위 · 카드 · 주기 · 수업이 한 번씩이고, 트랜잭션 테스트가 다섯 SQL이 한 트랜잭션 안에 있는지 본다
- 정한 것: ENDED 회원도 카드를 그대로 준다(Q42 기본값). 설정 행이 없는 강사는 `IllegalStateException` → 500 INTERNAL_ERROR이고 링크 기록은 이미 커밋돼 있다
- REFACTOR: 카드 변환(`EntitlementCardInfo` → `bff/model/Card`)을 `bff/service/Cards`로 옮겨 강사 회원 목록 · 상세와 회원 화면이 같이 쓴다. 이 커밋만으로 전체 549개 통과
- 테스트: `MemberHomeApiTests` 10개(카드 = 강사 상세에서 만료 뺀 것, 월 정액 종료일 오늘 · 어제, 수강권 없음 · 만료만 · ENDED, 날짜 칩 · 수업, 날짜별 주기, 횟수권만이면 주기 null, 다른 회원 정보 · 예약자 명단 없음, 시계 한 번, 한 트랜잭션, 500의 헤더 · 로그). `TestClock`에 읽을 때마다 가는 모드(`tickOnEachRead`)를 더했다. 구현 전에는 9개가 실패했다(다른 회원 정보 검사는 빈 응답이라 통과). 전체 559개 통과
- 변이 11건(만료 카드 빼기 제거, 카드 · 주기 · 시간표 오늘 · 시간표 지금이 시계를 다시 읽음, 날짜에 주기 짝짓기 제거, 읽기 트랜잭션 제거, READ COMMITTED, 읽기 전용 끔, 오픈 범위 고정 14, 만료 대신 시작 전 빼기)을 모두 잡았다. 시계를 다시 읽는 변이 4개는 23:59:59.999에서 출발해 읽을 때마다 1ms 가는 시계로 잡았다
- 리뷰 반영(독립 리뷰어, 버그 0건 · 테스트 빈틈 2건 · 잠재 위험 1건): 하루에 시작 전 수업이 둘 이상인 데이터가 없어 날짜 칩의 합을 최댓값으로 바꿔도 통과했다 → 오늘 시작 전 수업 둘(19:00 · 21:00)로 { 2, 9 } 확인. API 테스트가 오픈 범위 14일만 써 설정을 읽고도 14를 넘기는 코드가 통과했다 → 7일 설정 테스트(날짜 칩 · 수업 · 날짜별 주기). 읽기 트랜잭션이 기본 전파(REQUIRED)라 나중에 트랜잭션 안에서 부르면 읽기 전용 · REPEATABLE READ가 무시된다 → `PROPAGATION_REQUIRES_NEW`와 그 테스트. 변이 4건(합 → 최댓값, 수 → 있으면 1, 설정을 읽고도 14, 바깥 트랜잭션 참여)을 모두 잡았다. `MemberHomeApiTests` 12개, 전체 561개 통과


### 2.4 doc-sync

- [x] REFACTOR: 회원 `POLICY.md`(회원 화면 · 링크 열기) · `data-model.md`(링크 확인 쿼리), 시간표 `POLICY.md` · `data-model.md`(회원 시간표), 수강권 `POLICY.md`(날짜별 주기 · 회원 화면 카드), `overview.md`(회원 API 요청 흐름), prd의 구현과 어긋난 설명, `feature.yaml` · SUMMARY · 도메인 POLICY 진행 표 상태
- 고친 것: 회원 `POLICY.md`(회원 화면 절) · `data-model.md`(설계 때의 쿼리를 링크 확인 · 기록 UPDATE로), 시간표 `POLICY.md`(회원 시간표 절) · `data-model.md`(회원 시간표 쿼리, `class_slot_time_uidx` 쓰는 곳), 수강권 `POLICY.md`(회원 화면 카드, 날짜별 주기 절) · `data-model.md`(오늘을 받는 카드, 날짜별 주기 쿼리), `overview.md`(bff가 조립하는 모듈, 인증 흐름 그림에 헤더 필터 · CORS, 열린 경로 `/m/**`, CORS 설정값, 로그 마스킹), prd 3.1 주기 후보 쿼리(`subscription` JOIN) · 3.3 모듈 트리(구현의 클래스 이름), plan 2.2 그림. 상태는 `feature.yaml` · SUMMARY · 도메인 POLICY 표 모두 in-progress. done은 Phase 2 끝난 뒤 확인(CI 포함)을 마치고 바꾼다

## Phase 2 끝난 뒤 확인

- [x] `./gradlew test` 전체 통과(559개), `ModularityTests` · `ArchitectureTests` 통과. 2-a ~ 2-c 코드 커밋마다 전체 테스트를 따로 돌려 모두 통과(541 · 549 · 549(refactor) · 559)
- [x] CI 통과 — 2026-12-01. CI(#62)를 main에 먼저 머지하고, #63 ~ #73을 차례로 main 대상으로 바꿔 각각 CI(`test`)가 통과한 뒤 squash merge했다. 이때 main에 branch protection(CI 통과 필수, 관리자 포함)을 걸었다
- [x] local에서 횟수권 · 월 정액 회원 각각 home을 열어 강사 화면 데이터 · DB와 대조 — 2026-12-01(화) 09:52. 점검용 강사 · 세션은 DB에 직접 넣고, 회원 · 반복 규칙(매일 07:00 정원 8, 20:00 정원 5) · 수강권 · 잔여 수정은 API로 만들었다. 예약 수(내일 20:00에 3명) · 휴강(모레 07:00) · 만료 횟수권은 DB에 직접 넣었다. 끝난 뒤 모두 지웠다
  - 두 회원 모두 200, 세 헤더, `Set-Cookie` 없음, `member`는 이름만
  - 카드 = 강사 상세 카드에서 EXPIRED를 뺀 것(횟수권 회원은 상세 2장 → 화면 1장)
  - 날짜 칩 14개(오픈 범위 기본값), 첫 칸 오늘, 날마다 수업 수 · 남은 자리 합이 DB에서 계산한 값과 같음(오늘 07:00은 시작해 빠짐, 내일 20:00은 2, 모레 07:00 휴강은 빠짐)
  - classes = 범위의 휴강 아닌 수업을 시각순으로, started는 지금과 비교한 값. 시작 전 수업은 강사 슬롯 목록의 휴강 아닌 수업과 같음
  - 월 정액 회원: 날짜마다 period = 그 날짜를 덮는 주기 행, 1회 쓴 지금 주기는 remaining 1이고 카드 `currentPeriod`와 같음. 범위 안에서 끝나는 월 정액(12-08 종료)은 종료 뒤 6일이 null, 그 전은 모두 주기가 있음. 횟수권 회원은 모든 날짜 null
  - 앱 로그 ERROR 0건, 두 토큰 문자열 0건
