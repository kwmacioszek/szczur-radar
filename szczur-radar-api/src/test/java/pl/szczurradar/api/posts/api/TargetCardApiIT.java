package pl.szczurradar.api.posts.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static pl.szczurradar.api.agents.assessor.ContractFixtures.target;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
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
import pl.szczurradar.api.cli.MigrateCommand;
import pl.szczurradar.api.contract.ContractFiles;
import pl.szczurradar.api.pipeline.run.PipelineRunRepository;
import pl.szczurradar.api.posts.AssessmentRepository;
import pl.szczurradar.api.posts.PostRepository;
import pl.szczurradar.api.posts.PostSeeds;
import pl.szczurradar.api.posts.PostStage;
import pl.szczurradar.api.posts.TargetCatalog;
import pl.szczurradar.api.raw.RawPayloadStore;
import pl.szczurradar.api.user.Role;
import pl.szczurradar.api.user.UserRepository;

/**
 * {@code GET /api/targets/card} (a target's card, S-58) on Postgres with the clock of {@code TargetsApiIT}: today is
 * 20 October 2026 in Warsaw, so {@code 7d} is 13–19 October. The card is the catalogue's row of its key with the key's
 * newest posts: case and a leading {@code #} make one key, a form or a longer phrase another; a post's stances are its
 * different directions and hedging, hedging from its latest {@code ok} assessment; at most 20 posts, newest first.
 * One {@code day} instead of a period (S-59) is one Warsaw day, as the catalogue's. The exact answers are compared
 * with the shared contract files. Each test rolls back; the session rule of every
 * route is {@code AuthorizationCompletenessIT}'s.
 */
@SpringBootTest(properties = MigrateCommand.ENABLE_FLYWAY)
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, TargetsApiIT.FixedClock.class })
@Transactional
class TargetCardApiIT {

	private static final String CARD = "/api/targets/card";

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
	 * Orlen in three posts of the week: a Reddit post with a title, bullish hedged and bearish ({@code #orlen}), so
	 * other with two stances; a Wykop entry without a title or an author, bullish twice ({@code ORLEN}, {@code Orlen}),
	 * one stance; a Wykop entry mixed, without assertiveness. {@code PKN Orlen} and {@code Orlenu} are other targets.
	 */
	@Test
	void theCardMatchesTheSharedContract() {
		UUID reddit = seeds.redditPost("stocks", PostStage.ASSESSED, 0, "2026-10-18T08:00:00Z");
		jdbc.update("UPDATE posts SET title = 'Orlen po wynikach' WHERE id = ?", reddit);
		ok(reddit, target("t1", "Orlen", Direction.BULLISH, Assertiveness.HEDGED),
				target("t2", "#orlen", Direction.BEARISH, Assertiveness.UNHEDGED),
				target("t3", "PKN Orlen", Direction.BULLISH, Assertiveness.UNHEDGED));
		UUID withoutAuthor = seeds.post(PostStage.ASSESSED, 0, "2026-10-17T08:00:00Z");
		jdbc.update("UPDATE posts SET author = NULL WHERE id = ?", withoutAuthor);
		ok(withoutAuthor, target("t1", "ORLEN", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t2", "Orlen", Direction.BULLISH, Assertiveness.UNHEDGED));
		assessed("2026-10-15T08:00:00Z", target("t1", "Orlen", Direction.MIXED, null),
				target("t2", "Orlenu", Direction.BEARISH, Assertiveness.UNHEDGED));

		MvcTestResult result = mvc.get().uri(CARD + "?key=orlen").with(asUser()).exchange();

		assertThat(result).hasStatusOk();
		ContractFiles.assertMatches(body(result), "target-card.json");
	}

	/**
	 * The card of one day (S-59): Orlen in two posts of 16 October, a Reddit post bullish hedged and a Wykop entry
	 * bearish; its posts of the days around are not counted. The answer has no period, and its first and last day are
	 * the day.
	 */
	@Test
	void theCardOfADayMatchesTheSharedContract() {
		UUID reddit = seeds.redditPost("stocks", PostStage.ASSESSED, 0, "2026-10-16T08:00:00Z");
		jdbc.update("UPDATE posts SET title = 'Orlen po wynikach' WHERE id = ?", reddit);
		ok(reddit, target("t1", "Orlen", Direction.BULLISH, Assertiveness.HEDGED));
		assessed("2026-10-16T06:00:00Z", target("t1", "Orlen", Direction.BEARISH, Assertiveness.UNHEDGED));
		named("2026-10-15T08:00:00Z", "Orlen");
		named("2026-10-17T08:00:00Z", "Orlen");

		MvcTestResult result = mvc.get().uri(CARD + "?key=orlen&day=2026-10-16").with(asUser()).exchange();

		assertThat(result).hasStatusOk();
		ContractFiles.assertMatches(body(result), "target-card-day.json");
	}

	/**
	 * A day's card is the key's row of the day's catalogue, its posts those of the Warsaw day alone (23:30 of the day
	 * before and 00:30 of the next one out, also on the 25 hours of 25 October 2026), and yesterday as a day is the
	 * period {@code yesterday} but for the period's name.
	 */
	@Test
	void aDaysCardIsItsKeysRowOfTheDaysCatalogue() {
		named("2026-10-14T21:30:00Z", "CDR");
		named("2026-10-14T22:30:00Z", "CDR");
		named("2026-10-15T21:30:00Z", "cdr");
		named("2026-10-15T22:30:00Z", "CDR");
		assessed("2026-10-15T08:00:00Z", target("t1", "CDR", Direction.BEARISH, Assertiveness.UNHEDGED),
				target("t2", "#cdr", Direction.BULLISH, Assertiveness.UNHEDGED));
		named("2026-10-24T21:30:00Z", "CDR");
		named("2026-10-24T22:30:00Z", "CDR");
		named("2026-10-25T22:30:00Z", "CDR");
		named("2026-10-25T23:30:00Z", "CDR");
		named("2026-10-19T08:00:00Z", "CDR");

		JsonNode catalogue = get("/api/targets", "day=2026-10-15");
		JsonNode card = get(CARD, "key=cdr&day=2026-10-15");

		assertThat(catalogue.get("items")).hasSize(1);
		JsonNode row = catalogue.get("items").get(0);
		for (String field : List.of("key", "name", "kind", "posts", "bullish", "bearish", "other")) {
			assertThat(card.get(field)).as(field).isEqualTo(row.get(field));
		}
		assertThat(numbers(card)).isEqualTo("CDR:3:2:0:1");
		assertThat(card.get("statements")).hasSize(3);
		assertThat(card.get("period").isNull()).isTrue();
		assertThat(card.get("from").asString() + ".." + card.get("to").asString()).isEqualTo("2026-10-15..2026-10-15");
		assertThat(numbers(get(CARD, "key=cdr&day=2026-10-25"))).isEqualTo("CDR:2:2:0:0");
		JsonNode yesterday = get(CARD, "key=cdr&period=yesterday");
		JsonNode day = get(CARD, "key=cdr&day=2026-10-19&scope=all");
		for (String field : List.of("name", "kind", "from", "to", "scopeCounts", "posts", "bullish", "bearish", "other",
				"statements")) {
			assertThat(day.get(field)).as(field).isEqualTo(yesterday.get(field));
		}
		assertThat(day.get("scope").asString()).isEqualTo("all");
	}

	/** A key no post of the period names: zeros, named by the key as normalized, no kind, no statements; not 404. */
	@Test
	void aKeyWithoutPostsIsAnEmptyCard() {
		assessed("2026-10-15T08:00:00Z", target("t1", "XTB", Direction.BULLISH, Assertiveness.UNHEDGED));

		MvcTestResult result = mvc.get().uri(URI.create(CARD + "?key=%23KGHM")).with(asUser()).exchange();

		assertThat(result).hasStatusOk();
		ContractFiles.assertMatches(body(result), "target-card-empty.json");
	}

	/**
	 * Every row of the catalogue is its key's card: the same name, kind and counts, and the posts naming the key in
	 * both scopes. {@code #orlen}, {@code Orlen} and {@code ORLEN} are one card, {@code Orlenu} and
	 * {@code PKN Orlen} each their own.
	 */
	@Test
	void eachCardIsItsKeysRowOfTheCatalogue() {
		assessed("2026-10-01T08:00:00Z", target("t1", "#orlen", Direction.BULLISH, Assertiveness.UNHEDGED));
		assessed("2026-10-15T09:00:00Z", target("t1", "Orlen", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t2", "ORLEN", Direction.BEARISH, Assertiveness.HEDGED));
		assessed("2026-10-15T10:00:00Z", target("t1", "Orlenu", Direction.BEARISH, Assertiveness.UNHEDGED),
				target("t2", "PKN Orlen", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t3", TargetKind.ASSET, "Złoto", Direction.NOT_EXPRESSED, null));
		assessed("2026-10-16T11:00:00Z", target("t1", "Orlen", Direction.NEUTRAL, Assertiveness.UNHEDGED),
				target("t2", TargetKind.ASSET, "złoto", Direction.BULLISH, Assertiveness.UNHEDGED));
		notInvestment("2026-10-16T12:00:00Z");

		JsonNode catalogue = get("/api/targets", "period=30d&size=100");

		assertThat(catalogue.get("items")).hasSize(4);
		catalogue.get("items").forEach(row -> {
			JsonNode card = get(CARD, UriComponentsBuilder.newInstance()
				.queryParam("key", row.get("key").asString())
				.queryParam("period", "30d")
				.build()
				.encode()
				.getQuery());
			assertThat(card.get("key")).isEqualTo(row.get("key"));
			for (String field : List.of("name", "kind", "posts", "bullish", "bearish", "other")) {
				assertThat(card.get(field)).as(row.get("key") + " " + field).isEqualTo(row.get(field));
			}
			assertThat(card.get("scopeCounts")).isEqualTo(counts(row.get("posts").asInt(), row.get("posts").asInt()));
			assertThat(card.get("statements")).hasSize(row.get("posts").asInt());
		});
		assertThat(numbers(get(CARD, "key=ORLEN&period=30d"))).isEqualTo("Orlen:3:1:0:2");
		assertThat(numbers(get(CARD, "key=orlenu&period=30d"))).isEqualTo("Orlenu:1:0:1:0");
	}

	/**
	 * "(ostrożnie)" comes from the post's latest {@code ok} assessment, by the target's position in it: an older
	 * {@code ok} assessment with another assertiveness changes nothing, whichever was stored first, and a direction
	 * without assertiveness is not hedged.
	 */
	@Test
	void hedgingIsTheLatestOkAssessments() {
		UUID nowUnhedged = seeds.post(PostStage.ASSESSED, 0, "2026-10-17T08:00:00Z");
		seeds.ok(nowUnhedged, "2026-10-19T23:00:00Z", output(target("t1", "XTB", Direction.BULLISH,
				Assertiveness.HEDGED), target("t2", "Orlen", Direction.BULLISH, Assertiveness.UNHEDGED)));
		seeds.ok(nowUnhedged, "2026-10-18T23:00:00Z", output(target("t1", "Orlen", Direction.BULLISH,
				Assertiveness.HEDGED)));
		UUID nowHedged = seeds.post(PostStage.ASSESSED, 0, "2026-10-16T08:00:00Z");
		seeds.ok(nowHedged, "2026-10-18T23:00:00Z", output(target("t1", "Orlen", Direction.BULLISH,
				Assertiveness.UNHEDGED)));
		seeds.ok(nowHedged, "2026-10-19T23:00:00Z", output(target("t1", "XTB", Direction.BULLISH,
				Assertiveness.UNHEDGED), target("t2", "Orlen", Direction.BULLISH, Assertiveness.HEDGED)));
		assessed("2026-10-15T08:00:00Z", target("t1", "Orlen", Direction.NOT_EXPRESSED, null));

		JsonNode card = get(CARD, "key=orlen");

		assertThat(statements(card)).containsExactly(nowUnhedged + ":bullish", nowHedged + ":bullish(ostrożnie)",
				statementOf(card, 2) + ":not_expressed");
	}

	/** At most 20 posts, newest first; two posts published at once by id, descending; the counts count them all. */
	@Test
	void theTwentyNewestPostsAreTheStatements() {
		List<UUID> older = new ArrayList<>();
		for (int hour = 0; hour < 22; hour++) {
			older.add(assessed(Instant.parse("2026-10-14T08:00:00Z").plusSeconds(hour * 3600L).toString(),
					target("t1", "CDR", Direction.BEARISH, Assertiveness.UNHEDGED)));
		}
		UUID first = assessed("2026-10-16T08:00:00Z", target("t1", "CDR", Direction.BULLISH, Assertiveness.UNHEDGED));
		UUID second = assessed("2026-10-16T08:00:00Z", target("t1", "cdr", Direction.BULLISH, Assertiveness.UNHEDGED));
		UUID greater = PostSeeds.greater(first, second);
		List<String> expected = new ArrayList<>(List.of(greater.toString(),
				(greater.equals(first) ? second : first).toString()));
		older.reversed().stream().limit(18).forEach(post -> expected.add(post.toString()));

		JsonNode card = get(CARD, "key=cdr");

		assertThat(numbers(card)).isEqualTo("CDR:24:2:22:0");
		List<String> ids = new ArrayList<>();
		card.get("statements").forEach(statement -> ids.add(statement.get("postId").asString()));
		assertThat(ids).isEqualTo(expected);
	}

	/**
	 * The catalogue's period — Warsaw days ending yesterday — and scope: the scope changes nothing but itself, and
	 * a post outside the investment scope is in no card.
	 */
	@Test
	void thePeriodAndTheScopeAreTheCatalogues() {
		named("2026-10-12T21:59:59Z", "CDR");
		named("2026-10-12T22:00:00Z", "CDR");
		named("2026-10-19T22:00:00Z", "CDR");
		notInvestment("2026-10-15T08:00:00Z");

		JsonNode week = get(CARD, "key=cdr");
		JsonNode month = get(CARD, "key=cdr&period=30d");
		JsonNode yesterday = get(CARD, "key=cdr&period=yesterday");
		JsonNode all = get(CARD, "key=cdr&scope=all");

		assertThat(List.of(week, month, yesterday)).extracting(card -> card.get("period").asString() + ":"
				+ card.get("from").asString() + ".." + card.get("to").asString() + ":" + card.get("posts").asInt() + ":"
				+ card.get("statements").size())
			.containsExactly("7d:2026-10-13..2026-10-19:1:1", "30d:2026-09-20..2026-10-19:2:2",
					"yesterday:2026-10-19..2026-10-19:0:0");
		assertThat(week.get("scope").asString()).isEqualTo("investment");
		assertThat(all.get("scope").asString()).isEqualTo("all");
		assertThat(all.get("scopeCounts")).isEqualTo(week.get("scopeCounts")).isEqualTo(counts(1, 1));
		assertThat(all.get("statements")).isEqualTo(week.get("statements"));
	}

	/** A key with a {@code /} or a space goes as a query parameter; the key is equal, not contained. */
	@Test
	void aKeyMayHaveASlashOrASpace() {
		assessed("2026-10-15T08:00:00Z", target("t1", TargetKind.ASSET, "USD/PLN", Direction.BEARISH,
				Assertiveness.UNHEDGED), target("t2", "PKN Orlen", Direction.BULLISH, Assertiveness.UNHEDGED));
		assessed("2026-10-16T08:00:00Z", target("t1", "Orlen", Direction.BULLISH, Assertiveness.UNHEDGED));

		JsonNode currency = get(CARD, encoded("usd/pln"));
		JsonNode phrase = get(CARD, encoded(" #PKN  Orlen "));

		assertThat(currency.get("key").asString()).isEqualTo("usd/pln");
		assertThat(numbers(currency)).isEqualTo("USD/PLN:1:0:1:0");
		assertThat(currency.get("kind").asString()).isEqualTo("asset");
		assertThat(phrase.get("key").asString()).isEqualTo("pkn orlen");
		assertThat(numbers(phrase)).isEqualTo("PKN Orlen:1:1:0:0");
		assertThat(numbers(get(CARD, "key=orlen"))).isEqualTo("Orlen:1:1:0:0");
	}

	/**
	 * A key longer than 400 UTF-16 units or empty once normalized, and the catalogue's bad values; a key the
	 * catalogue may have — over 100 UTF-16 units once normalized — is a card.
	 */
	@Test
	void badParametersAreAnInvalidRequest() {
		for (String query : List.of("", "key=", "key=%23", "key=%20%23%20", "key=" + "x".repeat(TargetCatalog.MAX_KEY_LENGTH + 1),
				"key=orlen&period=today", "key=orlen&period=LAST_7_DAYS", "key=orlen&scope=ALL",
				"key=orlen&scope=zzz", "key=orlen&day=2026-02-29", "key=orlen&day=2026-10-15Z",
				"key=orlen&day=%2B10000-01-01", "key=orlen&day=0000-12-31", "key=orlen&day=15.10.2026",
				"key=orlen&day=2026-10-15&period=7d", "key=orlen&period=yesterday&day=2026-10-19")) {
			assertThat(mvc.get().uri(URI.create(CARD + (query.isEmpty() ? "" : "?" + query))).with(asUser()))
				.as(query)
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo(INVALID_REQUEST);
		}
		assertThat(mvc.get().uri(CARD + "?key=" + "x".repeat(TargetCatalog.MAX_KEY_LENGTH)).with(asUser())).hasStatusOk();
		// An anchor of 100 code points beyond the BMP: 200 UTF-16 units, a key of the catalogue.
		String astral = "\uD835\uDC00".repeat(100);
		assertThat(mvc.get().uri(CARD + "?key={key}", astral).with(asUser())).as("100 code points, 200 units")
			.hasStatusOk()
			.bodyJson()
			.extractingPath("$.key")
			.isEqualTo(astral);
	}

	@Test
	void withoutASessionIs401() {
		assertThat(mvc.get().uri(CARD + "?key=orlen")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	/** An assessed post published at {@code publishedAt} whose latest {@code ok} assessment has {@code targets}. */
	private UUID assessed(String publishedAt, Target... targets) {
		UUID post = seeds.post(PostStage.ASSESSED, 0, publishedAt);
		ok(post, targets);
		return post;
	}

	private void ok(UUID post, Target... targets) {
		seeds.ok(post, "2026-10-19T23:00:00Z", output(targets));
	}

	/** An assessed post with one target named {@code name}, bullish. */
	private void named(String publishedAt, String name) {
		assessed(publishedAt, target("t1", name, Direction.BULLISH, Assertiveness.UNHEDGED));
	}

	/** An assessed post the model found not investment related: no targets (contract-v2.md D15). */
	private void notInvestment(String publishedAt) {
		UUID post = seeds.post(PostStage.ASSESSED, 0, publishedAt);
		seeds.ok(post, "2026-10-19T23:00:00Z",
				new AssessmentOutputV2(Relevance.NOT_INVESTMENT_RELATED, List.of(), List.of(), List.of(), List.of()));
	}

	private static AssessmentOutputV2 output(Target... targets) {
		return ContractFixtures.investment(List.of(targets), List.of());
	}

	/** {@code key} as the query of a card, encoded. */
	private static String encoded(String key) {
		return UriComponentsBuilder.newInstance().queryParam("key", key).build().encode().getQuery();
	}

	/** {@code GET path?query} ({@code query} encoded already) as a user: 200, its JSON. */
	private JsonNode get(String path, String query) {
		MvcTestResult result = mvc.get().uri(URI.create(path + (query.isEmpty() ? "" : "?" + query))).with(asUser())
			.exchange();
		assertThat(result).as(query).hasStatusOk();
		return JSON.readTree(body(result));
	}

	/** The card as {@code name:posts:bullish:bearish:other}. */
	private static String numbers(JsonNode card) {
		return card.get("name").asString() + ":" + card.get("posts").asLong() + ":" + card.get("bullish").asLong() + ":"
				+ card.get("bearish").asLong() + ":" + card.get("other").asLong();
	}

	/** The statements as {@code postId:direction(ostrożnie),…}, in the card's order. */
	private static List<String> statements(JsonNode card) {
		List<String> statements = new ArrayList<>();
		card.get("statements").forEach(statement -> {
			List<String> stances = new ArrayList<>();
			statement.get("stances")
				.forEach(stance -> stances.add(stance.get("direction").asString()
						+ (stance.get("hedged").asBoolean() ? "(ostrożnie)" : "")));
			statements.add(statement.get("postId").asString() + ":" + String.join(",", stances));
		});
		return statements;
	}

	private static String statementOf(JsonNode card, int index) {
		return card.get("statements").get(index).get("postId").asString();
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

}
