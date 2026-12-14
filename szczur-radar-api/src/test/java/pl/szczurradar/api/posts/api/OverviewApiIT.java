package pl.szczurradar.api.posts.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static pl.szczurradar.api.agents.assessor.ContractFixtures.target;

import java.net.URI;
import java.nio.charset.StandardCharsets;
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
import pl.szczurradar.api.raw.RawPayloadStore;
import pl.szczurradar.api.user.Role;
import pl.szczurradar.api.user.UserRepository;

/**
 * {@code GET /api/overview} (the day's overview, S-59) on Postgres with the clock of {@code TargetsApiIT}: today is
 * 20 October 2026 in Warsaw, so the default day is 19 October. The overview's numbers are those of the day's
 * catalogue ({@code GET /api/targets?day=}): its targets, the sum of its rows' posts in three stances, and its first
 * three rows in the order {@code posts}, each with its three newest posts as a target's card shows them; the posts of
 * each source add up to the scope's count, a post outside the investment scope changes only the scope {@code all},
 * and a day without posts names the latest earlier day with some. The exact answers are compared with the shared
 * contract files. Each test rolls back; the session rule of every route is {@code AuthorizationCompletenessIT}'s.
 */
@SpringBootTest(properties = MigrateCommand.ENABLE_FLYWAY)
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, TargetsApiIT.FixedClock.class })
@Transactional
class OverviewApiIT {

	private static final String OVERVIEW = "/api/overview";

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
	 * 16 October: a Reddit post with a title naming Orlen bullish hedged and bearish (one other stance, shown as two)
	 * and XTB bullish; a Wykop entry with XTB bullish and CDR bearish; a Wykop entry found not
	 * investment related and a prefiltered Reddit post, which count only in the scope {@code all}. XTB first, then
	 * CDR and Orlen, one post each, by name. A post of 15 October is not counted, and the day has posts, so no
	 * earlier day.
	 */
	@Test
	void theOverviewMatchesTheSharedContract() {
		UUID reddit = seeds.redditPost("stocks", PostStage.ASSESSED, 0, "2026-10-16T08:00:00Z");
		jdbc.update("UPDATE posts SET title = 'Orlen po wynikach' WHERE id = ?", reddit);
		ok(reddit, target("t1", "Orlen", Direction.BULLISH, Assertiveness.HEDGED),
				target("t2", "Orlen", Direction.BEARISH, Assertiveness.UNHEDGED),
				target("t3", "XTB", Direction.BULLISH, Assertiveness.UNHEDGED));
		assessed("2026-10-16T09:00:00Z", target("t1", "XTB", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t2", "CDR", Direction.BEARISH, Assertiveness.UNHEDGED));
		notInvestment("2026-10-16T10:00:00Z");
		seeds.prefiltered(seeds.redditPost("investing", PostStage.ASSESSED, 0, "2026-10-16T11:00:00Z"),
				"2026-10-19T23:00:00Z");
		named("2026-10-15T08:00:00Z", "XTB");

		MvcTestResult result = mvc.get().uri(OVERVIEW + "?day=2026-10-16").with(asUser()).exchange();

		assertThat(result).hasStatusOk();
		ContractFiles.assertMatches(body(result), "overview.json");
	}

	/**
	 * 18 October has no post; the latest earlier one, of 16 October, is outside the investment scope, and still the
	 * day's overview names its day; those of 14 October are older, that of 19 October later.
	 */
	@Test
	void anEmptyDayMatchesTheSharedContract() {
		named("2026-10-14T08:00:00Z", "XTB");
		notInvestment("2026-10-16T08:00:00Z");
		named("2026-10-19T08:00:00Z", "CDR");

		MvcTestResult result = mvc.get().uri(OVERVIEW + "?day=2026-10-18").with(asUser()).exchange();

		assertThat(result).hasStatusOk();
		ContractFiles.assertMatches(body(result), "overview-empty.json");
	}

	/**
	 * The numbers are the day's catalogue: {@code targets} its rows, {@code stances} the sum of their posts and of
	 * the three stances, {@code top} its first three rows in the order {@code posts} — a tie on the third place goes
	 * to the first name in Polish collation ({@code Ćma} before {@code Dino} and {@code lotos}) —; the posts of the
	 * sources add up to the count of the scope, in both scopes.
	 */
	@Test
	void theNumbersAreTheDaysCatalogue() {
		assessed("2026-10-15T06:00:00Z", target("t1", "Zabka", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t2", "XTB", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t3", "Dino", Direction.BEARISH, Assertiveness.UNHEDGED));
		assessed("2026-10-15T07:00:00Z", target("t1", "Zabka", Direction.BEARISH, Assertiveness.UNHEDGED),
				target("t2", "XTB", Direction.NEUTRAL, Assertiveness.UNHEDGED),
				target("t3", "lotos", Direction.BULLISH, Assertiveness.UNHEDGED));
		UUID reddit = seeds.redditPost("stocks", PostStage.ASSESSED, 0, "2026-10-15T08:00:00Z");
		ok(reddit, target("t1", "zabka", Direction.MIXED, null),
				target("t2", "Ćma", Direction.BULLISH, Assertiveness.UNHEDGED));
		notInvestment("2026-10-15T09:00:00Z");
		seeds.prefiltered(seeds.redditPost("stocks", PostStage.ASSESSED, 0, "2026-10-15T10:00:00Z"),
				"2026-10-19T23:00:00Z");
		named("2026-10-16T08:00:00Z", "Dino");

		JsonNode overview = get("day=2026-10-15");
		JsonNode all = get("day=2026-10-15&scope=all");
		JsonNode catalogue = get("/api/targets", "day=2026-10-15&order=posts&size=100");

		JsonNode items = catalogue.get("items");
		long posts = 0;
		long bullish = 0;
		long bearish = 0;
		long other = 0;
		for (JsonNode item : items) {
			posts += item.get("posts").asLong();
			bullish += item.get("bullish").asLong();
			bearish += item.get("bearish").asLong();
			other += item.get("other").asLong();
		}
		assertThat(numbers(overview))
			.isEqualTo(items.size() + ":" + posts + ":" + bullish + ":" + bearish + ":" + other)
			.isEqualTo("5:8:4:2:2");
		assertThat(overview.get("stances").asLong()).isEqualTo(
				overview.get("bullish").asLong() + overview.get("bearish").asLong() + overview.get("other").asLong());
		assertThat(rows(overview.get("top"))).containsExactly("zabka:Zabka:company:3:1:1:1", "xtb:XTB:company:2:1:0:1",
				"ćma:Ćma:company:1:1:0:0");
		assertThat(rows(overview.get("top"))).isEqualTo(rows(items).subList(0, 3));
		assertThat(overview.get("scopeCounts")).isEqualTo(catalogue.get("scopeCounts")).isEqualTo(counts(3, 5));
		assertThat(sources(overview)).containsExactly("wykop:2", "reddit:1");
		assertThat(sources(all)).containsExactly("wykop:3", "reddit:2");
		for (JsonNode answer : List.of(overview, all)) {
			long sum = 0;
			for (JsonNode source : answer.get("sources")) {
				sum += source.get("posts").asLong();
			}
			assertThat(sum).isEqualTo(answer.at("/scopeCounts/" + answer.get("scope").asString()).asLong());
		}
	}

	/**
	 * A card of the day is its key's card of the day: a post with targets of the key in two stances is one post of the
	 * key, other, with both its stances; "(ostrożnie)" comes from the post's latest {@code ok} assessment, an older
	 * one with another assertiveness changes nothing. At most the three newest posts, newest first.
	 */
	@Test
	void aCardOfTheDayIsItsKeysCardOfTheDay() {
		UUID twoStances = seeds.post(PostStage.ASSESSED, 0, "2026-10-15T12:00:00Z");
		seeds.ok(twoStances, "2026-10-18T23:00:00Z", output(target("t1", "Orlen", Direction.BULLISH,
				Assertiveness.UNHEDGED)));
		seeds.ok(twoStances, "2026-10-19T23:00:00Z", output(target("t1", "Orlen", Direction.BULLISH,
				Assertiveness.HEDGED), target("t2", "ORLEN", Direction.BEARISH, Assertiveness.UNHEDGED)));
		UUID nowUnhedged = seeds.post(PostStage.ASSESSED, 0, "2026-10-15T11:00:00Z");
		seeds.ok(nowUnhedged, "2026-10-18T23:00:00Z", output(target("t1", "Orlen", Direction.BULLISH,
				Assertiveness.HEDGED)));
		seeds.ok(nowUnhedged, "2026-10-19T23:00:00Z", output(target("t1", "Orlen", Direction.BULLISH,
				Assertiveness.UNHEDGED)));
		UUID third = assessed("2026-10-15T10:00:00Z", target("t1", "#orlen", Direction.BEARISH,
				Assertiveness.UNHEDGED));
		assessed("2026-10-15T09:00:00Z", target("t1", "Orlen", Direction.BEARISH, Assertiveness.UNHEDGED));

		JsonNode overview = get("day=2026-10-15");
		JsonNode card = get("/api/targets/card", "key=orlen&day=2026-10-15");

		JsonNode orlen = overview.get("top").get(0);
		assertThat(rows(overview.get("top"))).containsExactly("orlen:Orlen:company:4:1:2:1");
		assertThat(statements(orlen)).containsExactly(twoStances + ":bullish(ostrożnie),bearish",
				nowUnhedged + ":bullish", third + ":bearish");
		assertThat(orlen.get("statements")).isEqualTo(JSON.valueToTree(List.of(card.get("statements").get(0),
				card.get("statements").get(1), card.get("statements").get(2))));
		assertThat(numbers(overview)).isEqualTo("1:4:1:2:1");
	}

	/**
	 * Posts outside the investment scope — found not investment related, prefiltered — change only the counts of
	 * the scope {@code all} and its sources: not the targets, the stances, the cards, the investment count nor its
	 * sources.
	 */
	@Test
	void postsOutsideTheInvestmentScopeChangeOnlyTheScopeAll() {
		assessed("2026-10-15T08:00:00Z", target("t1", "XTB", Direction.BULLISH, Assertiveness.UNHEDGED));
		JsonNode before = get("day=2026-10-15");
		JsonNode beforeAll = get("day=2026-10-15&scope=all");
		notInvestment("2026-10-15T09:00:00Z");
		seeds.prefiltered(seeds.redditPost("stocks", PostStage.ASSESSED, 0, "2026-10-15T10:00:00Z"),
				"2026-10-19T23:00:00Z");

		JsonNode after = get("day=2026-10-15");
		JsonNode afterAll = get("day=2026-10-15&scope=all");

		assertThat(after).isEqualTo(JSON.readTree(before.toString().replace("\"all\":1", "\"all\":3")));
		assertThat(sources(beforeAll)).containsExactly("wykop:1");
		assertThat(sources(afterAll)).containsExactly("wykop:2", "reddit:1");
		for (String field : List.of("day", "scopeCounts", "targets", "stances", "bullish", "bearish", "other", "top",
				"earlierDay")) {
			assertThat(afterAll.get(field)).as(field).isEqualTo(after.get(field));
		}
		assertThat(after.get("scopeCounts")).isEqualTo(counts(1, 3));
		assertThat(afterAll.get("scope").asString()).isEqualTo("all");
	}

	/**
	 * A day is one Warsaw day, midnight to midnight: 23:30 of the day before and 00:30 of the next one are out, also
	 * on the 25 hours of 25 October 2026; without {@code day} it is yesterday, 19 October.
	 */
	@Test
	void aDayIsOneWarsawDay() {
		named("2026-10-14T21:30:00Z", "przed");
		named("2026-10-14T22:30:00Z", "poczatek");
		named("2026-10-15T21:30:00Z", "koniec");
		named("2026-10-15T22:30:00Z", "po");
		named("2026-10-24T21:30:00Z", "pazdziernik-przed");
		named("2026-10-24T22:30:00Z", "pazdziernik-poczatek");
		named("2026-10-25T22:30:00Z", "pazdziernik-koniec");
		named("2026-10-25T23:30:00Z", "pazdziernik-po");
		named("2026-10-18T21:59:59Z", "przedwczoraj");
		named("2026-10-18T22:00:00Z", "wczoraj");

		JsonNode ordinary = get("day=2026-10-15");
		JsonNode autumn = get("day=2026-10-25");
		JsonNode yesterday = get("");

		assertThat(keys(ordinary)).containsExactlyInAnyOrder("poczatek", "koniec");
		assertThat(keys(autumn)).containsExactlyInAnyOrder("pazdziernik-poczatek", "pazdziernik-koniec");
		assertThat(List.of(ordinary, autumn)).extracting(answer -> answer.get("day").asString() + ":"
				+ answer.at("/scopeCounts/all").asInt() + ":" + answer.get("targets").asInt())
			.containsExactly("2026-10-15:2:2", "2026-10-25:2:2");
		assertThat(yesterday.get("day").asString()).isEqualTo("2026-10-19");
		assertThat(keys(yesterday)).containsExactly("wczoraj");
		assertThat(yesterday).isEqualTo(get("day=2026-10-19"));
	}

	/**
	 * The earlier day is only for a day without a post of either scope: the Warsaw day of the latest earlier post
	 * (22:30 UTC of 14 October is 15 October in Warsaw), of either scope; none without an earlier post. A day whose
	 * only post is outside the investment scope has posts, so no earlier day, though its investment scope is empty.
	 */
	@Test
	void anEarlierDayIsOnlyForADayWithoutPosts() {
		assertThat(get("day=2026-10-17").get("earlierDay").isNull()).as("no post at all").isTrue();
		named("2026-10-12T08:00:00Z", "XTB");
		named("2026-10-14T22:30:00Z", "CDR");
		notInvestment("2026-10-17T08:00:00Z");
		named("2026-10-19T08:00:00Z", "Dino");

		assertThat(get("day=2026-10-16").get("earlierDay").asString()).isEqualTo("2026-10-15");
		assertThat(get("day=2026-10-15").get("earlierDay").isNull()).isTrue();
		assertThat(get("day=2026-10-14").get("earlierDay").asString()).isEqualTo("2026-10-12");
		assertThat(get("day=2026-10-12").get("earlierDay").isNull()).isTrue();
		assertThat(get("day=2026-10-11").get("earlierDay").isNull()).as("nothing earlier").isTrue();
		assertThat(get("day=2026-10-18&scope=all").get("earlierDay").asString()).isEqualTo("2026-10-17");
		JsonNode outOfScope = get("day=2026-10-17");
		assertThat(outOfScope.get("earlierDay").isNull()).isTrue();
		assertThat(outOfScope.get("scopeCounts")).isEqualTo(counts(0, 1));
		assertThat(outOfScope.get("sources")).isEmpty();
		assertThat(numbers(outOfScope)).isEqualTo("0:0:0:0:0");
		assertThat(outOfScope.get("top")).isEmpty();
		assertThat(get("day=9999-12-31").get("earlierDay").asString()).as("a day to come").isEqualTo("2026-10-19");
	}

	/** A day is exactly {@code yyyy-MM-dd} with a year 1–9999, as the catalogue's; a scope only a contract value. */
	@Test
	void badParametersAreAnInvalidRequest() {
		for (String query : List.of("day=2026-13-01", "day=15.10.2026", "day=%2B10000-01-01", "day=0000-12-31",
				"day=2026-10-15Z", "day=2026-10-15%2B02:00", "day=2026-2-01", "day=2026-02-29", "day=yesterday",
				"scope=zzz", "scope=ALL")) {
			assertThat(mvc.get().uri(URI.create(OVERVIEW + "?" + query)).with(asUser())).as(query)
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo(INVALID_REQUEST);
		}
		assertThat(get("day=0001-01-01").get("day").asString()).isEqualTo("0001-01-01");
		assertThat(get("day=0001-01-01").get("earlierDay").isNull()).isTrue();
	}

	@Test
	void withoutASessionIs401() {
		assertThat(mvc.get().uri(OVERVIEW)).hasStatus(HttpStatus.UNAUTHORIZED);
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

	/** {@code GET /api/overview?query} ({@code query} encoded already) as a user: 200, its JSON. */
	private JsonNode get(String query) {
		return get(OVERVIEW, query);
	}

	/** {@code GET path?query} ({@code query} encoded already) as a user: 200, its JSON. */
	private JsonNode get(String path, String query) {
		MvcTestResult result = mvc.get().uri(URI.create(path + (query.isEmpty() ? "" : "?" + query))).with(asUser())
			.exchange();
		assertThat(result).as(query).hasStatusOk();
		return JSON.readTree(body(result));
	}

	/** The overview's numbers as {@code targets:stances:bullish:bearish:other}. */
	private static String numbers(JsonNode overview) {
		return overview.get("targets").asLong() + ":" + overview.get("stances").asLong() + ":"
				+ overview.get("bullish").asLong() + ":" + overview.get("bearish").asLong() + ":"
				+ overview.get("other").asLong();
	}

	/** The catalogue's items or the overview's cards as {@code key:name:kind:posts:bullish:bearish:other}. */
	private static List<String> rows(JsonNode rows) {
		List<String> found = new ArrayList<>();
		rows.forEach(row -> found.add(row.get("key").asString() + ":" + row.get("name").asString() + ":"
				+ row.get("kind").asString() + ":" + row.get("posts").asLong() + ":" + row.get("bullish").asLong() + ":"
				+ row.get("bearish").asLong() + ":" + row.get("other").asLong()));
		return found;
	}

	/** The keys of the overview's cards. */
	private static List<String> keys(JsonNode overview) {
		List<String> keys = new ArrayList<>();
		overview.get("top").forEach(card -> keys.add(card.get("key").asString()));
		return keys;
	}

	/** The overview's sources as {@code source:posts}, in its order. */
	private static List<String> sources(JsonNode overview) {
		List<String> sources = new ArrayList<>();
		overview.get("sources")
			.forEach(source -> sources.add(source.get("source").asString() + ":" + source.get("posts").asLong()));
		return sources;
	}

	/** A card's statements as {@code postId:direction(ostrożnie),…}, in its order. */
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
