package pl.szczurradar.api.posts;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import pl.szczurradar.api.TestcontainersConfiguration;
import pl.szczurradar.api.agents.assessor.AssessmentResult;
import pl.szczurradar.api.agents.assessor.ContractFixtures;
import pl.szczurradar.api.agents.assessor.Prefilter;
import pl.szczurradar.api.agents.assessor.Provenance;
import pl.szczurradar.api.agents.assessor.contract.AssessmentOutputV2;
import pl.szczurradar.api.agents.assessor.contract.Assertiveness;
import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.ItemType;
import pl.szczurradar.api.agents.assessor.contract.Target;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.agents.assessor.validation.FailureClass;
import pl.szczurradar.api.agents.assessor.validation.Violation;
import pl.szczurradar.api.cli.MigrateCommand;
import pl.szczurradar.api.llm.Provider;
import pl.szczurradar.api.llm.ServiceTier;
import pl.szczurradar.api.pipeline.run.PipelineRun;
import pl.szczurradar.api.pipeline.run.PipelineRunRepository;
import pl.szczurradar.api.pipeline.state.PostTransitions;
import pl.szczurradar.api.raw.RawPayloadStore;
import pl.szczurradar.api.sources.Source;
import pl.szczurradar.api.user.Role;
import pl.szczurradar.api.user.User;
import pl.szczurradar.api.user.UserRepository;

/**
 * The queries of {@link PostRepository} and {@link AssessmentRepository} on Postgres: dedup keys,
 * leftovers (without posts on hold), the feed's pages newest and oldest first with both scopes' counts, its publication
 * bounds, and the latest attempt with its tie rule; and the
 * conditional writes of {@link PostTransitions}: taking a post, putting a run's posts or orphans back, the
 * technical failures counted on a post, restoring a dead post. Each test rolls back.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = MigrateCommand.ENABLE_FLYWAY)
@Import(TestcontainersConfiguration.class)
@Transactional
class PostRepositoryIT {

	/** The registry of the rules the SPA copies, relative to the module directory, where Maven runs the tests. */
	private static final Path RULES = Path.of("../szczur-radar-web/src/contract/rules.json");

	@Autowired
	PostRepository posts;

	@Autowired
	DataSource dataSource;

	@Autowired
	AssessmentRepository assessments;

	@Autowired
	PipelineRunRepository runs;

	@Autowired
	UserRepository users;

	@Autowired
	RawPayloadStore rawPayloads;

	@Autowired
	PostTransitions transitions;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	EntityManager entityManager;

	private UUID adminId;

	private UUID runId;

	@BeforeEach
	void run() {
		adminId = users.save(new User("posts-" + UUID.randomUUID() + "@example.com", null, Role.ADMIN)).getId();
		runId = runs.save(PipelineRun.retry(adminId, null)).getId();
	}

	@Test
	void findKeysReturnsTheStoredKeysOfTheSourceOnly() {
		post(ItemType.POST, "80001", "2026-10-01T08:00:00Z");
		post(ItemType.LINK, "80002", "2026-10-01T08:00:00Z");

		assertThat(posts.findKeys(Source.WYKOP, List.of("80001", "80002", "80003"))).containsExactlyInAnyOrder(
				new PostKey(ItemType.POST, "80001"), new PostKey(ItemType.LINK, "80002"));
	}

	@Test
	void leftoversAreStoredAndRetryableFailedPostsOldestFirst() {
		UUID stored = post(ItemType.POST, "80101", "2026-10-01T10:00:00Z");
		UUID failedOnce = stage(post(ItemType.POST, "80102", "2026-10-01T09:00:00Z"), PostStage.FAILED, 1);
		UUID failedTwice = stage(post(ItemType.POST, "80103", "2026-10-01T11:00:00Z"), PostStage.FAILED, 2);
		stage(post(ItemType.POST, "80104", "2026-10-01T08:00:00Z"), PostStage.DEAD, 3);
		stage(post(ItemType.POST, "80105", "2026-10-01T08:00:00Z"), PostStage.ASSESSED, 0);
		assessing(post(ItemType.POST, "80106", "2026-10-01T08:00:00Z"));

		assertThat(posts.findLeftoverIds()).containsExactly(failedOnce, stored, failedTwice);
	}

	@Test
	void aPostOnHoldIsNoLeftoverAndOneTechnicalFailureShortOfItIs() {
		UUID storedOnHold = technicalFailures(post(ItemType.POST, "80111", "2026-10-01T08:00:00Z"),
				Post.MAX_TECHNICAL_FAILURES);
		UUID failedOnHold = technicalFailures(stage(post(ItemType.POST, "80112", "2026-10-01T09:00:00Z"),
				PostStage.FAILED, 1), Post.MAX_TECHNICAL_FAILURES);

		// Posts on hold alone: no leftover, so they queue no retry run.
		assertThat(posts.findLeftoverIds()).isEmpty();
		assertThat(posts.existsLeftover()).isFalse();

		UUID almost = technicalFailures(post(ItemType.POST, "80113", "2026-10-01T10:00:00Z"),
				Post.MAX_TECHNICAL_FAILURES - 1);

		assertThat(posts.findLeftoverIds()).containsExactly(almost).doesNotContain(storedOnHold, failedOnHold);
		assertThat(posts.existsLeftover()).isTrue();
	}

	@Test
	void aReleaseWithATechnicalFailureCountsItOnlyForTheRunHoldingThePost() {
		UUID otherRun = runs.save(PipelineRun.retry(adminId, null)).getId();
		UUID held = post(ItemType.POST, "80121", "2026-10-01T08:00:00Z");
		assessing(held);

		assertThat(transitions.releaseFailed(held, otherRun, "IllegalStateException: not mine")).isEmpty();
		assertThat(technical(held)).containsEntry("stage", PostStage.ASSESSING.value())
			.containsEntry("technical_failures", 0)
			.containsEntry("last_technical_error", null);

		assertThat(transitions.releaseFailed(held, runId, "IllegalStateException: a bug")).contains(1);
		assertThat(technical(held)).containsEntry("stage", PostStage.STORED.value())
			.containsEntry("assessment_attempts", 0)
			.containsEntry("technical_failures", 1)
			.containsEntry("last_technical_error", "IllegalStateException: a bug");
		// Back already: a second release changes nothing.
		assertThat(transitions.release(held, runId)).isFalse();
	}

	@Test
	void aLongTechnicalErrorIsCutAndLosesNul() {
		UUID held = post(ItemType.POST, "80122", "2026-10-01T08:00:00Z");
		assessing(held);

		// PostgreSQL rejects U+0000 in TEXT; an SDK's message may carry it.
		assertThat(transitions.releaseFailed(held, runId, "bad \u0000 byte " + "x".repeat(2_000))).contains(1);

		assertThat((String) technical(held).get("last_technical_error")).hasSize(501)
			.startsWith("bad \uFFFD byte x")
			.endsWith("x…");
	}

	@Test
	void aTechnicalErrorOfTheLongestLengthIsKeptWholeAndOneCharacterMoreIsCut() {
		// PostTransitions.MAX_ERROR_LENGTH (package-private there).
		int longest = 500;
		UUID atTheLimit = post(ItemType.POST, "80123", "2026-10-01T08:00:00Z");
		UUID overTheLimit = post(ItemType.POST, "80124", "2026-10-01T08:00:00Z");
		assessing(atTheLimit);
		assessing(overTheLimit);

		assertThat(transitions.releaseFailed(atTheLimit, runId, "y".repeat(longest))).contains(1);
		assertThat(transitions.releaseFailed(overTheLimit, runId, "y".repeat(longest + 1))).contains(1);

		assertThat(technical(atTheLimit)).containsEntry("last_technical_error", "y".repeat(longest));
		assertThat(technical(overTheLimit)).containsEntry("last_technical_error", "y".repeat(longest) + "…");
	}

	@Test
	void aStoredResultResetsTheTechnicalFailures() {
		UUID held = technicalFailures(post(ItemType.POST, "80131", "2026-10-01T08:00:00Z"), 2);
		assessing(held);

		assertThat(transitions.record(held, runId, 0, new Assessment(held, runId, ContractFixtures.validInput(),
				failed(Instant.parse("2026-10-06T10:00:00Z"))))).isTrue();

		assertThat(technical(held)).containsEntry("stage", PostStage.FAILED.value())
			.containsEntry("assessment_attempts", 1)
			.containsEntry("technical_failures", 0)
			.containsEntry("last_technical_error", null);
	}

	@Test
	void aTechnicalFailureIsCountedOnAPostPutBackOnlyWhileItsRunIsRunning() {
		running(runId);
		UUID stored = post(ItemType.POST, "80141", "2026-10-01T08:00:00Z");
		UUID failed = stage(post(ItemType.POST, "80142", "2026-10-01T08:00:00Z"), PostStage.FAILED, 2);
		UUID assessed = stage(post(ItemType.POST, "80143", "2026-10-01T08:00:00Z"), PostStage.ASSESSED, 0);
		UUID dead = stage(post(ItemType.POST, "80144", "2026-10-01T08:00:00Z"), PostStage.DEAD, 3);
		UUID held = post(ItemType.POST, "80145", "2026-10-01T08:00:00Z");
		assessing(held);

		assertThat(transitions.countTechnicalFailure(stored, runId, "provider unavailable")).isTrue();
		assertThat(transitions.countTechnicalFailure(failed, runId, "provider unavailable")).isTrue();
		assertThat(transitions.countTechnicalFailure(assessed, runId, "provider unavailable")).isFalse();
		assertThat(transitions.countTechnicalFailure(dead, runId, "provider unavailable")).isFalse();
		assertThat(transitions.countTechnicalFailure(held, runId, "provider unavailable")).isFalse();

		assertThat(technical(stored)).containsEntry("stage", PostStage.STORED.value())
			.containsEntry("technical_failures", 1)
			.containsEntry("last_technical_error", "provider unavailable");
		assertThat(technical(failed)).containsEntry("stage", PostStage.FAILED.value())
			.containsEntry("assessment_attempts", 2)
			.containsEntry("technical_failures", 1);
		assertThat(List.of(assessed, dead, held)).allSatisfy(post -> assertThat(technical(post))
			.containsEntry("technical_failures", 0)
			.containsEntry("last_technical_error", null));

		// A run interrupted in the meantime (e.g. a deploy) counts nothing more.
		jdbc.update("UPDATE pipeline_runs SET status = 'interrupted', finished_at = now() WHERE id = ?", runId);

		assertThat(transitions.countTechnicalFailure(stored, runId, "provider unavailable again")).isFalse();
		assertThat(technical(stored)).containsEntry("technical_failures", 1)
			.containsEntry("last_technical_error", "provider unavailable");
	}

	@Test
	void aClaimTakesOnlyAStoredOrFailedPostAndOnlyForARunningRun() {
		UUID stored = post(ItemType.POST, "80151", "2026-10-01T08:00:00Z");
		UUID failed = stage(post(ItemType.POST, "80152", "2026-10-01T08:00:00Z"), PostStage.FAILED, 2);
		UUID assessed = stage(post(ItemType.POST, "80153", "2026-10-01T08:00:00Z"), PostStage.ASSESSED, 0);
		UUID dead = stage(post(ItemType.POST, "80154", "2026-10-01T08:00:00Z"), PostStage.DEAD, 3);
		UUID heldByAnother = post(ItemType.POST, "80155", "2026-10-01T08:00:00Z");
		UUID otherRun = runs.save(PipelineRun.retry(adminId, null)).getId();
		assessing(heldByAnother, otherRun);

		// The run is still queued: it takes nothing.
		assertThat(transitions.claim(stored, runId)).isEmpty();
		assertThat(technical(stored)).containsEntry("stage", PostStage.STORED.value());

		running(runId);

		// The failed attempts so far come back with the post.
		assertThat(transitions.claim(stored, runId)).contains(0);
		assertThat(transitions.claim(failed, runId)).contains(2);
		assertThat(transitions.claim(assessed, runId)).isEmpty();
		assertThat(transitions.claim(dead, runId)).isEmpty();
		assertThat(transitions.claim(heldByAnother, runId)).isEmpty();
		// Taken once: a second claim finds it assessing.
		assertThat(transitions.claim(stored, runId)).isEmpty();

		assertThat(List.of(stored, failed)).allSatisfy(post -> assertThat(owner(post))
			.containsEntry("stage", PostStage.ASSESSING.value())
			.containsEntry("assessing_run_id", runId));
		assertThat(owner(failed)).containsEntry("assessment_attempts", 2);
		assertThat(owner(assessed)).containsEntry("stage", PostStage.ASSESSED.value())
			.containsEntry("assessing_run_id", null);
		assertThat(owner(dead)).containsEntry("stage", PostStage.DEAD.value()).containsEntry("assessing_run_id", null);
		assertThat(owner(heldByAnother)).containsEntry("assessing_run_id", otherRun);
	}

	@Test
	void releaseAllPutsBackOnlyThePostsOfThatRun() {
		UUID otherRun = runs.save(PipelineRun.retry(adminId, null)).getId();
		UUID neverFailed = assessing(post(ItemType.POST, "80161", "2026-10-01T08:00:00Z"), runId);
		UUID failedOnce = assessing(stage(post(ItemType.POST, "80162", "2026-10-01T08:00:00Z"), PostStage.FAILED, 1),
				runId);
		UUID ofAnotherRun = assessing(post(ItemType.POST, "80163", "2026-10-01T08:00:00Z"), otherRun);

		assertThat(transitions.releaseAll(runId)).isEqualTo(2);

		// Back where they were before the attempt, without one.
		assertThat(owner(neverFailed)).containsEntry("stage", PostStage.STORED.value())
			.containsEntry("assessment_attempts", 0)
			.containsEntry("assessing_run_id", null);
		assertThat(owner(failedOnce)).containsEntry("stage", PostStage.FAILED.value())
			.containsEntry("assessment_attempts", 1)
			.containsEntry("assessing_run_id", null);
		assertThat(owner(ofAnotherRun)).containsEntry("stage", PostStage.ASSESSING.value())
			.containsEntry("assessing_run_id", otherRun);
		// Nothing left: a second call puts nothing back.
		assertThat(transitions.releaseAll(runId)).isZero();
	}

	@Test
	void releaseOrphansPutsBackAPostClaimedJustAsItsRunWasInterruptedAndLeavesALiveRunsPosts() {
		UUID claimed = stage(post(ItemType.POST, "80171", "2026-10-01T08:00:00Z"), PostStage.FAILED, 1);
		running(runId);
		assertThat(transitions.claim(claimed, runId)).contains(1);
		// The stopping instance interrupted the run and put its posts back just before this claim
		// committed, then stopped before the worker could put the post back itself.
		jdbc.update("UPDATE pipeline_runs SET status = 'interrupted', finished_at = now() WHERE id = ?", runId);
		// Posts of live runs: a running one and a queued one.
		UUID liveRun = runs.save(PipelineRun.retry(adminId, null)).getId();
		running(liveRun);
		UUID queuedRun = runs.save(PipelineRun.retry(adminId, null)).getId();
		UUID ofRunning = assessing(post(ItemType.POST, "80172", "2026-10-01T08:00:00Z"), liveRun);
		UUID ofQueued = assessing(post(ItemType.POST, "80173", "2026-10-01T08:00:00Z"), queuedRun);

		transitions.releaseOrphans();

		assertThat(owner(claimed)).containsEntry("stage", PostStage.FAILED.value())
			.containsEntry("assessment_attempts", 1)
			.containsEntry("assessing_run_id", null);
		assertThat(owner(ofRunning)).containsEntry("stage", PostStage.ASSESSING.value())
			.containsEntry("assessing_run_id", liveRun);
		assertThat(owner(ofQueued)).containsEntry("stage", PostStage.ASSESSING.value())
			.containsEntry("assessing_run_id", queuedRun);
	}

	@Test
	void aRestoreBringsBackOnlyDeadPostsKeepingTheirAttemptsHistory() {
		UUID stored = post(ItemType.POST, "80181", "2026-10-01T08:00:00Z");
		UUID failed = stage(post(ItemType.POST, "80182", "2026-10-01T09:00:00Z"), PostStage.FAILED, 2);
		UUID held = post(ItemType.POST, "80183", "2026-10-01T10:00:00Z");
		assessing(held);
		UUID assessed = stage(post(ItemType.POST, "80184", "2026-10-01T11:00:00Z"), PostStage.ASSESSED, 0);
		UUID dead = stage(post(ItemType.POST, "80185", "2026-10-01T12:00:00Z"), PostStage.DEAD, 3);
		Instant at = Instant.parse("2026-10-06T10:00:00Z");
		for (int attempt = 0; attempt < Post.MAX_ASSESSMENT_ATTEMPTS; attempt++) {
			assess(dead, failed(at.plusSeconds(attempt)));
		}
		Map<String, Object> storedBefore = technical(stored);
		Map<String, Object> failedBefore = technical(failed);
		Map<String, Object> heldBefore = owner(held);
		Map<String, Object> assessedBefore = technical(assessed);
		// No leftover yet: the dead post is out of every run.
		assertThat(posts.findLeftoverIds()).doesNotContain(dead);

		assertThat(transitions.restore(List.of(stored, failed, held, assessed, dead))).isOne();

		assertThat(technical(dead)).containsEntry("stage", PostStage.STORED.value())
			.containsEntry("assessment_attempts", 0)
			.containsEntry("technical_failures", 0)
			.containsEntry("last_technical_error", null);
		assertThat(technical(stored)).isEqualTo(storedBefore);
		assertThat(technical(failed)).isEqualTo(failedBefore);
		assertThat(owner(held)).isEqualTo(heldBefore);
		assertThat(technical(assessed)).isEqualTo(assessedBefore);
		// Its attempts stay, and the next retry run takes it.
		assertThat(jdbc.queryForObject("SELECT count(*) FROM assessments WHERE post_id = ?", Integer.class, dead))
			.isEqualTo(Post.MAX_ASSESSMENT_ATTEMPTS);
		assertThat(posts.findLeftoverIds()).contains(dead);
		// Restored already: a second call changes nothing.
		assertThat(transitions.restore(List.of(dead))).isZero();
		// No id: nothing to restore, and no empty IN () reaches the database.
		assertThat(transitions.restore(List.of())).isZero();
	}

	@Test
	void aFeedPageIsNewestFirstWithTiesByIdAndCountsBothScopes() {
		Instant at = Instant.parse("2026-10-06T10:00:00Z");
		UUID older = stage(post(ItemType.POST, "80201", "2026-10-01T08:00:00Z"), PostStage.ASSESSED, 0);
		UUID tieA = stage(post(ItemType.POST, "80202", "2026-10-01T09:00:00Z"), PostStage.ASSESSED, 0);
		UUID tieB = stage(post(ItemType.LINK, "80203", "2026-10-01T09:00:00Z"), PostStage.ASSESSED, 0);
		UUID prefiltered = stage(post(ItemType.POST, "80205", "2026-10-01T10:00:00Z"), PostStage.ASSESSED, 0);
		// Assessed, but without an ok assessment: in no scope.
		stage(post(ItemType.POST, "80206", "2026-10-01T11:00:00Z"), PostStage.ASSESSED, 0);
		post(ItemType.POST, "80204", "2026-10-01T12:00:00Z");
		List.of(older, tieA, tieB).forEach(post -> assess(post, ok(at)));
		assess(prefiltered, prefiltered(at));
		List<UUID> ties = greater(tieA, tieB) == tieA ? List.of(tieA, tieB) : List.of(tieB, tieA);
		PostFilter none = new PostFilter(null, null, null, null, null, null, null);

		FeedPage first = posts.findAssessedPage(none, PostScope.INVESTMENT, PostOrder.NEWEST, 0, 2);
		FeedPage second = posts.findAssessedPage(none, PostScope.INVESTMENT, PostOrder.NEWEST, 1, 2);
		FeedPage all = posts.findAssessedPage(none, PostScope.ALL, PostOrder.NEWEST, 0, 2);

		assertThat(first.counts()).isEqualTo(new ScopeCounts(3, 4));
		assertThat(first.posts()).extracting(Post::getId).containsExactlyElementsOf(ties);
		assertThat(second.posts()).extracting(Post::getId).containsExactly(older);
		assertThat(second.counts()).isEqualTo(first.counts());
		assertThat(all.posts()).extracting(Post::getId).containsExactly(prefiltered, ties.getFirst());
		assertThat(all.counts()).isEqualTo(first.counts());
	}

	/**
	 * FR-008 (S-54): oldest first is the reverse of newest first — equal times by the smallest id — with a target
	 * condition ({@link PostRepository#TARGET_FEED_PAGE_OLDEST}) and without ({@link PostRepository#FEED_PAGE_OLDEST}),
	 * in both scopes; its pages never overlap, and the counts are those of newest first.
	 */
	@Test
	void aFeedPageOldestFirstIsTheReverseWithTiesByTheSmallestIdAndTheSameCounts() {
		Instant at = Instant.parse("2026-10-06T10:00:00Z");
		UUID older = stage(post(ItemType.POST, "80231", "2026-10-01T08:00:00Z"), PostStage.ASSESSED, 0);
		UUID tieA = stage(post(ItemType.POST, "80232", "2026-10-01T09:00:00Z"), PostStage.ASSESSED, 0);
		UUID tieB = stage(post(ItemType.LINK, "80233", "2026-10-01T09:00:00Z"), PostStage.ASSESSED, 0);
		UUID prefiltered = stage(post(ItemType.POST, "80234", "2026-10-01T10:00:00Z"), PostStage.ASSESSED, 0);
		UUID newer = stage(post(ItemType.POST, "80235", "2026-10-01T11:00:00Z"), PostStage.ASSESSED, 0);
		// Assessed, but without an ok assessment: in no scope; and one never assessed.
		stage(post(ItemType.POST, "80236", "2026-10-01T07:00:00Z"), PostStage.ASSESSED, 0);
		post(ItemType.POST, "80237", "2026-10-01T06:00:00Z");
		List.of(older, tieA, tieB, newer).forEach(post -> assess(post, ok(at)));
		assess(prefiltered, prefiltered(at));
		UUID tieFirst = greater(tieA, tieB) == tieA ? tieB : tieA;
		UUID tieSecond = tieFirst == tieA ? tieB : tieA;
		PostFilter none = new PostFilter(null, null, null, null, null, null, null);
		// validOutput(): every investment post has the target XTB, the prefiltered one none.
		PostFilter xtb = new PostFilter("xtb", null, null, null, null, null, null);
		Map<PostScope, List<UUID>> oldestWithout = Map.of(PostScope.INVESTMENT,
				List.of(older, tieFirst, tieSecond, newer), PostScope.ALL,
				List.of(older, tieFirst, tieSecond, prefiltered, newer));
		List<UUID> oldestWithXtb = List.of(older, tieFirst, tieSecond, newer);

		for (PostFilter filter : List.of(none, xtb)) {
			for (PostScope scope : PostScope.values()) {
				List<UUID> expected = filter == none ? oldestWithout.get(scope) : oldestWithXtb;
				FeedPage newest = posts.findAssessedPage(filter, scope, PostOrder.NEWEST, 0, 10);
				List<UUID> pages = new ArrayList<>();
				for (int page = 0; page <= 2; page++) {
					FeedPage found = posts.findAssessedPage(filter, scope, PostOrder.OLDEST, page, 2);
					assertThat(found.counts()).as("%s %s page %d", filter, scope, page).isEqualTo(newest.counts());
					found.posts().forEach(post -> pages.add(post.getId()));
				}
				assertThat(pages).as("%s %s", filter, scope).containsExactlyElementsOf(expected);
				assertThat(newest.posts()).as("%s %s newest", filter, scope)
					.extracting(Post::getId)
					.containsExactlyElementsOf(expected.reversed());
			}
		}
		assertThat(posts.findAssessedPage(none, PostScope.INVESTMENT, PostOrder.OLDEST, 0, 10).counts())
			.isEqualTo(new ScopeCounts(4, 5));
		assertThat(posts.findAssessedPage(xtb, PostScope.ALL, PostOrder.OLDEST, 0, 10).counts())
			.isEqualTo(new ScopeCounts(4, 4));
	}

	/**
	 * FR-035: the bounds are {@code timestamptz} — the one from inclusive, the one before exclusive, to the
	 * microsecond — and narrow the page and both counts; each alone is a bound, a {@code null} none.
	 */
	@Test
	void publicationBoundsNarrowTheFeedPageAndBothCountsToTheMicrosecond() {
		Instant at = Instant.parse("2026-10-12T10:00:00Z");
		Instant from = Instant.parse("2026-10-10T22:00:00Z");
		Instant before = Instant.parse("2026-10-11T22:00:00Z");
		UUID justBefore = stage(post(ItemType.POST, "80211", "2026-10-10T21:59:59.999999Z"), PostStage.ASSESSED, 0);
		UUID atFrom = stage(post(ItemType.POST, "80212", "2026-10-10T22:00:00Z"), PostStage.ASSESSED, 0);
		UUID prefiltered = stage(post(ItemType.POST, "80213", "2026-10-11T12:00:00Z"), PostStage.ASSESSED, 0);
		UUID lastIn = stage(post(ItemType.POST, "80214", "2026-10-11T21:59:59.999999Z"), PostStage.ASSESSED, 0);
		UUID atBefore = stage(post(ItemType.POST, "80215", "2026-10-11T22:00:00Z"), PostStage.ASSESSED, 0);
		List.of(justBefore, atFrom, lastIn, atBefore).forEach(post -> assess(post, ok(at)));
		assess(prefiltered, prefiltered(at));

		FeedPage both = posts.findAssessedPage(bounds(from, before), PostScope.INVESTMENT, PostOrder.NEWEST, 0, 10);
		FeedPage bothAll = posts.findAssessedPage(bounds(from, before), PostScope.ALL, PostOrder.NEWEST, 0, 10);
		FeedPage onlyFrom = posts.findAssessedPage(bounds(from, null), PostScope.ALL, PostOrder.NEWEST, 0, 10);
		FeedPage onlyBefore = posts.findAssessedPage(bounds(null, before), PostScope.ALL, PostOrder.NEWEST, 0, 10);
		FeedPage neither = posts.findAssessedPage(bounds(null, null), PostScope.ALL, PostOrder.NEWEST, 0, 10);

		assertThat(both.posts()).extracting(Post::getId).containsExactly(lastIn, atFrom);
		assertThat(both.counts()).isEqualTo(new ScopeCounts(2, 3));
		assertThat(bothAll.posts()).extracting(Post::getId).containsExactly(lastIn, prefiltered, atFrom);
		assertThat(bothAll.counts()).isEqualTo(both.counts());
		assertThat(onlyFrom.posts()).extracting(Post::getId).containsExactly(atBefore, lastIn, prefiltered, atFrom);
		assertThat(onlyFrom.counts()).isEqualTo(new ScopeCounts(3, 4));
		assertThat(onlyBefore.posts()).extracting(Post::getId).containsExactly(lastIn, prefiltered, atFrom, justBefore);
		assertThat(onlyBefore.counts()).isEqualTo(new ScopeCounts(3, 4));
		assertThat(neither.posts()).hasSize(5);
		assertThat(neither.counts()).isEqualTo(new ScopeCounts(4, 5));
	}

	/**
	 * The feed and the catalogue read the facts alone: an assessed post with an {@code ok} assessment but without its
	 * facts (an older instance assessed it during a deploy) is in no scope of the feed, with a target condition or
	 * without, with a search too — each of its four texts —, and neither in the period's counts nor among the targets of
	 * the catalogue.
	 */
	@Test
	void anAssessedPostWithoutFactsIsNeitherInTheFeedNorInTheCatalogue() {
		Instant at = Instant.parse("2026-10-06T10:00:00Z");
		UUID withFacts = stage(post(ItemType.POST, "80221", "2026-10-01T08:00:00Z"), PostStage.ASSESSED, 0);
		UUID withoutFacts = stage(post(ItemType.POST, "80222", "2026-10-01T09:00:00Z"), PostStage.ASSESSED, 0);
		List.of(withFacts, withoutFacts).forEach(post -> assess(post, ok(at)));
		PostSeeds.clearFacts(jdbc, withoutFacts);
		Instant from = Instant.parse("2026-10-01T00:00:00Z");
		Instant until = Instant.parse("2026-10-02T00:00:00Z");

		// Both posts' text is "treść".
		List<PostFilter> searches = List.of(search(null, "treść"), search(null, "tr"),
				targetSearch(TargetKind.COMPANY, null, "treść"), targetSearch(TargetKind.COMPANY, Direction.BULLISH, "treść"));
		assertThat(searches).extracting(PostFilter::searchesByWordFirst).containsExactly(false, false, true, false);
		for (PostFilter filter : Stream.concat(Stream.of(new PostFilter(null, null, null, null, null, null, null),
				new PostFilter("xtb", null, null, null, null, null, null),
				new PostFilter(null, null, Direction.BULLISH, from, until, null, null)), searches.stream()).toList()) {
			for (PostScope scope : PostScope.values()) {
				FeedPage page = posts.findAssessedPage(filter, scope, PostOrder.NEWEST, 0, 10);
				assertThat(page.posts()).as("%s %s", filter, scope).extracting(Post::getId).containsExactly(withFacts);
				assertThat(page.counts()).as("%s %s", filter, scope).isEqualTo(new ScopeCounts(1, 1));
			}
		}
		assertThat(posts.countPublishedIn(from, until)).isEqualTo(new ScopeCounts(1, 1));
		try (Stream<TargetStance> targets = posts.findTargetStances(from, until)) {
			assertThat(targets.map(TargetStance::postId).distinct()).containsExactly(withFacts);
		}
	}

	/**
	 * FR-036: each of the four texts of a search ({@link PostRepository#SEARCH_FEED_INDEXED},
	 * {@link PostRepository#SEARCH_FEED_SCANNED}, and with a target condition {@link PostRepository#SEARCH_TARGET_FEED}
	 * from the targets and {@link PostRepository#SEARCH_TARGET_FEED_INDEXED} from the word, by the kind alone and by the
	 * direction alone) gives the page newest first, equal times by the greatest id, and both counts as counted here in
	 * Java over the same posts — a post with a target that meets every condition of the filter itself, each post once
	 * however many of its targets do —; and each text oldest first (S-54, the same names {@code _OLDEST}) the page
	 * oldest first, equal times by the smallest id, with the same counts.
	 */
	@Test
	void eachSearchTextGivesThePageAndTheCountsOfThePostsWithEveryWord() {
		// validOutput(): the company XTB with a bullish stance and the company CDR without one.
		AssessmentOutputV2 valid = ContractFixtures.validOutput();
		List<Searched> seeded = List.of(searched("80601", "2026-10-01T08:00:00Z", valid, "Żabka", "rośnie"),
				searched("80602", "2026-10-01T09:00:00Z", valid, null, "ŻABKA spada, AI"),
				searched("80603", "2026-10-01T09:00:00Z", valid, null, "zabka i ai"),
				searched("80604", "2026-10-01T10:00:00Z", null, null, "Żabka AI"),
				searched("80605", "2026-10-01T11:00:00Z", valid, null, "Orlen"),
				searched("80606", "2026-10-01T12:00:00Z", null, null, "orlen ai"),
				// The kind of one target and the direction of another: no target is a bullish company.
				searched("80607", "2026-10-01T13:00:00Z",
						targets(target("XTB", TargetKind.COMPANY, Direction.BEARISH),
								target("CDR", TargetKind.ASSET, Direction.BULLISH)),
						null, "Żabka kupuj, ai"),
				// No bullish target.
				searched("80608", "2026-10-01T14:00:00Z",
						targets(target("CDR", TargetKind.COMPANY, Direction.NOT_EXPRESSED)), null, "zabka stoi, AI"));
		Map<String, String> fold = searchFold();
		List<PostFilter> filters = List.of(search(null, "zabka"), search(null, "ai"), search(null, "ŻABKA ai"),
				search(null, "orlen"), search(null, "nikt"), search("xtb", "zabka"), search("xtb", "ai"),
				search("cdr", "orlen"), targetSearch(TargetKind.COMPANY, null, "zabka"),
				targetSearch(TargetKind.ASSET, null, "zabka"), targetSearch(null, Direction.BULLISH, "zabka"),
				targetSearch(null, Direction.BULLISH, "ai ŻABKA"), targetSearch(null, Direction.NOT_EXPRESSED, "orlen"),
				targetSearch(TargetKind.COMPANY, Direction.BULLISH, "zabka"), targetSearch(TargetKind.COMPANY, null, "ai"),
				targetSearch(null, Direction.BULLISH, "ai"));

		for (PostFilter filter : filters) {
			List<Searched> matching = seeded.stream()
				.filter(post -> filter.searchWords()
					.stream()
					.allMatch(word -> fold(post.text(), fold).contains(fold(word, fold))))
				.filter(post -> !filter.hasTargetCondition()
						|| post.targets().stream().anyMatch(target -> meets(filter, target)))
				.sorted(Comparator.comparing(Searched::publishedAt).thenComparing(post -> post.id().toString()))
				.toList();
			long investment = matching.stream().filter(Searched::investment).count();
			ScopeCounts expected = filter.hasTargetCondition() ? new ScopeCounts(matching.size(), matching.size())
					: new ScopeCounts(investment, matching.size());
			for (PostScope scope : PostScope.values()) {
				List<UUID> oldestFirst = matching.stream()
					.filter(post -> scope == PostScope.ALL || post.investment())
					.map(Searched::id)
					.toList();
				for (PostOrder order : PostOrder.values()) {
					List<UUID> inScope = order == PostOrder.OLDEST ? oldestFirst : oldestFirst.reversed();
					for (int page = 0; page <= inScope.size() / 2; page++) {
						FeedPage found = posts.findAssessedPage(filter, scope, order, page, 2);
						assertThat(found.counts()).as("%s %s %s page %d", filter, scope, order, page).isEqualTo(expected);
						assertThat(found.posts()).as("%s %s %s page %d", filter, scope, order, page)
							.extracting(Post::getId)
							.containsExactlyElementsOf(inScope.subList(Math.min(page * 2, inScope.size()),
									Math.min(page * 2 + 2, inScope.size())));
					}
				}
			}
		}
		// The filters above take each of the four texts.
		assertThat(search(null, "zabka").searchPattern()).isNotNull();
		assertThat(search(null, "ai").searchPattern()).isNull();
		assertThat(filters).filteredOn(PostFilter::searchesByWordFirst)
			.contains(targetSearch(TargetKind.COMPANY, null, "zabka"), targetSearch(null, Direction.BULLISH, "zabka"));
		assertThat(filters).filteredOn(PostFilter::hasTargetCondition)
			.filteredOn(filter -> !filter.searchesByWordFirst())
			.contains(search("xtb", "zabka"), targetSearch(TargetKind.COMPANY, Direction.BULLISH, "zabka"),
					targetSearch(TargetKind.COMPANY, null, "ai"));
	}

	/**
	 * A post with two targets that meet the condition is one post of the page and of the counts, from the targets
	 * ({@link PostRepository#SEARCH_TARGET_FEED}, their {@code GROUP BY}) and from the word
	 * ({@link PostRepository#SEARCH_TARGET_FEED_INDEXED}, its {@code EXISTS}).
	 */
	@Test
	void aPostWithTwoMatchingTargetsIsCountedOnceFromTheTargetsAndFromTheWord() {
		// validOutput(): two companies, XTB and CDR.
		Searched twice = searched("80701", "2026-10-01T08:00:00Z", ContractFixtures.validOutput(), null, "Żabka i AI");
		searched("80702", "2026-10-01T09:00:00Z", targets(target("PKO", TargetKind.ASSET, Direction.BULLISH)), null,
				"Żabka i AI");
		PostFilter fromTheWord = targetSearch(TargetKind.COMPANY, null, "zabka");
		PostFilter fromTheTargets = targetSearch(TargetKind.COMPANY, null, "ai");
		PostFilter fromTheTargetsByTheBound = new PostFilter(null, TargetKind.COMPANY, null,
				Instant.parse("2026-10-01T00:00:00Z"), null, "zabka", null);

		assertThat(fromTheWord.searchesByWordFirst()).isTrue();
		assertThat(fromTheTargets.searchesByWordFirst()).isFalse();
		assertThat(fromTheTargetsByTheBound.searchesByWordFirst()).isFalse();
		for (PostFilter filter : List.of(fromTheWord, fromTheTargets, fromTheTargetsByTheBound)) {
			for (PostScope scope : PostScope.values()) {
				for (PostOrder order : PostOrder.values()) {
					FeedPage found = posts.findAssessedPage(filter, scope, order, 0, 10);
					assertThat(found.posts()).as("%s %s %s", filter, scope, order)
						.extracting(Post::getId)
						.containsExactly(twice.id());
					assertThat(found.counts()).as("%s %s %s", filter, scope, order).isEqualTo(new ScopeCounts(1, 1));
				}
			}
		}
	}

	/**
	 * Each of the ten words of a search with a target condition is checked, from the targets
	 * ({@link PostRepository#SEARCH_TARGET_FEED}) and from the word ({@link PostRepository#SEARCH_TARGET_FEED_INDEXED}),
	 * in both orders: of ten posts that each lack another word, and one with all of them, only that one is found. The
	 * words are ten positional arguments of each call, so a word passed twice would leave another one out.
	 */
	@Test
	void eachOfTheTenWordsNarrowsASearchWithATargetCondition() {
		// No word is a part of another.
		List<String> words = List.of("akcje", "bilans", "cena", "dywidenda", "emisja", "fundusz", "giełda", "hossa",
				"indeks", "kurs");
		assertThat(words).hasSize(PostFilter.MAX_SEARCH_WORDS);
		AssessmentOutputV2 valid = ContractFixtures.validOutput();
		for (int missing = 0; missing < words.size(); missing++) {
			List<String> others = new ArrayList<>(words);
			others.remove(missing);
			searched("8073" + missing, "2026-10-01T08:00:00Z", valid, null, String.join(" ", others));
		}
		Searched whole = searched("80740", "2026-10-01T09:00:00Z", valid, null, String.join(" ", words));
		PostFilter fromTheWord = targetSearch(TargetKind.COMPANY, null, String.join(" ", words));
		PostFilter fromTheTargets = targetSearch(TargetKind.COMPANY, Direction.BULLISH, String.join(" ", words));

		assertThat(fromTheWord.searchesByWordFirst()).isTrue();
		assertThat(fromTheTargets.searchesByWordFirst()).isFalse();
		for (PostFilter filter : List.of(fromTheWord, fromTheTargets)) {
			for (PostOrder order : PostOrder.values()) {
				FeedPage found = posts.findAssessedPage(filter, PostScope.INVESTMENT, order, 0, 20);
				assertThat(found.posts()).as("%s %s", filter, order).extracting(Post::getId).containsExactly(whole.id());
				assertThat(found.counts()).as("%s %s", filter, order).isEqualTo(new ScopeCounts(1, 1));
			}
		}
	}

	/**
	 * From the targets ({@link PostRepository#SEARCH_TARGET_FEED}), the kind and the direction hold for the same
	 * target: the kind of one and the direction of another make no match.
	 */
	@Test
	void theKindOfOneTargetAndTheDirectionOfAnotherMakeNoMatchFromTheTargets() {
		Searched split = searched("80711", "2026-10-01T08:00:00Z",
				targets(target("XTB", TargetKind.COMPANY, Direction.BEARISH),
						target("CDR", TargetKind.ASSET, Direction.BULLISH)),
				null, "Żabka rośnie");
		Searched assetBullish = searched("80712", "2026-10-01T09:00:00Z",
				targets(target("CDR", TargetKind.ASSET, Direction.BULLISH)), null, "Żabka rośnie");
		PostFilter apart = targetSearch(TargetKind.COMPANY, Direction.BULLISH, "zabka");
		PostFilter together = targetSearch(TargetKind.ASSET, Direction.BULLISH, "zabka");

		assertThat(apart.searchesByWordFirst()).isFalse();
		assertThat(together.searchesByWordFirst()).isFalse();
		for (PostScope scope : PostScope.values()) {
			FeedPage none = posts.findAssessedPage(apart, scope, PostOrder.NEWEST, 0, 10);
			assertThat(none.posts()).as("%s", scope).isEmpty();
			assertThat(none.counts()).as("%s", scope).isEqualTo(new ScopeCounts(0, 0));
			FeedPage found = posts.findAssessedPage(together, scope, PostOrder.NEWEST, 0, 10);
			assertThat(found.posts()).as("%s", scope)
				.extracting(Post::getId)
				.containsExactly(assetBullish.id(), split.id());
			assertThat(found.counts()).as("%s", scope).isEqualTo(new ScopeCounts(2, 2));
		}
	}

	/**
	 * FR-035 with a search and a target condition, which then always starts from the targets
	 * ({@link PostRepository#SEARCH_TARGET_FEED}), with the kind and the direction and with the kind or the direction
	 * alone: the bound from is inclusive, the bound before exclusive, to the microsecond, on the page and on both
	 * counts.
	 */
	@Test
	void publicationBoundsNarrowASearchWithATargetCondition() {
		Instant from = Instant.parse("2026-10-10T22:00:00Z");
		Instant before = Instant.parse("2026-10-11T22:00:00Z");
		AssessmentOutputV2 valid = ContractFixtures.validOutput();
		searched("80721", "2026-10-10T21:59:59.999999Z", valid, null, "Żabka rośnie");
		Searched atFrom = searched("80722", "2026-10-10T22:00:00Z", valid, null, "Żabka rośnie");
		Searched lastIn = searched("80723", "2026-10-11T21:59:59.999999Z", valid, null, "Żabka rośnie");
		searched("80724", "2026-10-11T22:00:00Z", valid, null, "Żabka rośnie");

		for (PostFilter filter : List.of(
				new PostFilter(null, TargetKind.COMPANY, Direction.BULLISH, from, before, "zabka", null),
				new PostFilter(null, TargetKind.COMPANY, null, from, before, "zabka", null),
				new PostFilter(null, null, Direction.BULLISH, from, before, "zabka", null))) {
			assertThat(filter.searchesByWordFirst()).as("%s", filter).isFalse();
			for (PostScope scope : PostScope.values()) {
				FeedPage newest = posts.findAssessedPage(filter, scope, PostOrder.NEWEST, 0, 10);
				assertThat(newest.posts()).as("%s %s", filter, scope)
					.extracting(Post::getId)
					.containsExactly(lastIn.id(), atFrom.id());
				assertThat(newest.counts()).as("%s %s", filter, scope).isEqualTo(new ScopeCounts(2, 2));
				assertThat(posts.findAssessedPage(filter, scope, PostOrder.OLDEST, 0, 10).posts())
					.as("%s %s oldest", filter, scope)
					.extracting(Post::getId)
					.containsExactly(atFrom.id(), lastIn.id());
			}
		}
	}

	/** The rule of folding is one, the database's: the SPA's copy in {@code rules.json} is what it does. */
	@Test
	void searchFoldIsTheMapOfTheRulesRegistry() {
		Map<String, String> fold = searchFold();

		assertThat(jdbc.queryForObject("SELECT search_fold(?)", String.class, fold.get("from")))
			.isEqualTo(fold.get("to"));
		assertThat(jdbc.queryForObject("SELECT search_fold(?)", String.class, "Zażółć GĘŚLĄ Jaźń 50% A_b!"))
			.isEqualTo("zazolc gesla jazn 50% a_b!");
	}

	/**
	 * The fold does not lean on the database's locale: in a database of the locale C (restore-check.sh restores in
	 * C.UTF-8) lower() leaves the Polish capitals as they are, so only the map's own capitals fold them. The function
	 * is created there from the text of V18 itself, on a connection of its own (this class's tests run in a
	 * transaction, and CREATE DATABASE cannot).
	 */
	@Test
	void searchFoldFoldsThePolishCapitalsInTheLocaleC() throws Exception {
		String migration = Files.readString(Path.of("src/main/resources/db/migration/V18__post_search_text.sql"));
		Matcher function = Pattern.compile("(?s)CREATE FUNCTION search_fold.*?;").matcher(migration);
		assertThat(function.find()).isTrue();
		HikariDataSource source = (HikariDataSource) dataSource;
		String url = source.getJdbcUrl();
		String database = "fold_locale_c_" + UUID.randomUUID().toString().replace("-", "");
		String other = url.replaceFirst("/[^/?]+(?=\\?|$)", "/" + database);
		Map<String, String> fold = searchFold();
		try (Connection server = DriverManager.getConnection(url, source.getUsername(), source.getPassword());
				Statement admin = server.createStatement()) {
			admin.execute("CREATE DATABASE " + database + " TEMPLATE template0 ENCODING 'UTF8' LOCALE 'C'");
			try (Connection c = DriverManager.getConnection(other, source.getUsername(), source.getPassword());
					Statement statement = c.createStatement()) {
				statement.execute(function.group());
				try (ResultSet lowered = statement.executeQuery("SELECT lower('ĄŻ')")) {
					lowered.next();
					assertThat(lowered.getString(1)).as("lower() in the locale C").isEqualTo("ĄŻ");
				}
				try (PreparedStatement folded = c.prepareStatement("SELECT search_fold(?)")) {
					folded.setString(1, fold.get("from"));
					try (ResultSet result = folded.executeQuery()) {
						result.next();
						assertThat(result.getString(1)).isEqualTo(fold.get("to"));
					}
				}
			}
			finally {
				admin.execute("DROP DATABASE IF EXISTS " + database);
			}
		}
	}

	/**
	 * A searched post: its id, publication time, scope, the text of its title and body and its targets, which only an
	 * investment post has.
	 */
	private record Searched(UUID id, Instant publishedAt, boolean investment, String text, List<Target> targets) {
	}

	/**
	 * An assessed post with {@code title} and {@code body} and its facts ({@link #assess}): an investment post with
	 * {@code output}'s targets, or, for {@code null}, a post the prefilter hid, without targets.
	 */
	private Searched searched(String sourceItemId, String publishedAt, @Nullable AssessmentOutputV2 output,
			@Nullable String title, String body) {
		UUID id = stage(post(ItemType.POST, sourceItemId, publishedAt), PostStage.ASSESSED, 0);
		jdbc.update("UPDATE posts SET title = ?, body = ? WHERE id = ?", title, body, id);
		Instant at = Instant.parse("2026-10-06T10:00:00Z");
		assess(id, output == null ? prefiltered(at) : ok(at, output));
		return new Searched(id, Instant.parse(publishedAt), output != null, (title == null ? "" : title) + " " + body,
				output == null ? List.of() : output.targets());
	}

	/** An investment assessment with {@code targets} and no claims: the facts read only the targets. */
	private static AssessmentOutputV2 targets(Target... targets) {
		return ContractFixtures.investment(List.of(targets), List.of());
	}

	/** A target of {@code kind} anchored on {@code anchor}, with the author's stance {@code direction}. */
	private static Target target(String anchor, TargetKind kind, Direction direction) {
		return ContractFixtures.target("t-" + anchor, kind, anchor, direction,
				direction == Direction.NOT_EXPRESSED ? null : Assertiveness.UNHEDGED);
	}

	/**
	 * Whether {@code target} meets every condition of {@code filter} on one target that this class's searches use: its
	 * text contains the quote, ignoring case, and it has the kind and the direction, each only when given.
	 */
	private static boolean meets(PostFilter filter, Target target) {
		assertThat(filter.target()).as("a key is no condition of these searches").isNull();
		String quote = filter.quote();
		return (quote == null || target.anchor().quote().toLowerCase(Locale.ROOT).contains(quote.toLowerCase(Locale.ROOT)))
				&& (filter.kind() == null || target.kind() == filter.kind())
				&& (filter.direction() == null || target.stance().direction() == filter.direction());
	}

	/** A filter of {@code search} and the target text {@code quote} alone. */
	private static PostFilter search(@Nullable String quote, String search) {
		return new PostFilter(quote, null, null, null, null, search, null);
	}

	/** A filter of {@code search} and the target's {@code kind} and {@code direction}, each {@code null} for none. */
	private static PostFilter targetSearch(@Nullable TargetKind kind, @Nullable Direction direction, String search) {
		return new PostFilter(null, kind, direction, null, null, search, null);
	}

	/** {@code searchFold} of {@code rules.json}: {@code from} and {@code to}. */
	private static Map<String, String> searchFold() {
		JsonNode fold = JsonMapper.builder().build().readTree(RULES).get("searchFold");
		return Map.of("from", fold.get("from").asString(), "to", fold.get("to").asString());
	}

	/** {@code text} lower-cased, then each character of the map's {@code from} as its {@code to}. */
	private static String fold(String text, Map<String, String> map) {
		String folded = text.toLowerCase(Locale.ROOT);
		String from = map.get("from");
		String to = map.get("to");
		for (int i = 0; i < from.length(); i++) {
			folded = folded.replace(from.charAt(i), to.charAt(i));
		}
		return folded;
	}

	@Test
	void theLatestAttemptBreaksEqualTimesByTheGreatestId() {
		UUID post = post(ItemType.POST, "80301", "2026-10-01T08:00:00Z");
		Instant at = Instant.parse("2026-10-06T10:00:00Z");
		Assessment okEarlier = assess(post, ok(at.minusSeconds(60)));
		Assessment okA = assess(post, ok(at));
		Assessment okB = assess(post, ok(at));
		Assessment failedLater = assess(post, failed(at.plusSeconds(60)));
		UUID tieWinner = greater(okA.getId(), okB.getId());

		assertThat(assessments.findLatestOk(List.of(post))).extracting(Assessment::getId).containsExactly(tieWinner);
		assertThat(assessments.findLatest(List.of(post))).extracting(Assessment::getId)
			.containsExactly(failedLater.getId());
		assertThat(okEarlier.getId()).isNotIn(tieWinner, failedLater.getId());
		assertThat(assessments.findLatest(List.of())).isEmpty();
	}

	@Test
	void theLatestAttemptIsChosenPerPost() {
		UUID first = post(ItemType.POST, "80401", "2026-10-01T08:00:00Z");
		UUID second = post(ItemType.POST, "80402", "2026-10-01T08:00:00Z");
		UUID withoutOk = post(ItemType.POST, "80403", "2026-10-01T08:00:00Z");
		Instant at = Instant.parse("2026-10-06T10:00:00Z");
		assess(first, ok(at));
		assess(second, ok(at.plusSeconds(1)));
		assess(withoutOk, failed(at));

		assertThat(assessments.findLatestOk(List.of(first, second, withoutOk))).extracting(Assessment::getPostId)
			.containsExactlyInAnyOrder(first, second);
	}

	@Test
	void textsWithNulAreStoredWithoutIt() {
		// PostgreSQL rejects U+0000 in TEXT and jsonb; the entities keep it out (text/Nul).
		Post saved = posts.save(new Post(Source.WYKOP, ItemType.POST, "80501", "gi\u0000elda",
				Instant.parse("2026-10-01T08:00:00Z"), "tytuł\u0000", "treść\u0000wpisu", "autor\u0000", null, null,
				List.of("gi\u0000elda"),
				rawPayloads.store(Source.WYKOP, "{\"id\":80501}".getBytes(StandardCharsets.UTF_8)), runId));
		AssessmentResult failed = new AssessmentResult(AssessmentResult.Status.FAILED, null, FailureClass.SCHEMA_VIOLATION,
				List.of(new Violation(FailureClass.SCHEMA_VIOLATION, "schema:type", "$", "bad \u0000 value")),
				new Provenance(Provenance.Source.MODEL, Provider.GEMINI, "gemini-3.1-flash-lite", null, ServiceTier.DEFAULT,
						false, null, null, "p1", "V2", Instant.parse("2026-10-06T10:00:00Z"), null, null, null, 1_000, 1),
				"{\"x\":\"\u0000\"}");
		Assessment assessment = assess(saved.getId(), failed);
		entityManager.clear();

		Post loaded = posts.findById(saved.getId()).orElseThrow();
		assertThat(loaded.getTitle()).isEqualTo("tytuł");
		assertThat(loaded.getBody()).isEqualTo("treśćwpisu");
		assertThat(loaded.getTags()).containsExactly("gielda");
		assertThat(loaded.getChannel()).isEqualTo("gielda");
		Assessment loadedAssessment = assessments.findById(assessment.getId()).orElseThrow();
		assertThat(loadedAssessment.getRawText()).isEqualTo("{\"x\":\"\uFFFD\"}");
		assertThat(loadedAssessment.getViolations()).singleElement()
			.satisfies(violation -> assertThat(violation.message()).isEqualTo("bad \uFFFD value"));
	}

	/**
	 * The greater of two ids in Postgres' order (unsigned bytes = their hex text), not
	 * {@link UUID#compareTo}, which compares signed longs.
	 */
	private static UUID greater(UUID a, UUID b) {
		return a.toString().compareTo(b.toString()) > 0 ? a : b;
	}

	/** A filter of publication bounds alone. */
	private static PostFilter bounds(@Nullable Instant publishedFrom, @Nullable Instant publishedBefore) {
		return new PostFilter(null, null, null, publishedFrom, publishedBefore, null, null);
	}

	private UUID post(ItemType itemType, String sourceItemId, String publishedAt) {
		Post post = posts.save(new Post(Source.WYKOP, itemType, sourceItemId, "gielda", Instant.parse(publishedAt),
				null, "treść", null, null, null, List.of("gielda"),
				rawPayloads.store(Source.WYKOP, ("{\"id\":" + sourceItemId + "}").getBytes(StandardCharsets.UTF_8)),
				runId));
		return post.getId();
	}

	/** Puts a post in {@code stage} as the pipeline's conditional updates would. */
	private UUID stage(UUID post, PostStage stage, int attempts) {
		entityManager.flush();
		jdbc.update("UPDATE posts SET stage = ?, assessment_attempts = ? WHERE id = ?", stage.value(), attempts, post);
		entityManager.clear();
		return post;
	}

	/** Gives a post {@code count} technical failures in a row, as the pipeline's conditional updates would. */
	private UUID technicalFailures(UUID post, int count) {
		entityManager.flush();
		jdbc.update("UPDATE posts SET technical_failures = ?, last_technical_error = 'IllegalStateException: x'"
				+ " WHERE id = ?", count, post);
		entityManager.clear();
		return post;
	}

	/** A post's stage, attempts and technical failures, read from the table. */
	private Map<String, Object> technical(UUID post) {
		return jdbc.queryForMap("SELECT stage, assessment_attempts, technical_failures, last_technical_error"
				+ " FROM posts WHERE id = ?", post);
	}

	/** A post's stage, attempts and owner, read from the table. */
	private Map<String, Object> owner(UUID post) {
		return jdbc.queryForMap("SELECT stage, assessment_attempts, assessing_run_id FROM posts WHERE id = ?", post);
	}

	/** Makes {@code run} the running run (at most one runs: any other is interrupted, rolled back with the test). */
	private void running(UUID run) {
		entityManager.flush();
		jdbc.update("UPDATE pipeline_runs SET status = 'interrupted', finished_at = now() WHERE status = 'running'");
		jdbc.update("UPDATE pipeline_runs SET status = 'running', started_at = now() WHERE id = ?", run);
	}

	private void assessing(UUID post) {
		assessing(post, runId);
	}

	/** Puts a post in assessment by {@code run}, keeping its attempts, as {@link PostTransitions#claim} would. */
	private UUID assessing(UUID post, UUID run) {
		entityManager.flush();
		jdbc.update("UPDATE posts SET stage = 'assessing', assessing_run_id = ? WHERE id = ?", run, post);
		entityManager.clear();
		return post;
	}

	/** Stores an attempt of {@code post}; an {@code ok} one writes the post's facts anew, as {@link PostSeeds} does. */
	private Assessment assess(UUID post, AssessmentResult result) {
		Assessment saved = assessments.save(new Assessment(post, runId, ContractFixtures.validInput(), result));
		entityManager.flush();
		if (result.status() == AssessmentResult.Status.OK) {
			PostSeeds.refreshFacts(jdbc, assessments, post);
		}
		return saved;
	}

	/** A model's {@code ok} answer at {@code at}: an investment post with targets. */
	private static AssessmentResult ok(Instant at) {
		return ok(at, ContractFixtures.validOutput());
	}

	/** A model's {@code ok} answer at {@code at} with {@code output}. */
	private static AssessmentResult ok(Instant at, AssessmentOutputV2 output) {
		return new AssessmentResult(AssessmentResult.Status.OK, output, null, List.of(), modelProvenance(at), "{}");
	}

	/** The no-content prefilter's {@code ok} decision at {@code at}, without a model call. */
	private static AssessmentResult prefiltered(Instant at) {
		return new AssessmentResult(AssessmentResult.Status.OK, Prefilter.noContentOutput(), null, List.of(),
				Provenance.prefilter("V2", at), null);
	}

	private static AssessmentResult failed(Instant at) {
		return new AssessmentResult(AssessmentResult.Status.FAILED, null, FailureClass.SCHEMA_VIOLATION,
				List.of(new Violation(FailureClass.SCHEMA_VIOLATION, "schema:type", "$", "bad")),
				modelProvenance(at), "{}");
	}

	private static Provenance modelProvenance(Instant at) {
		return new Provenance(Provenance.Source.MODEL, Provider.GEMINI, "gemini-3.1-flash-lite", null,
				ServiceTier.DEFAULT, false, null, null, "p1", "V2", at, null, null, null, 1_000, 1);
	}

}
