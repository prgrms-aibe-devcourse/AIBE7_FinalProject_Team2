package com.team2.project.judgment.repository;

import com.team2.project.judgment.domain.PreJudgmentStat;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PreJudgmentStatRepository extends JpaRepository<PreJudgmentStat, PreJudgmentStat.Key> {

	/**
	 * 첫인상 한 건을 센다. 행이 없으면 1로 만들고, 있으면 +1 한다 (PostgreSQL ON CONFLICT).
	 * 한 문장 안에서 행 락을 잡고 더하므로 동시 제출이 서로의 갱신을 덮어쓰지 않는다.
	 * 첫인상 저장과 같은 트랜잭션에서 불러야 제출이 롤백될 때 함께 되돌아간다
	 */
	@Modifying
	@Query(value = """
		insert into pre_judgment_stat (case_id, range_option_id, pre_count)
		values (:caseId, :rangeOptionId, 1)
		on conflict (case_id, range_option_id)
		do update set pre_count = pre_judgment_stat.pre_count + 1
		""", nativeQuery = true)
	void increment(@Param("caseId") Long caseId, @Param("rangeOptionId") Long rangeOptionId);

	/** 사건의 구간별 첫인상 수. 아무도 고르지 않은 구간은 행이 없다(호출하는 쪽에서 0으로 채운다) */
	@Query("select s.id.rangeOptionId as rangeOptionId, s.preCount as count "
		+ "from PreJudgmentStat s where s.id.caseId = :caseId")
	List<RangeOptionCount> findCountsByCaseId(@Param("caseId") Long caseId);
}
