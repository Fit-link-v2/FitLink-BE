# 수강권 도메인 쓰기 경로

> 쓰기 흐름의 **현재 전체 모습**. 기능 PRD는 자기 변경분만 적고 여기로 링크한다. 기능이 머지될 때 doc-sync에서 이 문서를 고치고 변경 이력에 한 줄 추가한다.

## 1. 수강권 등록

> 변경 이력: [0001](../instructor/0001-instructor-setup/prd.md) Phase 4 — 횟수권 · 월 정액 등록, 종류 겹침 검사, 응답 카드 재조회

횟수권이든 월 정액이든 등록은 한 트랜잭션이고, 시작할 때 그 회원 행을 잠근다.

```sql
BEGIN;

-- 같은 회원의 수강권 등록을 한 줄로 세운다.
SELECT status FROM member WHERE id = $member_id AND instructor_id = $me FOR NO KEY UPDATE;
-- 0행이면 남의 회원이거나 없는 회원. 롤백
-- ENDED면 거부(MEMBER_ENDED). 다시 활성화한 뒤 등록한다. 롤백
```

`FOR NO KEY UPDATE`로 충분하다. 겹침 검사끼리만 한 줄로 세우면 되고, 회원 행의 키를 바꾸는 것이 아니기 때문이다. `FOR UPDATE`는 `FOR KEY SHARE` 잠금과도 충돌한다(PostgreSQL 문서 "Explicit Locking"의 행 잠금 충돌 표).

잠그는 이유는 종류 겹침 검사 때문이다. 강사가 두 탭에서 같은 회원에게 횟수권과 월 정액을 동시에 등록하면, 두 검사가 서로의 행을 보지 못한 채 둘 다 통과할 수 있다. 회원 행을 먼저 잠그면 두 번째 등록은 첫 번째가 끝날 때까지 기다린 뒤 검사한다.

### 1.1 횟수권

```sql
-- 다른 종류(월 정액)를 등록 기간 전체로 본다. 아직 만들어지지 않은 주기까지 포함한다
SELECT max(ends_on) FILTER (WHERE ends_on >= $today)                                         AS active_until,
       coalesce(bool_or(daterange(starts_on, ends_on, '[]') && daterange($window_start, $window_end, '[]')), false) AS overlaps
  FROM subscription
 WHERE member_id = $member_id;
-- active_until이 있으면 만료되지 않은 다른 종류가 있다: ENTITLEMENT_OTHER_KIND_ACTIVE, availableFrom = active_until + 1일 (PRD 1 AC 3.2.15)
-- 아니고 overlaps면 다른 종류와 기간이 겹친다: ENTITLEMENT_PERIOD_OVERLAP (PRD 1 AC 3.2.10). 어느 쪽이든 롤백

INSERT INTO entitlement (member_id, kind, window_start, window_end, max_count)
VALUES ($member_id, 'PASS', $window_start, $window_end, $max_count);

COMMIT;
```

같은 종류(횟수권)끼리는 검사하지 않는다. 겹쳐도 된다(AC 3.2.11). 만료는 종료일이 오늘 이전인 것이고, 종료일 당일 · 잔여 0 · 시작 전은 만료가 아니다. 만료되지 않은 다른 종류가 있으면 기간이 겹치든 아니든 OTHER_KIND_ACTIVE가 먼저다.

### 1.2 월 정액

```sql
-- 다른 종류(횟수권)를 본다. 판정은 1.1과 같다
SELECT max(window_end) FILTER (WHERE window_end >= $today)                                    AS active_until,
       coalesce(bool_or(daterange(window_start, window_end, '[]') && daterange($starts_on, $ends_on, '[]')), false) AS overlaps
  FROM entitlement
 WHERE member_id = $member_id AND kind = 'PASS';

INSERT INTO subscription (member_id, period_unit, count_per_period, starts_on, period_count, ends_on)
VALUES ($member_id, $period_unit, $count_per_period, $starts_on, $period_count, $ends_on)
RETURNING id;

-- 이어서 2의 생성 쿼리를 이 subscription 하나에 대해 돈다. 오픈 범위 안의 주기가 바로 생긴다

COMMIT;
```

`$period_count` · `$ends_on`은 애플리케이션이 요청의 `weeks`(등록 기간, 4의 배수)로 계산한다. `period_count`는 `WEEK`면 `weeks`, `FOUR_WEEKS`면 `weeks / 4`이고, `ends_on`은 `starts_on + 7 × weeks - 1일`이다(주기 길이 `WEEK` 7일 · `FOUR_WEEKS` 28일, [DEC-0011](https://github.com/Fit-link-v2/Fit-link-PRD/blob/main/decisions/0011-entitlement-rules-four-week-and-sequential-kinds.md)). DB의 `subscription_end` CHECK는 `starts_on + 주기 길이 × period_count - 1일`로 같은 값을 강제한다. `weeks`가 4의 배수일 때만 두 식이 같으므로, 애플리케이션은 `weeks`를 먼저 400으로 검사한다.

거부할 때의 에러 코드는 [BE-0001](../instructor/0001-instructor-setup/prd.md) 3.2 API의 에러 코드 목록이다.

저장한 뒤 응답 카드는 같은 트랜잭션에서 [카드 조회](data-model.md) 쿼리로 다시 읽어 만든다. 목록 · 상세 · 잔여 수정 응답과 같은 계산이 되게 하려는 것이다.

## 2. 주기별 수강권 생성

> 변경 이력: [0001](../instructor/0001-instructor-setup/prd.md) Phase 4 — 등록 직후 · 매일 자정 · 앱 시작 · 오픈 범위 확장

월 정액 등록 직후, 매일 자정 · 앱 시작 때, 강사가 오픈 범위를 늘릴 때 같은 쿼리를 돈다. 자정 작업은 시간표 회차 작업과 같은 방식(1분 뒤 시각의 날짜를 오늘로)으로 오늘을 정하는 별도 작업이고, 서로 다른 테이블에 쓰므로 두 작업의 순서는 맞추지 않는다([BE-0001](../instructor/0001-instructor-setup/prd.md) 3.1 시간표 절의 "언제 도는가"). 오픈 범위를 늘릴 때는 그 트랜잭션 안에서 그 강사의 끝나지 않은 월 정액마다 돈다(BE-0001 3.1 시간표 절의 모듈 방향). 오늘부터 그 강사의 오픈 범위 끝까지에 걸치는 주기를 만든다(PRD 1 AC 3.2.8). 오픈 범위는 `[오늘, 오늘 + N일)`이다([BE-ADR-0006](../../decisions/0006-time-and-timezone.md)). 회원이 오픈 범위 안의 수업을 예약하려면 그 수업 날짜를 덮는 수강권 행이 이미 있어야 하기 때문이다.

```sql
-- $today는 애플리케이션이 서울 날짜로 구해 넘긴다(자정 작업은 1분 뒤 시각의 날짜, 앱 시작은 그 시각의 날짜, 등록 · 오픈 범위 변경은 요청의 날짜). SQL에서 now()를 쓰지 않는다
INSERT INTO entitlement (member_id, kind, window_start, window_end, max_count, source_id)
SELECT s.member_id, 'SUBSCRIPTION',
       p.start, p.start + u.len - 1,
       s.count_per_period, s.id
  FROM subscription s
  JOIN member  m  ON m.id = s.member_id
  JOIN setting st ON st.instructor_id = m.instructor_id
  CROSS JOIN LATERAL (SELECT CASE s.period_unit WHEN 'WEEK' THEN 7 ELSE 28 END AS len) AS u
  CROSS JOIN LATERAL generate_series(0, s.period_count - 1) AS g(n)
  CROSS JOIN LATERAL (SELECT s.starts_on + u.len * g.n AS start) AS p
 WHERE s.id = $subscription_id                         -- 한 건씩 돈다
   AND p.start             <  $today + st.open_range_days   -- 오픈 범위 [오늘, 오늘+N) 안에서 시작
   AND p.start + u.len - 1 >= $today                         -- 이미 끝난 주기는 건너뜀
ON CONFLICT (source_id, window_start) WHERE source_id IS NOT NULL DO NOTHING;
```

- `generate_series(0, period_count - 1)`이라 등록한 주기 수를 넘는 주기는 만들어지지 않는다(AC 3.2.9)
- `ON CONFLICT ... DO NOTHING`과 부분 유니크 인덱스 `entitlement_period_uidx`로, 배치를 몇 번 돌려도 같은 주기가 두 번 생기지 않는다
- 주기 길이가 고정(7일 · 28일)이고 `subscription_end` CHECK가 `ends_on`을 마지막 주기의 끝으로 맞추므로, 마지막 주기의 `window_end`를 `ends_on`으로 자를 필요가 없다

배치는 생성 대상 월 정액(아직 끝나지 않은 것, `ends_on >= $today`)의 id 목록을 뽑은 뒤 **한 건씩 따로 트랜잭션으로** 이 쿼리를 돈다. `ON CONFLICT`가 받아 주는 것은 지정한 유니크 인덱스의 충돌뿐이고, 종류 겹침 EXCLUDE 위반은 그대로 에러가 되어 그 문장 전체가 실패한다(PostgreSQL 문서 INSERT의 conflict_target 설명). 한 문장으로 전체를 돌면 한 건의 위반이 모든 회원의 생성을 막는다. 실패한 건은 로그로 남긴다. 1의 등록 검사가 정상이라면 이 실패는 일어나지 않는다.

오픈 범위를 늘리는 요청은 하나의 트랜잭션이라 건마다 트랜잭션을 나눌 수 없다. 대신 월 정액마다 savepoint(트랜잭션 안에서 그 지점까지만 되돌리는 표시)를 두고 돈다. 한 건이 실패하면 그 건만 savepoint로 되돌리고 로그를 남긴다. 오픈 범위 변경과 슬롯 생성은 그대로 커밋된다.

수강 종료(ENDED) 회원의 월 정액 주기도 계속 만든다. ENDED는 되돌릴 수 있고(PRD 1 AC 3.3.3) 예약은 PRD 2 · 3이 막는다(AC 3.3.2). 다시 활성화했을 때 주기가 비어 있지 않게 하려는 것이다. 월 정액 중도 종료는 별개이고, 1차 배포에는 없다(BE-0001 Q13).

다음 세 경우는 주기가 다음 자정까지 빌 수 있지만 막지 않는다. 드물고 다음 실행이 채운다.

- 23:59에 오픈 범위를 늘리는 요청이 자정 작업보다 늦게 커밋되면, 늘어난 범위의 마지막 하루에 시작하는 주기가 빈다(시간표 회차와 같다)
- 23:59에 시작한 월 정액 등록이 자정 작업의 대상 조회보다 늦게 커밋되면, 등록은 전날 기준 범위로 주기를 만들고 자정 작업은 그 월 정액을 보지 못한다. 새 범위의 마지막 하루에 시작하는 주기가 빈다
- 월 정액 등록과 오픈 범위 늘리기가 동시에 커밋되면, 등록은 늘리기 전 범위로 주기를 만들고 늘리기는 아직 커밋되지 않은 그 월 정액을 보지 못한다. 그 월 정액은 늘어난 구간 전체에 주기가 없다. 막으려면 등록 트랜잭션에서 주기 생성 전에 `setting` 행을 `FOR SHARE`로 따로 잠근다(생성 SQL 안의 `FOR SHARE`로는 안 된다)

## 3. 잔여 수정

> 변경 이력: [0001](../instructor/0001-instructor-setup/prd.md) Phase 4 — 바꿀 양을 받는 조건부 UPDATE

강사가 남은 횟수를 고친다. `{id}`는 횟수권이면 그 행, 월 정액이면 지금 주기 행이다. 바꾼 뒤의 값이 아니라 바꿀 양(`$delta`, 0이 아닌 정수)을 받아 지금 값에 상대로 바꾼다. 그 사이 예약 차감이 끼어들어도 덮어쓰지 않는다.

```sql
BEGIN;

UPDATE entitlement
   SET used_count = used_count - $delta
 WHERE id = $id
   AND member_id IN (SELECT m.id FROM member m WHERE m.instructor_id = $me)
   AND used_count - CAST($delta AS bigint) BETWEEN 0 AND max_count
   AND ((kind = 'PASS' AND $today <= window_end)                   -- 횟수권: 끝나지 않은 것(시작 전 포함)
        OR (window_start <= $today AND $today <= window_end))      -- 월 정액: 오늘을 덮는 주기
RETURNING member_id, window_start, window_end, source_id;

-- 1행이면 응답 카드를 카드 조회 쿼리로 다시 읽는다(횟수권은 그 행, 월 정액은 source_id의 등록)
-- 0행이면 그 강사의 행인지 다시 읽어 404 → ENTITLEMENT_EXPIRED(횟수권) → PERIOD_NOT_CURRENT(월 정액) → REMAINING_OUT_OF_RANGE 순서로 답한다

COMMIT;
```

- 다른 트랜잭션이 그 행을 바꾸는 중이면 UPDATE가 기다린 뒤 바뀐 값으로 WHERE를 다시 본다(READ COMMITTED). 그래서 바뀐 값에 더하고, 바뀐 값으로 범위를 다시 본다. 범위를 먼저 읽은 값으로 애플리케이션에서 보면 `entitlement_used_range`에 걸려 500이 된다
- 0행일 때 다시 읽는 사이에 다른 요청이 끼어들어도 window · 소유자 · 종류는 바뀌지 않으므로 앞의 세 판정은 정확하다. 남는 경우만 범위 밖으로 답한다
- 범위 비교의 `CAST($delta AS bigint)`는 `$delta`가 int 끝값이어도 넘치지 않게 하려는 것이다. SET 식은 WHERE를 통과한 행에만 계산되고 결과가 0 ~ `max_count`라 넘치지 않는다
- 수강 종료 회원의 수강권도 고친다. 잔여 수정 이력(`entitlement_adjustment`)은 기능 0003에서 이 트랜잭션에 INSERT를 더한다
