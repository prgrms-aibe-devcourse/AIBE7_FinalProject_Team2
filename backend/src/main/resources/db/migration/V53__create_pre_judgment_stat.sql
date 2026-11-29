-- V53__create_pre_judgment_stat.sql
-- 사건 × 형량 구간별 첫인상(사전 판단) 수 집계 (API 14 preToFinal.crowd)
-- 비교 화면마다 judgment · experience를 다시 세던 집계를 제출 시점 +1로 바꾼다.
-- 사건 1에 101만 건이면 조회가 약 320ms였다(데이터에 비례해 증가). 근거는 의사결정 기록 참고

CREATE TABLE pre_judgment_stat (
    case_id         bigint NOT NULL,
    range_option_id bigint NOT NULL,
    pre_count       bigint NOT NULL DEFAULT 0,   -- 1회차 체험의 USER · PRE 판단 수 (요구사항 DR-7)
    CONSTRAINT pk_pre_judgment_stat PRIMARY KEY (case_id, range_option_id),
    -- 원본(judgment)에서 파생된 값이라 사건이 지워지면 함께 지운다
    CONSTRAINT fk_pre_judgment_stat_legal_case FOREIGN KEY (case_id) REFERENCES legal_case (id) ON DELETE CASCADE,
    CONSTRAINT fk_pre_judgment_stat_sentence_range_option FOREIGN KEY (range_option_id) REFERENCES sentence_range_option (id),
    CONSTRAINT chk_pre_judgment_stat_count CHECK (pre_count >= 0)
);

-- 기존 데이터 초기 적재. 이전 조회 쿼리(countPreJudgmentsByRangeOption)와 같은 기준으로 센다
INSERT INTO pre_judgment_stat (case_id, range_option_id, pre_count)
SELECT j.case_id, j.range_option_id, count(*)
FROM judgment j
JOIN experience e ON e.id = j.experience_id
WHERE j.subject_type = 'USER'
  AND j.timing = 'PRE'
  AND e.attempt_no = 1
GROUP BY j.case_id, j.range_option_id;
