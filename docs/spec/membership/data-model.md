# 회원 도메인 데이터 모델

도메인 사이 관계는 [컨텍스트 맵](../../architecture/context-map.md). 다른 도메인 테이블은 이름과 id만 그렸다.

## ERD

```mermaid
erDiagram
    INSTRUCTOR ||--o{ MEMBER : "자기 회원"
    MEMBER ||--o{ MEMBER_LINK : "링크 발급"
    MEMBER {
        bigint id PK
        bigint instructor_id FK
        text name "동명이인 허용"
        text memo
        text status "ACTIVE ENDED"
    }
    MEMBER_LINK {
        bigint id PK
        bigint member_id FK
        bytea token_hash UK "sha256 32B"
        timestamptz issued_at
        timestamptz first_opened_at
        timestamptz last_used_at
        timestamptz revoked_at
    }
    INSTRUCTOR {
        bigint id PK "다른 도메인"
    }
```

## 테이블

| 테이블 | 도입 기능 |
|---|---|
| `member` | 0001 |
| `member_link` | 0001 |

## 주의할 쿼리

### 회원 화면의 링크 확인 · 기록

토큰이 회원을 가리키고, 회원이 강사를 가리킨다. 확인과 기록을 UPDATE 한 문장으로 한다(`MemberLinkRepository.open`).

```sql
UPDATE member_link l
   SET first_opened_at = COALESCE(l.first_opened_at, now()),
       last_used_at    = now()
  FROM member m
 WHERE l.token_hash = $hash
   AND l.revoked_at IS NULL
   AND m.id = l.member_id
RETURNING l.member_id, m.instructor_id;
```

- 0행이면 404 `LINK_INVALID`다. 토큰 모양(22자 base64url)이 틀리면 SQL을 보내지 않고 같은 404다
- 회원 화면의 읽기 트랜잭션(REPEATABLE READ)과 따로, READ COMMITTED 새 트랜잭션에서 커밋한다. REPEATABLE READ에서 같은 행을 동시에 UPDATE하면 직렬화 실패가 나기 때문이다. READ COMMITTED에서는 뒤 요청이 앞 요청의 커밋을 기다렸다가 다시 읽고 쓴다
- 두 시각은 DB `now()`다. 날짜 경계 판정에 쓰지 않는 기록이다
- 그 뒤 화면 데이터는 돌려받은 강사 id로만 읽는다. 수업은 [시간표 데이터 모델](../schedule/data-model.md)의 회원 시간표, 카드 · 주기는 [수강권 데이터 모델](../entitlement/data-model.md)이다

> 변경 이력: [0002](../membership/0002-member-view/prd.md) — 회원 화면의 링크 확인 · 기록

### 강사 회원 목록 · 미개봉 회원 수

```sql
SELECT m.id, m.name, m.memo, m.status, l.first_opened_at IS NOT NULL AS link_opened
  FROM member m
  LEFT JOIN member_link l ON l.member_id = m.id AND l.revoked_at IS NULL
 WHERE m.instructor_id = $me
 ORDER BY CASE WHEN m.status = 'ENDED' THEN 2
               WHEN l.first_opened_at IS NULL THEN 0
               ELSE 1 END,
          m.name COLLATE "C", m.id;
```

- 살아 있는 링크만 붙인다. 조건을 `ON`에 둬야 링크가 없는 회원도 빠지지 않는다. 회원당 살아 있는 링크는 `member_link_active_uidx`로 1개라 행이 늘지 않는다
- 미개봉 회원 수는 이 결과에서 ACTIVE이고 `link_opened`가 false인 행을 센다. 따로 COUNT하지 않는다
- 이름 정렬은 DB 기본 정렬 규칙(collation)에 따라 달라지므로 `"C"`(문자 코드 순)로 고정한다. `postgres:17` 기본(en_US.utf8)이면 `a, B`, C면 `B, a`다. 한글 음절은 둘 다 가나다 순이다

### 링크 재발급

```sql
SELECT 1 FROM member WHERE id = $id AND instructor_id = $me FOR NO KEY UPDATE;  -- 0행이면 404
UPDATE member_link SET revoked_at = now() WHERE member_id = $id AND revoked_at IS NULL;
INSERT INTO member_link (member_id, token_hash) VALUES ($id, $hash);
```

회원 행을 먼저 잠그지 않으면 같은 회원의 재발급 두 개가 같이 새 링크를 넣다가 `member_link_active_uidx`에 걸린다. `FOR NO KEY UPDATE`는 링크 INSERT의 외래 키 확인(KEY SHARE)과 충돌하지 않는다.

## 제약

| 제약 | 지키는 것 |
|---|---|
| `member` CHECK `name` 1 ~ 50자 · `memo` 500자 이하 · `status` ACTIVE · ENDED | 입력 상한. 애플리케이션이 먼저 400으로 거른다 |
| `member_link.token_hash` UNIQUE | 토큰 하나가 회원 하나를 가리킨다 |
| `member_link_token_hash_length` | 해시는 32바이트(SHA-256) |
| `member_link_active_uidx` (`member_id`) `WHERE revoked_at IS NULL` | 회원당 살아 있는 링크 1개 |
