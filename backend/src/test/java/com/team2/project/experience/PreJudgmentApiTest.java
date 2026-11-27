package com.team2.project.experience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;

import jakarta.servlet.http.Cookie;

import com.team2.project.support.ApiIntegrationTest;

class PreJudgmentApiTest extends ApiIntegrationTest {

	// ---------- API 4. 사건 개요 · 사전 판단 선택지 ----------

	@Test
	void getOverview_returnsCaseAndRangeOptionsOfItsCrimeType() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);
		List<Long> murderOptions = rangeOptionIds("MURDER");

		mockMvc.perform(get(overviewUrl(caseId)).cookie(cookie))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.case.caseId").value(caseId))
				.andExpect(jsonPath("$.case.crimeType").value("MURDER"))
				.andExpect(jsonPath("$.case.crimeCategoryLabel").value("생명범죄"))
				.andExpect(jsonPath("$.case.chargeName").value("테스트죄"))
				.andExpect(jsonPath("$.case.overview").value("테스트 개요"))
				.andExpect(jsonPath("$.rangeOptions.length()").value(murderOptions.size()))
				.andExpect(jsonPath("$.rangeOptions[0].rangeOptionId").value(murderOptions.get(0)))
				.andExpect(jsonPath("$.rangeOptions[?(@.label == '무기징역')]").isNotEmpty())
				.andExpect(jsonPath("$.rangeOptions[?(@.label == '사형')]").isNotEmpty())
				// 살인은 법정형에 벌금이 없어 벌금형 구간이 없다
				.andExpect(jsonPath("$.rangeOptions[?(@.label == '벌금형')]").isEmpty());
	}

	@Test
	void getOverview_rangeOptionsDifferByCrimeType() throws Exception {
		long caseId = insertCase("FRAUD", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);

		mockMvc.perform(get(overviewUrl(caseId)).cookie(cookie))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.rangeOptions.length()").value(rangeOptionIds("FRAUD").size()))
				.andExpect(jsonPath("$.rangeOptions[?(@.label == '벌금형')]").isNotEmpty())
				.andExpect(jsonPath("$.rangeOptions[?(@.label == '사형')]").isEmpty());
	}

	@Test
	void getOverview_robberyCase_returnsRangeOptionsWithoutFineAndWithLife() throws Exception {
		long caseId = insertCase("ROBBERY", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);
		List<Long> robberyOptions = rangeOptionIds("ROBBERY");

		// 강도 (V31): 법정형에 벌금이 없어 벌금형을 빼고 무기징역을 더한 7개. 강도살인은 범위 밖이라 사형은 없다
		mockMvc.perform(get(overviewUrl(caseId)).cookie(cookie))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.rangeOptions.length()").value(7))
				.andExpect(jsonPath("$.rangeOptions[0].rangeOptionId").value(robberyOptions.get(0)))
				.andExpect(jsonPath("$.rangeOptions[?(@.label == '무기징역')]").isNotEmpty())
				.andExpect(jsonPath("$.rangeOptions[?(@.label == '벌금형')]").isEmpty())
				.andExpect(jsonPath("$.rangeOptions[?(@.label == '사형')]").isEmpty());
	}

	@Test
	void getOverview_theftCase_returnsCommonRangeOptions() throws Exception {
		long caseId = insertCase("THEFT", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);

		// 절도 (V31): 공통 7개 그대로 (벌금형 있음, 무기징역 · 사형 없음)
		mockMvc.perform(get(overviewUrl(caseId)).cookie(cookie))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.rangeOptions.length()").value(7))
				.andExpect(jsonPath("$.rangeOptions[?(@.label == '벌금형')]").isNotEmpty())
				.andExpect(jsonPath("$.rangeOptions[?(@.label == '무기징역')]").isEmpty());
	}

	@Test
	void getOverview_doesNotExposeLawOrPenaltyInformation() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);

		// 사건 정보는 6개 필드로 고정: 법정형 · 적용 법조문 · 권고 범위 · 실제 판결이 새어 나가면 이 검사가 깨진다 (FR-2-8)
		mockMvc.perform(get(overviewUrl(caseId)).cookie(cookie))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(3))
				.andExpect(jsonPath("$.case.length()").value(6))
				.andExpect(jsonPath("$.case.appliedLaw").doesNotExist())
				.andExpect(jsonPath("$.case.statutoryPenaltyText").doesNotExist())
				.andExpect(jsonPath("$.case.recommendedMinMonths").doesNotExist());
	}

	@Test
	void getOverview_preFactors_onlyOverviewStageWithPreLabel() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		long second = insertFactor(caseId, "OVERVIEW", "두 번째 요소 긴 문구", "두 번째 짧은 문구", 2);
		long first = insertFactor(caseId, "OVERVIEW", "첫 번째 요소 긴 문구", "첫 번째 짧은 문구", 1);
		insertFactor(caseId, "DETAIL", "상세 단계 요소", null, 3);
		insertFactor(caseId, "ARGUMENT", "주장 단계 요소", null, 4);
		Cookie cookie = startAndGetCookie(caseId);

		mockMvc.perform(get(overviewUrl(caseId)).cookie(cookie))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.preFactors.length()").value(2))
				.andExpect(jsonPath("$.preFactors[0].factorId").value(first))
				.andExpect(jsonPath("$.preFactors[0].label").value("첫 번째 짧은 문구"))
				.andExpect(jsonPath("$.preFactors[1].factorId").value(second));
	}

	@Test
	void getOverview_preFactorWithoutPreLabel_fallsBackToLabel() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		insertFactor(caseId, "OVERVIEW", "짧은 문구가 없는 요소", null, 1);
		Cookie cookie = startAndGetCookie(caseId);

		mockMvc.perform(get(overviewUrl(caseId)).cookie(cookie))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.preFactors[0].label").value("짧은 문구가 없는 요소"));
	}

	@Test
	void getOverview_afterPreJudgment_returnsInvalidStateWithCurrentStatus() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);
		submit(caseId, cookie, "{\"rangeOptionId\": %d}".formatted(rangeOptionIds("MURDER").get(0)))
				.andExpect(status().isOk());

		mockMvc.perform(get(overviewUrl(caseId)).cookie(cookie))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_STATE"))
				.andExpect(jsonPath("$.currentStatus").value("PRE_JUDGED"));
	}

	@Test
	void getOverview_noCookie_returnsExperienceNotFound() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");

		mockMvc.perform(get(overviewUrl(caseId)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("EXPERIENCE_NOT_FOUND"));
	}

	@Test
	void getOverview_unpublishedCase_returnsCaseNotFound() throws Exception {
		long caseId = insertCase("MURDER", "DRAFT");

		mockMvc.perform(get(overviewUrl(caseId)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("CASE_NOT_FOUND"));
	}

	// ---------- API 5. 사전 판단 제출 ----------

	@Test
	void submit_success_movesToPreJudgedAndStoresJudgment() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);
		long rangeOptionId = rangeOptionIds("MURDER").get(3);

		submit(caseId, cookie, "{\"rangeOptionId\": %d, \"factorIds\": []}".formatted(rangeOptionId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("PRE_JUDGED"))
				.andExpect(jsonPath("$.lastReviewedStep").value(1))
				// 사전 판단 내용은 되돌려주지 않는다 (S-08 전까지 다시 보여 주지 않음)
				.andExpect(jsonPath("$.length()").value(2))
				.andExpect(jsonPath("$.rangeOptionId").doesNotExist())
				.andExpect(jsonPath("$.factorIds").doesNotExist());

		assertThat(experienceStatus(caseId)).isEqualTo("PRE_JUDGED");
		assertThat(jdbcTemplate.queryForObject(
				"SELECT last_reviewed_step FROM experience WHERE case_id = ?", Integer.class, caseId)).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject(
				"SELECT pre_judged_at IS NOT NULL FROM experience WHERE case_id = ?", Boolean.class, caseId)).isTrue();

		var judgment = jdbcTemplate.queryForMap(
				"SELECT subject_type, timing, range_option_id, is_published, experience_id IS NOT NULL AS has_experience,"
						+ " penalty_type, prison_months FROM judgment WHERE case_id = ?", caseId);
		assertThat(judgment).containsEntry("subject_type", "USER").containsEntry("timing", "PRE")
				.containsEntry("range_option_id", rangeOptionId).containsEntry("is_published", true)
				.containsEntry("has_experience", true).containsEntry("penalty_type", null)
				.containsEntry("prison_months", null);
		assertThat(countJudgmentFactors(caseId)).isZero();
		// 독자 첫인상 분포 집계(V53): 고른 구간만 1
		assertThat(statCount(caseId, rangeOptionId)).isEqualTo(1);
		assertThat(statTotal(caseId)).isEqualTo(1);
	}

	@Test
	void submit_factorIdsOmitted_isAccepted() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);

		submit(caseId, cookie, "{\"rangeOptionId\": %d}".formatted(rangeOptionIds("MURDER").get(0)))
				.andExpect(status().isOk());

		assertThat(countJudgments(caseId)).isEqualTo(1);
	}

	@Test
	void submit_withFactors_storesFactorsWithoutDirection() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		long first = insertFactor(caseId, "OVERVIEW", "요소1", "요소1", 1);
		long second = insertFactor(caseId, "OVERVIEW", "요소2", "요소2", 2);
		Cookie cookie = startAndGetCookie(caseId);

		submit(caseId, cookie, "{\"rangeOptionId\": %d, \"factorIds\": [%d, %d]}"
				.formatted(rangeOptionIds("MURDER").get(0), first, second)).andExpect(status().isOk());

		List<Long> stored = jdbcTemplate.queryForList("""
				SELECT jf.factor_id FROM judgment_factor jf JOIN judgment j ON j.id = jf.judgment_id
				WHERE j.case_id = ? AND jf.direction IS NULL ORDER BY jf.factor_id
				""", Long.class, caseId);
		assertThat(stored).containsExactly(first, second);
	}

	@Test
	void submit_twice_secondReturnsInvalidStateAndKeepsOneJudgment() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);
		String body = "{\"rangeOptionId\": %d}".formatted(rangeOptionIds("MURDER").get(0));
		submit(caseId, cookie, body).andExpect(status().isOk());

		submit(caseId, cookie, body)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_STATE"))
				.andExpect(jsonPath("$.currentStatus").value("PRE_JUDGED"));

		assertThat(countJudgments(caseId)).isEqualTo(1);
		assertThat(statTotal(caseId)).isEqualTo(1);	// 거절된 두 번째 제출은 세지 않는다
	}

	@Test
	void submit_experienceAlreadyFurtherAlong_returnsInvalidStateBeforeValidatingBody() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		UUID userId = UUID.randomUUID();
		insertExperience(userId, caseId, 1, "REVIEWED");

		// 잘못된 구간이어도 상태 검사가 먼저다 (409 > 422)
		submit(caseId, new Cookie(COOKIE, userId.toString()), "{\"rangeOptionId\": -1}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_STATE"))
				.andExpect(jsonPath("$.currentStatus").value("REVIEWED"));
	}

	@Test
	void submit_rangeOptionOfOtherCrimeType_returnsInvalidRangeOptionAndChangesNothing() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);
		// 벌금형은 사기 · 상해 · 절도 구간이고 살인에는 없다
		long fraudFine = jdbcTemplate.queryForObject(
				"SELECT id FROM sentence_range_option WHERE crime_type = 'FRAUD' AND label = '벌금형'", Long.class);

		submit(caseId, cookie, "{\"rangeOptionId\": %d}".formatted(fraudFine))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("INVALID_RANGE_OPTION"));

		assertNothingSaved(caseId);
	}

	@Test
	void submit_rangeOptionOfOtherCrimeType_isRejectedForTheftCase() throws Exception {
		long caseId = insertCase("THEFT", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);
		// 강도 전용 무기징역 구간을 절도 사건에 제출하면 거절된다 (유형별 구간 검증이 새 유형에도 적용되는지, V31)
		long robberyLifeId = jdbcTemplate.queryForObject(
				"SELECT id FROM sentence_range_option WHERE crime_type = 'ROBBERY' AND kind = 'LIFE'", Long.class);

		submit(caseId, cookie, "{\"rangeOptionId\": %d}".formatted(robberyLifeId))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("INVALID_RANGE_OPTION"));

		assertNothingSaved(caseId);
	}

	@Test
	void submit_unknownRangeOption_returnsInvalidRangeOption() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);

		submit(caseId, cookie, "{\"rangeOptionId\": 999999999}")
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("INVALID_RANGE_OPTION"));
		assertNothingSaved(caseId);
	}

	@Test
	void submit_missingOrMalformedBody_returnsValidationError() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);

		for (String body : List.of("{}", "{\"rangeOptionId\": null}", "{\"rangeOptionId\": \"abc\"}", "not json",
				"{\"rangeOptionId\": %d, \"factorIds\": [null]}".formatted(rangeOptionIds("MURDER").get(0)))) {
			submit(caseId, cookie, body)
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
		}
		assertNothingSaved(caseId);
	}

	@Test
	void submit_invalidFactors_returnsInvalidFactorAndChangesNothing() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		long overview = insertFactor(caseId, "OVERVIEW", "개요 요소", "개요 요소", 1);
		long detail = insertFactor(caseId, "DETAIL", "상세 요소", null, 2);
		long otherCase = insertCase("MURDER", "PUBLISHED");
		long otherCaseOverview = insertFactor(otherCase, "OVERVIEW", "남의 사건 요소", "남의 사건 요소", 1);
		Cookie cookie = startAndGetCookie(caseId);
		long range = rangeOptionIds("MURDER").get(0);

		List<String> invalidFactorIds = List.of(
				String.valueOf(detail),                     // OVERVIEW가 아닌 요소
				String.valueOf(otherCaseOverview),          // 다른 사건의 요소
				"999999999",                                // 없는 요소
				overview + ", " + overview,                 // 중복
				overview + ", " + otherCaseOverview);       // 하나라도 잘못되면 거절
		for (String factorIds : invalidFactorIds) {
			submit(caseId, cookie, "{\"rangeOptionId\": %d, \"factorIds\": [%s]}".formatted(range, factorIds))
					.andExpect(status().isUnprocessableContent())
					.andExpect(jsonPath("$.code").value("INVALID_FACTOR"));
		}
		assertNothingSaved(caseId);
	}

	@Test
	void submit_moreThanTwoFactors_returnsTooManyFactors() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		long a = insertFactor(caseId, "OVERVIEW", "a", "a", 1);
		long b = insertFactor(caseId, "OVERVIEW", "b", "b", 2);
		long c = insertFactor(caseId, "OVERVIEW", "c", "c", 3);
		Cookie cookie = startAndGetCookie(caseId);

		submit(caseId, cookie, "{\"rangeOptionId\": %d, \"factorIds\": [%d, %d, %d]}"
				.formatted(rangeOptionIds("MURDER").get(0), a, b, c))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("TOO_MANY_FACTORS"));
		assertNothingSaved(caseId);
	}

	@Test
	void submit_noCookie_returnsExperienceNotFound() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");

		mockMvc.perform(post(preJudgmentUrl(caseId)).contentType(MediaType.APPLICATION_JSON)
				.content("{\"rangeOptionId\": %d}".formatted(rangeOptionIds("MURDER").get(0))))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("EXPERIENCE_NOT_FOUND"));
	}

	@Test
	void submit_otherUsersCookie_returnsExperienceNotFound() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		startAndGetCookie(caseId);
		Cookie stranger = startAndGetCookie(insertCase("FRAUD", "PUBLISHED"));

		submit(caseId, stranger, "{\"rangeOptionId\": %d}".formatted(rangeOptionIds("MURDER").get(0)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("EXPERIENCE_NOT_FOUND"));
	}

	@Test
	void submit_unpublishedCase_returnsCaseNotFound() throws Exception {
		long caseId = insertCase("MURDER", "DRAFT");

		submit(caseId, new Cookie(COOKIE, UUID.randomUUID().toString()), "{\"rangeOptionId\": 1}")
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("CASE_NOT_FOUND"));
	}

	/**
	 * 동시 제출: 하나만 성공하고, 나머지는 유니크 위반(500)이 아니라 currentStatus가 담긴 409여야 한다.
	 * 화면은 currentStatus로 이동할 화면을 정하므로 값까지 확인한다 (API 명세 1-6).
	 * 조건부 갱신 SQL 자체는 ExperienceServiceTest(BE-4)가 검증한다.
	 */
	@Test
	void submit_concurrentRequests_onlyOneSucceedsAndOneJudgmentSaved() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		Cookie cookie = startAndGetCookie(caseId);
		String body = "{\"rangeOptionId\": %d}".formatted(rangeOptionIds("MURDER").get(0));

		int threads = 8;
		CountDownLatch ready = new CountDownLatch(threads);
		CountDownLatch go = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		try {
			Callable<MockHttpServletResponse> request = () -> {
				ready.countDown();
				go.await();
				return submit(caseId, cookie, body).andReturn().getResponse();
			};
			List<Future<MockHttpServletResponse>> futures = IntStream.range(0, threads)
					.mapToObj(i -> pool.submit(request)).toList();
			ready.await();
			go.countDown();

			int succeeded = 0;
			for (Future<MockHttpServletResponse> future : futures) {
				MockHttpServletResponse response = future.get();
				assertThat(response.getStatus()).isIn(200, 409);
				if (response.getStatus() == 200) {
					succeeded++;
				} else {
					assertThat(response.getContentAsString())
							.contains("\"code\":\"INVALID_STATE\"")
							.contains("\"currentStatus\":\"PRE_JUDGED\"");
				}
			}
			assertThat(succeeded).isEqualTo(1);
		} finally {
			pool.shutdownNow();
		}
		assertThat(countJudgments(caseId)).isEqualTo(1);
		assertThat(experienceStatus(caseId)).isEqualTo("PRE_JUDGED");
		assertThat(statTotal(caseId)).isEqualTo(1);	// 패자는 롤백되므로 두 번 세지 않는다
	}

	/**
	 * 서로 다른 독자가 같은 구간을 동시에 제출해도 집계가 빠짐없이 올라가야 한다(V53).
	 * 읽고 더해 쓰는 방식이면 갱신이 서로를 덮어써 수가 모자란다. UPSERT 한 문장이 행 락으로 차례를 지킨다
	 */
	@Test
	void submit_concurrentReadersOnSameOption_statCountsEveryone() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		long rangeOptionId = rangeOptionIds("MURDER").get(0);
		String body = "{\"rangeOptionId\": %d}".formatted(rangeOptionId);

		int readers = 8;
		List<Cookie> cookies = new ArrayList<>();
		for (int i = 0; i < readers; i++) {
			cookies.add(startAndGetCookie(caseId));
		}
		CountDownLatch ready = new CountDownLatch(readers);
		CountDownLatch go = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(readers);
		try {
			List<Future<MockHttpServletResponse>> futures = cookies.stream()
					.map(cookie -> pool.submit(() -> {
						ready.countDown();
						go.await();
						return submit(caseId, cookie, body).andReturn().getResponse();
					})).toList();
			ready.await();
			go.countDown();
			for (Future<MockHttpServletResponse> future : futures) {
				assertThat(future.get().getStatus()).isEqualTo(200);
			}
		} finally {
			pool.shutdownNow();
		}
		assertThat(countJudgments(caseId)).isEqualTo(readers);
		assertThat(statCount(caseId, rangeOptionId)).isEqualTo(readers);
		assertStatMatchesJudgments(caseId);
	}

	/** 2회차 이상의 첫인상은 저장하지만 분포에는 세지 않는다(DR-7, REQ-110 대비) */
	@Test
	void submit_secondAttempt_savesJudgmentButIsNotCountedInStat() throws Exception {
		long caseId = insertCase("MURDER", "PUBLISHED");
		UUID anonymousId = UUID.randomUUID();
		insertExperience(anonymousId, caseId, 2, "STARTED");

		submit(caseId, new Cookie(COOKIE, anonymousId.toString()),
				"{\"rangeOptionId\": %d}".formatted(rangeOptionIds("MURDER").get(0)))
				.andExpect(status().isOk());

		assertThat(countJudgments(caseId)).isEqualTo(1);
		assertThat(statTotal(caseId)).isZero();
		assertStatMatchesJudgments(caseId);
	}

	// ---------- 헬퍼 ----------

	private ResultActions submit(long caseId, Cookie cookie, String body) throws Exception {
		return mockMvc.perform(post(preJudgmentUrl(caseId)).cookie(cookie)
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	/** 422 · 400으로 거절되면 상태도, 판단도, 판단 요소도 바뀌지 않아야 한다. */
	private void assertNothingSaved(long caseId) {
		assertThat(experienceStatus(caseId)).isEqualTo("STARTED");
		assertThat(countJudgments(caseId)).isZero();
		assertThat(countJudgmentFactors(caseId)).isZero();
		assertThat(statTotal(caseId)).isZero();
	}

	private long statCount(long caseId, long rangeOptionId) {
		return jdbcTemplate.queryForObject("""
				SELECT coalesce(sum(pre_count), 0) FROM pre_judgment_stat WHERE case_id = ? AND range_option_id = ?
				""", Long.class, caseId, rangeOptionId);
	}

	private long statTotal(long caseId) {
		return jdbcTemplate.queryForObject(
				"SELECT coalesce(sum(pre_count), 0) FROM pre_judgment_stat WHERE case_id = ?", Long.class, caseId);
	}

	/** 집계가 원본(1회차 USER · PRE 판단)을 다시 센 값과 구간마다 같은지 확인한다. V53 초기 적재와 같은 기준이다 */
	private void assertStatMatchesJudgments(long caseId) {
		List<Map<String, Object>> mismatches = jdbcTemplate.queryForList("""
				SELECT coalesce(s.range_option_id, o.range_option_id) AS range_option_id
				FROM (SELECT range_option_id, pre_count FROM pre_judgment_stat WHERE case_id = ?) s
				FULL JOIN (SELECT j.range_option_id, count(*) AS cnt FROM judgment j
				           JOIN experience e ON e.id = j.experience_id
				           WHERE j.case_id = ? AND j.subject_type = 'USER' AND j.timing = 'PRE' AND e.attempt_no = 1
				           GROUP BY j.range_option_id) o ON o.range_option_id = s.range_option_id
				WHERE coalesce(s.pre_count, 0) <> coalesce(o.cnt, 0)
				""", caseId, caseId);
		assertThat(mismatches).isEmpty();
	}

	private String experienceStatus(long caseId) {
		return jdbcTemplate.queryForObject("SELECT status FROM experience WHERE case_id = ?", String.class, caseId);
	}

	private int countJudgments(long caseId) {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM judgment WHERE case_id = ?", Integer.class, caseId);
	}

	private int countJudgmentFactors(long caseId) {
		return jdbcTemplate.queryForObject("""
				SELECT count(*) FROM judgment_factor jf JOIN judgment j ON j.id = jf.judgment_id WHERE j.case_id = ?
				""", Integer.class, caseId);
	}

	private static String overviewUrl(long caseId) {
		return experienceUrl(caseId) + "/overview";
	}

	private static String preJudgmentUrl(long caseId) {
		return experienceUrl(caseId) + "/pre-judgment";
	}
}
