package pl.szczurradar.api.posts;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

import pl.szczurradar.api.agents.assessor.AssessmentResult;
import pl.szczurradar.api.agents.assessor.ContractFixtures;
import pl.szczurradar.api.agents.assessor.Prefilter;
import pl.szczurradar.api.agents.assessor.Provenance;
import pl.szczurradar.api.agents.assessor.contract.AssessmentOutputV2;
import pl.szczurradar.api.agents.assessor.contract.ItemType;
import pl.szczurradar.api.agents.assessor.validation.FailureClass;
import pl.szczurradar.api.agents.assessor.validation.Violation;
import pl.szczurradar.api.llm.Provider;
import pl.szczurradar.api.llm.ServiceTier;
import pl.szczurradar.api.pipeline.run.PipelineRun;
import pl.szczurradar.api.pipeline.run.PipelineRunRepository;
import pl.szczurradar.api.raw.RawPayloadStore;
import pl.szczurradar.api.sources.Source;
import pl.szczurradar.api.sources.reddit.LocalRedditServer;
import pl.szczurradar.api.user.Role;
import pl.szczurradar.api.user.User;
import pl.szczurradar.api.user.UserRepository;

/**
 * Posts in a given stage with their attempts, for the API's integration tests: stored through the
 * entities, the stage set as the pipeline's conditional updates would (then the persistence context is
 * cleared, so the next read sees the database, not a stale entity). Their first run is a finished one,
 * so it never makes the queue busy. An {@code ok} attempt writes the post's facts anew ({@link PostFacts}), as
 * {@code PostTransitions.record} does: set the stage first.
 */
public final class PostSeeds {

	/** A real, anonymized Wykop entry ({@code fixtures/wykop/entry.json}): the raw payload of every seeded post. */
	private static final byte[] ENTRY = entry();

	/** A real, anonymized Reddit post ({@code fixtures/reddit/}): the raw payload of every seeded Reddit post. */
	private static final byte[] REDDIT_ELEMENT = redditElement();

	private final PostRepository posts;

	private final AssessmentRepository assessments;

	private final RawPayloadStore rawPayloads;

	private final JdbcTemplate jdbc;

	private final EntityManager entityManager;

	private final UUID runId;

	public PostSeeds(PostRepository posts, AssessmentRepository assessments, RawPayloadStore rawPayloads,
			PipelineRunRepository runs, UserRepository users, JdbcTemplate jdbc, EntityManager entityManager) {
		this.posts = posts;
		this.assessments = assessments;
		this.rawPayloads = rawPayloads;
		this.jdbc = jdbc;
		this.entityManager = entityManager;
		UUID admin = users.save(new User("seed-" + UUID.randomUUID() + "@example.com", null, Role.ADMIN)).getId();
		this.runId = runs.saveAndFlush(PipelineRun.retry(admin, null)).getId();
		jdbc.update("UPDATE pipeline_runs SET status = 'succeeded' WHERE id = ?", runId);
	}

	/** A post in {@code stage} with {@code attempts} failed attempts, published at {@code publishedAt}. */
	public UUID post(PostStage stage, int attempts, String publishedAt) {
		return post(stage, attempts, publishedAt, ENTRY);
	}

	/** As {@link #post(PostStage, int, String)}, with {@code raw} (UTF-8 JSON) as its raw payload. */
	public UUID post(PostStage stage, int attempts, String publishedAt, byte[] raw) {
		return post(Source.WYKOP, "gielda", "https://wykop.pl/wpis/", stage, attempts, publishedAt, raw);
	}

	/** As {@link #post(PostStage, int, String)}, a Reddit post of the subreddit {@code channel}. */
	public UUID redditPost(String channel, PostStage stage, int attempts, String publishedAt) {
		return post(Source.REDDIT, channel, "https://www.reddit.com/r/" + channel + "/comments/", stage, attempts,
				publishedAt, REDDIT_ELEMENT);
	}

	private UUID post(Source source, String channel, String webUrlPrefix, PostStage stage, int attempts,
			String publishedAt, byte[] raw) {
		String id = UUID.randomUUID().toString();
		Post post = posts.save(new Post(source, ItemType.POST, id, channel, Instant.parse(publishedAt), null,
				"treść " + id, "uzytkownik1", null, webUrlPrefix + id, List.of(channel), rawPayloads.store(source, raw),
				runId));
		posts.flush();
		jdbc.update("UPDATE posts SET stage = ?, assessment_attempts = ? WHERE id = ?", stage.value(), attempts,
				post.getId());
		entityManager.clear();
		return post.getId();
	}

	/**
	 * An {@code ok} attempt of {@code postId} at {@code assessedAt} as a model answers it: {@link
	 * ContractFixtures#validOutput()} — an investment post with targets — with the model's provenance (the shape
	 * the SPA gets for most posts).
	 */
	public Assessment ok(UUID postId, String assessedAt) {
		return ok(postId, assessedAt, ContractFixtures.validOutput());
	}

	/**
	 * An {@code ok} attempt of {@code postId} at {@code assessedAt} as a model answers it, with {@code output}; the
	 * post's facts are written anew ({@link #refreshFacts(UUID)}).
	 */
	public Assessment ok(UUID postId, String assessedAt, AssessmentOutputV2 output) {
		Assessment saved = assessments.saveAndFlush(new Assessment(postId, runId, ContractFixtures.validInput(),
				new AssessmentResult(AssessmentResult.Status.OK, output, null, List.of(), modelProvenance(assessedAt),
						"{}")));
		refreshFacts(postId);
		return saved;
	}

	/**
	 * An {@code ok} attempt of {@code postId} at {@code assessedAt} as the no-content prefilter decides it, without
	 * a model call: {@link Prefilter#noContentOutput()} with the prefilter's provenance; the post's facts are written
	 * anew ({@link #refreshFacts(UUID)}).
	 */
	public Assessment prefiltered(UUID postId, String assessedAt) {
		Assessment saved = assessments.saveAndFlush(new Assessment(postId, runId, ContractFixtures.validInput(),
				new AssessmentResult(AssessmentResult.Status.OK, Prefilter.noContentOutput(), null, List.of(),
						Provenance.prefilter("V2", Instant.parse(assessedAt)), null)));
		refreshFacts(postId);
		return saved;
	}

	/**
	 * Writes the facts of {@code postId} anew from its latest {@code ok} attempt, as {@code PostTransitions.record}
	 * would have written them with it: the seeds store attempts past {@code record}. For a test that changes a stored
	 * attempt with SQL; {@link #ok} and {@link #prefiltered} call it themselves. A post in another stage than
	 * {@code assessed}, or without an {@code ok} attempt, is left without facts.
	 */
	public void refreshFacts(UUID postId) {
		refreshFacts(jdbc, assessments, postId);
	}

	/**
	 * {@link #refreshFacts(UUID)} for a test with its own seeds: the post's facts are cleared
	 * ({@link #clearFacts(JdbcTemplate, UUID)}), then written by {@link PostFacts#project} from the attempt
	 * {@link AssessmentRepository#findLatestOk} finds — the code's rule, never a copy of it.
	 */
	public static void refreshFacts(JdbcTemplate jdbc, AssessmentRepository assessments, UUID postId) {
		clearFacts(jdbc, postId);
		PostFacts facts = new PostFacts(JdbcClient.create(jdbc), assessments);
		assessments.findLatestOk(List.of(postId)).forEach(latest -> facts.project(postId, latest.getId()));
	}

	/**
	 * Takes the facts of {@code postId} away, in one statement: its targets and its investment flag, as for a post an
	 * older instance assessed during a deploy, without facts until the next start writes them. SQL only in a test:
	 * the application never deletes facts.
	 */
	public void clearFacts(UUID postId) {
		clearFacts(jdbc, postId);
		entityManager.clear();
	}

	/** {@link #clearFacts(UUID)} for a test with its own seeds. */
	public static void clearFacts(JdbcTemplate jdbc, UUID postId) {
		JdbcClient.create(jdbc)
			.sql("WITH cleared AS (DELETE FROM post_targets WHERE post_id = :post)"
					+ " UPDATE posts SET investment = NULL WHERE id = :post")
			.param("post", postId)
			.update();
	}

	/**
	 * Takes posts the pipeline assessed out of {@code assessed} (as after an interruption or a failed attempt), to
	 * {@code stage} with {@code attempts}: in one statement their targets are deleted and their investment flag
	 * cleared ({@code ck_posts_investment_stage}: only an assessed post has facts), as a post in that stage never had
	 * them, so a later {@code record} writes them again.
	 *
	 * @return how many posts changed
	 */
	public static int unassess(JdbcTemplate jdbc, PostStage stage, int attempts, Collection<UUID> postIds) {
		return JdbcClient.create(jdbc)
			.sql("WITH cleared AS (DELETE FROM post_targets WHERE post_id IN (:posts))"
					+ " UPDATE posts SET stage = :stage, assessment_attempts = :attempts, investment = NULL"
					+ " WHERE id IN (:posts)")
			.param("posts", postIds)
			.param("stage", stage.value())
			.param("attempts", attempts)
			.update();
	}

	/** A failed attempt of {@code postId} at {@code assessedAt}, with {@code failureClass}. */
	public Assessment failed(UUID postId, String assessedAt, FailureClass failureClass) {
		return assessments.saveAndFlush(new Assessment(postId, runId, ContractFixtures.validInput(),
				new AssessmentResult(AssessmentResult.Status.FAILED, null, failureClass,
						List.of(new Violation(failureClass, "rule", "$", "why")),
						modelProvenance(assessedAt),
						"{}")));
	}

	/** The provenance of a model's answer at {@code assessedAt}, shared by {@link #ok} and {@link #failed}. */
	private static Provenance modelProvenance(String assessedAt) {
		return new Provenance(Provenance.Source.MODEL, Provider.GEMINI, "gemini-3.1-flash-lite", null,
				ServiceTier.DEFAULT, false, null, null, "p1", "V2", Instant.parse(assessedAt), null, null, null, 1_000, 1);
	}

	/** The bytes of {@code fixtures/wykop/entry.json}, the raw payload of {@link #post(PostStage, int, String)}. */
	public static byte[] entry() {
		try (InputStream in = PostSeeds.class.getResourceAsStream("/fixtures/wykop/entry.json")) {
			return in.readAllBytes();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** The first post of {@code fixtures/reddit/search-posts-inwestowanie.json}, the bytes a Reddit post stores. */
	private static byte[] redditElement() {
		JsonMapper json = JsonMapper.builder().build();
		String answer = LocalRedditServer.fixture("search-posts-inwestowanie.json");
		return json.writeValueAsBytes(json.readTree(answer).get("data").get(0));
	}

	/** The greater of two ids in Postgres' order (their hex text), the winner of an {@code id DESC} tie. */
	public static UUID greater(UUID a, UUID b) {
		return a.toString().compareTo(b.toString()) > 0 ? a : b;
	}

}
