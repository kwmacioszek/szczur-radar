package pl.szczurradar.api.posts.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static pl.szczurradar.api.agents.assessor.ContractFixtures.target;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import jakarta.persistence.EntityManager;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import pl.szczurradar.api.TestcontainersConfiguration;
import pl.szczurradar.api.agents.assessor.ContractFixtures;
import pl.szczurradar.api.agents.assessor.Prefilter;
import pl.szczurradar.api.agents.assessor.contract.Assertiveness;
import pl.szczurradar.api.agents.assessor.contract.AssessmentOutputV2;
import pl.szczurradar.api.agents.assessor.contract.ContractJson;
import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.Flag;
import pl.szczurradar.api.agents.assessor.contract.ItemType;
import pl.szczurradar.api.agents.assessor.contract.Modifier;
import pl.szczurradar.api.agents.assessor.contract.Relevance;
import pl.szczurradar.api.agents.assessor.contract.Target;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.agents.assessor.validation.FailureClass;
import pl.szczurradar.api.cli.MigrateCommand;
import pl.szczurradar.api.contract.ContractFiles;
import pl.szczurradar.api.pipeline.run.PipelineRunRepository;
import pl.szczurradar.api.posts.AssessmentRepository;
import pl.szczurradar.api.posts.Post;
import pl.szczurradar.api.posts.PostFilter;
import pl.szczurradar.api.posts.PostRepository;
import pl.szczurradar.api.posts.PostSeeds;
import pl.szczurradar.api.posts.PostStage;
import pl.szczurradar.api.posts.TargetCatalog;
import pl.szczurradar.api.raw.RawPayloadStore;
import pl.szczurradar.api.user.Role;
import pl.szczurradar.api.user.User;
import pl.szczurradar.api.user.UserRepository;

/**
 * {@code GET /api/posts} (the feed), {@code GET /api/posts/{id}} and {@code /raw} (one assessed post and its
 * raw payload), {@code GET /api/admin/posts/failed} and {@code POST /api/admin/posts/restore}: order, pages,
 * totals, which posts, the latest attempt with its tie rule, the raw payload shown without a changed value,
 * the feed filter (FR-011a) with its days of publication (FR-035), the feed's order (FR-008, S-54), and restoring
 * dead posts (S-33; it starts no run). Each test rolls back.
 */
@SpringBootTest(properties = MigrateCommand.ENABLE_FLYWAY)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class PostsApiIT {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String POST_NOT_FOUND = "{\"detail\":\"post_not_found\"}";

	private static final String TECHNICAL_ERROR = "IllegalStateException: a bug in the mapper";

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

	@Test
	void theFeedIsAssessedPostsNewestFirstWithTheirLatestOkAssessment() {
		UUID older = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		UUID newer = seeds.post(PostStage.ASSESSED, 1, "2026-10-01T09:00:00Z");
		UUID failed = seeds.post(PostStage.FAILED, 1, "2026-10-01T10:00:00Z");
		UUID dead = seeds.post(PostStage.DEAD, 3, "2026-10-01T11:00:00Z");
		UUID stored = seeds.post(PostStage.STORED, 0, "2026-10-01T12:00:00Z");
		seeds.ok(older, "2026-10-02T08:00:00Z");
		seeds.failed(newer, "2026-10-02T08:00:00Z", FailureClass.SCHEMA_VIOLATION);
		seeds.ok(newer, "2026-10-02T09:00:00Z");

		MvcTestResult result = mvc.get().uri("/api/posts").with(asUser()).exchange();

		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.items[*].id").asArray()
			.containsExactly(newer.toString(), older.toString())
			.doesNotContain(failed.toString(), dead.toString(), stored.toString());
		assertThat(result).bodyJson().extractingPath("$.total").isEqualTo(2);
		assertThat(result).bodyJson().extractingPath("$.size").isEqualTo(50);
		assertThat(result).bodyJson().extractingPath("$.items[0].itemType").isEqualTo("post");
		assertThat(result).bodyJson().extractingPath("$.items[0].assessment.resultSource").isEqualTo("model");
		assertThat(result).bodyJson().extractingPath("$.items[0].assessment.assessedAt").isEqualTo("2026-10-02T09:00:00Z");
		assertThat(result).bodyJson().extractingPath("$.items[0].assessment.output.relevance").isNotNull();
	}

	@Test
	void pagesAreStableForEqualPublicationTimesAndCountTheTotal() {
		UUID a = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		UUID b = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		UUID oldest = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		List.of(a, b, oldest).forEach(post -> seeds.ok(post, "2026-10-02T08:00:00Z"));
		UUID first = PostSeeds.greater(a, b);
		UUID second = first.equals(a) ? b : a;

		MvcTestResult page0 = mvc.get().uri("/api/posts?page=0&size=2").with(asUser()).exchange();
		MvcTestResult page1 = mvc.get().uri("/api/posts?page=1&size=2").with(asUser()).exchange();

		assertThat(page0).bodyJson().extractingPath("$.items[*].id").asArray()
			.containsExactly(first.toString(), second.toString());
		assertThat(page1).bodyJson().extractingPath("$.items[*].id").asArray().containsExactly(oldest.toString());
		assertThat(page1).bodyJson().extractingPath("$.total").isEqualTo(3);
		assertThat(page1).bodyJson().extractingPath("$.page").isEqualTo(1);
	}

	@Test
	void equalAssessmentTimesPickTheLatestOkByTheGreatestId() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		UUID one = seeds.ok(post, "2026-10-02T08:00:00Z").getId();
		UUID two = seeds.ok(post, "2026-10-02T08:00:00Z").getId();
		jdbc.update("UPDATE assessments SET output = jsonb_set(output, '{relevance}', '\"unclear\"') WHERE id = ?",
				PostSeeds.greater(one, two));
		seeds.refreshFacts(post);
		entityManager.clear();

		assertThat(mvc.get().uri("/api/posts").with(asUser())).bodyJson()
			.extractingPath("$.items[0].assessment.output.relevance")
			.isEqualTo("unclear");
	}

	@Test
	void badPagingIsAnInvalidRequest() {
		for (String query : List.of("size=101", "size=0", "page=-1", "page=x", "size=x")) {
			assertThat(mvc.get().uri("/api/posts?" + query).with(asUser())).as(query)
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo("{\"detail\":\"invalid_request\"}");
		}
	}

	/**
	 * {@code page × size} is an {@code int} offset in the database query: with the largest size (100) the
	 * last page that fits is 21474836, and the next one used to be a 500 (audit X6).
	 */
	@Test
	void aPageBeyondTheOffsetLimitIsAnInvalidRequestOnTheFeed() {
		for (String uri : List.of("/api/posts?size=100&page=21474837", "/api/posts?size=100&page=21474837&q=xtb",
				"/api/posts?size=100&page=99999999")) {
			assertThat(mvc.get().uri(uri).with(asUser())).as(uri)
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo("{\"detail\":\"invalid_request\"}");
		}
	}

	@Test
	void aPageBeyondTheOffsetLimitIsAnInvalidRequestOnTheFailedList() {
		assertThat(mvc.get().uri("/api/admin/posts/failed?size=100&page=21474837").with(asAdmin()))
			.hasStatus(HttpStatus.BAD_REQUEST)
			.bodyJson()
			.isStrictlyEqualTo("{\"detail\":\"invalid_request\"}");
	}

	@Test
	void theLastPageThatFitsTheOffsetLimitIsAnEmptyPageWithTheRealTotal() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		seeds.ok(post, "2026-10-02T08:00:00Z");
		seeds.post(PostStage.DEAD, 3, "2026-10-01T10:00:00Z");

		for (String uri : List.of("/api/posts?size=100&page=21474836", "/api/posts?size=100&page=21474836&q=xtb")) {
			MvcTestResult result = mvc.get().uri(uri).with(asUser()).exchange();
			assertThat(result).as(uri).hasStatusOk();
			assertThat(result).as(uri).bodyJson().extractingPath("$.items").asArray().isEmpty();
			assertThat(result).as(uri).bodyJson().extractingPath("$.total").isEqualTo(1);
		}
		MvcTestResult failed = mvc.get().uri("/api/admin/posts/failed?size=100&page=21474836").with(asAdmin()).exchange();
		assertThat(failed).hasStatusOk();
		assertThat(failed).bodyJson().extractingPath("$.items").asArray().isEmpty();
		assertThat(failed).bodyJson().extractingPath("$.total").isEqualTo(1);
	}

	@Test
	void anAssessedPostIsTheFeedItemWithItsLatestOkAssessment() {
		UUID post = seeds.post(PostStage.ASSESSED, 1, "2026-10-01T09:00:00Z");
		seeds.failed(post, "2026-10-02T08:00:00Z", FailureClass.SCHEMA_VIOLATION);
		seeds.ok(post, "2026-10-02T09:00:00Z");

		MvcTestResult result = mvc.get().uri("/api/posts/" + post).with(asUser()).exchange();

		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.id").isEqualTo(post.toString());
		assertThat(result).bodyJson().extractingPath("$.assessment.assessedAt").isEqualTo("2026-10-02T09:00:00Z");
		JsonNode detail = tree(result);
		assertThat(detail.at("/assessment/output/claims"))
			.isEqualTo(ContractJson.MAPPER.valueToTree(ContractFixtures.validOutput().claims()));
		JsonNode listItem = tree(mvc.get().uri("/api/posts").with(asUser()).exchange()).get("items").get(0);
		assertThat(detail).isEqualTo(listItem);
	}

	@Test
	void aPostHasItsSourceAndItsChannelWithoutAPrefixInTheFeedAndOnItsOwn() {
		UUID wykop = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		UUID reddit = seeds.redditPost("ValueInvesting", PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		List.of(wykop, reddit).forEach(post -> seeds.ok(post, "2026-10-02T08:00:00Z"));

		MvcTestResult feed = mvc.get().uri("/api/posts").with(asUser()).exchange();

		assertThat(feed).hasStatusOk();
		assertThat(feed).bodyJson().extractingPath("$.items[*].source").asArray().containsExactly("reddit", "wykop");
		assertThat(feed).bodyJson().extractingPath("$.items[*].channel").asArray()
			.containsExactly("ValueInvesting", "gielda");
		MvcTestResult wykopPost = mvc.get().uri("/api/posts/" + wykop).with(asUser()).exchange();
		assertThat(wykopPost).bodyJson().extractingPath("$.source").isEqualTo("wykop");
		assertThat(wykopPost).bodyJson().extractingPath("$.channel").isEqualTo("gielda");
		MvcTestResult redditPost = mvc.get().uri("/api/posts/" + reddit).with(asUser()).exchange();
		assertThat(redditPost).bodyJson().extractingPath("$.source").isEqualTo("reddit");
		assertThat(redditPost).bodyJson().extractingPath("$.channel").isEqualTo("ValueInvesting");
	}

	@Test
	void postDetailMatchesTheSharedContract() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		seeds.ok(post, "2026-10-02T08:00:00Z");
		namePost(post);

		MvcTestResult result = mvc.get().uri("/api/posts/" + post).with(asUser()).exchange();

		assertThat(result).hasStatusOk();
		ContractFiles.assertMatches(body(result), "post.json");
	}

	/**
	 * A full page of the feed in the scope {@code all}: a model's assessment with a modifier and a flag; a comment
	 * without a title, an author or an address; a post the model found not investment related; a link post
	 * without a body that the prefilter assessed. Every relevance and both result sources.
	 */
	@Test
	void aFeedPageMatchesTheSharedContract() {
		UUID assessed = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T11:00:00Z");
		AssessmentOutputV2 valid = ContractFixtures.validOutput();
		seeds.ok(assessed, "2026-10-02T08:00:00Z", new AssessmentOutputV2(Relevance.INVESTMENT_RELATED,
				List.of(Modifier.HUMOR), valid.targets(), valid.claims(), List.of(Flag.POSSIBLE_SARCASM)));
		namePost(assessed);
		UUID comment = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T10:00:00Z");
		seeds.ok(comment, "2026-10-02T08:00:00Z");
		texts(comment, ItemType.COMMENT, null, ContractFixtures.BODY, null, null);
		UUID irrelevant = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:30:00Z");
		seeds.ok(irrelevant, "2026-10-02T08:00:00Z", notInvestment());
		texts(irrelevant, ItemType.POST, null, "Dzień dobry, kawa i wykresy na dziś.", "uzytkownik3",
				"https://wykop.pl/wpis/12346");
		UUID link = seeds.redditPost("stocks", PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		seeds.prefiltered(link, "2026-10-02T08:00:00Z");
		texts(link, ItemType.LINK, "\uD83D\uDE80\uD83D\uDE80", null, "uzytkownik2",
				"https://www.reddit.com/r/stocks/comments/abc123/");

		MvcTestResult result = mvc.get().uri("/api/posts?page=0&size=10&scope=all").with(asUser()).exchange();

		assertThat(result).hasStatusOk();
		ContractFiles.assertMatches(body(result), "posts-page.json");
	}

	/**
	 * A full page of the failed list: a failed post with a violation and no technical error; a link without a body
	 * whose attempt has no provider and model; a failed Reddit post (its origin is not Wykop's); a dead one; a
	 * stored comment on hold, without an address, never assessed, with its technical error.
	 */
	@Test
	void aFailedPostsPageMatchesTheSharedContract() {
		UUID failed = seeds.post(PostStage.FAILED, 1, "2026-10-01T12:00:00Z");
		seeds.failed(failed, "2026-10-02T08:00:00Z", FailureClass.SCHEMA_VIOLATION);
		namePost(failed);
		violations(failed, "[{\"failureClass\":\"schema_violation\",\"rule\":\"schema:required\","
				+ "\"path\":\"$.claims[0]\",\"message\":\"required property 'evidence' not found\"}]");
		UUID withoutProvider = seeds.post(PostStage.FAILED, 2, "2026-10-01T11:00:00Z");
		seeds.failed(withoutProvider, "2026-10-02T08:00:00Z", FailureClass.TIMEOUT);
		texts(withoutProvider, ItemType.LINK, "CD Projekt: wyniki za kwartał", null, "uzytkownik1",
				"https://wykop.pl/link/778/cd-projekt-wyniki-za-kwartal");
		violations(withoutProvider, "[{\"failureClass\":\"timeout\",\"rule\":\"call\",\"path\":\"$\","
				+ "\"message\":\"no answer within 300s\"}]");
		// An attempt the provenance of which names no provider or model (both columns are nullable).
		jdbc.update("UPDATE assessments SET provider = NULL, model = NULL WHERE post_id = ?", withoutProvider);
		UUID reddit = seeds.redditPost("stocks", PostStage.FAILED, 1, "2026-10-01T10:30:00Z");
		seeds.failed(reddit, "2026-10-02T08:00:00Z", FailureClass.SCHEMA_VIOLATION);
		texts(reddit, ItemType.POST, "NVDA earnings thread", "Guidance looks strong, adding more.", "uzytkownik5",
				"https://www.reddit.com/r/stocks/comments/abc123/");
		violations(reddit, "[{\"failureClass\":\"schema_violation\",\"rule\":\"schema:required\","
				+ "\"path\":\"$.claims[0]\",\"message\":\"required property 'evidence' not found\"}]");
		UUID dead = seeds.post(PostStage.DEAD, 3, "2026-10-01T10:00:00Z");
		seeds.failed(dead, "2026-10-02T08:00:00Z", FailureClass.FABRICATED_EVIDENCE);
		texts(dead, ItemType.LINK, "PKO BP: dywidenda rekordowa", "Kupuję PKO przed dywidendą.", "uzytkownik3",
				"https://wykop.pl/link/777/pko-bp-dywidenda-rekordowa");
		violations(dead, "[{\"failureClass\":\"fabricated_evidence\",\"rule\":\"D6\","
				+ "\"path\":\"$.claims[0].evidence.quote\",\"message\":\"quote is not a fragment of item.body\"}]");
		UUID onHold = technicalFailures(seeds.post(PostStage.STORED, 0, "2026-10-01T09:00:00Z"),
				Post.MAX_TECHNICAL_FAILURES);
		texts(onHold, ItemType.COMMENT, null, "Orlen znowu w dół, trzymam.", "uzytkownik4", null);

		MvcTestResult result = mvc.get().uri("/api/admin/posts/failed?page=0&size=10").with(asAdmin()).exchange();

		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.items[2].id").isEqualTo(reddit.toString());
		assertThat(result).bodyJson().extractingPath("$.items[2].source").isEqualTo("reddit");
		assertThat(result).bodyJson().extractingPath("$.items[2].channel").isEqualTo("stocks");
		ContractFiles.assertMatches(body(result), "failed-posts-page.json");
	}

	@Test
	void aPostThatIsNotAssessedIsNotFoundWithItsRawPayload() {
		for (PostStage stage : List.of(PostStage.STORED, PostStage.FAILED, PostStage.DEAD)) {
			int attempts = switch (stage) {
				case STORED -> 0;
				case DEAD -> 3;
				default -> 1;
			};
			UUID post = seeds.post(stage, attempts, "2026-10-01T09:00:00Z");
			for (String uri : List.of("/api/posts/" + post, "/api/posts/" + post + "/raw")) {
				assertThat(mvc.get().uri(uri).with(asUser())).as(stage + " " + uri)
					.hasStatus(HttpStatus.NOT_FOUND)
					.bodyJson()
					.isStrictlyEqualTo(POST_NOT_FOUND);
			}
		}
	}

	@Test
	void anUnknownPostIsNotFoundAndAMalformedIdIsAnInvalidRequest() {
		UUID unknown = UUID.randomUUID();
		for (String uri : List.of("/api/posts/" + unknown, "/api/posts/" + unknown + "/raw")) {
			assertThat(mvc.get().uri(uri).with(asUser())).as(uri)
				.hasStatus(HttpStatus.NOT_FOUND)
				.bodyJson()
				.isStrictlyEqualTo(POST_NOT_FOUND);
		}
		for (String uri : List.of("/api/posts/abc", "/api/posts/abc/raw")) {
			assertThat(mvc.get().uri(uri).with(asUser())).as(uri)
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo("{\"detail\":\"invalid_request\"}");
		}
	}

	@Test
	void theRawPayloadIsTheStoredJsonIndented() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		seeds.ok(post, "2026-10-02T08:00:00Z");

		MvcTestResult result = mvc.get().uri("/api/posts/" + post + "/raw").with(asUser()).exchange();

		assertThat(result).hasStatusOk().hasContentType(MediaType.APPLICATION_JSON);
		String body = body(result);
		assertThat(body).contains("\n").contains("będzie");
		assertThat(JSON.readTree(body)).isEqualTo(JSON.readTree(PostSeeds.entry()));
	}

	@Test
	void theRawPayloadKeepsEveryNumberAndCharacterLiterally() {
		String raw = "{\"big\":12345678901234567890,\"pi\":3.14159265358979323846264338327950288,"
				+ "\"price\":1.50,\"text\":\"zażółć gęślą jaźń\"}";
		UUID post = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z", raw.getBytes(StandardCharsets.UTF_8));
		seeds.ok(post, "2026-10-02T08:00:00Z");

		MvcTestResult result = mvc.get().uri("/api/posts/" + post + "/raw").with(asUser()).exchange();

		assertThat(result).hasStatusOk();
		assertThat(body(result)).contains("\n")
			.contains("12345678901234567890")
			.contains("3.14159265358979323846264338327950288")
			.contains("1.50")
			.contains("zażółć gęślą jaźń");
	}

	@Test
	void theFilterMatchesTextAndDirectionOfTheSameTarget() {
		// validOutput(): XTB bullish, CDR not_expressed.
		UUID post = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		seeds.ok(post, "2026-10-02T08:00:00Z");

		assertFeed(feed("q", "cdr", "direction", "bullish"), 0);
		assertFeed(feed("q", "xtb", "direction", "bullish"), 1, post);
		assertFeed(feed("q", "CDR", "direction", "not_expressed"), 1, post);
	}

	@Test
	void theTextIgnoresCaseButNotPolishLetters() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		seeds.ok(post, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "ŻABKA", Direction.NOT_EXPRESSED, null)));

		assertFeed(feed("q", "żabka"), 1, post);
		// No unaccent: a query without Polish letters does not find a quote with them.
		assertFeed(feed("q", "zabka"), 0);
	}

	@Test
	void theKindIsACondition() {
		UUID market = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		UUID orlen = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T10:00:00Z");
		seeds.ok(market, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.MACRO_TOPIC, "rynek", Direction.BEARISH, Assertiveness.HEDGED)));
		seeds.ok(orlen, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "Orlen", Direction.NOT_EXPRESSED, null)));

		assertFeed(feed("kind", "macro_topic"), 1, market);
		assertFeed(feed("q", "orlen"), 1, orlen);
		assertFeed(feed("q", "orlen", "kind", "macro_topic"), 0);
	}

	@Test
	void wildcardsInTheTextMatchOnlyThemselves() {
		UUID plain = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		UUID percent = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T10:00:00Z");
		UUID exclamation = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T11:00:00Z");
		seeds.ok(plain, "2026-10-02T08:00:00Z");
		seeds.ok(percent, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.MACRO_TOPIC, "WIG20 +5%", Direction.BULLISH, Assertiveness.UNHEDGED)));
		seeds.ok(exclamation, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "Kupuj PKO!", Direction.BULLISH, Assertiveness.UNHEDGED)));

		assertFeed(feed("q", "%"), 1, percent);
		assertFeed(feed("q", "_"), 0);
		// The escape character itself.
		assertFeed(feed("q", "!"), 1, exclamation);
	}

	/**
	 * The quote's lower-case copy and the pattern are lower-cased by the same function of the database, so Polish
	 * capitals find their small letters and small letters their capitals.
	 */
	@Test
	void theTextIgnoresTheCaseOfPolishLettersBothWays() {
		UUID small = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		UUID capitals = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T10:00:00Z");
		seeds.ok(small, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.ASSET, "żółta łódź", Direction.BULLISH, Assertiveness.UNHEDGED)));
		seeds.ok(capitals, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "ŚLĄSK ŹRÓDŁO", Direction.BEARISH, Assertiveness.UNHEDGED)));

		assertFeed(feed("q", "ŻÓŁTA ŁÓDŹ"), 1, small);
		assertFeed(feed("q", "Łódź"), 1, small);
		assertFeed(feed("q", "śląsk źródło"), 1, capitals);
		assertFeed(feed("q", "ąsk Źr"), 1, capitals);
	}

	/**
	 * {@code %}, {@code _} and the escape character {@code !} match only themselves, also once the database has
	 * lower-cased the pattern: {@code x_b} and {@code x%b} do not find {@code XTB}.
	 */
	@Test
	void theUnderscoreThePercentAndTheEscapeAreLiteral() {
		UUID xtb = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		UUID underscore = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		UUID percent = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T10:00:00Z");
		UUID exclamation = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T11:00:00Z");
		seeds.ok(xtb, "2026-10-02T08:00:00Z");
		seeds.ok(underscore, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "PKO_BP", Direction.BULLISH, Assertiveness.UNHEDGED)));
		seeds.ok(percent, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.MACRO_TOPIC, "WIG20 +5%", Direction.BULLISH, Assertiveness.UNHEDGED)));
		seeds.ok(exclamation, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "Kupuj PKO!", Direction.BULLISH, Assertiveness.UNHEDGED)));

		assertFeed(feed("q", "_"), 1, underscore);
		assertFeed(feed("q", "O_b"), 1, underscore);
		assertFeed(feed("q", "x_b"), 0);
		assertFeed(feed("q", "x%b"), 0);
		assertFeed(feed("q", "5%"), 1, percent);
		assertFeed(feed("q", "O!"), 1, exclamation);
		assertFeed(feed("q", "!%"), 0);
	}

	@Test
	void theFilterLooksOnlyAtTheLatestOkAssessment() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		seeds.ok(post, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "CDR", Direction.BEARISH, Assertiveness.UNHEDGED)));
		seeds.ok(post, "2026-10-02T09:00:00Z",
				output(target("t1", TargetKind.COMPANY, "XTB", Direction.BULLISH, Assertiveness.UNHEDGED)));

		assertFeed(feed("q", "cdr"), 0);
		assertFeed(feed("q", "xtb"), 1, post);
	}

	/**
	 * {@code target} is a target's key, equal, not contained: {@code orlen} is neither {@code PKN Orlen} nor
	 * {@code Orlenu}, which {@code q=orlen} finds, while {@code #Orlen}, {@code ORLEN} and {@code orlen} are one key,
	 * whichever form the request writes it in.
	 */
	@Test
	void theTargetIsTheKeyEqualNotContained() {
		UUID hashed = targetPost("2026-10-01T08:00:00Z", "#Orlen");
		UUID capitals = targetPost("2026-10-01T09:00:00Z", "ORLEN");
		UUID small = targetPost("2026-10-01T10:00:00Z", "orlen");
		UUID longer = targetPost("2026-10-01T11:00:00Z", "PKN Orlen");
		UUID inflected = targetPost("2026-10-01T12:00:00Z", "Orlenu");

		assertFeed(feed("q", "orlen"), 5, inflected, longer, small, capitals, hashed);
		for (String target : List.of("orlen", "#ORLEN", "Orlen", " # orlen ", "ORLEN")) {
			assertFeed(feed("target", target), 3, small, capitals, hashed);
		}
		assertFeed(feed("target", "pkn orlen"), 1, longer);
		assertFeed(feed("target", "#PKN  Orlen"), 1, longer);
		assertFeed(feed("target", "orlenu"), 1, inflected);
		assertFeed(feed("target", "orle"), 0);
		assertFeed(feed("target", "pkn"), 0);
	}

	/**
	 * A quote is under its key whatever its white space and composition: two spaces are one, and a letter written as
	 * a base and its mark is the composed one. {@code q} compares the quote as written, so it finds neither.
	 */
	@Test
	void aQuoteWithTwoSpacesOrADecomposedLetterIsUnderItsKey() {
		UUID spaced = targetPost("2026-10-01T08:00:00Z", "PKN  Orlen");
		UUID decomposed = targetPost("2026-10-01T09:00:00Z", "Z\u0307abka");

		assertFeed(feed("target", "pkn orlen"), 1, spaced);
		assertFeed(feed("target", "\u017Babka"), 1, decomposed);
		assertFeed(feed("target", "z\u0307abka"), 1, decomposed);
		assertFeed(feed("q", "pkn orlen"), 0);
		assertFeed(feed("q", "\u017Babka"), 0);
	}

	/**
	 * {@code target} holds together with every other condition (AND): {@code q}, {@code kind} and {@code direction}
	 * on the same target, the days, the search, the scope and the order; both scope counts are the posts that match,
	 * though the days have a post not investment related and a prefiltered one.
	 */
	@Test
	void theTargetHoldsTogetherWithEveryOtherCondition() {
		UUID first = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T08:00:00Z");
		UUID second = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T09:00:00Z");
		UUID nextDay = seeds.post(PostStage.ASSESSED, 0, "2026-10-12T08:00:00Z");
		UUID contained = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T10:00:00Z");
		seeds.ok(first, "2026-10-13T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "Orlen", Direction.BULLISH, Assertiveness.UNHEDGED),
						target("t2", TargetKind.COMPANY, "PKO", Direction.BEARISH, Assertiveness.UNHEDGED)));
		seeds.ok(second, "2026-10-13T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "ORLEN", Direction.BULLISH, Assertiveness.HEDGED)));
		seeds.ok(nextDay, "2026-10-13T08:00:00Z",
				output(target("t1", TargetKind.MACRO_TOPIC, "#orlen", Direction.BEARISH, Assertiveness.UNHEDGED)));
		seeds.ok(contained, "2026-10-13T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "PKN Orlen", Direction.BULLISH, Assertiveness.UNHEDGED)));
		seeds.ok(seeds.post(PostStage.ASSESSED, 0, "2026-10-11T11:00:00Z"), "2026-10-13T08:00:00Z", notInvestment());
		seeds.prefiltered(seeds.post(PostStage.ASSESSED, 0, "2026-10-11T12:00:00Z"), "2026-10-13T08:00:00Z");
		for (UUID post : List.of(first, nextDay, contained)) {
			body(post, "Żabka rośnie, Orlen też.");
		}
		body(second, "Orlen bez zmian.");

		for (String scope : List.of("investment", "all")) {
			MvcTestResult byKey = feed("target", "orlen", "scope", scope);
			assertFeed(byKey, 3, nextDay, second, first);
			assertScope(byKey, scope, 3, 3);
			MvcTestResult byDirection = feed("target", "orlen", "direction", "bullish", "scope", scope);
			assertFeed(byDirection, 2, second, first);
			assertScope(byDirection, scope, 2, 2);
			MvcTestResult byKindAndDay = feed("target", "orlen", "kind", "company", "from", "2026-10-11", "to",
					"2026-10-11", "scope", scope);
			assertFeed(byKindAndDay, 2, second, first);
			assertScope(byKindAndDay, scope, 2, 2);
			MvcTestResult bySearch = feed("target", "orlen", "search", "zabka", "scope", scope);
			assertFeed(bySearch, 2, nextDay, first);
			assertScope(bySearch, scope, 2, 2);
		}
		// Every condition on the same target: PKO is bearish, Orlen is not, and no Orlen of the first post holds "pko".
		assertFeed(feed("target", "orlen", "direction", "bearish"), 1, nextDay);
		assertFeed(feed("target", "orlen", "kind", "macro_topic"), 1, nextDay);
		assertFeed(feed("target", "orlen", "q", "pko"), 0);
		assertFeed(feed("target", "orlen", "q", "RLE"), 3, nextDay, second, first);
		assertFeed(feed("target", "pko", "direction", "bearish"), 1, first);
		assertFeed(feed("target", "orlen", "order", "oldest"), 3, first, second, nextDay);
		assertFeed(feed("target", "orlen", "search", "zabka", "order", "oldest"), 2, first, nextDay);
		assertFeed(feed("target", "orlen", "page", "1", "size", "2"), 3, first);
		assertFeed(feed("target", "orlen", "from", "2026-10-13"), 0);
	}

	/**
	 * {@code target} is a key or a 400: blank, a lone {@code #}, more than {@value TargetCatalog#MAX_KEY_LENGTH}
	 * UTF-16 units or a NUL character (which Postgres text cannot hold) is an invalid request; the longest key is not.
	 */
	@Test
	void aTargetThatIsNoKeyIsAnInvalidRequest() {
		for (String target : List.of("", " ", "#", " # ", "#\u00A0#", "a".repeat(TargetCatalog.MAX_KEY_LENGTH + 1),
				"or\u0000len")) {
			assertThat(feed("target", target)).as("[%s]", target)
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo("{\"detail\":\"invalid_request\"}");
		}
		assertFeed(feed("target", "a".repeat(TargetCatalog.MAX_KEY_LENGTH)), 0);
	}

	@Test
	void equalPublicationTimesKeepAStableOrderAcrossFilteredPages() {
		String same = "2026-10-01T09:00:00Z";
		List<UUID> tied = new ArrayList<>(
				List.of(seeds.post(PostStage.ASSESSED, 0, same), seeds.post(PostStage.ASSESSED, 0, same),
						seeds.post(PostStage.ASSESSED, 0, same)));
		UUID older = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		List.of(tied.get(0), tied.get(1), tied.get(2), older).forEach(post -> seeds.ok(post, "2026-10-02T08:00:00Z"));
		// Newest first, and among equal times the greatest id first (the same order as the unfiltered feed).
		tied.sort((a, b) -> b.toString().compareTo(a.toString()));

		assertFeed(feed("q", "xtb", "page", "0", "size", "2"), 4, tied.get(0), tied.get(1));
		assertFeed(feed("q", "xtb", "page", "1", "size", "2"), 4, tied.get(2), older);
	}

	@Test
	void kindAndDirectionMustBothHoldForTheSameTarget() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		seeds.ok(post, "2026-10-02T08:00:00Z", output(target("t1", TargetKind.COMPANY, "CDR", Direction.NOT_EXPRESSED, null),
				target("t2", TargetKind.MACRO_TOPIC, "rynek", Direction.BULLISH, Assertiveness.UNHEDGED)));

		// Each condition alone finds the post, but a company that is bullish is no target of it.
		assertFeed(feed("kind", "company"), 1, post);
		assertFeed(feed("direction", "bullish"), 1, post);
		assertFeed(feed("kind", "company", "direction", "bullish"), 0);
		assertFeed(feed("kind", "macro_topic", "direction", "not_expressed"), 0);
		assertFeed(feed("kind", "company", "direction", "not_expressed"), 1, post);
		assertFeed(feed("kind", "macro_topic", "direction", "bullish"), 1, post);
	}

	@Test
	void anOkAssessmentFollowedByALaterFailedOneIsStillTheOneTheFeedShowsAndFilters() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		seeds.ok(post, "2026-10-02T08:00:00Z");
		seeds.failed(post, "2026-10-02T09:00:00Z", FailureClass.SCHEMA_VIOLATION);

		MvcTestResult filtered = feed("q", "xtb");

		assertFeed(filtered, 1, post);
		assertThat(filtered).bodyJson().extractingPath("$.items[0].assessment.assessedAt").isEqualTo("2026-10-02T08:00:00Z");
		assertThat(filtered).bodyJson().extractingPath("$.items[0].assessment.output.relevance").isNotNull();
		assertFeed(feed(), 1, post);
	}

	@Test
	void aPagePastTheEndIsEmptyAndKeepsTheRealTotal() {
		UUID older = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		UUID newer = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		List.of(older, newer).forEach(post -> seeds.ok(post, "2026-10-02T08:00:00Z"));

		for (MvcTestResult past : List.of(feed("page", "5", "size", "2"), feed("q", "xtb", "page", "5", "size", "2"))) {
			assertFeed(past, 2);
			assertThat(past).bodyJson().extractingPath("$.page").isEqualTo(5);
			assertThat(past).bodyJson().extractingPath("$.size").isEqualTo(2);
		}
		// The page right after the last full one is empty too, not a repeat of the last.
		assertFeed(feed("page", "1", "size", "2"), 2);
		assertFeed(feed("page", "1", "size", "1"), 2, older);
	}

	@Test
	void aHedgedStanceIsFoundByItsDirectionAndStaysHedged() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		seeds.ok(post, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.MACRO_TOPIC, "rynek", Direction.BEARISH, Assertiveness.HEDGED)));

		MvcTestResult found = feed("direction", "bearish");

		assertFeed(found, 1, post);
		assertThat(found).bodyJson().extractingPath("$.items[0].assessment.output.targets[0].stance.assertiveness")
			.isEqualTo("hedged");
		assertFeed(feed("kind", "macro_topic", "direction", "bearish", "q", "RYNEK"), 1, post);
		assertFeed(feed("direction", "bullish"), 0);
	}

	@Test
	void filteredPagesAreNewestFirstAndCountOnlyMatches() {
		UUID oldest = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		UUID other = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		UUID middle = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T10:00:00Z");
		UUID newest = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T11:00:00Z");
		List.of(oldest, middle, newest).forEach(post -> seeds.ok(post, "2026-10-02T08:00:00Z"));
		seeds.ok(other, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "Orlen", Direction.BULLISH, Assertiveness.UNHEDGED)));

		MvcTestResult page0 = feed("q", "xtb", "page", "0", "size", "2");
		MvcTestResult page1 = feed("q", "xtb", "page", "1", "size", "2");

		assertFeed(page0, 3, newest, middle);
		assertFeed(page1, 3, oldest);
		assertThat(page1).bodyJson().extractingPath("$.page").isEqualTo(1);
		assertThat(page1).bodyJson().extractingPath("$.size").isEqualTo(2);
	}

	@Test
	void postsWithoutTargetsAndPostsNotAssessedNeverMatch() {
		UUID match = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		UUID noContent = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T10:00:00Z");
		// Not assessed, yet with a matching ok attempt: only the stage keeps them out.
		UUID stored = seeds.post(PostStage.STORED, 0, "2026-10-01T11:00:00Z");
		UUID failed = seeds.post(PostStage.FAILED, 1, "2026-10-01T12:00:00Z");
		List.of(match, stored, failed).forEach(post -> seeds.ok(post, "2026-10-02T08:00:00Z"));
		seeds.prefiltered(noContent, "2026-10-02T08:00:00Z");

		for (String[] filter : List.of(new String[] { "q", "xtb" }, new String[] { "kind", "company" },
				new String[] { "direction", "bullish" }, new String[] { "direction", "not_expressed" })) {
			assertFeed(feed(filter), 1, match);
		}
		// White space only is no filter: the feed as without one, where the prefilter's post is out of the default
		// scope and in the scope all.
		assertFeed(feed("q", " "), 1, match);
		assertFeed(feed("q", " ", "scope", "all"), 2, noContent, match);
	}

	/**
	 * FR-007: without a scope the feed leaves out the posts whose latest {@code ok} assessment is the
	 * prefilter's or the model's {@code not_investment_related}, and counts both scopes.
	 */
	@Test
	void theDefaultScopeLeavesOutPostsNotInvestmentRelatedAndThoseThePrefilterDecided() {
		UUID investment = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		UUID irrelevant = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		UUID prefiltered = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T10:00:00Z");
		UUID newest = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T11:00:00Z");
		List.of(investment, newest).forEach(post -> seeds.ok(post, "2026-10-02T08:00:00Z"));
		seeds.ok(irrelevant, "2026-10-02T08:00:00Z", notInvestment());
		seeds.prefiltered(prefiltered, "2026-10-02T08:00:00Z");

		MvcTestResult result = feed();

		assertFeed(result, 2, newest, investment);
		assertScope(result, "investment", 2, 4);
		assertThat(result).bodyJson().extractingPath("$.items[*].assessment.resultSource").asArray()
			.containsOnly("model");
	}

	@Test
	void theScopeAllIsEveryAssessedPostNewestFirst() {
		UUID investment = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		UUID irrelevant = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		UUID prefiltered = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T10:00:00Z");
		seeds.post(PostStage.FAILED, 1, "2026-10-01T11:00:00Z");
		seeds.ok(investment, "2026-10-02T08:00:00Z");
		seeds.ok(irrelevant, "2026-10-02T08:00:00Z", notInvestment());
		seeds.prefiltered(prefiltered, "2026-10-02T08:00:00Z");

		MvcTestResult all = feed("scope", "all");

		assertFeed(all, 3, prefiltered, irrelevant, investment);
		assertScope(all, "all", 1, 3);
		// Explicitly the default: the same as without the parameter.
		assertFeed(feed("scope", "investment"), 1, investment);
		assertScope(feed("scope", "investment"), "investment", 1, 3);
	}

	/** FR-007 hides only the two kinds: the model's {@code unclear} is an investment post's scope. */
	@Test
	void aModelsUnclearAssessmentIsInTheInvestmentScope() {
		UUID unclear = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		// The prefilter's output, but from the model: only the prefilter's provenance hides it.
		seeds.ok(unclear, "2026-10-02T08:00:00Z", Prefilter.noContentOutput());

		MvcTestResult result = feed();

		assertFeed(result, 1, unclear);
		assertScope(result, "investment", 1, 1);
		assertThat(result).bodyJson().extractingPath("$.items[0].assessment.output.relevance").isEqualTo("unclear");
	}

	/** The scope is decided by the latest {@code ok} assessment, never by a later attempt of another status. */
	@Test
	void theScopeLooksOnlyAtTheLatestOkAssessment() {
		UUID failedLater = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		seeds.ok(failedLater, "2026-10-02T08:00:00Z");
		seeds.failed(failedLater, "2026-10-02T09:00:00Z", FailureClass.SCHEMA_VIOLATION);
		UUID irrelevantLater = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		seeds.ok(irrelevantLater, "2026-10-02T08:00:00Z");
		seeds.ok(irrelevantLater, "2026-10-02T09:00:00Z", notInvestment());
		UUID prefilteredBefore = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T10:00:00Z");
		seeds.prefiltered(prefilteredBefore, "2026-10-02T08:00:00Z");
		seeds.ok(prefilteredBefore, "2026-10-02T09:00:00Z");

		MvcTestResult result = feed();

		assertFeed(result, 2, prefilteredBefore, failedLater);
		assertScope(result, "investment", 2, 3);
	}

	/**
	 * The filter applies to both counts. A target condition always asks for a target, which the hidden posts never
	 * have, so both are equal; a search in the text alone (S-56) makes them differ, as a hidden post may have the words.
	 */
	@Test
	void theFilterCountsBothScopesAlike() {
		UUID xtb = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		UUID orlen = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		seeds.ok(xtb, "2026-10-02T08:00:00Z");
		seeds.ok(orlen, "2026-10-02T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "Orlen", Direction.BEARISH, Assertiveness.UNHEDGED)));
		UUID irrelevant = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T10:00:00Z");
		seeds.ok(irrelevant, "2026-10-02T08:00:00Z", notInvestment());
		seeds.prefiltered(seeds.post(PostStage.ASSESSED, 0, "2026-10-01T11:00:00Z"), "2026-10-02T08:00:00Z");
		body(xtb, "Żabka i XTB po wynikach");
		body(irrelevant, "Kawa z Żabki na dziś.");

		assertScope(feed(), "investment", 2, 4);
		MvcTestResult searchedInvestment = feed("search", "zabk");
		assertFeed(searchedInvestment, 1, xtb);
		assertScope(searchedInvestment, "investment", 1, 2);
		MvcTestResult searchedAll = feed("search", "zabk", "scope", "all");
		assertFeed(searchedAll, 2, irrelevant, xtb);
		assertScope(searchedAll, "all", 1, 2);
		for (String scope : List.of("investment", "all")) {
			MvcTestResult byText = feed("q", "xtb", "scope", scope);
			assertFeed(byText, 1, xtb);
			assertScope(byText, scope, 1, 1);
			MvcTestResult byKind = feed("kind", "company", "scope", scope);
			assertFeed(byKind, 2, orlen, xtb);
			assertScope(byKind, scope, 2, 2);
			MvcTestResult byDirection = feed("direction", "bearish", "scope", scope);
			assertFeed(byDirection, 1, orlen);
			assertScope(byDirection, scope, 1, 1);
		}
	}

	/**
	 * With a target condition both counts are the posts that match, read from their targets: equal in both scopes and
	 * to the total, though the same day has an investment post that does not match, a post found not investment
	 * related, a prefiltered one and an assessed post without facts. A post with two matching targets is on the page
	 * once and counts once.
	 */
	@Test
	void withATargetConditionBothScopeCountsAreThePostsThatMatchEachOnce() {
		UUID xtb = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T08:00:00Z");
		UUID xtbTwice = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T09:00:00Z");
		UUID orlen = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T10:00:00Z");
		UUID withoutFacts = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T13:00:00Z");
		List.of(xtb, withoutFacts).forEach(post -> seeds.ok(post, "2026-10-12T08:00:00Z"));
		seeds.ok(xtbTwice, "2026-10-12T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "XTB", Direction.BULLISH, Assertiveness.UNHEDGED),
						target("t2", TargetKind.COMPANY, "#xtb", Direction.BEARISH, Assertiveness.HEDGED)));
		seeds.ok(orlen, "2026-10-12T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "Orlen", Direction.BEARISH, Assertiveness.UNHEDGED)));
		seeds.ok(seeds.post(PostStage.ASSESSED, 0, "2026-10-11T11:00:00Z"), "2026-10-12T08:00:00Z", notInvestment());
		seeds.prefiltered(seeds.post(PostStage.ASSESSED, 0, "2026-10-11T12:00:00Z"), "2026-10-12T08:00:00Z");
		seeds.clearFacts(withoutFacts);

		assertScope(feed("from", "2026-10-11", "to", "2026-10-11"), "investment", 3, 5);
		for (String scope : List.of("investment", "all")) {
			MvcTestResult byText = feed("q", "xtb", "from", "2026-10-11", "to", "2026-10-11", "scope", scope);
			assertFeed(byText, 2, xtbTwice, xtb);
			assertScope(byText, scope, 2, 2);
			MvcTestResult byKind = feed("kind", "company", "from", "2026-10-11", "to", "2026-10-11", "scope", scope);
			assertFeed(byKind, 3, orlen, xtbTwice, xtb);
			assertScope(byKind, scope, 3, 3);
			MvcTestResult byDirection = feed("direction", "bearish", "scope", scope);
			assertFeed(byDirection, 2, orlen, xtbTwice);
			assertScope(byDirection, scope, 2, 2);
		}
	}

	/**
	 * Pages far into a filtered feed keep the order of the whole — newest first, equal times by the greatest id — and
	 * never repeat a post of the page before, also with posts whose two targets match.
	 */
	@Test
	void farFilteredPagesKeepTheOrderAndNeverRepeatAPost() {
		Map<UUID, String> matching = new HashMap<>();
		for (int i = 0; i < 9; i++) {
			// Two posts an hour: equal publication times, with a post that does not match among them.
			String at = "2026-10-01T" + (10 + i / 2) + ":00:00Z";
			UUID post = seeds.post(PostStage.ASSESSED, 0, at);
			seeds.ok(post, "2026-10-02T08:00:00Z", i % 3 == 0
					? output(target("t1", TargetKind.COMPANY, "XTB", Direction.BULLISH, Assertiveness.UNHEDGED),
							target("t2", TargetKind.COMPANY, "XTB SA", Direction.BULLISH, Assertiveness.HEDGED))
					: ContractFixtures.validOutput());
			matching.put(post, at);
			seeds.ok(seeds.post(PostStage.ASSESSED, 0, at), "2026-10-02T08:00:00Z",
					output(target("t1", TargetKind.COMPANY, "Orlen", Direction.BULLISH, Assertiveness.UNHEDGED)));
		}
		List<String> expected = matching.keySet()
			.stream()
			.sorted(Comparator.comparing((UUID post) -> matching.get(post)).thenComparing(UUID::toString).reversed())
			.map(UUID::toString)
			.toList();

		List<String> seen = new ArrayList<>();
		for (int page = 0; page < 5; page++) {
			MvcTestResult result = feed("q", "xtb", "page", Integer.toString(page), "size", "2");
			assertThat(result).hasStatusOk();
			assertThat(result).bodyJson().extractingPath("$.total").isEqualTo(9);
			JsonNode items = tree(result).get("items");
			assertThat(items).as("page %d", page).hasSize(page < 4 ? 2 : 1);
			items.forEach(item -> seen.add(item.get("id").asString()));
		}

		assertThat(seen).containsExactlyElementsOf(expected);
	}

	/**
	 * A post assessed with an {@code ok} assessment but without its facts (an older instance assessed it during a
	 * deploy; the next start writes them) is in no scope and matches no filter, while its own link still opens it.
	 */
	@Test
	void anAssessedPostWithoutFactsIsInNoScope() {
		UUID withFacts = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		UUID withoutFacts = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		List.of(withFacts, withoutFacts).forEach(post -> seeds.ok(post, "2026-10-02T08:00:00Z"));
		seeds.clearFacts(withoutFacts);

		for (String scope : List.of("investment", "all")) {
			MvcTestResult all = feed("scope", scope);
			assertFeed(all, 1, withFacts);
			assertScope(all, scope, 1, 1);
			MvcTestResult byText = feed("q", "xtb", "scope", scope);
			assertFeed(byText, 1, withFacts);
			assertScope(byText, scope, 1, 1);
		}
		assertThat(mvc.get().uri("/api/posts/" + withoutFacts).with(asUser())).hasStatusOk();
	}

	@Test
	void aPagePastTheEndKeepsTheCountsOfBothScopes() {
		UUID investment = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		seeds.ok(investment, "2026-10-02T08:00:00Z");
		seeds.prefiltered(seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z"), "2026-10-02T08:00:00Z");

		for (String scope : List.of("investment", "all")) {
			MvcTestResult past = feed("page", "3", "size", "2", "scope", scope);
			assertThat(past).bodyJson().extractingPath("$.items").asArray().isEmpty();
			assertScope(past, scope, 1, 2);
		}
	}

	@Test
	void anUnknownScopeIsAnInvalidRequest() {
		for (String scope : List.of("zzz", "ALL", "Investment")) {
			assertThat(feed("scope", scope)).as(scope)
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo("{\"detail\":\"invalid_request\"}");
		}
	}

	/**
	 * FR-008 (S-54): {@code order=oldest} is the reverse of the default order on every page — equal times by the
	 * smallest id —, without a condition, with a target condition, with a search and with both; its pages never repeat
	 * a post, its counts are the default order's, and the answer echoes the order applied.
	 */
	@Test
	void oldestFirstIsTheReverseOfTheDefaultOrderOnEveryPageWithTheSameCounts() {
		String same = "2026-10-01T09:00:00Z";
		List<UUID> tied = new ArrayList<>(List.of(textPost(same, null, "Żabka a"), textPost(same, null, "Żabka b"),
				textPost(same, null, "Żabka c")));
		UUID older = textPost("2026-10-01T08:00:00Z", null, "Żabka d");
		UUID newer = textPost("2026-10-01T10:00:00Z", null, "Żabka e");
		// Not in the default scope: the counts of both scopes differ without a target condition.
		UUID hidden = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:30:00Z");
		seeds.prefiltered(hidden, "2026-10-02T08:00:00Z");
		body(hidden, "Żabka f");
		tied.sort(Comparator.comparing(UUID::toString));
		List<UUID> oldestFirst = List.of(older, tied.get(0), tied.get(1), tied.get(2), newer);

		// textPost(): validOutput(), whose targets are XTB and CDR.
		for (List<String> condition : List.of(List.<String>of(), List.of("q", "xtb"), List.of("search", "zabka"),
				List.of("search", "zabka", "q", "xtb"))) {
			MvcTestResult newest = feed(params(condition, "size", "10"));
			assertFeed(newest, 5, oldestFirst.reversed().toArray(UUID[]::new));
			assertThat(newest).bodyJson().extractingPath("$.order").isEqualTo("newest");
			List<String> seen = new ArrayList<>();
			for (int page = 0; page < 3; page++) {
				MvcTestResult oldest = feed(params(condition, "order", "oldest", "page", Integer.toString(page), "size",
						"2"));
				assertThat(oldest).as("%s page %d", condition, page).hasStatusOk();
				assertThat(oldest).bodyJson().extractingPath("$.order").isEqualTo("oldest");
				assertThat(oldest).bodyJson().extractingPath("$.page").isEqualTo(page);
				assertThat(tree(oldest).get("total")).isEqualTo(tree(newest).get("total"));
				assertThat(tree(oldest).get("scopeCounts")).as("%s page %d", condition, page)
					.isEqualTo(tree(newest).get("scopeCounts"));
				tree(oldest).get("items").forEach(item -> seen.add(item.get("id").asString()));
			}
			assertThat(seen).as("%s", condition)
				.containsExactlyElementsOf(oldestFirst.stream().map(UUID::toString).toList());
		}
		assertScope(feed("order", "oldest"), "investment", 5, 6);
		assertFeed(feed("order", "oldest", "scope", "all"), 6, older, tied.get(0), tied.get(1), tied.get(2), hidden,
				newer);
	}

	/** No {@code order}, an empty one and {@code newest} are the default order, newest first, and echo it. */
	@Test
	void noOrderOrAnEmptyOneIsNewestFirst() {
		UUID older = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T08:00:00Z");
		UUID newer = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		List.of(older, newer).forEach(post -> seeds.ok(post, "2026-10-02T08:00:00Z"));

		for (MvcTestResult result : List.of(feed(), feed("order", ""), feed("order", "newest"))) {
			assertFeed(result, 2, newer, older);
			assertThat(result).bodyJson().extractingPath("$.order").isEqualTo("newest");
		}
	}

	@Test
	void anUnknownOrderIsAnInvalidRequest() {
		for (String order : List.of("zzz", "OLDEST", "Oldest")) {
			assertThat(feed("order", order)).as(order)
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo("{\"detail\":\"invalid_request\"}");
		}
	}

	@Test
	void badFilterValuesAreAnInvalidRequest() {
		for (String[] query : List.of(new String[] { "kind", "spolka" }, new String[] { "direction", "BULLISH" },
				new String[] { "kind", "COMPANY" }, new String[] { "q", "a".repeat(101) },
				new String[] { "q", "or\u0000len" })) {
			assertThat(feed(query)).as(String.join("=", query))
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo("{\"detail\":\"invalid_request\"}");
		}
		assertThat(feed("q", "a".repeat(100))).hasStatusOk();
	}

	/**
	 * FR-035: a day of publication is a day of the Warsaw calendar, not of UTC: in summer time 11 October starts
	 * at 22:00 UTC of the 10th and ends before 22:00 UTC of the 11th.
	 */
	@Test
	void aDayOfPublicationIsTheWarsawDayNotTheUtcOne() {
		List<UUID> edges = warsawEdgesOfTheEleventh();

		assertFeed(feed("from", "2026-10-11", "to", "2026-10-11"), 2, edges.get(2), edges.get(1));
		assertFeed(feed("from", "2026-10-10", "to", "2026-10-10"), 1, edges.get(0));
		assertFeed(feed("from", "2026-10-12", "to", "2026-10-12"), 1, edges.get(3));
	}

	/** The day the clocks go back (25 October 2026) has 25 hours: it ends at 23:00 UTC, not at 22:00. */
	@Test
	void theDayTheClocksGoBackKeepsAllOfItsTwentyFiveHours() {
		UUID dayBefore = seeds.post(PostStage.ASSESSED, 0, "2026-10-24T21:59:59Z");
		UUID first = seeds.post(PostStage.ASSESSED, 0, "2026-10-24T22:00:00Z");
		UUID last = seeds.post(PostStage.ASSESSED, 0, "2026-10-25T22:59:59Z");
		UUID dayAfter = seeds.post(PostStage.ASSESSED, 0, "2026-10-25T23:00:00Z");
		List.of(dayBefore, first, last, dayAfter).forEach(post -> seeds.ok(post, "2026-10-26T08:00:00Z"));

		assertFeed(feed("from", "2026-10-25", "to", "2026-10-25"), 2, last, first);
		assertFeed(feed("from", "2026-10-26", "to", "2026-10-26"), 1, dayAfter);
	}

	/** Each bound works alone: {@code from} alone is "from that day", {@code to} alone "up to that day, inclusive". */
	@Test
	void eachDayBoundAloneLeavesOutOnlyThePostsOnItsSide() {
		List<UUID> edges = warsawEdgesOfTheEleventh();

		assertFeed(feed("from", "2026-10-11"), 3, edges.get(3), edges.get(2), edges.get(1));
		assertFeed(feed("to", "2026-10-11"), 3, edges.get(2), edges.get(1), edges.get(0));
		// An empty value is no bound, as without the parameter.
		assertFeed(feed("from", ""), 4, edges.get(3), edges.get(2), edges.get(1), edges.get(0));
		assertFeed(feed("from", "", "to", "2026-10-11"), 3, edges.get(2), edges.get(1), edges.get(0));
		assertFeed(feed("from", "2026-10-11", "to", ""), 3, edges.get(3), edges.get(2), edges.get(1));
	}

	/**
	 * The days narrow the page and both counts of the scope switch together with the target conditions, newest
	 * first: a post outside the days never counts, whatever its targets.
	 */
	@Test
	void theDaysNarrowThePageAndBothScopeCountsTogetherWithTheOtherFilters() {
		UUID xtb = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T08:00:00Z");
		UUID orlen = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T09:00:00Z");
		UUID irrelevant = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T10:00:00Z");
		UUID prefiltered = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T11:00:00Z");
		UUID xtbDayBefore = seeds.post(PostStage.ASSESSED, 0, "2026-10-10T08:00:00Z");
		UUID xtbDayAfter = seeds.post(PostStage.ASSESSED, 0, "2026-10-12T08:00:00Z");
		List.of(xtb, xtbDayBefore, xtbDayAfter).forEach(post -> seeds.ok(post, "2026-10-13T08:00:00Z"));
		seeds.ok(orlen, "2026-10-13T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, "Orlen", Direction.BEARISH, Assertiveness.UNHEDGED)));
		seeds.ok(irrelevant, "2026-10-13T08:00:00Z", notInvestment());
		seeds.prefiltered(prefiltered, "2026-10-13T08:00:00Z");

		MvcTestResult investment = feed("from", "2026-10-11", "to", "2026-10-11");
		assertFeed(investment, 2, orlen, xtb);
		assertScope(investment, "investment", 2, 4);
		MvcTestResult all = feed("from", "2026-10-11", "to", "2026-10-11", "scope", "all");
		assertFeed(all, 4, prefiltered, irrelevant, orlen, xtb);
		assertScope(all, "all", 2, 4);
		assertFeed(feed("from", "2026-10-11", "to", "2026-10-11", "page", "1", "size", "1"), 2, xtb);
		assertFeed(feed("q", "xtb"), 3, xtbDayAfter, xtb, xtbDayBefore);
		for (String scope : List.of("investment", "all")) {
			MvcTestResult byText = feed("q", "xtb", "from", "2026-10-11", "to", "2026-10-11", "scope", scope);
			assertFeed(byText, 1, xtb);
			assertScope(byText, scope, 1, 1);
			MvcTestResult byDirection = feed("direction", "bullish", "from", "2026-10-11", "scope", scope);
			assertFeed(byDirection, 2, xtbDayAfter, xtb);
			assertScope(byDirection, scope, 2, 2);
			MvcTestResult byKindUpTo = feed("kind", "company", "to", "2026-10-11", "scope", scope);
			assertFeed(byKindUpTo, 3, orlen, xtb, xtbDayBefore);
			assertScope(byKindUpTo, scope, 3, 3);
		}
	}

	/** No limit and no "up to today": a day to come is an empty page with both counts zero, not an error. */
	@Test
	void aDayToComeIsAnEmptyPageWithZeroCounts() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T08:00:00Z");
		seeds.ok(post, "2026-10-12T08:00:00Z");

		for (String scope : List.of("investment", "all")) {
			MvcTestResult future = feed("from", "2099-01-01", "to", "2099-01-01", "scope", scope);
			assertFeed(future, 0);
			assertScope(future, scope, 0, 0);
		}
		// The widest range the rule allows reaches the database without an error.
		assertFeed(feed("from", "0001-01-01", "to", "9999-12-31"), 1, post);
	}

	/**
	 * A day is exactly {@code yyyy-MM-dd} with a year 1–9999, and {@code from} is never after {@code to}; anything
	 * else is a 400 {@code invalid_request}, never a 500 or an empty page. One day ({@code from} = {@code to}) is
	 * valid.
	 */
	@Test
	void badDaysAndAnInvertedRangeAreAnInvalidRequest() {
		for (String[] query : List.of(new String[] { "from", "2026-13-01" }, new String[] { "from", "11.10.2026" },
				new String[] { "from", "+10000-01-01" }, new String[] { "to", "0000-12-31" },
				new String[] { "from", "2026-10-11Z" }, new String[] { "to", "2026-10-11+02:00" },
				new String[] { "from", "2026-2-01" }, new String[] { "from", "2026-02-29" },
				new String[] { "from", "2026-10-12", "to", "2026-10-11" })) {
			assertThat(feed(query)).as(String.join("=", query))
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo("{\"detail\":\"invalid_request\"}");
		}
		assertThat(feed("from", "2026-10-11", "to", "2026-10-11")).hasStatusOk();
	}

	/**
	 * FR-036: a word is found ignoring case and Polish letters, both ways, in the title or the body, as a part of a
	 * longer word.
	 */
	@Test
	void theSearchIgnoresCaseAndPolishLettersBothWaysAndFindsAPartOfAWord() {
		UUID capitals = textPost("2026-10-01T08:00:00Z", "ŻABKA rośnie", "Sklepy w całym kraju.");
		UUID lodz = textPost("2026-10-01T09:00:00Z", null, "Żabka otwiera sklep w Łodzi, Łódź czeka.");
		UUID plain = textPost("2026-10-01T10:00:00Z", null, "Wycieczka do lodz i z powrotem.");
		UUID orlen = textPost("2026-10-01T11:00:00Z", null, "Orlenu nie kupuję.");

		assertFeed(feed("search", "zabka"), 2, lodz, capitals);
		assertFeed(feed("search", "ŻABKA"), 2, lodz, capitals);
		assertFeed(feed("search", "lodz"), 2, plain, lodz);
		assertFeed(feed("search", "ŁÓDŹ"), 2, plain, lodz);
		assertFeed(feed("search", "orlen"), 1, orlen);
		assertFeed(feed("search", "ROSNIE"), 1, capitals);
	}

	/** Every word must be in the post, in its title or its body, in any order; one missing word leaves it out. */
	@Test
	void everyWordIsInTheTitleOrTheBodyInAnyOrder() {
		UUID post = textPost("2026-10-01T08:00:00Z", "Orlen po wynikach", "Dywidenda wyższa niż rok temu.");
		UUID other = textPost("2026-10-01T09:00:00Z", "Orlen", "Bez zmian.");

		assertFeed(feed("search", "orlen dywidenda"), 1, post);
		assertFeed(feed("search", "dywidenda orlen"), 1, post);
		assertFeed(feed("search", "orlen"), 2, other, post);
		assertFeed(feed("search", "orlen kghm"), 0);
		// A word across the title and the body is no word of either.
		assertFeed(feed("search", "wynikachdywidenda"), 0);
	}

	/** Any white space of the §10 set between words, in the query or in the text, is only a gap. */
	@Test
	void aNoBreakSpaceOrANewLineBetweenWordsIsAGap() {
		UUID post = textPost("2026-10-01T08:00:00Z", null, "Kupuję\u00A0KGHM\ni\u2007Orlen.");

		assertFeed(feed("search", "kghm\u00A0orlen"), 1, post);
		assertFeed(feed("search", "\u3000orlen\nkupuje\t"), 1, post);
		assertFeed(feed("search", "kupuje kghm i orlen"), 1, post);
	}

	/**
	 * {@code %}, {@code _} and the escape {@code !} are plain characters of a word, on the path of the trigram index
	 * (a run of three letters or digits) and without it.
	 */
	@Test
	void wildcardsInASearchMatchOnlyThemselves() {
		UUID percent = textPost("2026-10-01T08:00:00Z", null, "Zysk 50% i 500% w rok.");
		UUID fiveHundred = textPost("2026-10-01T09:00:00Z", null, "Cena 5000 zł, 500 akcji.");
		UUID underscore = textPost("2026-10-01T10:00:00Z", null, "Pliki a_b i abc_d.");
		UUID letters = textPost("2026-10-01T11:00:00Z", null, "Słowa axb i abcxd.");
		UUID exclamation = textPost("2026-10-01T12:00:00Z", null, "Kupuj PKO! teraz");

		assertFeed(feed("search", "50%"), 1, percent);
		assertFeed(feed("search", "500%"), 1, percent);
		assertFeed(feed("search", "500"), 2, fiveHundred, percent);
		assertFeed(feed("search", "a_b"), 1, underscore);
		assertFeed(feed("search", "abc_d"), 1, underscore);
		assertFeed(feed("search", "abcxd"), 1, letters);
		assertFeed(feed("search", "pko!"), 1, exclamation);
		assertFeed(feed("search", "kupuj!"), 0);
	}

	/** Words without a run of three letters or digits are searched without the index, and still find their posts. */
	@Test
	void shortWordsAndWordsOfSignsFindPostsWithoutTheIndex() {
		UUID post = textPost("2026-10-01T08:00:00Z", "AI i S&P", "Indeks S&P 500 rośnie dzięki AI.");
		UUID other = textPost("2026-10-01T09:00:00Z", null, "Nic tu nie ma.");

		assertFeed(feed("search", "ai"), 1, post);
		assertFeed(feed("search", "s&p"), 1, post);
		assertFeed(feed("search", "s&p ai"), 1, post);
		assertFeed(feed("search", "c++"), 0);
		assertFeed(feed("search", "tu"), 1, other);
	}

	/**
	 * A search holds together with a target condition and the days of publication (AND); with a target condition both
	 * counts are the posts that match, as without a search.
	 */
	@Test
	void aSearchHoldsTogetherWithTheTargetConditionsAndTheDays() {
		// validOutput(): XTB bullish (a company), CDR not_expressed.
		UUID xtb = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T08:00:00Z");
		UUID xtbNextDay = seeds.post(PostStage.ASSESSED, 0, "2026-10-12T08:00:00Z");
		UUID xtbOtherWords = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T09:00:00Z");
		UUID orlen = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T10:00:00Z");
		UUID irrelevant = seeds.post(PostStage.ASSESSED, 0, "2026-10-11T11:00:00Z");
		List.of(xtb, xtbNextDay, xtbOtherWords).forEach(post -> seeds.ok(post, "2026-10-13T08:00:00Z"));
		seeds.ok(orlen, "2026-10-13T08:00:00Z",
				output(target("t1", TargetKind.MACRO_TOPIC, "Orlen", Direction.BEARISH, Assertiveness.UNHEDGED)));
		seeds.ok(irrelevant, "2026-10-13T08:00:00Z", notInvestment());
		for (UUID post : List.of(xtb, xtbNextDay, orlen, irrelevant)) {
			body(post, "Żabka rośnie, XTB i Orlen też.");
		}
		body(xtbOtherWords, "XTB bez zmian.");

		for (String scope : List.of("investment", "all")) {
			MvcTestResult byText = feed("search", "zabka", "q", "xtb", "scope", scope);
			assertFeed(byText, 2, xtbNextDay, xtb);
			assertScope(byText, scope, 2, 2);
			MvcTestResult byStance = feed("search", "zabka", "kind", "company", "direction", "bullish", "scope", scope);
			assertFeed(byStance, 2, xtbNextDay, xtb);
			assertScope(byStance, scope, 2, 2);
			MvcTestResult byKind = feed("search", "rosnie orlen", "kind", "macro_topic", "scope", scope);
			assertFeed(byKind, 1, orlen);
			assertScope(byKind, scope, 1, 1);
			MvcTestResult byTextAndDay = feed("search", "zabka", "q", "xtb", "from", "2026-10-11", "to", "2026-10-11",
					"scope", scope);
			assertFeed(byTextAndDay, 1, xtb);
			assertScope(byTextAndDay, scope, 1, 1);
			// A short word takes the path without the index, with the same conditions.
			MvcTestResult shortWord = feed("search", "i", "q", "xtb", "scope", scope);
			assertScope(shortWord, scope, 3, 3);
		}
		MvcTestResult byDay = feed("search", "zabka", "from", "2026-10-11", "to", "2026-10-11");
		assertFeed(byDay, 2, orlen, xtb);
		assertScope(byDay, "investment", 2, 3);
		MvcTestResult byDayAll = feed("search", "zabka", "from", "2026-10-11", "to", "2026-10-11", "scope", "all");
		assertFeed(byDayAll, 3, irrelevant, orlen, xtb);
		assertScope(byDayAll, "all", 2, 3);
	}

	/** A searched feed keeps the order of the whole on every page: newest first, equal times by the greatest id. */
	@Test
	void searchedPagesAreNewestFirstWithEqualTimesByTheGreatestId() {
		String same = "2026-10-01T09:00:00Z";
		List<UUID> tied = new ArrayList<>(List.of(textPost(same, null, "Żabka a"), textPost(same, null, "Żabka b"),
				textPost(same, null, "Żabka c")));
		UUID older = textPost("2026-10-01T08:00:00Z", null, "Żabka d");
		textPost("2026-10-01T10:00:00Z", null, "Biedronka");
		tied.sort((a, b) -> b.toString().compareTo(a.toString()));

		// One word and two (the second, "a", is in every one of them: in "zabka").
		for (String search : List.of("zabka", "zabka a")) {
			assertFeed(feed("search", search, "page", "0", "size", "2"), 4, tied.get(0), tied.get(1));
			assertFeed(feed("search", search, "page", "1", "size", "2"), 4, tied.get(2), older);
		}
	}

	/** A page past the end of a search is empty and keeps both counts, on each of the three paths. */
	@Test
	void aSearchedPagePastTheEndIsEmptyAndKeepsTheCounts() {
		UUID investment = textPost("2026-10-01T08:00:00Z", null, "Żabka i AI");
		UUID hidden = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T09:00:00Z");
		seeds.prefiltered(hidden, "2026-10-02T08:00:00Z");
		body(hidden, "Żabka i AI");

		for (String scope : List.of("investment", "all")) {
			for (String search : List.of("zabka", "ai")) {
				MvcTestResult past = feed("search", search, "page", "3", "size", "2", "scope", scope);
				assertFeed(past, "all".equals(scope) ? 2 : 1);
				assertScope(past, scope, 1, 2);
			}
			MvcTestResult pastWithTarget = feed("search", "zabka", "q", "xtb", "page", "3", "size", "2", "scope", scope);
			assertFeed(pastWithTarget, 1);
			assertScope(pastWithTarget, scope, 1, 1);
		}
		assertFeed(feed("search", "zabka"), 1, investment);
	}

	/**
	 * At most {@value PostFilter#MAX_SEARCH_WORDS} words, 100 characters and no NUL; blank is no condition, as without
	 * the parameter.
	 */
	@Test
	void aSearchOfMoreThanTenWordsOrTooLongOrWithNulIsAnInvalidRequest() {
		UUID post = textPost("2026-10-01T08:00:00Z", null, "a b c d e f g h i j k");

		for (String search : List.of("a b c d e f g h i j k", "a".repeat(101), "zab\u0000ka",
				"a\u00A0b\nc d e f g h i j k")) {
			assertThat(feed("search", search)).as(search)
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo("{\"detail\":\"invalid_request\"}");
		}
		assertFeed(feed("search", "a b c d e f g h i j"), 1, post);
		assertFeed(feed("search", " a b c d e f g h i j "), 1, post);
		assertFeed(feed("search", "a".repeat(100)), 0);
		assertFeed(feed("search", ""), 1, post);
		assertFeed(feed("search", " \u00A0\n"), 1, post);
	}

	@Test
	void theFailedListHasFailedAndDeadPostsWithTheirLatestAttempt() {
		UUID failed = seeds.post(PostStage.FAILED, 1, "2026-10-01T09:00:00Z");
		UUID dead = seeds.post(PostStage.DEAD, 3, "2026-10-01T10:00:00Z");
		UUID assessed = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T11:00:00Z");
		seeds.failed(failed, "2026-10-02T08:00:00Z", FailureClass.TIMEOUT);
		seeds.failed(dead, "2026-10-02T07:00:00Z", FailureClass.TIMEOUT);
		UUID tieA = seeds.failed(dead, "2026-10-02T08:00:00Z", FailureClass.SCHEMA_VIOLATION).getId();
		UUID tieB = seeds.failed(dead, "2026-10-02T08:00:00Z", FailureClass.FABRICATED_EVIDENCE).getId();
		String latestClass = PostSeeds.greater(tieA, tieB).equals(tieA) ? "schema_violation" : "fabricated_evidence";

		MvcTestResult result = mvc.get().uri("/api/admin/posts/failed").with(asAdmin()).exchange();

		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.items[*].id").asArray()
			.containsExactly(dead.toString(), failed.toString())
			.doesNotContain(assessed.toString());
		assertThat(result).bodyJson().extractingPath("$.items[0].stage").isEqualTo("dead");
		assertThat(result).bodyJson().extractingPath("$.items[0].assessmentAttempts").isEqualTo(3);
		assertThat(result).bodyJson().extractingPath("$.items[0].lastAttempt.failureClass").isEqualTo(latestClass);
		assertThat(result).bodyJson().extractingPath("$.items[0].lastAttempt.provider").isEqualTo("gemini");
		assertThat(result).bodyJson().extractingPath("$.items[0].lastAttempt.model").isEqualTo("gemini-3.1-flash-lite");
		assertThat(result).bodyJson().extractingPath("$.items[1].lastAttempt.failureClass").isEqualTo("timeout");
		assertThat(result).bodyJson().extractingPath("$.items[1].lastAttempt.violations[0].rule").isEqualTo("rule");
		assertThat(result).bodyJson().extractingPath("$.total").isEqualTo(2);
		assertThat(result).bodyJson().extractingPath("$.items[1].technicalFailures").isEqualTo(0);
		assertThat(result).bodyJson().extractingPath("$.items[1].lastTechnicalError").isNull();
		assertThat(result).bodyJson().extractingPath("$.items[1].onHold").isEqualTo(false);
	}

	@Test
	void theFailedListHasStoredPostsOnHoldAndFailedPostsWithTheirTechnicalErrors() {
		UUID onHold = technicalFailures(seeds.post(PostStage.STORED, 0, "2026-10-01T09:00:00Z"),
				Post.MAX_TECHNICAL_FAILURES);
		UUID failed = technicalFailures(seeds.post(PostStage.FAILED, 1, "2026-10-01T10:00:00Z"), 1);
		seeds.failed(failed, "2026-10-02T08:00:00Z", FailureClass.SCHEMA_VIOLATION);
		UUID dead = technicalFailures(seeds.post(PostStage.DEAD, 3, "2026-10-01T11:00:00Z"),
				Post.MAX_TECHNICAL_FAILURES);
		UUID belowTheLimit = technicalFailures(seeds.post(PostStage.STORED, 0, "2026-10-01T12:00:00Z"),
				Post.MAX_TECHNICAL_FAILURES - 1);
		// A stored assessment resets the count: an assessed post is never on the list.
		UUID assessed = seeds.post(PostStage.ASSESSED, 0, "2026-10-01T13:00:00Z");
		seeds.ok(assessed, "2026-10-02T08:00:00Z");

		MvcTestResult result = mvc.get().uri("/api/admin/posts/failed").with(asAdmin()).exchange();

		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.items[*].id").asArray()
			.containsExactly(dead.toString(), failed.toString(), onHold.toString())
			.doesNotContain(belowTheLimit.toString(), assessed.toString());
		assertThat(result).bodyJson().extractingPath("$.total").isEqualTo(3);
		assertThat(result).bodyJson().extractingPath("$.items[0].onHold").isEqualTo(false);
		assertThat(result).bodyJson().extractingPath("$.items[1].stage").isEqualTo("failed");
		assertThat(result).bodyJson().extractingPath("$.items[1].technicalFailures").isEqualTo(1);
		assertThat(result).bodyJson().extractingPath("$.items[1].lastTechnicalError").isEqualTo(TECHNICAL_ERROR);
		assertThat(result).bodyJson().extractingPath("$.items[1].onHold").isEqualTo(false);
		assertThat(result).bodyJson().extractingPath("$.items[1].lastAttempt.failureClass").isEqualTo("schema_violation");
		assertThat(result).bodyJson().extractingPath("$.items[2].stage").isEqualTo("stored");
		assertThat(result).bodyJson().extractingPath("$.items[2].assessmentAttempts").isEqualTo(0);
		assertThat(result).bodyJson().extractingPath("$.items[2].technicalFailures").isEqualTo(3);
		assertThat(result).bodyJson().extractingPath("$.items[2].lastTechnicalError").isEqualTo(TECHNICAL_ERROR);
		assertThat(result).bodyJson().extractingPath("$.items[2].onHold").isEqualTo(true);
		assertThat(result).bodyJson().extractingPath("$.items[2].lastAttempt").isNull();
	}

	@Test
	void aFailedPostOnHoldHasBothItsLastAttemptAndItsTechnicalError() {
		UUID failed = technicalFailures(seeds.post(PostStage.FAILED, 1, "2026-10-01T09:00:00Z"),
				Post.MAX_TECHNICAL_FAILURES);
		seeds.failed(failed, "2026-10-02T08:00:00Z", FailureClass.SCHEMA_VIOLATION);

		MvcTestResult result = mvc.get().uri("/api/admin/posts/failed").with(asAdmin()).exchange();

		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.items[*].id").asArray().containsExactly(failed.toString());
		assertThat(result).bodyJson().extractingPath("$.items[0].stage").isEqualTo("failed");
		assertThat(result).bodyJson().extractingPath("$.items[0].technicalFailures").isEqualTo(3);
		assertThat(result).bodyJson().extractingPath("$.items[0].lastTechnicalError").isEqualTo(TECHNICAL_ERROR);
		assertThat(result).bodyJson().extractingPath("$.items[0].onHold").isEqualTo(true);
		assertThat(result).bodyJson().extractingPath("$.items[0].lastAttempt.failureClass").isEqualTo("schema_violation");
	}

	@Test
	void aRestoredDeadPostLeavesTheFailedListAndKeepsItsAttempts() {
		UUID dead = seeds.post(PostStage.DEAD, 3, "2026-10-01T09:00:00Z");
		for (String at : List.of("2026-10-02T08:00:00Z", "2026-10-03T08:00:00Z", "2026-10-04T08:00:00Z")) {
			seeds.failed(dead, at, FailureClass.SCHEMA_VIOLATION);
		}
		assertThat(mvc.get().uri("/api/admin/posts/failed").with(asAdmin())).bodyJson()
			.extractingPath("$.items[*].id")
			.asArray()
			.containsExactly(dead.toString());

		assertThat(restore("{\"postIds\":[\"" + dead + "\"]}")).hasStatusOk()
			.bodyJson()
			.isStrictlyEqualTo("{\"restored\":1}");

		assertThat(mvc.get().uri("/api/admin/posts/failed").with(asAdmin())).bodyJson()
			.extractingPath("$.items")
			.asArray()
			.isEmpty();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM assessments WHERE post_id = ?", Integer.class, dead))
			.isEqualTo(3);
		// The check a posts run makes before it is queued: the post is no longer dead.
		assertThat(posts.findIdsInStage(List.of(dead), PostStage.DEAD)).isEmpty();
		assertThat(jdbc.queryForMap("SELECT stage, assessment_attempts FROM posts WHERE id = ?", dead))
			.containsEntry("stage", PostStage.STORED.value())
			.containsEntry("assessment_attempts", 0);
	}

	@Test
	void aRestoreChangesOnlyTheDeadPostsItNamesAndARepeatNothing() {
		UUID dead = seeds.post(PostStage.DEAD, 3, "2026-10-01T09:00:00Z");
		UUID failed = seeds.post(PostStage.FAILED, 1, "2026-10-01T10:00:00Z");
		String body = "{\"postIds\":[\"" + dead + "\",\"" + failed + "\",\"" + UUID.randomUUID() + "\"]}";

		MvcTestResult result = restore(body);
		assertThat(result).hasStatusOk().bodyJson().isStrictlyEqualTo("{\"restored\":1}");
		ContractFiles.assertMatches(body(result), "restore-result.json");

		assertThat(jdbc.queryForMap("SELECT stage, assessment_attempts FROM posts WHERE id = ?", failed))
			.containsEntry("stage", PostStage.FAILED.value())
			.containsEntry("assessment_attempts", 1);
		// Restored already: nothing left to restore.
		assertThat(restore(body)).hasStatusOk().bodyJson().isStrictlyEqualTo("{\"restored\":0}");
	}

	@Test
	void malformedRestoreRequestsAreInvalid() {
		String hundredAndOne = IntStream.range(0, DeadPostController.MAX_POSTS + 1)
			.mapToObj(i -> "\"" + UUID.randomUUID() + "\"")
			.collect(Collectors.joining(","));
		for (String body : List.of("{\"postIds\":[]}", "{\"postIds\":[" + hundredAndOne + "]}",
				"{\"postIds\":[\"" + UUID.randomUUID() + "\",null]}", "{}", "{\"postIds\":null}")) {
			assertThat(restore(body)).as(body)
				.hasStatus(HttpStatus.BAD_REQUEST)
				.bodyJson()
				.isStrictlyEqualTo("{\"detail\":\"invalid_request\"}");
		}
	}

	@Test
	void aRestoreWhileARunIsRunningIsAllowed() {
		UUID dead = seeds.post(PostStage.DEAD, 3, "2026-10-01T09:00:00Z");
		UUID admin = users.save(new User("restore-" + UUID.randomUUID() + "@example.com", null, Role.ADMIN)).getId();
		users.flush();
		// At most one run runs: any other is interrupted, rolled back with the test.
		jdbc.update("UPDATE pipeline_runs SET status = 'interrupted', finished_at = now() WHERE status = 'running'");
		jdbc.update("INSERT INTO pipeline_runs (kind, status, requested_by, started_at, last_activity_at)"
				+ " VALUES ('retry', 'running', ?, now(), now())", admin);

		assertThat(restore("{\"postIds\":[\"" + dead + "\"]}")).hasStatusOk()
			.bodyJson()
			.isStrictlyEqualTo("{\"restored\":1}");
	}

	/**
	 * Four assessed posts on the edges of 11 October in Warsaw (summer time, UTC+2), oldest first: the last second
	 * of the 10th, the first and the last second of the 11th, the first second of the 12th.
	 */
	private List<UUID> warsawEdgesOfTheEleventh() {
		List<UUID> edges = List.of(seeds.post(PostStage.ASSESSED, 0, "2026-10-10T21:59:59Z"),
				seeds.post(PostStage.ASSESSED, 0, "2026-10-10T22:00:00Z"),
				seeds.post(PostStage.ASSESSED, 0, "2026-10-11T21:59:59Z"),
				seeds.post(PostStage.ASSESSED, 0, "2026-10-11T22:00:00Z"));
		edges.forEach(post -> seeds.ok(post, "2026-10-13T08:00:00Z"));
		return edges;
	}

	/**
	 * Gives a post a fixed text (the body that {@code validOutput()} quotes), author and address, which the
	 * seed makes from its random id.
	 */
	private void namePost(UUID post) {
		texts(post, ItemType.POST, "XTB i CDR po wynikach", ContractFixtures.BODY, "uzytkownik1",
				"https://wykop.pl/wpis/12345");
	}

	/**
	 * An assessed investment post ({@code validOutput()}: XTB and CDR) published at {@code publishedAt} with
	 * {@code title} and {@code body}.
	 */
	private UUID textPost(String publishedAt, @Nullable String title, String body) {
		UUID post = seeds.post(PostStage.ASSESSED, 0, publishedAt);
		seeds.ok(post, "2026-10-13T08:00:00Z");
		texts(post, ItemType.POST, title, body, "uzytkownik1", null);
		return post;
	}

	/**
	 * An assessed investment post published at {@code publishedAt} whose one target, a bullish company, is anchored
	 * on {@code quote}.
	 */
	private UUID targetPost(String publishedAt, String quote) {
		UUID post = seeds.post(PostStage.ASSESSED, 0, publishedAt);
		seeds.ok(post, "2026-10-13T08:00:00Z",
				output(target("t1", TargetKind.COMPANY, quote, Direction.BULLISH, Assertiveness.UNHEDGED)));
		return post;
	}

	/** Gives a post {@code body} in place of the seed's, keeping its other texts. */
	private void body(UUID post, String body) {
		jdbc.update("UPDATE posts SET body = ? WHERE id = ?", body, post);
		entityManager.clear();
	}

	/** Gives a post a fixed type, text, author and address in place of the seed's, made from its random id. */
	private void texts(UUID post, ItemType itemType, @Nullable String title, @Nullable String body,
			@Nullable String author, @Nullable String webUrl) {
		jdbc.update("UPDATE posts SET item_type = ?, title = ?, body = ?, author = ?, web_url = ? WHERE id = ?",
				itemType.value(), title, body, author, webUrl, post);
		entityManager.clear();
	}

	/** Puts {@code violations} (a JSON array as the validator stores it) in place of the seed's placeholder. */
	private void violations(UUID post, String violations) {
		jdbc.update("UPDATE assessments SET violations = ?::jsonb WHERE post_id = ?", violations, post);
		entityManager.clear();
	}

	/** Gives a post {@code count} technical failures in a row, as the pipeline's conditional updates would. */
	private UUID technicalFailures(UUID post, int count) {
		jdbc.update("UPDATE posts SET technical_failures = ?, last_technical_error = ? WHERE id = ?", count,
				TECHNICAL_ERROR, post);
		entityManager.clear();
		return post;
	}

	/** {@code POST /api/admin/posts/restore} as an admin with {@code body}. */
	private MvcTestResult restore(String body) {
		return mvc.post()
			.uri("/api/admin/posts/restore")
			.with(asAdmin())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)
			.exchange();
	}

	private static String body(MvcTestResult result) {
		return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
	}

	private static JsonNode tree(MvcTestResult result) {
		return JSON.readTree(body(result));
	}

	/** The name–value pairs {@code condition}, then {@code more}: the parameters of {@link #feed}. */
	private static String[] params(List<String> condition, String... more) {
		return Stream.concat(condition.stream(), Arrays.stream(more)).toArray(String[]::new);
	}

	/** {@code GET /api/posts} as a user, with {@code params} as name–value pairs. */
	private MvcTestResult feed(String... params) {
		MockMvcTester.MockMvcRequestBuilder request = mvc.get().uri("/api/posts").with(asUser());
		for (int i = 0; i < params.length; i += 2) {
			request = request.param(params[i], params[i + 1]);
		}
		return request.exchange();
	}

	private static void assertFeed(MvcTestResult result, int total, UUID... ids) {
		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.items[*].id").asArray()
			.containsExactly(Arrays.stream(ids).map(UUID::toString).toArray());
		assertThat(result).bodyJson().extractingPath("$.total").isEqualTo(total);
	}

	/**
	 * Asserts the scope applied, both counts, and that {@code total} is the count of the scope applied.
	 */
	private static void assertScope(MvcTestResult result, String scope, int investment, int all) {
		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.scope").isEqualTo(scope);
		assertThat(result).bodyJson().extractingPath("$.scopeCounts.investment").isEqualTo(investment);
		assertThat(result).bodyJson().extractingPath("$.scopeCounts.all").isEqualTo(all);
		assertThat(result).bodyJson().extractingPath("$.total").isEqualTo("all".equals(scope) ? all : investment);
	}

	/**
	 * A model's answer for a post that is not about investing: no targets or claims, as
	 * {@code IrrelevantHasNoContentRule} (D15) requires.
	 */
	private static AssessmentOutputV2 notInvestment() {
		return new AssessmentOutputV2(Relevance.NOT_INVESTMENT_RELATED, List.of(), List.of(), List.of(), List.of());
	}

	private static AssessmentOutputV2 output(Target... targets) {
		return ContractFixtures.investment(List.of(targets), List.of());
	}

	private static RequestPostProcessor asUser() {
		return user(UUID.randomUUID().toString()).roles(Role.USER.name());
	}

	private static RequestPostProcessor asAdmin() {
		return user(UUID.randomUUID().toString()).roles(Role.ADMIN.name());
	}

}
