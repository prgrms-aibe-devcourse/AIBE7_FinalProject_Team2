package com.team2.project.judgment.repository;

/** 사전 판단 구간별 선택 수 (API 14 독자 첫인상 분포, FE-34). pre_judgment_stat에서 읽는다(V53) */
public interface RangeOptionCount {

	Long getRangeOptionId();

	long getCount();
}
