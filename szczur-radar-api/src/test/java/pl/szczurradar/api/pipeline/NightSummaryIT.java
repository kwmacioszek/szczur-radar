package pl.szczurradar.api.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import pl.szczurradar.api.TestcontainersConfiguration;
import pl.szczurradar.api.agents.assessor.validation.FailureClass;
import pl.szczurradar.api.cli.MigrateCommand;
import pl.szczurradar.api.pipeline.NightSummary.Night;
import pl.szczurradar.api.posts.ChannelCrossing;
import pl.szczurradar.api.posts.LanguageCrossing;
import pl.szczurradar.api.posts.QualityCrossing;
import pl.szczurradar.api.posts.QualityStatus;
import pl.szczurradar.api.posts.SourceChannel;
import pl.szczurradar.api.posts.SourceLanguage;
import pl.szczurradar.api.posts.SourceQuality;
import pl.szczurradar.api.sources.Source;
import pl.szczurradar.api.user.SystemAccount;

/**
 * The night's summary on Postgres, from rows written as the pipeline leaves them. Two nights of the cron
 * and an admin's runs around them:
 *
 * <pre>
 * 11-05 12:00  X0  admin's retry run           — kills D0 (wykop): before the first night
 * 11-06 00:30  N1  cron's range, succeeded     — the first night; stores D2 and L1
 * 11-07 10:00  X1  admin's retry run           — kills D1 (reddit); D2's second failed attempt
 * 11-08 00:30  R   cron's retry, partial       — D2's third attempt (dead, wykop), L1 ok (reddit)
 * 11-08 00:30  G   cron's range, still running — wykop succeeded (3 new posts), reddit failed
 * </pre>
 *
 * The clock stands at 02:00 Warsaw on 8 November 2026: the quality window is 2–8 November, and the night
 * before is cut at 02:00 on the 7th (every attempt above is a model's, the failed ones {@code timeout}). None
 * of these attempts has a thesis or a target, so the language lines (S-36) and the channel lines (S-60) come
 * only from the theses and targets a scenario seeds.
 */
@SpringBootTest(properties = MigrateCommand.ENABLE_FLYWAY)
@Import({ TestcontainersConfiguration.class, NightSummaryIT.TestBeans.class })
class NightSummaryIT {

	private static final String HASH = "'" + "0".repeat(64) + "'";

	private static final String POLISH = "Autor uważa, że kurs wzrośnie";

	private static final String ENGLISH = "The author thinks that the price will rise";

	@Autowired
	NightSummary summary;

	@Autowired
	JdbcTemplate jdbc;

	private UUID admin;

	private Nights nights;

	/** Each scenario on the rows of the class comment alone: the tables emptied, then seeded once. */
	@BeforeEach
	void seed() {
		jdbc.execute("TRUNCATE TABLE post_targets, assessments, posts, raw_payloads, pipeline_run_sources,"
				+ " pipeline_run_steps, notifications, pipeline_runs");
		admin = jdbc.queryForObject("INSERT INTO users (email, role) VALUES (?, 'admin') RETURNING id", UUID.class,
				"night-summary-" + UUID.randomUUID() + "@example.com");
		nights = rows();
	}

	@Test
	void theNightsTextFromTwoSourcesARetryAndARangeStillRunning() {
		Night night = summary.of(List.of(nights.range, nights.retry)).orElseThrow();

		assertThat(night.alertRunId()).isEqualTo(nights.range);
		assertThat(night.crossed()).isEmpty();
		assertThat(night.qualityAlert()).isEmpty();
		assertThat(night.text()).isEqualTo("""
				Night 2026-11-08 (range 2026-11-06…2026-11-07): retry partial, range running; errors 1, skipped 1
				wykop: fetched 10, skipped 1, new 3, leftovers 1; assessed 2, failed 2, dead 1; tokens in 150 (cached 20), out 15
				reddit: failed: RedditApiException: HTTP 503 %s…, new 0, leftovers 1; assessed 1, failed 0, dead 0; tokens in 200 (cached 100), out 30
				wykop quality 7d (2026-11-02…2026-11-08): 6 attempts, fewer than 100, threshold not checked
				reddit quality 7d (2026-11-02…2026-11-08): 2 attempts, fewer than 100, threshold not checked
				Dead in admin runs since the previous night: reddit 1
				/admin""".formatted("x".repeat(NightSummary.MAX_SOURCE_ERROR - 1 - "RedditApiException: HTTP 503 ".length())));
	}

	@Test
	void theFirstNightCountsTheAdminsDeadPostsFromTheBeginningAndNotThoseOfALaterRun() {
		Night night = summary.of(List.of(nights.firstNight)).orElseThrow();

		// D0 (X0, before any cron run) counts; D1 (X1, after this night) is the next night's.
		assertThat(night.text()).isEqualTo("""
				Night 2026-11-08 (range 2026-11-04…2026-11-05): range succeeded; errors 0, skipped 0
				wykop: fetched 5, skipped 0, new 2, leftovers 0; assessed 0, failed 0, dead 0; tokens in 0 (cached 0), out 0
				wykop quality 7d (2026-11-02…2026-11-08): 6 attempts, fewer than 100, threshold not checked
				reddit quality 7d (2026-11-02…2026-11-08): 2 attempts, fewer than 100, threshold not checked
				Dead in admin runs since the previous night: wykop 1
				/admin""");
	}

	/**
	 * On top of the class comment's rows: Wykop's 100 good attempts on the 3rd and an admin's 10 failed ones
	 * at 12:00 on the 7th (after the previous night's summary), so Wykop goes above its threshold only tonight
	 * and crosses; Reddit's 30 of 100 failed on the 3rd keep it above its threshold both nights, no crossing.
	 */
	@Test
	void theQualityLinesAndTheSourceThatCrossedItsThresholdTonight() {
		UUID wykop = post("wykop", "assessed", 1, nights.firstNight);
		UUID reddit = post("reddit", "assessed", 1, nights.firstNight);
		attempts(wykop, nights.firstNight, null, "2026-11-03T10:00:00Z", 100);
		attempts(wykop, nights.firstNight, FailureClass.FABRICATED_EVIDENCE, "2026-11-07T11:00:00Z", 10);
		attempts(reddit, nights.firstNight, null, "2026-11-03T10:00:00Z", 70);
		attempts(reddit, nights.firstNight, FailureClass.SCHEMA_VIOLATION, "2026-11-03T10:00:00Z", 30);

		Night night = summary.of(List.of(nights.range, nights.retry)).orElseThrow();

		assertThat(night.text().lines().filter(line -> line.contains(" quality 7d "))).containsExactly(
				"wykop quality 7d (2026-11-02…2026-11-08): failed 12.1% of 116 attempts (timeout 3.4%,"
						+ " fabricated_evidence 8.6%); threshold 5%; ABOVE THRESHOLD",
				"reddit quality 7d (2026-11-02…2026-11-08): failed 30.4% of 102 attempts (timeout 1.0%,"
						+ " schema_violation 29.4%); threshold 25%; ABOVE THRESHOLD");
		assertThat(night.text()).contains("out 30\nwykop quality 7d ", "; ABOVE THRESHOLD\nDead in admin runs");
		// The night before (1–7 November, cut at 02:00 on the 7th): D0's failed attempt and the 100 good ones.
		assertThat(night.crossed()).containsExactly(new QualityCrossing(
				new SourceQuality(Source.WYKOP, 116, 14,
						Map.of(FailureClass.TIMEOUT, 4L, FailureClass.FABRICATED_EVIDENCE, 10L), 5,
						QualityStatus.ABOVE_THRESHOLD),
				new SourceQuality(Source.WYKOP, 101, 1, Map.of(FailureClass.TIMEOUT, 1L), 5, QualityStatus.OK)));
		assertThat(night.qualityAlert()).contains("wykop: failed 12.1% of 116 attempts in 7 days"
				+ " (2026-11-02…2026-11-08), above its threshold 5% (the day before: 1.0% of 101 attempts)"
				+ " (timeout 3.4%, fabricated_evidence 8.6%); /admin");
	}

	/**
	 * On top of the class comment's rows (none with a thesis): Wykop's 500 Polish theses on the 3rd and an
	 * admin's attempt with 20 English ones at 12:00 on the 7th (after the previous night's summary), so Wykop
	 * goes above its threshold of 2% only tonight and crosses; Reddit's 200 Polish theses of 600 on the 3rd keep
	 * it above its 30% both nights, no crossing. Each seeded attempt is one {@code ok} attempt more of the
	 * quality window, which stays below its minimum.
	 */
	@Test
	void theLanguageLinesAndTheSourceThatCrossedItsLanguageThresholdTonight() {
		UUID wykop = post("wykop", "assessed", 1, nights.firstNight);
		UUID reddit = post("reddit", "assessed", 1, nights.firstNight);
		theses(wykop, nights.firstNight, POLISH, "2026-11-03T10:00:00Z", 500);
		theses(wykop, nights.firstNight, ENGLISH, "2026-11-07T11:00:00Z", 20);
		theses(reddit, nights.firstNight, POLISH, "2026-11-03T10:00:00Z", 200);
		theses(reddit, nights.firstNight, ENGLISH, "2026-11-03T10:00:00Z", 400);

		Night night = summary.of(List.of(nights.range, nights.retry)).orElseThrow();

		List<String> lines = night.text().lines().toList();
		assertThat(lines.subList(3, lines.size())).containsExactly(
				"wykop quality 7d (2026-11-02…2026-11-08): 8 attempts, fewer than 100, threshold not checked",
				"reddit quality 7d (2026-11-02…2026-11-08): 4 attempts, fewer than 100, threshold not checked",
				"wykop language 7d (2026-11-02…2026-11-08): other language 3.8% of 520 theses; threshold 2%;"
						+ " ABOVE THRESHOLD",
				"reddit language 7d (2026-11-02…2026-11-08): other language 33.3% of 600 theses; threshold 30%;"
						+ " ABOVE THRESHOLD",
				"Dead in admin runs since the previous night: reddit 1", "/admin");
		assertThat(night.crossed()).as("the failed attempts' measure crossed nothing").isEmpty();
		// The night before (1–7 November, cut at 02:00 on the 7th): only the 500 Polish theses.
		assertThat(night.languageCrossed()).containsExactly(new LanguageCrossing(
				new SourceLanguage(Source.WYKOP, 520, 20, 2, QualityStatus.ABOVE_THRESHOLD),
				new SourceLanguage(Source.WYKOP, 500, 0, 2, QualityStatus.OK)));
		assertThat(night.qualityAlert()).contains("wykop: other language 3.8% of 520 theses in 7 days"
				+ " (2026-11-02…2026-11-08), above its threshold 2% (the day before: 0.0% of 500 theses); /admin");
	}

	/**
	 * On top of the class comment's rows (none with a target): on Wykop's {@code gielda}, 497 targets of other
	 * names and 3 {@code Gielda} on the 3rd and an admin's attempt with 20 {@code #gielda} at 12:00 on the 7th
	 * (after the previous night's summary), so Wykop goes above its threshold of 1% only tonight and crosses; on
	 * Reddit's {@code stocks}, 30 {@code r/stocks} of 600 targets on the 3rd keep it above its 2% both nights, no
	 * crossing. The channel lines come after every language line (none here: the attempts have no thesis).
	 */
	@Test
	void theChannelLinesAndTheSourceThatCrossedItsChannelThresholdTonight() {
		UUID wykop = post("wykop", "gielda", "assessed", 1, nights.firstNight);
		UUID reddit = post("reddit", "stocks", "assessed", 1, nights.firstNight);
		targets(wykop, nights.firstNight, "PKN Orlen", "2026-11-03T10:00:00Z", 497);
		targets(wykop, nights.firstNight, "Gielda", "2026-11-03T10:00:00Z", 3);
		targets(wykop, nights.firstNight, "#gielda", "2026-11-07T11:00:00Z", 20);
		targets(reddit, nights.firstNight, "NVDA", "2026-11-03T10:00:00Z", 570);
		targets(reddit, nights.firstNight, "r/stocks", "2026-11-03T10:00:00Z", 30);

		Night night = summary.of(List.of(nights.range, nights.retry)).orElseThrow();

		List<String> lines = night.text().lines().toList();
		assertThat(lines.subList(3, lines.size())).containsExactly(
				"wykop quality 7d (2026-11-02…2026-11-08): 9 attempts, fewer than 100, threshold not checked",
				"reddit quality 7d (2026-11-02…2026-11-08): 4 attempts, fewer than 100, threshold not checked",
				"wykop channel 7d (2026-11-02…2026-11-08): channel as target 4.4% of 520 targets; threshold 1%;"
						+ " ABOVE THRESHOLD",
				"reddit channel 7d (2026-11-02…2026-11-08): channel as target 5.0% of 600 targets; threshold 2%;"
						+ " ABOVE THRESHOLD",
				"Dead in admin runs since the previous night: reddit 1", "/admin");
		assertThat(night.crossed()).as("the failed attempts' measure crossed nothing").isEmpty();
		assertThat(night.languageCrossed()).as("nor the language's").isEmpty();
		// The night before (1–7 November, cut at 02:00 on the 7th): the 500 targets of the 3rd, 3 naming gielda.
		assertThat(night.channelCrossed()).containsExactly(new ChannelCrossing(
				new SourceChannel(Source.WYKOP, 520, 23, 1, QualityStatus.ABOVE_THRESHOLD),
				new SourceChannel(Source.WYKOP, 500, 3, 1, QualityStatus.OK)));
		assertThat(night.qualityAlert()).contains("wykop: channel as target 4.4% of 520 targets in 7 days"
				+ " (2026-11-02…2026-11-08), above its threshold 1% (the day before: 0.6% of 500 targets); /admin");
	}

	@Test
	void anUnknownRunIsNoNightAndARepeatedIdCountsOnce() {
		assertThat(summary.of(List.of(nights.range, UUID.randomUUID()))).isEmpty();
		assertThat(summary.of(List.of(nights.retry, nights.retry)).orElseThrow().runs()).hasSize(1);
	}

	@Test
	void noRunIdIsRefused() {
		assertThatIllegalArgumentException().isThrownBy(() -> summary.of(List.of()))
			.withMessage("A night's summary needs at least one run id");
	}

	/** The rows of the class comment. */
	private Nights rows() {
		UUID x0 = run("retry", "succeeded", admin, "2026-11-05T12:00:00Z", null, null, 0, 0, 0);
		UUID n1 = run("range", "succeeded", SystemAccount.SCHEDULER.id(), "2026-11-06T00:30:00Z", "2026-11-03T23:00:00Z",
				"2026-11-05T22:59:59Z", 0, 0, 0);
		sourceResult(n1, "wykop", "succeeded", 5, 0, null);
		UUID x1 = run("retry", "partial", admin, "2026-11-07T10:00:00Z", null, null, 0, 0, 1);
		UUID retry = run("retry", "partial", SystemAccount.SCHEDULER.id(), "2026-11-08T00:30:00.000000Z", null, null, 1,
				0, 1);
		UUID range = run("range", "running", SystemAccount.SCHEDULER.id(), "2026-11-08T00:30:00.000001Z",
				"2026-11-05T23:00:00Z", "2026-11-07T22:59:59Z", 0, 1, 0);
		sourceResult(range, "wykop", "succeeded", 10, 1, null);
		sourceResult(range, "reddit", "failed", 0, 0, "RedditApiException: HTTP 503 " + "x".repeat(300));

		// D0: dead before the first night (X0 killed it).
		UUID d0 = post("wykop", "dead", 3, x0);
		assessment(d0, x0, false, "2026-11-05T12:01:00Z", 10, 0, 1);
		// D1: dead between the nights (X1 killed it).
		UUID d1 = post("reddit", "dead", 3, x1);
		assessment(d1, x1, false, "2026-11-07T10:01:00Z", 10, 0, 1);
		// D2: stored in the first night, failed in X1, killed by this night's retry.
		UUID d2 = post("wykop", "dead", 3, n1);
		assessment(d2, x1, false, "2026-11-07T10:02:00Z", 10, 0, 1);
		assessment(d2, retry, false, "2026-11-08T00:40:00Z", 50, 0, 5);
		// L1: a leftover of the first night, assessed in this night's retry.
		UUID l1 = post("reddit", "assessed", 1, n1);
		assessment(l1, retry, true, "2026-11-08T00:41:00Z", 200, 100, 30);
		// The first night's other new post, never assessed.
		post("wykop", "stored", 0, n1);
		// This night's new posts: ok, failed, and the prefilter's (no tokens).
		UUID p1 = post("wykop", "assessed", 1, range);
		assessment(p1, range, true, "2026-11-08T01:00:00Z", 100, 20, 10);
		UUID p2 = post("wykop", "failed", 1, range);
		assessment(p2, range, false, "2026-11-08T01:01:00Z", null, null, null);
		UUID p3 = post("wykop", "assessed", 1, range);
		assessment(p3, range, true, "2026-11-08T01:02:00Z", null, null, null);
		return new Nights(n1, retry, range);
	}

	private record Nights(UUID firstNight, UUID retry, UUID range) {
	}

	private UUID run(String kind, String status, UUID requestedBy, String createdAt, @Nullable String rangeFrom,
			@Nullable String rangeTo, int processingErrors, int skipped, int dead) {
		return jdbc.queryForObject("INSERT INTO pipeline_runs (kind, status, requested_by, created_at, started_at,"
				+ " finished_at, range_from, range_to, sources, processing_errors, skipped, dead)"
				+ " VALUES (?, ?, ?, CAST(? AS TIMESTAMPTZ), CAST(? AS TIMESTAMPTZ),"
				+ " CASE WHEN ? IN ('queued', 'running') THEN NULL ELSE CAST(? AS TIMESTAMPTZ) END,"
				+ " CAST(? AS TIMESTAMPTZ), CAST(? AS TIMESTAMPTZ),"
				+ " CASE WHEN ? = 'range' THEN ARRAY['wykop', 'reddit'] END, ?, ?, ?) RETURNING id", UUID.class, kind,
				status, requestedBy, createdAt, createdAt, status, createdAt, rangeFrom, rangeTo, kind, processingErrors,
				skipped, dead);
	}

	private void sourceResult(UUID run, String source, String status, int fetched, int skipped,
			@Nullable String error) {
		jdbc.update("INSERT INTO pipeline_run_sources (run_id, source, status, fetched, skipped, error)"
				+ " VALUES (?, ?, ?, ?, ?, ?)", run, source, status, fetched, skipped, error);
	}

	/** A post of {@code source} in {@code stage} with {@code attempts} failed attempts, first stored by {@code firstRun}. */
	private UUID post(String source, String stage, int attempts, UUID firstRun) {
		return post(source, "c", stage, attempts, firstRun);
	}

	/** {@link #post(String, String, int, UUID)} on {@code channel}. */
	private UUID post(String source, String channel, String stage, int attempts, UUID firstRun) {
		return jdbc.queryForObject("WITH raw AS (INSERT INTO raw_payloads (source, content_encoding, media_type,"
				+ " payload, sha256) VALUES (?, 'gzip', 'application/json', '\\x00', " + HASH + ") RETURNING id)"
				+ " INSERT INTO posts (source, item_type, source_item_id, channel, language, published_at, raw_payload_id,"
				+ " content_hash, stage, assessment_attempts, first_run_id)"
				+ " SELECT ?, 'post', ?, ?, ?, now(), raw.id, " + HASH + ", ?, ?, ? FROM raw RETURNING id", UUID.class,
				source, source, UUID.randomUUID().toString(), channel, Source.fromValue(source).language().value(), stage,
				attempts, firstRun);
	}

	/** An assessment of {@code post} in {@code run}; {@code null} tokens as the prefilter leaves them. */
	private void assessment(UUID post, UUID run, boolean ok, String assessedAt, @Nullable Integer inputTokens,
			@Nullable Integer cachedTokens, @Nullable Integer outputTokens) {
		jdbc.update("INSERT INTO assessments (post_id, run_id, status, failure_class, input, input_hash, output,"
				+ " violations, result_source, flex_fallback, contract_version, assessed_at, duration_ms, attempts,"
				+ " input_tokens, cached_tokens, output_tokens) VALUES (?, ?, ?, ?, '{}', " + HASH + ", CAST(? AS JSONB),"
				+ " '[]', 'model', false, 'V2', CAST(? AS TIMESTAMPTZ), 0, 1, ?, ?, ?)", post, run, ok ? "ok" : "failed",
				ok ? null : "timeout", ok ? "{}" : null, assessedAt, inputTokens, cachedTokens, outputTokens);
	}

	/**
	 * {@code count} model attempts of {@code post} in {@code run} at {@code assessedAt}: failed with
	 * {@code failureClass}, or {@code ok} when it is {@code null}.
	 */
	private void attempts(UUID post, UUID run, @Nullable FailureClass failureClass, String assessedAt, int count) {
		boolean ok = failureClass == null;
		jdbc.update("INSERT INTO assessments (post_id, run_id, status, failure_class, input, input_hash, output,"
				+ " violations, result_source, flex_fallback, contract_version, assessed_at, duration_ms, attempts)"
				+ " SELECT CAST(? AS UUID), CAST(? AS UUID), CAST(? AS TEXT), CAST(? AS TEXT), '{}', " + HASH + ","
				+ " CAST(? AS JSONB), '[]', 'model', false, 'V2', CAST(? AS TIMESTAMPTZ), 0, 1"
				+ " FROM generate_series(1, ?)", post, run, ok ? "ok" : "failed", ok ? null : failureClass.value(),
				ok ? "{}" : null, assessedAt, count);
	}

	/**
	 * One {@code ok} model attempt of {@code post} in {@code run} at {@code assessedAt} with {@code count} theses,
	 * each {@code statement}.
	 */
	private void theses(UUID post, UUID run, String statement, String assessedAt, int count) {
		jdbc.update("INSERT INTO assessments (post_id, run_id, status, input, input_hash, output, violations,"
				+ " result_source, flex_fallback, contract_version, assessed_at, duration_ms, attempts)"
				+ " VALUES (?, ?, 'ok', '{}', " + HASH + ", (SELECT jsonb_build_object('claims',"
				+ " jsonb_agg(jsonb_build_object('id', 'c' || n, 'statement', CAST(? AS TEXT))))"
				+ " FROM generate_series(1, ?) n), '[]', 'model', false, 'V2', CAST(? AS TIMESTAMPTZ), 0, 1)", post, run,
				statement, count, assessedAt);
	}

	/**
	 * One {@code ok} model attempt of {@code post} in {@code run} at {@code assessedAt} with {@code count} targets,
	 * each anchored on {@code quote}.
	 */
	private void targets(UUID post, UUID run, String quote, String assessedAt, int count) {
		jdbc.update("INSERT INTO assessments (post_id, run_id, status, input, input_hash, output, violations,"
				+ " result_source, flex_fallback, contract_version, assessed_at, duration_ms, attempts)"
				+ " VALUES (?, ?, 'ok', '{}', " + HASH + ", (SELECT jsonb_build_object('targets',"
				+ " jsonb_agg(jsonb_build_object('id', 't' || n, 'anchor', jsonb_build_object('document', 'post',"
				+ " 'field', 'title', 'quote', CAST(? AS TEXT)))))"
				+ " FROM generate_series(1, ?) n), '[]', 'model', false, 'V2', CAST(? AS TIMESTAMPTZ), 0, 1)", post, run,
				quote, count, assessedAt);
	}

	/** 02:00 in Warsaw on 8 November 2026. */
	@TestConfiguration(proxyBeanMethods = false)
	static class TestBeans {

		@Bean
		@Primary
		Clock testClock() {
			return Clock.fixed(Instant.parse("2026-11-08T01:00:00Z"), ZoneOffset.UTC);
		}

	}

}
