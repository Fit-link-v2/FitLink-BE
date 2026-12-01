# 수강권 도메인 데이터 모델

도메인 사이 관계는 [컨텍스트 맵](../../architecture/context-map.md). 다른 도메인 테이블은 이름과 id만 그렸다.

## ERD

```mermaid
erDiagram
    MEMBER ||--o{ ENTITLEMENT : "수강권 보유"
    MEMBER ||--o{ SUBSCRIPTION : "월 정액 등록"
    SUBSCRIPTION ||--o{ ENTITLEMENT : "주기마다 생성"
    ENTITLEMENT ||--o{ ENTITLEMENT_ADJUSTMENT : "수기 보정"
    ENTITLEMENT {
        bigint id PK
        bigint member_id FK
        text kind "PASS SUBSCRIPTION"
        date window_start
        date window_end
        int max_count
        int used_count
        bigint source_id FK "월 정액이면 subscription"
    }
    SUBSCRIPTION {
        bigint id PK
        bigint member_id FK
        text period_unit "WEEK FOUR_WEEKS"
        int count_per_period
        date starts_on "강사 지정"
        int period_count "주기 수"
        date ends_on
    }
    ENTITLEMENT_ADJUSTMENT {
        bigint id PK
        bigint entitlement_id FK
        int before_used
        int after_used
        text reason
        timestamptz created_at
    }
    MEMBER {
        bigint id PK "다른 도메인"
    }
```

쓰기 흐름(등록 · 주기별 생성 · 잔여 수정)은 [쓰기 경로](write-paths.md)에 있다.

## 테이블

> 변경 이력: [0001](../instructor/0001-instructor-setup/prd.md) Phase 4 — `entitlement` · `subscription` 도입, 등록 · 주기 생성 · 카드 · 잔여 수정
> [0002](../membership/0002-member-view/prd.md) — 오늘을 받는 카드 조회, 날짜별 주기

| 테이블 | 도입 기능 |
|---|---|
| `entitlement` | 0001 |
| `entitlement_adjustment` | 0003 |
| `subscription` | 0001 |

횟수권과 월 정액의 차이는 컬럼이 아니라 행의 수명이다. 횟수권은 등록 1건이 `entitlement` 1행이고 window가 유효 기간 전체다. 월 정액은 `subscription` 1행이 등록이고, 주기마다 `entitlement` 행이 생겨 window가 그 주기다(`source_id`가 등록을 가리킨다). 그래서 예약 · 차감 쿼리는 두 종류에서 같다.

## 주의할 쿼리

### 수강권 window 비교

`entitlement.window_start/end`는 `date`인데 `class_slot.starts_at`은 `timestamptz`다. 그냥 비교하면 DB 세션 타임존에 따라 자정 근처 수업의 판정이 흔들린다.

```sql
-- 세션 타임존에 기대지 않고 명시적으로 변환한다
(c.starts_at AT TIME ZONE 'Asia/Seoul')::date
  BETWEEN e.window_start AND e.window_end
```

### 카드 조회

회원 목록 · 상세의 카드는 회원 수와 상관없이 쿼리 한 번으로 읽는다. 횟수권 행과 월 정액 등록을 `UNION ALL`로 합치고, 월 정액에는 오늘을 덮는 주기 행을 붙인다. 주기는 겹치지 않으므로 많아야 한 행이다.

```sql
/* member cards */
SELECT e.member_id, 'PASS' AS kind, e.id, e.window_start, e.window_end, e.max_count, e.max_count - e.used_count, ...
  FROM entitlement e JOIN member m ON m.id = e.member_id
 WHERE e.kind = 'PASS' AND m.instructor_id = $me AND e.member_id IN ($member_ids)
UNION ALL
SELECT s.member_id, 'SUBSCRIPTION', s.id, s.starts_on, s.ends_on, ..., p.id, p.window_start, p.window_end, ...
  FROM subscription s JOIN member m ON m.id = s.member_id
  LEFT JOIN entitlement p ON p.source_id = s.id AND p.window_start <= $today AND $today <= p.window_end
 WHERE m.instructor_id = $me AND s.member_id IN ($member_ids)
```

- 두 갈래 모두에 강사 소유 조건을 건다. 다른 강사의 회원 id가 섞여 와도 그 회원의 카드는 없다
- 상태 · 순서는 애플리케이션이 오늘 기준으로 계산한다(수강권 [정책](POLICY.md)의 카드 절)
- 맨 앞 주석은 "쿼리 한 번"을 테스트가 SQL 로그에서 세는 표시다
- 회원 목록 · 상세는 회원과 카드를 읽기 전용 REPEATABLE READ 트랜잭션 하나에서 읽는다. 그 사이에 등록 · 차감이 끼어도 같은 시점을 본다
- 회원 화면은 요청에서 읽은 오늘을 `$today`로 넘긴다(`cards(…, today)`). 다른 화면 데이터와 날짜 기준을 맞추기 위해서다

### 날짜별 주기

회원 화면의 날짜 칩마다 그 날짜를 덮는 월 정액 주기(`CardRepository.findPeriods`). 범위의 주기 후보를 한 번에 읽고 날짜마다 고르는 것은 Java다.

```sql
SELECT s.id, s.period_unit, s.count_per_period, s.starts_on, s.ends_on,
       e.id AS period_id, e.window_start, e.window_end, e.max_count, e.max_count - e.used_count AS period_remaining
  FROM entitlement e
  JOIN subscription s ON s.id = e.source_id
  JOIN member m ON m.id = e.member_id
 WHERE e.member_id = $member AND m.instructor_id = $me AND e.kind = 'SUBSCRIPTION'
   AND e.window_start < $range_end AND e.window_end >= $today
```

- 한 등록의 주기끼리는 겹치지 않지만, 같은 종류끼리는 기간이 겹칠 수 있어(`entitlement_kind_no_overlap`은 다른 종류만 막는다) 등록이 여럿이면 한 날짜에 후보가 여럿이다
- 후보 하나를 그 등록의 카드 한 장(지금 주기 = 그 후보)으로 읽고, 날짜마다 그 날짜를 오늘로 본 상태로 바꿔 카드 순서(`CardOrder`)의 맨 앞을 고른다. 고르는 기준을 따로 두지 않는다
- 범위 조건은 읽는 행을 줄이는 조건이다. 결과는 Java의 "그 날짜를 덮는가"가 정한다

### 잔여 수정

바꾼 뒤의 값이 아니라 바꿀 양을 받아 조건부 UPDATE 한 번으로 바꾼다([쓰기 경로](write-paths.md) 3). 범위 비교는 `used_count - CAST($delta AS bigint)`로 한다. `$delta`가 int 끝값이어도 넘치지 않는다.

## 제약

| 제약 | 지키는 것 |
|---|---|
| `entitlement` CHECK `kind` PASS · SUBSCRIPTION, `max_count` 1 ~ 999, `entitlement_window_order` | 종류 · 최대 횟수 상한 · 시작일 ≤ 종료일. 애플리케이션이 먼저 400으로 거른다 |
| `entitlement_used_range` | 사용 횟수는 0 ~ `max_count`. 잔여 수정의 조건부 UPDATE가 먼저 거르고 422로 답한다 |
| `entitlement_source_shape` | 월 정액 주기 행은 반드시 `source_id`가 있고, 횟수권 행은 없다 |
| `entitlement_period_uidx` (`source_id`, `window_start`) `WHERE source_id IS NOT NULL` | 같은 등록의 같은 주기는 한 번만. 주기 생성의 `ON CONFLICT DO NOTHING` 대상 |
| `entitlement_kind_no_overlap` EXCLUDE (`member_id` =, `kind` <>, window &&) | 한 회원의 다른 종류 행끼리 기간이 겹치지 않는다. 만들지 않은 주기는 보지 못하므로 등록 때 애플리케이션이 먼저 검사하고, 그래도 걸리면 422 ENTITLEMENT_PERIOD_OVERLAP |
| `subscription` CHECK `period_unit` WEEK · FOUR_WEEKS, `count_per_period` 1 ~ 99, `period_count` > 0, `subscription_range_order` | 월 정액 입력. 애플리케이션이 먼저 400으로 거른다 |
| `subscription_four_week_multiple` · `subscription_end` · `subscription_max_length` | 등록 기간은 4주 단위 · 최대 48주이고 종료일은 마지막 주기의 마지막 날 |
| `entitlement_pick_idx` (`member_id`, `window_end`) · `subscription_member_idx` | 회원별 수강권 · 월 정액 조회 |

