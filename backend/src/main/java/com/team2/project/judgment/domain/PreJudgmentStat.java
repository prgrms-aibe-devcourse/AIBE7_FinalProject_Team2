package com.team2.project.judgment.domain;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 사건 × 형량 구간별 1회차 첫인상 수 (V53, API 14 preToFinal.crowd).
 * 첫인상 제출 트랜잭션에서 저장소의 네이티브 UPSERT로 +1 한다. 엔티티로 직접 바꾸지 않는다
 * (읽고 고쳐 쓰면 동시 제출에서 갱신이 사라진다, CommunityLike와 같은 방식)
 */
@Entity
@Table(name = "pre_judgment_stat")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PreJudgmentStat {

	@EmbeddedId
	private Key id;

	private long preCount;

	@Embeddable
	public record Key(Long caseId, Long rangeOptionId) implements Serializable {
	}
}
