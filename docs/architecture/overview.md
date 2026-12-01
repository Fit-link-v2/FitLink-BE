# 아키텍처 개요

BE가 어떻게 생겼는지 한 장으로 본다. 각 항목의 이유는 링크한 설계 결정에 있다.

## 시스템 구성

```mermaid
flowchart LR
    browser["브라우저<br/>강사 · 회원"]
    fe["FE 호스팅<br/>app.{도메인}<br/>정적 파일"]
    kakao["카카오<br/>로그인 · 토큰 · 사용자 정보"]
    s3["서버 밖 저장소<br/>pg_dump 백업"]

    subgraph lightsail["AWS Lightsail 1대 · Docker Compose"]
        caddy["Caddy<br/>api.{도메인}<br/>HTTPS 종료"]
        app["Spring Boot<br/>모듈러 모놀리스"]
        db[("PostgreSQL")]
    end

    browser -->|"HTML · JS"| fe
    browser -->|"API · 세션 쿠키"| caddy
    caddy --> app
    app --> db
    app -->|"인가 코드 → 토큰"| kakao
    db -.->|"하루 여러 번"| s3
```

- 브라우저가 `api.`를 직접 호출한다. FE 호스팅은 요청을 중계하지 않는다([DEC-0008](https://github.com/Fit-link-v2/Fit-link-PRD/blob/main/decisions/0008-react-spa-backend-cookie.md))
- 호스팅 · 백업 · 환경은 [BE-ADR-0015](../decisions/0015-hosting-lightsail.md)

## 모듈

배포 단위는 하나이고, 안에서 도메인 6개를 최상위 패키지로 나눈다([BE-ADR-0011](../decisions/0011-modular-monolith.md)). 패키지 이름은 `docs/spec`의 도메인 폴더 이름과 같다. 로그인 · 세션은 도메인이 아닌 `auth` 모듈에 둔다([BE-ADR-0016](../decisions/0016-auth-module.md)). 여러 도메인의 데이터를 한 응답에 모으는 조회 API는 맨 위의 `bff` 모듈에 둔다([BE-ADR-0020](../decisions/0020-bff-module.md)).

| 모듈 | 테이블 | 의존하는 모듈 |
|---|---|---|
| instructor | instructor · setting | 없음 |
| auth | auth_session | instructor |
| schedule | recurrence · class_slot | instructor |
| membership | member · member_link | instructor |
| entitlement | entitlement · subscription · entitlement_adjustment | membership · instructor(오픈 범위 늘림 이벤트 · 설정 읽기) |
| booking | booking · waitlist | membership · schedule · entitlement |
| analytics | event_log | membership · schedule |
| bff | 없음 | 조립하는 도메인의 Facade(회원 목록 · 상세는 membership · entitlement, 회원 화면은 membership · instructor · entitlement · schedule). 아무 모듈도 bff를 부르지 않는다 |

의존 방향은 [컨텍스트 맵](context-map.md)의 외래 키 방향과 같다(`auth` · `bff`는 테이블 관계가 아니라 쓰는 쪽에서 아래로 향한다). 순환을 만들지 않고, Spring Modulith 검증 테스트가 빌드마다 확인한다.

### 모듈 안의 구조

```
{모듈}/
  {모듈}Facade        다른 모듈이 부르는 유일한 창구(모듈 루트). Info로 바꾸는 계산 말고는 로직 없이 service에 넘긴다
  {모듈}...Command    Facade가 받는 값 / {모듈}...Info  Facade가 돌려주는 값
  {모듈}...Event      다른 모듈에 알리는 이벤트(모듈 루트)
  controller/         HTTP 요청 · 응답
  dto/                HTTP 요청 · 응답 record. controller만 쓴다
  service/            유스케이스. 트랜잭션 경계
  model/              도메인 값(record · enum)
  repository/         SQL
  exception/          모듈의 에러 코드 enum · DB 제약 이름 대응표
  client/ security/ config/   외부 API 호출 · Security 설정과 필터 · 설정값(필요한 모듈만)
```

- 모듈 안의 호출은 `controller → service → repository` 한 방향이다
- 다른 모듈은 상대 모듈 루트의 `{모듈}Facade`만 부른다. `model`은 내보내지 않고 `Info`로 바꿔 준다
- 같은 URL이라도 쓰기는 도메인 모듈, 여러 도메인을 모으는 읽기는 `bff`에 둔다. `bff`는 Facade의 Info를 짝짓기만 하고 SQL · 규칙을 갖지 않는다([BE-ADR-0020](../decisions/0020-bff-module.md)). `bff` 안은 `controller · dto · service · model`이다. 레이어 규칙상 dto는 controller만, 모듈 루트(Info)는 service만 접근하므로 service가 받은 Info를 `bff`의 model로 바꿔 controller에 넘긴다
- 의존 방향을 거슬러 알려야 할 때(예: `instructor`가 범위를 늘렸음을 `schedule`에)는 발행 모듈 루트의 `{모듈}…Event`를 발행하고, 받는 모듈의 `service`가 같은 트랜잭션의 동기 리스너로 받는다([BE-ADR-0019](../decisions/0019-module-events.md))
- 쓰기는 Transaction Script다. 서비스 메서드 하나가 트랜잭션 하나이고, 규칙은 SQL 조건과 DB 제약에 둔다. 전술적 DDD(Entity · Aggregate)는 쓰지 않는다
- SQL은 `repository`에만 두고, Repository는 `record`를 주고받는다([BE-ADR-0012](../decisions/0012-jdbc-client.md))
- 모듈 사이 경계는 Spring Modulith 테스트(`ModularityTests`)가, 모듈 안 방향과 모듈 루트 이름 규칙은 ArchUnit 테스트(`ArchitectureTests`)가 빌드마다 확인한다([BE-ADR-0017](../decisions/0017-package-structure.md))

여러 모듈이 같이 쓰고 도메인 규칙이 없는 코드(시계 설정, 에러 응답 모양과 공통 에러 처리, 로그의 회원 링크 토큰 가리기)는 최상위 `common` 모듈에 둔다. `common`은 다른 모듈을 부르지 않는다.

### 에러 처리

```mermaid
flowchart LR
    svc["service<br/>throw FitlinkException(에러 코드)"] --> h["common.exception.GlobalErrorHandler"]
    db["DB 제약 위반"] -->|"제약 이름"| map["모듈의 ConstraintErrors"] --> h
    mvc["Spring MVC 예외<br/>검증 실패 · 405 · 415"] --> h
    etc["그 밖의 예외"] -->|"500 INTERNAL_ERROR"| h
    h --> res["{ code, message, ...details }"]
    filter["필터 401 · 403"] -->|"ErrorResponseWriter"| res
```

- 예외는 `FitlinkException` 하나이고, 사유는 모듈의 `{모듈}ErrorCode` enum으로 구분한다. 응답 code는 enum 상수 이름이다([BE-ADR-0018](../decisions/0018-error-handling.md))
- 처리기는 `common`에 하나만 두고 모든 컨트롤러에 적용한다. Spring MVC 예외는 원래 상태 코드를 지키고 본문만 같은 모양으로 바꾼다
- 4xx는 warn, 5xx는 error 로그. 500 응답에는 원인을 담지 않는다

### 정해진 시각에 도는 작업 · 모듈 이벤트

```mermaid
flowchart LR
    cron["매일 0시 서울<br/>@Scheduled"] --> jobs["schedule.service.SlotJobs"]
    ready["앱 시작<br/>ApplicationReadyEvent"] --> jobs
    jobs -->|"모든 강사"| gen["SlotGeneration<br/>회차 생성 SQL"]
    patch["PATCH /instructor/settings"] --> sts["instructor.service.SettingService"]
    sts -. "InstructorOpenRangeExtendedEvent<br/>늘렸을 때만 · 같은 트랜잭션" .-> ol["schedule.service.OpenRangeListener"]
    ol -->|"그 강사"| gen
    cron --> clean["auth.service.SessionCleanupJob<br/>만료 세션 삭제"]
    cron --> pjobs["entitlement.service.PeriodJobs"]
    ready --> pjobs
    pjobs -->|"끝나지 않은 월 정액마다<br/>새 트랜잭션"| pgen["PeriodGeneration<br/>주기 생성 SQL"]
    sts -. "같은 이벤트" .-> pol["entitlement.service.PeriodOpenRangeListener"]
    pol -->|"그 강사의 끝나지 않은<br/>월 정액마다 savepoint"| pgen
```

- 작업은 앱 안의 Spring `@Scheduled`로 돈다. 서버가 1대라([BE-ADR-0015](../decisions/0015-hosting-lightsail.md)) 중복 실행 잠금은 두지 않는다. 회차 생성은 `ON CONFLICT DO NOTHING` · 같은 시각 검사로 두 번 돌아도 결과가 같다([시간표 데이터 모델](../spec/schedule/data-model.md))
- `@EnableScheduling`은 `FitlinkApplication` 안의 설정에 있고 `fitlink.scheduling.enabled=false`로 끈다. 통합 테스트는 끄고 작업 메서드를 직접 부른다. 앱 시작 생성은 이 설정과 상관없이 돈다
- 작업이 실패하면 error 로그만 남긴다. 회차 생성은 매번 범위 전체를 다시 보므로 다음 실행이 채운다
- 월 정액 주기 생성은 월 정액마다 따로 되돌린다. 자정 · 앱 시작은 건마다 새 트랜잭션, 오픈 범위 변경은 그 요청의 트랜잭션 안에서 건마다 savepoint다. 한 건이 실패해도 다른 월 정액 · 오픈 범위 변경 · 회차는 저장되고, 실패한 건은 다음 자정이 채운다([수강권 쓰기 경로](../spec/entitlement/write-paths.md) 2)
- 같은 이벤트를 받는 두 리스너는 실패를 다르게 다룬다. 회차 생성이 실패하면 예외가 올라가 오픈 범위 변경도 되돌아가고, 주기 생성의 건별 실패는 되돌리지 않는다. 회차 작업과 주기 작업은 서로 다른 테이블에 쓰므로 순서를 맞추지 않는다

### 인증 흐름

```mermaid
flowchart LR
    req["요청<br/>SESSION 쿠키"] --> chain["Security 필터 체인<br/>auth.security.SecurityConfig"]
    chain --> mh["회원 API 헤더 필터<br/>/m/** 에 no-store · no-referrer · noindex"]
    mh --> cors["CORS<br/>허용 출처 하나, 다른 출처 403<br/>사전 확인은 여기서 답함"]
    cors --> filter["세션 확인 필터<br/>auth.security.SessionAuthenticationFilter"]
    filter -->|"유효: 만료 14일 연장<br/>쿠키 다시 발급"| ctx["SecurityContext<br/>강사 id"]
    filter -->|"없음 · 만료 · 로그아웃<br/>/m/** 는 세션을 읽지 않음"| anon["익명"]
    ctx --> csrf["X-CSRF 헤더 검사<br/>GET · HEAD · OPTIONS 제외"]
    anon -->|"인증 필요 경로"| e401["401 UNAUTHENTICATED"]
    anon -->|"열린 경로"| csrf
    csrf --> ctrl["Controller<br/>@AuthenticationPrincipal Long"]
```

- Security 설정과 세션 확인 필터는 둘 다 `auth` 모듈의 `security`에 있다. 세션 확인 필터는 익명 인증 필터 앞에 끼운다([BE-ADR-0016](../decisions/0016-auth-module.md), [BE-ADR-0017](../decisions/0017-package-structure.md))
- 도메인 모듈은 `auth`를 부르지 않는다. 필터가 SecurityContext에 남긴 강사 id를 Controller 인자로 받는다
- 열린 경로는 `/actuator/health`, `GET /auth/kakao`, `GET /auth/kakao/callback`, `POST /auth/logout`과 회원 API `/m/**`뿐이다. 회원 API는 경로의 링크 토큰이 인증 수단이라 세션 확인 필터가 돌지 않는다(`auth.security.MemberApi`)
- 회원 API 헤더 필터는 CORS보다 앞에서 요청을 넘기기 전에 헤더를 붙인다. 예외 응답과 CORS 거절에도 남는다
- CORS 허용 출처는 `fitlink.auth.cors.allowed-origin` 하나다. 기본값이 없어 dev · 운영은 환경변수 `FITLINK_AUTH_CORS_ALLOWED_ORIGIN`이 있어야 앱이 뜨고, `application-local.yml`만 `http://localhost:5173`을 둔다. 허용 메서드는 GET · POST · PATCH, 헤더는 `Content-Type` · `X-CSRF`, credentials 허용이다. 허용 출처가 X-CSRF 헤더 방어의 조건이라 넓히지 않는다
- 회원 API 주소의 링크 토큰은 `logback-spring.xml`이 메시지 · 예외 출력 단계에서 `/m/***`로 가린다(`common.config.LinkTokenMask`). 로그 수준과 상관없다. 파일 · 구조화 로그를 켜면 같은 변환기를 붙인다
- 요청 주소 · 컨트롤러 인자 · 카카오로 보내는 form · 요청 원문을 찍는 Spring · Tomcat logger는 `application.yml`에서 INFO로 고정한다. 알려진 logger만 막는 목록이므로 운영에서 root나 프레임워크 패키지 전체를 DEBUG로 내리지 않고, `spring.mvc.log-request-details`를 켜지 않는다

## 기술 스택

| 항목 | 선택 | 결정 |
|---|---|---|
| 언어 · 프레임워크 | Java 최신 LTS, Spring Boot 최신 GA, Spring MVC | [BE-ADR-0013](../decisions/0013-stack-and-testing.md) |
| 모듈 경계 검사 | Spring Modulith | [BE-ADR-0011](../decisions/0011-modular-monolith.md) |
| 데이터 접근 | `JdbcClient`, SQL 직접 작성 | [BE-ADR-0012](../decisions/0012-jdbc-client.md) |
| 스키마 | Flyway | [BE-ADR-0013](../decisions/0013-stack-and-testing.md) |
| DB | PostgreSQL. `btree_gist` 확장 | [BE-ADR-0009](../decisions/0009-entitlement-kind-exclusion.md) |
| 로그인 | 카카오 직접 구현(OAuth2 Client 미사용) | [BE-ADR-0014](../decisions/0014-kakao-login-direct.md) |
| 세션 | 직접 만든 `auth_session`, 세션 ID 해시 저장. `auth` 모듈 | [BE-ADR-0008](../decisions/0008-session-store.md) · [BE-ADR-0016](../decisions/0016-auth-module.md) |
| 테스트 | JUnit 5 · AssertJ · Testcontainers(PostgreSQL) · MockMvc, `Clock` 주입 | [BE-ADR-0013](../decisions/0013-stack-and-testing.md) |
| 데이터 클래스 | Java `record`. Lombok 미사용 | [BE-ADR-0013](../decisions/0013-stack-and-testing.md) |
| 호스팅 | AWS Lightsail 1대, Docker Compose(Caddy · Spring · PostgreSQL) | [BE-ADR-0015](../decisions/0015-hosting-lightsail.md) |

## 환경

| 환경 | 주소 | DB |
|---|---|---|
| local | `localhost` | Docker Compose. 언제든 초기화 |
| dev | `api-dev.{도메인}` · `app-dev.{도메인}` | FE 연동용. 1차 배포 전까지 초기화할 수 있다 |
| prod | `api.{도메인}` · `app.{도메인}` | 초기화하지 않는다 |

local 프로필은 쿠키 이름에 `__Host-Http-` 접두사를 쓰지 않는다([BE-ADR-0014](../decisions/0014-kakao-login-direct.md)).

## 설계 문서의 위치

| 구분 | 상세 |
|---|---|
| 목적 | PRD 1~5의 User Story · 인수 조건에서 물리 테이블을 도출한다. 백엔드 구현의 출발점 |
| 입력 | PRD 0(상위 개념), PRD 1~5 본문과 각 하위 페이지의 US · AC |
| 제품 형태 | **개인 강사 단위 SaaS.** 강사가 카카오 계정으로 각자 가입해 각자의 회원 · 시간표 · 설정만 본다. 한 사업장에서 여러 강사가 회원을 공유하는 것은 범위 밖. 첫 검증은 강사 5명 중 3명 |
| 출력 | 도메인별 ERD, 테이블 13개 DDL(기능별 개발 PRD), AC 대 제약 매핑표, 쓰기 경로(예약 · 수강권), 설계 결정(BE-ADR), 열린 질문 |
| DB | PostgreSQL. `timestamptz`, 부분 인덱스(partial index), 조건부 UPDATE를 전제로 한다 |
| 상태 | 아키텍처 · 스택 · 호스팅 결정 완료(BE-ADR-0011 ~ 0015). 각 기능은 recatch-tdd prd 단계 전 |

물리 설계의 원본은 이 레포다. PRD 1의 `6. 데이터`는 테이블 목록과 이 레포 링크만 둔다.
