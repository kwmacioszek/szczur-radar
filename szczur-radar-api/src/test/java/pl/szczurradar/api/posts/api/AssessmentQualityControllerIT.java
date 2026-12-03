package pl.szczurradar.api.posts.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import java.nio.charset.StandardCharsets;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import pl.szczurradar.api.TestcontainersConfiguration;
import pl.szczurradar.api.agents.assessor.validation.FailureClass;
import pl.szczurradar.api.cli.MigrateCommand;
import pl.szczurradar.api.contract.ContractFiles;
import pl.szczurradar.api.posts.AssessmentRepository;
import pl.szczurradar.api.sources.Source;
import pl.szczurradar.api.user.Role;
import pl.szczurradar.api.user.SystemAccount;

/**
 * {@code GET /api/admin/assessment-quality} on Postgres with a fixed clock (today is 12 March 2025 in Warsaw, so
 * the window is 6–12 March): who may read it and the exact answer, compared with the shared contract files, with
 * the three measures (S-35's failed attempts, S-36's theses in another language than their post, S-60's targets
 * naming their post's channel), the language measure missing when the theses' query throws and the channel measure
 * missing when the targets' query throws (a spied {@link AssessmentRepository}). Attempts are stored as the
 * pipeline leaves them; each test rolls back. Every route's session rule:
 * {@code AuthorizationCompletenessIT} and {@code AdminRoleIT} (every mapped route under {@code /api/admin/}, S-40).
 */
@SpringBootTest(properties = MigrateCommand.ENABLE_FLYWAY)
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, AssessmentQualityControllerIT.FixedClock.class })
@Transactional
class AssessmentQualityControllerIT {

	private static final String QUALITY = "/api/admin/assessment-quality";

	/** 11:00 in Warsaw on 12 March 2025. */
	private static final Instant NOW = Instant.parse("2025-03-12T10:00:00Z");

	private static final String HASH = "'" + "0".repeat(64) + "'";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** A thesis with evidence of Polish (a Polish letter). */
	private static final String PL = "Spółka zyska na obniżkach stóp";

	/** A thesis with evidence of English (two function words and more). */
	private static final String EN = "The company will beat the estimates";

	/** A thesis without evidence of either language: no violation, still a thesis. */
	private static final String UNDECIDED = "CDR 2025";

	/** Wykop's channel ({@code posts.channel}), as every Wykop post has it. */
	private static final String GIELDA = "gielda";

	/** A subreddit as Reddit's payload spells it. */
	private static final String STOCKS = "stocks";

	/** Ten targets of a Polish post, none naming the channel; {@code giełda} (diacritics) is not {@code gielda}. */
	private static final List<String> WYKOP_TARGETS = List.of("CDR", "Orlen", "KGHM", "PKO BP", "PZU", "LPP",
			"Allegro", "Dino", "XTB", "giełda");


	@Autowired
	MockMvcTester mvc;

	@Autowired
	JdbcTemplate jdbc;

	@MockitoSpyBean
	AssessmentRepository assessments;

	private UUID cron;

	private UUID wykop;

	private UUID reddit;

	@BeforeEach
	void seed() {
		cron =jdbc.queryForObject("INSERT INTO pipeline_runs (kind, status, requested_by, created_at, started_at,"
				+ " finished_at, range_from, range_to, sources) VALUES ('range', 'succeeded', ?, now(), now(), now(),"
				+ " now(), now(), ARRAY['wykop', 'reddit']) RETURNING id", UUID.class, SystemAccount.SCHEDULER.id());
		wykop = post("wykop", GIELDA);
		reddit = post("reddit", STOCKS);
	}

	@Test
	void withoutASessionIs401() {
		assertThat(mvc.get().uri(QUALITY)).hasStatus(401);
	}

	@Test
	void aUserWithoutTheAdminRoleIs403() {
		assertThat(mvc.get().uri(QUALITY).with(user(UUID.randomUUID().toString()).roles(Role.USER.name())))
			.hasStatus(403);
	}

	/**
	 * Failed attempts: Wykop at 5.0 % of 200, its threshold exactly: {@code ok}; Reddit at 33.3 % of 120 against
	 * 25 %: {@code above_threshold}. The prefilter's attempts and those of 5 March (the day before the window) are
	 * not counted. Theses in another language: Wykop at 2.0 % of 500 (English ones on Polish posts), its threshold
	 * exactly: {@code ok}; Reddit at 30.1 % of 501 (Polish ones on English posts) against 30 %:
	 * {@code above_threshold}; an undecided thesis is counted, never as another language. Targets naming the channel:
	 * Wykop at 1.0 % of 500 ({@code #Gielda} on 5 of its posts' assessments), its threshold exactly: {@code ok};
	 * Reddit at 10.2 % of 501 ({@code r/stocks}, {@code /r/Stocks}) against 2 %: {@code above_threshold};
	 * {@code giełda} and {@code stocks.} do not name the channel.
	 */
	@Test
	void theWindowMatchesTheSharedContract() {
		attempts(wykop, null, "model", "2025-03-06T10:00:00Z", 50);
		assessed(wykop, "2025-03-06T10:00:00Z", 40, List.of(PL, PL, PL, UNDECIDED), WYKOP_TARGETS);
		assessed(wykop, "2025-03-06T10:00:00Z", 60, List.of(PL, PL, PL, UNDECIDED), List.of());
		attempts(wykop, null, "model", "2025-03-12T09:00:00Z", 30);
		assessed(wykop, "2025-03-12T09:00:00Z", 5, List.of(EN, PL, PL, PL, PL, PL, PL, PL, PL, UNDECIDED),
				List.of("#Gielda", "CDR", "Orlen", "KGHM", "PKO BP", "PZU", "LPP", "Allegro", "Dino", "XTB"));
		assessed(wykop, "2025-03-12T09:00:00Z", 5, List.of(EN, PL, PL, PL, PL, PL, PL, PL, PL, UNDECIDED),
				WYKOP_TARGETS);
		attempts(wykop, FailureClass.SCHEMA_VIOLATION, "model", "2025-03-08T10:00:00Z", 4);
		attempts(wykop, FailureClass.FABRICATED_EVIDENCE, "model", "2025-03-11T10:00:00Z", 6);
		attempts(wykop, null, "prefilter", "2025-03-08T10:00:00Z", 30);
		attempts(wykop, FailureClass.TIMEOUT, "model", "2025-03-05T22:59:00Z", 50);
		attempts(reddit, null, "model", "2025-03-07T10:00:00Z", 29);
		assessed(reddit, "2025-03-07T10:00:00Z", 50, List.of(PL, PL, PL, EN, EN, EN, EN, EN, EN, UNDECIDED),
				List.of("r/stocks", "AAPL", "MSFT", "NVDA", "TSLA", "AMZN", "GOOG", "META", "SPY", "stocks."));
		assessed(reddit, "2025-03-07T10:00:00Z", 1, List.of(PL), List.of("/r/Stocks"));
		attempts(reddit, FailureClass.SCHEMA_VIOLATION, "model", "2025-03-07T10:00:00Z", 20);
		attempts(reddit, FailureClass.FABRICATED_EVIDENCE, "model", "2025-03-09T10:00:00Z", 15);
		attempts(reddit, FailureClass.DOMAIN_INVARIANT_VIOLATION, "model", "2025-03-10T10:00:00Z", 5);

		assertMatches("assessment-quality.json");
	}

	/**
	 * Below {@code minAttempts}, {@code minTheses} and {@code minTargets} the thresholds are not checked: Wykop with
	 * no failed attempt, 46 theses, one in English, and 46 targets, one naming the channel; Reddit with one failed
	 * attempt and no thesis or target at all (its language and channel counted as none, still below the minimum).
	 */
	@Test
	void fewAttemptsMatchTheSharedContract() {
		assessed(wykop, "2025-03-10T10:00:00Z", 45, List.of(PL), List.of("CDR"));
		assessed(wykop, "2025-03-10T10:00:00Z", 1, List.of(EN), List.of("gielda"));
		attempts(reddit, null, "model", "2025-03-10T10:00:00Z", 2);
		attempts(reddit, FailureClass.PROVIDER_ERROR, "model", "2025-03-11T10:00:00Z", 1);

		assertMatches("assessment-quality-few-attempts.json");
	}

	/**
	 * The theses' query throws: every source's {@code language} is {@code null}, the failed attempts and the targets
	 * as usual.
	 */
	@Test
	void withoutTheThesesTheFailedAttemptsStillMatchTheSharedContract() {
		assessed(wykop, "2025-03-10T10:00:00Z", 120, List.of(PL), List.of("CDR"));
		attempts(wykop, FailureClass.SCHEMA_VIOLATION, "model", "2025-03-11T10:00:00Z", 3);
		attempts(reddit, null, "model", "2025-03-10T10:00:00Z", 2);
		doThrow(new QueryTimeoutException("test: the theses' query timed out")).when(assessments)
			.findModelStatements(any(), any());

		assertMatches("assessment-quality-language-unavailable.json");
	}

	/**
	 * The targets' query throws: every source's {@code channel} is {@code null}, the failed attempts and the theses
	 * as usual — read after the theses, apart, so the theses' read is not lost with it.
	 */
	@Test
	void withoutTheTargetsTheOtherMeasuresStillMatchTheSharedContract() {
		assessed(wykop, "2025-03-10T10:00:00Z", 120, List.of(PL, PL, PL, PL, PL), List.of("CDR"));
		attempts(wykop, FailureClass.SCHEMA_VIOLATION, "model", "2025-03-11T10:00:00Z", 3);
		attempts(reddit, null, "model", "2025-03-10T10:00:00Z", 2);
		doThrow(new QueryTimeoutException("test: the targets' query timed out")).when(assessments)
			.findModelTargets(any(), any());

		assertMatches("assessment-quality-channel-unavailable.json");
	}

	@Test
	void withoutAnAttemptInTheWindowThereIsNoSource() {
		attempts(wykop, null, "prefilter", "2025-03-10T10:00:00Z", 5);

		assertThat(mvc.get().uri(QUALITY).with(admin())).hasStatusOk()
			.bodyJson()
			.isStrictlyEqualTo("""
					{"from":"2025-03-06","to":"2025-03-12","windowDays":7,"minAttempts":100,"minTheses":500,
					"minTargets":500,"sources":[]}""");
	}

	private void assertMatches(String file) {
		MvcTestResult result = mvc.get().uri(QUALITY).with(admin()).exchange();

		assertThat(result).hasStatusOk();
		ContractFiles.assertMatches(new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8),
				file);
	}

	private static RequestPostProcessor admin() {
		return user(UUID.randomUUID().toString()).roles(Role.ADMIN.name());
	}

	/** A post of {@code source} from {@code channel}, first stored by the cron's run. */
	private UUID post(String source, String channel) {
		return jdbc.queryForObject("WITH raw AS (INSERT INTO raw_payloads (source, content_encoding, media_type,"
				+ " payload, sha256) VALUES (?, 'gzip', 'application/json', '\\x00', " + HASH + ") RETURNING id)"
				+ " INSERT INTO posts (source, item_type, source_item_id, channel, language, published_at, raw_payload_id,"
				+ " content_hash, stage, assessment_attempts, first_run_id)"
				+ " SELECT ?, 'post', ?, ?, ?, now(), raw.id, " + HASH + ", 'assessed', 1, ? FROM raw RETURNING id",
				UUID.class, source, source, UUID.randomUUID().toString(), channel,
				Source.fromValue(source).language().value(), cron);
	}

	/**
	 * {@code count} attempts of {@code post} in the cron's run at {@code assessedAt}, by {@code resultSource}:
	 * failed with {@code failureClass}, or {@code ok} when it is {@code null}.
	 */
	private void attempts(UUID post, @Nullable FailureClass failureClass, String resultSource, String assessedAt,
			int count) {
		insert(post, failureClass, resultSource, assessedAt, count, failureClass == null ? "{}" : null);
	}

	/**
	 * {@code count} successful attempts of {@code post} with a model call at {@code assessedAt}, each with
	 * {@code statements} as its theses and a target anchored on each of {@code quotes}.
	 */
	private void assessed(UUID post, String assessedAt, int count, List<String> statements, List<String> quotes) {
		insert(post, null, "model", assessedAt, count, output(statements, quotes));
	}

	/** An output with {@code statements} as its claims and a target anchored on each of {@code quotes}. */
	private static String output(List<String> statements, List<String> quotes) {
		return JSON.writeValueAsString(Map.of("claims",
				statements.stream().map(statement -> Map.of("statement", statement)).toList(), "targets",
				quotes.stream().map(quote -> Map.of("anchor", Map.of("quote", quote))).toList()));
	}

	private void insert(UUID post, @Nullable FailureClass failureClass, String resultSource, String assessedAt,
			int count, @Nullable String output) {
		boolean ok = failureClass == null;
		jdbc.update("INSERT INTO assessments (post_id, run_id, status, failure_class, input, input_hash, output,"
				+ " violations, result_source, flex_fallback, contract_version, assessed_at, duration_ms, attempts)"
				+ " SELECT CAST(? AS UUID), CAST(? AS UUID), CAST(? AS TEXT), CAST(? AS TEXT), '{}', " + HASH + ","
				+ " CAST(? AS JSONB), '[]', CAST(? AS TEXT), false, 'V2', CAST(? AS TIMESTAMPTZ), 0, 1"
				+ " FROM generate_series(1, ?)", post, cron, ok ? "ok" : "failed", ok ? null : failureClass.value(),
				output, resultSource, assessedAt, count);
	}

	/** Today is {@link #NOW}; UTC like the application's clock. */
	@TestConfiguration(proxyBeanMethods = false)
	static class FixedClock {

		@Bean
		@Primary
		Clock testClock() {
			return Clock.fixed(NOW, ZoneOffset.UTC);
		}

	}

}
