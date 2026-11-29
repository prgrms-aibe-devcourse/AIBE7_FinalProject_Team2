-- 첫인상(PRE) 판단 대량 시드 (부하 테스트 전용, 운영 DB에서 절대 실행 금지)
-- 실행 시 -v case_id=1 -v n=1000 으로 사건 ID와 건수를 넘긴다

BEGIN;

-- 1) 가짜 사용자 n명. 다음 단계에서 체험과 연결하려고 임시 테이블에 담는다
CREATE TEMP TABLE seed_anon ON COMMIT DROP AS
SELECT gen_random_uuid() AS id
FROM generate_series(1, :n);

INSERT INTO anonymous_user (id)
SELECT id FROM seed_anon;

-- 2) 사용자 1명당 체험 1개 (1회차, 첫인상까지 마친 상태)
INSERT INTO experience (anonymous_user_id, case_id, attempt_no, status, pre_judged_at)
SELECT id, :case_id, 1, 'PRE_JUDGED', now()
FROM seed_anon;

-- 3) 체험마다 첫인상 판단 1개. 형량 구간은 이 사건의 범죄 유형에 속한 것 중 무작위
WITH opts AS (
    SELECT array_agg(o.id ORDER BY o.display_order) AS ids
    FROM sentence_range_option o
             JOIN legal_case c ON c.crime_type = o.crime_type
    WHERE c.id = :case_id
)
INSERT INTO judgment (case_id, subject_type, timing, experience_id, range_option_id, is_published)
SELECT :case_id, 'USER', 'PRE', e.id,
       opts.ids[1 + floor(random() * cardinality(opts.ids))::int],  -- 행마다 무작위 구간
       true                                                         -- USER 판단은 항상 공개
FROM experience e
         JOIN seed_anon a ON a.id = e.anonymous_user_id
         CROSS JOIN opts;

-- 3-1) 집계 테이블(V53)이 있으면 방금 넣은 1회차 첫인상을 함께 센다 (API 5가 제출 때 하는 +1과 같은 기준)
--      V53 적용 전 DB에서도 스크립트가 돌도록 테이블이 있을 때만 실행한다
DO $$
BEGIN
    IF to_regclass('pre_judgment_stat') IS NOT NULL THEN
        INSERT INTO pre_judgment_stat (case_id, range_option_id, pre_count)
        SELECT j.case_id, j.range_option_id, count(*)
        FROM judgment j
        JOIN experience e ON e.id = j.experience_id
        JOIN seed_anon a ON a.id = e.anonymous_user_id
        WHERE j.timing = 'PRE' AND e.attempt_no = 1
        GROUP BY j.case_id, j.range_option_id
        ON CONFLICT (case_id, range_option_id)
        DO UPDATE SET pre_count = pre_judgment_stat.pre_count + EXCLUDED.pre_count;
    END IF;
END $$;

COMMIT;

-- 4) DB 통계 갱신 (안 하면 2단계 EXPLAIN 결과가 부정확해짐)
VACUUM ANALYZE anonymous_user, experience, judgment;