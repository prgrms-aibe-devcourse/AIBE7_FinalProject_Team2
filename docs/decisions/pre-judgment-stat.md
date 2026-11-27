# pre-judgment-stat 의사결정 기록

> Jira 이슈 없이 진행한 작업이다. 브랜치 `refactor/pre-judgment-stat`.

## 문제 / 배경

- 비교 화면(API 14)의 독자 첫인상 분포(`preToFinal.crowd`)는 요청마다 사건의 1회차 USER · PRE 판단을 `judgment` ⋈ `experience`로 다시 셌다(`countPreJudgmentsByRangeOption`).
- FE-34에서 "지금은 `group by`면 충분하고, 사용자가 크게 늘면 다시 본다"며 집계 테이블 · 캐시를 미뤄 두었다([FE-34](FE-34.md)). 이번에 로컬에서 측정해 다시 봤다.
- 측정 조건: 로컬 Docker PostgreSQL 17(기본 설정), `EXPLAIN (ANALYZE, BUFFERS)`, 같은 쿼리를 3번 돌려 첫 실행을 뺀 값. 시드는 `backend/perf/seed_pre_judgment.sql`.

| 상황 | 기존 쿼리 | `e.case_id` 조건 추가 |
| --- | --- | --- |
| 사건 1 = 11.1만 건, 다른 사건 30만 건 | 53 ~ 55ms (experience 41.1만 건 전부 Seq Scan) | 33ms (experience Index Scan) |
| 사건 1 = 101.1만 건, 다른 사건 30만 건 | 339 ~ 363ms | 315 ~ 325ms (두 표 모두 Seq Scan, 해시 `Batches: 8` · 임시 파일 사용) |

- 결론: 쿼리를 다듬으면 다른 사건 영향은 끊을 수 있다. 하지만 **한 사건 안에서는 참여자 수에 비례해 느려지는 구조**(데이터 9.1배 → 시간 9.7배)가 그대로다. 결과는 8줄인데 매번 사건 전체를 센다.

## 검토한 대안

- **A. 쿼리 조건 추가(`e.case_id`)**: 변경이 가장 작다. 사건이 고르게 나뉠 때만 효과가 있고, 한 사건에 데이터가 몰리면 DB가 다시 Seq Scan을 고른다(위 표 2행).
- **B. 커버링 · 복합 인덱스**: 표 대신 인덱스만 읽게 할 수 있지만 여전히 행 수에 비례한다. `attempt_no`가 experience에 있어 조인도 남는다.
- **C. Redis 캐시 + TTL**: 빠르다. 하지만 API 명세에 "1회차 체험이면 내 사전 판단도 `total`에 들어간다"는 규칙이 있다(API 14 `preToFinal.crowd`). 단순 TTL 캐시는 이 규칙을 보장하지 못하고, 보장하려면 `pre_judged_at`으로 캐시를 건너뛰는 분기가 필요하다. 캐시 적용 기준도 팀이 아직 정하지 않았다(요구사항 15장 "Redis 캐시 적용 대상" 미정).
- **D. 집계 테이블(제출 시점 +1)**: 조회가 사건당 구간 수(8 ~ 9행)로 고정된다. 쓰기 경로에 UPSERT 한 문장이 늘고, 원본과 어긋날 위험을 관리해야 한다.

## 선택한 방법과 이유

- **D. 집계 테이블 `pre_judgment_stat`** (V53).
  - 명세의 "내 표 포함"을 분기 없이 보장한다. 첫인상 저장과 같은 트랜잭션에서 세기 때문이다.
  - 데이터가 늘어도 조회 비용이 변하지 않는다. 측정으로 확인한 근본 문제(행 수 비례)를 직접 없앤다.
  - 좋아요 수(`likeCount + :delta`) · 출석(`ON CONFLICT`)과 같은 방식이라 기존 코드와 일관된다.
- 세부 결정
  - **UPSERT 한 문장**(`INSERT … ON CONFLICT DO UPDATE SET pre_count = pre_count + 1`). 엔티티를 읽고 고쳐 쓰면 동시 제출에서 갱신이 사라진다. 이 문장은 행 락 안에서 더하므로 순서가 지켜진다.
  - **1회차만 센다**(`attempt_no == FIRST_ATTEMPT`). 지금은 항상 1이지만 재체험(REQ-110)이 열려도 DR-7 기준이 유지된다.
  - **-1은 없다.** 첫인상을 지우는 코드 · CASCADE가 없음을 확인했다. 동시 제출의 패자는 `INVALID_STATE`로 롤백되므로 중복으로 세지 않는다.
  - **사건 FK는 `ON DELETE CASCADE`.** 원본에서 파생된 값이라 사건이 지워지면 함께 지운다. 사건을 지우는 테스트 정리 코드도 그대로 동작한다.
  - 응답 모양(`crowd`)은 그대로라 프론트 변경은 없다.

## 결과

| 상황 (사건 1 = 101.1만 건) | 실행 시간 | Buffers |
| --- | --- | --- |
| 기존 쿼리 | 339 ~ 363ms | 약 34,900 (+ 임시 파일 약 8,400) |
| 집계 테이블 조회 | **0.036ms** | 66 |

- 실험용 DB에 V53을 적용하니 초기 적재가 16행(사건 2개 × 구간 8개)을 만들었다.
- 테스트: `PreJudgmentApiTest` · `ComparisonApiTest`와 전체 `./gradlew cleanTest test` 통과.
  - 서로 다른 독자 8명 동시 제출 → 8로 집계되고, 원본을 다시 센 값과 구간마다 같다.
  - 같은 사용자 동시 · 중복 제출, 입력 거절(422 · 400) → 집계가 늘지 않는다.
  - 2회차 첫인상 → 판단은 저장되고 집계에는 들어가지 않는다.

## 고려한 제약 사항

- **배포 중 누락은 생기지 않는다.** 서버 한 대에서 기존 컨테이너를 내리고 새 컨테이너를 띄우며, Flyway가 새 앱이 요청을 받기 전에 초기 적재를 끝낸다([deploy/README.md](../../deploy/README.md) "배포 중 API가 20 ~ 40초 끊긴다"). 무중단 배포(두 버전이 동시에 도는 방식)로 바뀌면 이 전제가 깨진다.
- **롤백하면 어긋난다.** `deploy.sh --rollback`으로 이전 이미지로 돌아가면, 그동안의 첫인상은 저장되지만 집계는 오르지 않는다(V53 표는 남는다). 다시 이 버전을 배포하면 그만큼 모자라므로, 롤백 뒤 재배포했다면 아래 재집계 쿼리를 한 번 실행한다.

  ```sql
  -- 집계를 원본 기준으로 다시 맞춘다 (V53 초기 적재와 같은 기준)
  BEGIN;
  DELETE FROM pre_judgment_stat;
  INSERT INTO pre_judgment_stat (case_id, range_option_id, pre_count)
  SELECT j.case_id, j.range_option_id, count(*)
  FROM judgment j JOIN experience e ON e.id = j.experience_id
  WHERE j.subject_type = 'USER' AND j.timing = 'PRE' AND e.attempt_no = 1
  GROUP BY j.case_id, j.range_option_id;
  COMMIT;
  ```

- **뜨거운 행**: 한 사건 · 한 구간에 제출이 몰리면 같은 행의 락을 차례로 기다린다. 첫인상 제출은 체험당 한 번뿐이라 지금 규모에서는 문제가 되지 않는다고 봤다. 부하 테스트로 확인하지는 않았다.

## 추후 재검토가 필요하면

- 무중단 배포로 바뀌면: 초기 적재 시점과 구버전 쓰기가 겹친다. 배포 뒤 재집계나 정합성 점검이 필요하다.
- 첫인상을 지우는 기능(회원 탈퇴 시 삭제 등)이 생기면: 같은 트랜잭션에서 -1 해야 한다.
- 뜨거운 행이 실제로 문제가 되면: 구간 행을 여러 조각으로 나눠 더하고 읽을 때 합치는 방식을 검토한다.
