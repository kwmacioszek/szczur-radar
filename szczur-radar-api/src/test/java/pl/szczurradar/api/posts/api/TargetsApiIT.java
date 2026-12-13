package pl.szczurradar.api.posts.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static pl.szczurradar.api.agents.assessor.ContractFixtures.target;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import pl.szczurradar.api.TestcontainersConfiguration;
import pl.szczurradar.api.agents.assessor.ContractFixtures;
import pl.szczurradar.api.agents.assessor.contract.Assertiveness;
import pl.szczurradar.api.agents.assessor.contract.AssessmentOutputV2;
import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.Relevance;
import pl.szczurradar.api.agents.assessor.contract.Target;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.agents.assessor.validation.FailureClass;
import pl.szczurradar.api.cli.MigrateCommand;
import pl.szczurradar.api.contract.ContractFiles;
import pl.szczurradar.api.pipeline.run.PipelineRunRepository;
import pl.szczurradar.api.posts.AssessmentRepository;
import pl.szczurradar.api.posts.PostRepository;
import pl.szczurradar.api.posts.PostSeeds;
import pl.szczurradar.api.posts.PostStage;
import pl.szczurradar.api.raw.RawPayloadStore;
import pl.szczurradar.api.user.Role;
import pl.szczurradar.api.user.UserRepository;

/**
 * {@code GET /api/targets} (the catalogue of targets, S-57) on Postgres with a fixed clock: today is 20 October
 * 2026 in Warsaw (CEST, UTC+2), so yesterday is 19 October, {@code 7d} 13–19 October and {@code 30d} 20 September
 * – 19 October. The period's edges are Warsaw midnights, only the latest {@code ok} assessment of an assessed post
 * counts, the scope changes the counts and not the rows, and the name, the orders, the pages and the refusals are
 * the route's. One {@code day} instead of a period (S-59) is one Warsaw day, also when the clock changes. The exact
 * answers are compared with the shared contract files. Each test rolls back; the session rule
 * of every route is {@code AuthorizationCompletenessIT}'s.
 */
@SpringBootTest(properties = MigrateCommand.ENABLE_FLYWAY)
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, TargetsApiIT.FixedClock.class })
@Transactional
class TargetsApiIT {

	private static final String TARGETS = "/api/targets";

	/** 12:00 in Warsaw on 20 October 2026. */
	private static final Instant NOW = Instant.parse("2026-10-20T10:00:00Z");

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String INVALID_REQUEST = "{\"detail\":\"invalid_request\"}";

	@Autowired
	MockMvcTester mvc;

	@Autowired
	PostRepository posts;

	@Autowired
	AssessmentRepository assessments;

	@Autowired
	RawPayloadStore rawPayloads;

	@Autowired
	PipelineRunRepository runs;

	@Autowired
	UserRepository users;

	@Autowired
	EntityManager entityManager;

	@Autowired
	JdbcTemplate jdbc;

	private PostSeeds seeds;

	@BeforeEach
	void seeds() {
		seeds = new PostSeeds(posts, assessments, rawPayloads, runs, users, jdbc, entityManager);
	}

	/**
	 * The default page ({@code 7d}, {@code posts}, {@code investment}): XTB in three posts (two bullish, one of them
	 * hedged, and one mixed), CDR in two bearish ones, a macro topic neutral and gold not expressed; a post found
	 * not investment related and a prefiltered one count only in the scope {@code all}.
	 */
	@Test
	void theCatalogueMatchesTheSharedContract() {
		assessed("2026-10-15T08:00:00Z", target("t1", TargetKind.COMPANY, "XTB", Direction.BULLISH,
				Assertiveness.UNHEDGED), target("t2", TargetKind.COMPANY, "CDR", Direction.BEARISH, Assertiveness.UNHEDGED));
		assessed("2026-10-16T08:00:00Z", target("t1", TargetKind.COMPANY, "XTB", Direction.BULLISH,
				Assertiveness.HEDGED), target("t2", TargetKind.ASSET, "Złoto", Direction.NOT_EXPRESSED, null));
		assessed("2026-10-17T08:00:00Z", target("t1", TargetKind.COMPANY, "CDR", Direction.BEARISH,
				Assertiveness.HEDGED), target("t2", TargetKind.MACRO_TOPIC, "stopy procentowe", Direction.NEUTRAL,
						Assertiveness.UNHEDGED));
		assessed("2026-10-19T08:00:00Z", target("t1", TargetKind.COMPANY, "XTB", Direction.MIXED, null));
		notInvestment("2026-10-18T08:00:00Z");
		prefiltered("2026-10-18T09:00:00Z");

		MvcTestResult result = mvc.get().uri(TARGETS).with(asUser()).exchange();

		assertThat(result).hasStatusOk();
		ContractFiles.assertMatches(body(result), "targets-page.json");
	}

	/**
	 * One day (S-59): XTB in two posts of 15 October (bullish, and mixed), CDR in one bearish; a post found not
	 * investment related counts only in the scope {@code all}; the posts of the days around it are not counted. The
	 * answer has no period, and its first and last day are the day.
	 */
	@Test
	void theCatalogueOfADayMatchesTheSharedContract() {
		assessed("2026-10-15T08:00:00Z", target("t1", TargetKind.COMPANY, "XTB", Direction.BULLISH,
				Assertiveness.UNHEDGED), target("t2", TargetKind.COMPANY, "CDR", Direction.BEARISH, Assertiveness.UNHEDGED));
		assessed("2026-10-15T12:00:00Z", target("t1", TargetKind.COMPANY, "XTB", Direction.MIXED, null));
		notInvestment("2026-10-15T09:00:00Z");
		named("2026-10-14T08:00:00Z", "XTB");
		named("2026-10-16T08:00:00Z", "CDR");

		MvcTestResult result = mvc.get().uri(TARGETS + "?day=2026-10-15").with(asUser()).exchange();

		assertThat(result).hasStatusOk();
		ContractFiles.assertMatches(body(result), "targets-page-day.json");
	}

	/**
	 * A day is one Warsaw day, midnight to midnight: 23:30 of the day before and 00:30 of the next one are out, 00:30
	 * and 23:30 of the day in — on an ordinary day, on the 23 hours of 29 March 2026 (CET to CEST) and on the 25 hours
	 * of 25 October 2026 (CEST to CET), a day to come that the route takes like any other. Yesterday as a day is the
	 * period {@code yesterday} but for the period's name, and a day without posts gives zeros.
	 */
	@Test
	void aDayIsOneWarsawDayAlsoWhenTheClockChanges() {
		named("2026-10-14T21:30:00Z", "przed");
		named("2026-10-14T22:30:00Z", "poczatek");
		named("2026-10-15T21:30:00Z", "koniec");
		named("2026-10-15T22:30:00Z", "po");
		named("2026-03-28T22:30:00Z", "marzec-przed");
		named("2026-03-28T23:30:00Z", "marzec-poczatek");
		named("2026-03-29T21:30:00Z", "marzec-koniec");
		named("2026-03-29T22:30:00Z", "marzec-po");
		named("2026-10-24T21:30:00Z", "pazdziernik-przed");
		named("2026-10-24T22:30:00Z", "pazdziernik-poczatek");
		named("2026-10-25T22:30:00Z", "pazdziernik-koniec");
		named("2026-10-25T23:30:00Z", "pazdziernik-po");
		named("2026-10-19T08:00:00Z", "wczoraj");

		JsonNode ordinary = get("day=2026-10-15");
		JsonNode spring = get("day=2026-03-29");
		JsonNode autumn = get("day=2026-10-25");

		assertThat(keys(ordinary)).containsExactlyInAnyOrder("poczatek", "koniec");
		assertThat(keys(spring)).containsExactlyInAnyOrder("marzec-poczatek", "marzec-koniec");
		assertThat(keys(autumn)).containsExactlyInAnyOrder("pazdziernik-poczatek", "pazdziernik-koniec");
		assertThat(List.of(ordinary, spring, autumn)).extracting(page -> page.get("period").isNull() + ":"
				+ page.get("from").asString() + ".." + page.get("to").asString() + ":" + page.at("/scopeCounts/all").asInt())
			.containsExactly("true:2026-10-15..2026-10-15:2", "true:2026-03-29..2026-03-29:2",
					"true:2026-10-25..2026-10-25:2");
		JsonNode yesterday = get("period=yesterday");
		JsonNode day = get("day=2026-10-19");
		for (String field : List.of("items", "total", "from", "to", "scopeCounts")) {
			assertThat(day.get(field)).as(field).isEqualTo(yesterday.get(field));
		}
		JsonNode empty = get("day=2026-11-30&scope=all");
		assertThat(empty.get("items")).isEmpty();
		assertThat(empty.get("total").asInt()).isZero();
		assertThat(empty.get("scopeCounts")).isEqualTo(counts(0, 0));
	}

	/** A day's catalogue takes the period's name, scope, order and pages. */
	@Test
	void aDayTakesTheNameTheScopeTheOrderAndThePages() {
		assessed("2026-10-15T08:00:00Z", target("t1", "Orlen", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t2", "PKN Orlen", Direction.BEARISH, Assertiveness.UNHEDGED));
		assessed("2026-10-15T09:00:00Z", target("t1", "Orlen", Direction.BEARISH, Assertiveness.UNHEDGED),
				target("t2", "Dino", Direction.BULLISH, Assertiveness.UNHEDGED));
		notInvestment("2026-10-15T10:00:00Z");
		named("2026-10-16T08:00:00Z", "Orlen");

		assertThat(rows(get("day=2026-10-15"))).containsExactly("orlen:Orlen:company:2:1:1:0",
				"dino:Dino:company:1:1:0:0", "pkn orlen:PKN Orlen:company:1:0:1:0");
		assertThat(names(get("day=2026-10-15&order=name&size=2&page=1"))).containsExactly("PKN Orlen");
		JsonNode named = get("day=2026-10-15&q=orlen&scope=all");
		assertThat(names(named)).containsExactly("Orlen", "PKN Orlen");
		assertThat(named.get("scope").asString()).isEqualTo("all");
		assertThat(named.get("scopeCounts")).isEqualTo(counts(2, 2));
		assertThat(get("day=2026-10-15").get("scopeCounts")).isEqualTo(counts(2, 3));
	}

	/**
	 * Warsaw days ending yesterday: 23:59 of D-1 is in, 00:00 of today out; 00:00 of D-7 is in {@code 7d}, a second
	 * before it only in {@code 30d}; {@code yesterday} starts at 00:00 of D-1.
	 */
	@Test
	void thePeriodIsWarsawDaysEndingYesterday() {
		named("2026-10-19T21:59:00Z", "koniec-wczoraj");
		named("2026-10-19T22:00:00Z", "dzis");
		named("2026-10-18T22:00:00Z", "poczatek-wczoraj");
		named("2026-10-18T21:59:59Z", "przedwczoraj");
		named("2026-10-12T22:00:00Z", "poczatek-7d");
		named("2026-10-12T21:59:59Z", "przed-7d");
		named("2026-09-19T22:00:00Z", "poczatek-30d");
		named("2026-09-19T21:59:59Z", "przed-30d");

		JsonNode yesterday = get("period=yesterday");
		JsonNode week = get("period=7d");
		JsonNode month = get("period=30d");

		assertThat(keys(yesterday)).containsExactlyInAnyOrder("koniec-wczoraj", "poczatek-wczoraj");
		assertThat(keys(week)).containsExactlyInAnyOrder("koniec-wczoraj", "poczatek-wczoraj", "przedwczoraj",
				"poczatek-7d");
		assertThat(keys(month)).containsExactlyInAnyOrder("koniec-wczoraj", "poczatek-wczoraj", "przedwczoraj",
				"poczatek-7d", "przed-7d", "poczatek-30d");
		assertThat(List.of(yesterday, week, month)).extracting(page -> page.get("period").asString() + ":"
				+ page.get("from").asString() + ".." + page.get("to").asString() + ":" + page.at("/scopeCounts/all").asInt())
			.containsExactly("yesterday:2026-10-19..2026-10-19:2", "7d:2026-10-13..2026-10-19:4",
					"30d:2026-09-20..2026-10-19:6");
		assertThat(keys(get(""))).as("the default period").isEqualTo(keys(week));
	}

	/**
	 * A post counts by its latest {@code ok} assessment only: a newer failed attempt does not hide it, an older
	 * {@code ok} one is not counted next to a newer one; a post that is not assessed (failed, though it once had an
	 * {@code ok} attempt) is not in the catalogue.
	 */
	@Test
	void onlyTheLatestOkAssessmentCounts() {
		UUID failedLater = seeds.post(PostStage.ASSESSED, 1, "2026-10-15T08:00:00Z");
		seeds.ok(failedLater, "2026-10-16T08:00:00Z", output(target("t1", "XTB", Direction.BULLISH,
				Assertiveness.UNHEDGED)));
		seeds.failed(failedLater, "2026-10-17T08:00:00Z", FailureClass.SCHEMA_VIOLATION);
		UUID reassessed = seeds.post(PostStage.ASSESSED, 0, "2026-10-15T09:00:00Z");
		seeds.ok(reassessed, "2026-10-16T08:00:00Z", output(target("t1", "CDR", Direction.BULLISH,
				Assertiveness.UNHEDGED)));
		seeds.ok(reassessed, "2026-10-17T08:00:00Z", output(target("t1", "KGHM", Direction.BEARISH,
				Assertiveness.UNHEDGED)));
		UUID failed = seeds.post(PostStage.FAILED, 2, "2026-10-15T10:00:00Z");
		seeds.ok(failed, "2026-10-16T08:00:00Z", output(target("t1", "PZU", Direction.BULLISH,
				Assertiveness.UNHEDGED)));

		JsonNode page = get("");

		assertThat(rows(page)).containsExactly("kghm:KGHM:company:1:0:1:0", "xtb:XTB:company:1:1:0:0");
		assertThat(page.at("/scopeCounts/all").asInt()).isEqualTo(2);
	}

	/**
	 * The scope changes the counts, not the rows: a post found not investment related and a prefiltered one have no
	 * targets, so they give no row in either scope, and only {@code all} counts them.
	 */
	@Test
	void theScopeChangesTheCountsNotTheRows() {
		assessed("2026-10-15T08:00:00Z", target("t1", "XTB", Direction.BULLISH, Assertiveness.UNHEDGED));
		notInvestment("2026-10-16T08:00:00Z");
		prefiltered("2026-10-17T08:00:00Z");

		JsonNode investment = get("scope=investment");
		JsonNode all = get("scope=all");

		assertThat(rows(investment)).containsExactly("xtb:XTB:company:1:1:0:0");
		assertThat(rows(all)).isEqualTo(rows(investment));
		assertThat(investment.get("scope").asString()).isEqualTo("investment");
		assertThat(all.get("scope").asString()).isEqualTo("all");
		assertThat(investment.get("scopeCounts")).isEqualTo(all.get("scopeCounts"));
		assertThat(investment.at("/scopeCounts/investment").asInt()).isEqualTo(1);
		assertThat(investment.at("/scopeCounts/all").asInt()).isEqualTo(3);
	}

	/**
	 * Case and a leading {@code #} make one target ({@code #orlen}, {@code Orlen}, {@code ORLEN}), {@code Orlenu}
	 * stays apart; a post with two targets of one key in different stances counts once, as other. {@code q} with
	 * {@code #} and capitals finds every key containing it, and the counts of the scopes are then the posts with
	 * such a target, equal in both.
	 */
	@Test
	void theNameFindsTheKeysContainingIt() {
		assessed("2026-10-15T08:00:00Z", target("t1", "#orlen", Direction.BULLISH, Assertiveness.UNHEDGED));
		assessed("2026-10-15T09:00:00Z", target("t1", "Orlen", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t2", "ORLEN", Direction.BEARISH, Assertiveness.UNHEDGED));
		assessed("2026-10-15T10:00:00Z", target("t1", "Orlenu", Direction.BEARISH, Assertiveness.UNHEDGED),
				target("t2", "PKN Orlen", Direction.BULLISH, Assertiveness.UNHEDGED));
		assessed("2026-10-15T11:00:00Z", target("t1", "XTB", Direction.BULLISH, Assertiveness.UNHEDGED));
		notInvestment("2026-10-16T08:00:00Z");

		JsonNode all = get("");
		JsonNode named = get("q=" + "%23ORLEN");

		assertThat(rows(all)).containsExactly("orlen:#orlen:company:2:1:0:1", "orlenu:Orlenu:company:1:0:1:0",
				"pkn orlen:PKN Orlen:company:1:1:0:0", "xtb:XTB:company:1:1:0:0");
		assertThat(all.get("scopeCounts")).isEqualTo(counts(4, 5));
		assertThat(rows(named)).containsExactly("orlen:#orlen:company:2:1:0:1", "orlenu:Orlenu:company:1:0:1:0",
				"pkn orlen:PKN Orlen:company:1:1:0:0");
		assertThat(named.get("total").asInt()).isEqualTo(3);
		assertThat(named.get("scopeCounts")).isEqualTo(counts(3, 3));
		assertThat(get("q=" + "%23ORLEN&scope=all").get("scopeCounts")).isEqualTo(counts(3, 3));
		assertThat(get("q=kghm").get("total").asInt()).isZero();
		assertThat(get("q=kghm").get("scopeCounts")).isEqualTo(counts(0, 0));
		assertThat(get("q=%20%23%20").get("scopeCounts")).as("a blank name is no condition").isEqualTo(counts(4, 5));
	}

	/**
	 * {@code posts}: the most posts first, a tie by name in Polish collation; {@code name}: {@code lotos} before
	 * {@code łódź} ({@code ł} a letter after {@code l}), {@code Ćma} before {@code Dino}.
	 */
	@Test
	void bothOrdersAreTotalAndPolish() {
		assessed("2026-10-15T08:00:00Z", target("t1", "łódź", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t2", "lotos", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t3", "Dino", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t4", "Ćma", Direction.BULLISH, Assertiveness.UNHEDGED));
		assessed("2026-10-15T09:00:00Z", target("t1", "Dino", Direction.BEARISH, Assertiveness.UNHEDGED));

		assertThat(names(get("order=posts"))).containsExactly("Dino", "Ćma", "lotos", "łódź");
		assertThat(names(get("order=name"))).containsExactly("Ćma", "Dino", "lotos", "łódź");
		assertThat(get("order=name").get("order").asString()).isEqualTo("name");
		assertThat(get("").get("order").asString()).isEqualTo("posts");
	}

	@Test
	void pagesCutTheOrderAndAPagePastTheEndIsEmpty() {
		assessed("2026-10-15T08:00:00Z", target("t1", "a", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t2", "b", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t3", "c", Direction.BULLISH, Assertiveness.UNHEDGED));

		JsonNode first = get("order=name&size=2");
		JsonNode second = get("order=name&size=2&page=1");
		JsonNode past = get("order=name&size=2&page=5");

		assertThat(names(first)).containsExactly("a", "b");
		assertThat(names(second)).containsExactly("c");
		assertThat(past.get("items")).isEmpty();
		assertThat(List.of(first, second, past)).extracting(page -> page.get("page").asInt() + ":"
				+ page.get("size").asInt() + ":" + page.get("total").asInt())
			.containsExactly("0:2:3", "1:2:3", "5:2:3");
		assertThat(get("").get("size").asInt()).as("the default size").isEqualTo(50);
	}

	/** Only contract values, the page's bounds and a {@code q} the database can take. */
	@Test
	void badParametersAreAnInvalidRequest() {
		for (String query : List.of("period=today", "period=7D", "period=LAST_7_DAYS", "order=BULLISH",
				"order=POSTS", "scope=zzz", "scope=ALL", "size=101", "size=0", "page=-1",
				"page=21474837&size=100", "q=" + "x".repeat(101))) {
			assertThat(mvc.get().uri(TARGETS + "?" + query).with(asUser())).as(query)
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo(INVALID_REQUEST);
		}
		assertThat(mvc.get().uri(UriComponentsBuilder.fromPath(TARGETS).queryParam("q", "a\u0000b").build().encode()
			.toUri()).with(asUser())).hasStatus(HttpStatus.BAD_REQUEST).bodyJson().isStrictlyEqualTo(INVALID_REQUEST);
		assertThat(mvc.get().uri(TARGETS + "?q=" + "x".repeat(100)).with(asUser())).hasStatusOk();
	}

	/**
	 * A day is exactly {@code yyyy-MM-dd} with a year 1–9999, as the feed's {@code from} and {@code to}, and never
	 * together with a period; the widest days the rule allows reach the database without an error.
	 */
	@Test
	void badDaysAndADayWithAPeriodAreAnInvalidRequest() {
		for (String query : List.of("day=2026-13-01", "day=15.10.2026", "day=%2B10000-01-01", "day=0000-12-31",
				"day=2026-10-15Z", "day=2026-10-15%2B02:00", "day=2026-2-01", "day=2026-02-29", "day=yesterday",
				"day=2026-10-15&period=7d", "period=yesterday&day=2026-10-19")) {
			assertThat(mvc.get().uri(URI.create(TARGETS + "?" + query)).with(asUser())).as(query)
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo(INVALID_REQUEST);
		}
		assertThat(get("day=0001-01-01").get("from").asString()).isEqualTo("0001-01-01");
		assertThat(get("day=9999-12-31").get("to").asString()).isEqualTo("9999-12-31");
	}

	@Test
	void withoutASessionIs401() {
		assertThat(mvc.get().uri(TARGETS)).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	/** An assessed post published at {@code publishedAt} whose latest {@code ok} assessment has {@code targets}. */
	private void assessed(String publishedAt, Target... targets) {
		seeds.ok(seeds.post(PostStage.ASSESSED, 0, publishedAt), "2026-10-19T23:00:00Z", output(targets));
	}

	/** An assessed post with one target named {@code key}, bullish. */
	private void named(String publishedAt, String key) {
		assessed(publishedAt, target("t1", key, Direction.BULLISH, Assertiveness.UNHEDGED));
	}

	/** An assessed post the model found not investment related: no targets (contract-v2.md D15). */
	private void notInvestment(String publishedAt) {
		UUID post = seeds.post(PostStage.ASSESSED, 0, publishedAt);
		seeds.ok(post, "2026-10-19T23:00:00Z",
				new AssessmentOutputV2(Relevance.NOT_INVESTMENT_RELATED, List.of(), List.of(), List.of(), List.of()));
	}

	/** An assessed post without content, decided by the prefilter: no targets. */
	private void prefiltered(String publishedAt) {
		seeds.prefiltered(seeds.post(PostStage.ASSESSED, 0, publishedAt), "2026-10-19T23:00:00Z");
	}

	private static AssessmentOutputV2 output(Target... targets) {
		return ContractFixtures.investment(List.of(targets), List.of());
	}

	/** {@code GET /api/targets?query} ({@code query} encoded already) as a user: 200, its JSON. */
	private JsonNode get(String query) {
		MvcTestResult result = mvc.get().uri(URI.create(TARGETS + (query.isEmpty() ? "" : "?" + query))).with(asUser())
			.exchange();
		assertThat(result).as(query).hasStatusOk();
		return JSON.readTree(body(result));
	}

	/** The rows as {@code key:name:kind:posts:bullish:bearish:other}, in the page's order. */
	private static List<String> rows(JsonNode page) {
		List<String> rows = new ArrayList<>();
		page.get("items")
			.forEach(item -> rows.add(item.get("key").asString() + ":" + item.get("name").asString() + ":"
					+ item.get("kind").asString() + ":" + item.get("posts").asLong() + ":" + item.get("bullish").asLong()
					+ ":" + item.get("bearish").asLong() + ":" + item.get("other").asLong()));
		return rows;
	}

	private static List<String> keys(JsonNode page) {
		List<String> keys = new ArrayList<>();
		page.get("items").forEach(item -> keys.add(item.get("key").asString()));
		return keys;
	}

	private static List<String> names(JsonNode page) {
		List<String> names = new ArrayList<>();
		page.get("items").forEach(item -> names.add(item.get("name").asString()));
		return names;
	}

	private static JsonNode counts(int investment, int all) {
		return JSON.readTree("{\"investment\":" + investment + ",\"all\":" + all + "}");
	}

	private static String body(MvcTestResult result) {
		return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
	}

	private static RequestPostProcessor asUser() {
		return user(UUID.randomUUID().toString()).roles(Role.USER.name());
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
