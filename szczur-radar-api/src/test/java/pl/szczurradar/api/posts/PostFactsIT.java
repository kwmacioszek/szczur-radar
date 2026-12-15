package pl.szczurradar.api.posts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pl.szczurradar.api.agents.assessor.ContractFixtures.target;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import pl.szczurradar.api.TestcontainersConfiguration;
import pl.szczurradar.api.agents.assessor.AssessmentResult;
import pl.szczurradar.api.agents.assessor.ContractFixtures;
import pl.szczurradar.api.agents.assessor.Prefilter;
import pl.szczurradar.api.agents.assessor.Provenance;
import pl.szczurradar.api.agents.assessor.contract.Assertiveness;
import pl.szczurradar.api.agents.assessor.contract.AssessmentOutputV2;
import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.Relevance;
import pl.szczurradar.api.agents.assessor.contract.Target;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.agents.assessor.validation.FailureClass;
import pl.szczurradar.api.agents.assessor.validation.Violation;
import pl.szczurradar.api.cli.MigrateCommand;
import pl.szczurradar.api.llm.Provider;
import pl.szczurradar.api.llm.ServiceTier;
import pl.szczurradar.api.pipeline.run.PipelineRun;
import pl.szczurradar.api.pipeline.run.PipelineRunRepository;
import pl.szczurradar.api.pipeline.run.RunStatus;
import pl.szczurradar.api.pipeline.state.PostTransitions;
import pl.szczurradar.api.raw.RawPayloadStore;
import pl.szczurradar.api.user.Role;
import pl.szczurradar.api.user.User;
import pl.szczurradar.api.user.UserRepository;

/**
 * {@link PostFacts} on Postgres: the scope rule and the targets of the facts, written once, never overwritten, whole
 * or not at all; {@link PostFacts#projectMissing} from the latest {@code ok} assessment, each post on its own, so a
 * post whose facts the table refuses is reported and the posts after it get theirs; and
 * {@code PostTransitions.record} writing them in the assessment's own transaction, so a post whose facts cannot be
 * written keeps neither the assessment nor its new stage. Not rolled back (a failed statement would abort a test's
 * transaction): each test starts from empty posts and runs.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = MigrateCommand.ENABLE_FLYWAY)
@Import(TestcontainersConfiguration.class)
class PostFactsIT {

	private static final String PUBLISHED_AT = "2026-10-11T08:00:00Z";

	@Autowired
	PostFacts facts;

	@Autowired
	PostTransitions transitions;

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
	JdbcTemplate jdbc;

	@Autowired
	EntityManager entityManager;

	private PostSeeds seeds;

	private UUID admin;

	/** A finished run, the run of the attempts stored here. */
	private UUID run;

	@BeforeEach
	void startFromEmptyPostsAndRuns() {
		jdbc.execute("TRUNCATE notifications, pipeline_run_steps, pipeline_run_sources, post_targets, assessments,"
				+ " posts, raw_payloads, pipeline_runs");
		seeds = new PostSeeds(posts, assessments, rawPayloads, runs, users, jdbc, entityManager);
		admin = users.save(new User("post-facts-" + UUID.randomUUID() + "@example.com", null, Role.ADMIN)).getId();
		run = runs.saveAndFlush(PipelineRun.retry(admin, null)).getId();
		jdbc.update("UPDATE pipeline_runs SET status = ?, finished_at = now() WHERE id = ?",
				RunStatus.SUCCEEDED.value(), run);
	}

	@Test
	void aModelsAssessmentWithTargetsMakesAnInvestmentPostWithItsTargets() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		Instant updatedAt = updatedAt(post);
		Assessment ok = attempt(post, model("2026-10-12T08:00:00Z"), ContractFixtures.validOutput());

		assertThat(facts.project(post, ok.getId())).isTrue();

		assertThat(investment(post)).isTrue();
		// validOutput()'s targets in their order, each with the post's published_at.
		assertThat(targets(post)).containsExactly(
				new TargetRow(1, Instant.parse(PUBLISHED_AT), "XTB", "xtb", "company", "bullish"),
				new TargetRow(2, Instant.parse(PUBLISHED_AT), "CDR", "cdr", "company", "not_expressed"));
		assertThat(updatedAt(post)).as("the facts leave updated_at").isEqualTo(updatedAt);
	}

	@Test
	void aPostOutsideTheInvestmentScopeHasFactsButNoTargets() {
		UUID prefiltered = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		UUID prefilteredWithTargets = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		UUID irrelevant = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		UUID irrelevantWithTargets = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);

		assertThat(facts.project(prefiltered,
				attempt(prefiltered, prefilter("2026-10-12T08:00:00Z"), Prefilter.noContentOutput()).getId())).isTrue();
		// The prefilter's decision is never an investment post, whatever its output holds.
		assertThat(facts.project(prefilteredWithTargets, attempt(prefilteredWithTargets,
				prefilter("2026-10-12T08:00:00Z"), ContractFixtures.validOutput()).getId())).isTrue();
		assertThat(facts.project(irrelevant, attempt(irrelevant, model("2026-10-12T08:00:00Z"),
				output(Relevance.NOT_INVESTMENT_RELATED, List.of())).getId())).isTrue();
		// D15 forbids it; built by hand, its targets are still not written.
		assertThat(facts.project(irrelevantWithTargets, attempt(irrelevantWithTargets, model("2026-10-12T08:00:00Z"),
				output(Relevance.NOT_INVESTMENT_RELATED, ContractFixtures.validOutput().targets())).getId()))
			.isTrue();

		for (UUID post : List.of(prefiltered, prefilteredWithTargets, irrelevant, irrelevantWithTargets)) {
			assertThat(investment(post)).as(post.toString()).isFalse();
			assertThat(targets(post)).as(post.toString()).isEmpty();
		}
	}

	@Test
	void aModelsUnclearRelevanceStaysInTheInvestmentScope() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		Assessment ok = attempt(post, model("2026-10-12T08:00:00Z"), output(Relevance.UNCLEAR,
				List.of(target("t1", TargetKind.MACRO_TOPIC, "stopy", Direction.BEARISH, Assertiveness.HEDGED))));

		assertThat(facts.project(post, ok.getId())).isTrue();

		assertThat(investment(post)).isTrue();
		assertThat(targets(post))
			.containsExactly(new TargetRow(1, Instant.parse(PUBLISHED_AT), "stopy", "stopy", "macro_topic", "bearish"));
	}

	@Test
	void onlyAnAssessedPostsOwnOkAssessmentGivesItFacts() {
		UUID stored = seeds.post(PostStage.STORED, 0, PUBLISHED_AT);
		UUID failed = seeds.post(PostStage.FAILED, 1, PUBLISHED_AT);
		UUID assessed = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		UUID other = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		Assessment storedsOk = attempt(stored, model("2026-10-12T08:00:00Z"), ContractFixtures.validOutput());
		Assessment failedsOk = attempt(failed, model("2026-10-12T08:00:00Z"), ContractFixtures.validOutput());
		Assessment otherOk = attempt(other, model("2026-10-12T08:00:00Z"), ContractFixtures.validOutput());
		Assessment assessedsFailure = failedAttempt(assessed, "2026-10-12T09:00:00Z");

		assertThat(facts.project(stored, storedsOk.getId())).isFalse();
		assertThat(facts.project(failed, failedsOk.getId())).isFalse();
		assertThat(facts.project(assessed, assessedsFailure.getId())).as("a failed attempt").isFalse();
		assertThat(facts.project(assessed, otherOk.getId())).as("another post's attempt").isFalse();
		assertThat(facts.project(assessed, UUID.randomUUID())).as("no such attempt").isFalse();

		for (UUID post : List.of(stored, failed, assessed)) {
			assertThat(investment(post)).as(post.toString()).isNull();
			assertThat(targets(post)).as(post.toString()).isEmpty();
		}
	}

	@Test
	void factsAreWrittenOnceAndNeverOverwritten() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		Assessment first = attempt(post, model("2026-10-12T08:00:00Z"), ContractFixtures.validOutput());
		assertThat(facts.project(post, first.getId())).isTrue();
		List<TargetRow> written = targets(post);
		Assessment newer = attempt(post, prefilter("2026-10-12T09:00:00Z"), Prefilter.noContentOutput());

		assertThat(facts.project(post, first.getId())).as("the same attempt again").isFalse();
		assertThat(facts.project(post, newer.getId())).as("a newer attempt").isFalse();

		assertThat(investment(post)).isTrue();
		assertThat(targets(post)).isEqualTo(written).hasSize(2);
	}

	@Test
	void aTargetTheTableRefusesLeavesNoFactOfThePost() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		Assessment ok = attempt(post, model("2026-10-12T08:00:00Z"), ContractFixtures.validOutput());
		// A kind outside the contract, as an assessment stored before a contract change could hold.
		jdbc.update("UPDATE assessments SET output = jsonb_set(output, '{targets,1,kind}', '\"person\"') WHERE id = ?",
				ok.getId());

		assertThatThrownBy(() -> facts.project(post, ok.getId())).isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("ck_post_targets_kind");

		// One statement: neither the flag nor the first, valid target stays.
		assertThat(investment(post)).isNull();
		assertThat(targets(post)).isEmpty();
	}

	@Test
	void theLowerCaseQuoteLowersPolishLetters() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		Assessment ok = attempt(post, model("2026-10-12T08:00:00Z"), ContractFixtures.investment(
				List.of(target("t1", TargetKind.ASSET, "ŻÓŁĆ Ęą ŃŚŹ", Direction.NEUTRAL, Assertiveness.UNHEDGED)),
				List.of()));

		assertThat(facts.project(post, ok.getId())).isTrue();

		assertThat(targets(post)).containsExactly(
				new TargetRow(1, Instant.parse(PUBLISHED_AT), "ŻÓŁĆ Ęą ŃŚŹ", "żółć ęą ńśź", "asset", "neutral"));
	}

	/**
	 * Each target written gets its key ({@code post_targets.target_key}, V19) with no change of the writing: the
	 * anchor normalized as {@code text/AnchorText} does, Polish capitals and white space of contract-v2.md §10
	 * included; an anchor of {@code #} alone has the empty key.
	 */
	@Test
	void eachTargetWrittenHasItsKey() {
		UUID post = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		Assessment ok = attempt(post, model("2026-10-12T08:00:00Z"), ContractFixtures.investment(List.of(
				target("t1", TargetKind.COMPANY, "#Orlen", Direction.BULLISH, Assertiveness.UNHEDGED),
				target("t2", TargetKind.COMPANY, "\u00a0# #PKN\u2003 ORLEN ", Direction.BEARISH,
						Assertiveness.UNHEDGED),
				target("t3", TargetKind.ASSET, "ŻÓŁĆ", Direction.NEUTRAL, Assertiveness.HEDGED),
				target("t4", TargetKind.OTHER, "#", Direction.UNCLEAR, Assertiveness.UNHEDGED)), List.of()));

		assertThat(facts.project(post, ok.getId())).isTrue();

		assertThat(jdbc.queryForList("SELECT target_key FROM post_targets WHERE post_id = ? ORDER BY ordinal",
				String.class, post)).containsExactly("orlen", "pkn orlen", "żółć", "");
	}

	@Test
	void theMissingFactsComeFromTheNewestOkAssessmentAndAPostWithoutOneIsLeft() {
		UUID twoOk = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		attempt(twoOk, prefilter("2026-10-12T08:00:00Z"), Prefilter.noContentOutput());
		attempt(twoOk, model("2026-10-12T09:00:00Z"), ContractFixtures.validOutput());
		failedAttempt(twoOk, "2026-10-12T10:00:00Z");
		UUID newestPrefiltered = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		attempt(newestPrefiltered, model("2026-10-12T08:00:00Z"), ContractFixtures.validOutput());
		attempt(newestPrefiltered, prefilter("2026-10-12T09:00:00Z"), Prefilter.noContentOutput());
		UUID withoutOk = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		failedAttempt(withoutOk, "2026-10-12T08:00:00Z");
		UUID stored = seeds.post(PostStage.STORED, 0, PUBLISHED_AT);
		attempt(stored, model("2026-10-12T08:00:00Z"), ContractFixtures.validOutput());
		UUID withFacts = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		facts.project(withFacts, attempt(withFacts, model("2026-10-12T08:00:00Z"),
				ContractFixtures.validOutput()).getId());

		assertThat(facts.projectMissing()).isEqualTo(new PostFacts.Missing(2, List.of()));

		assertThat(investment(twoOk)).isTrue();
		assertThat(targets(twoOk)).extracting(TargetRow::quote).containsExactly("XTB", "CDR");
		assertThat(investment(newestPrefiltered)).isFalse();
		assertThat(targets(newestPrefiltered)).isEmpty();
		assertThat(investment(withoutOk)).isNull();
		assertThat(investment(stored)).isNull();
		assertThat(targets(withFacts)).hasSize(2);
		assertThat(facts.projectMissing()).as("nothing is missing any more")
			.isEqualTo(new PostFacts.Missing(0, List.of()));
	}

	@Test
	void aPostWhoseFactsTheTableRefusesIsReportedAndThePostsAfterItGetTheirs() {
		UUID one = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		Assessment oneOk = attempt(one, model("2026-10-12T08:00:00Z"), ContractFixtures.validOutput());
		UUID other = seeds.post(PostStage.ASSESSED, 0, PUBLISHED_AT);
		Assessment otherOk = attempt(other, model("2026-10-12T08:00:00Z"), ContractFixtures.validOutput());
		// The posts are tried in the order of their ids: the refused one goes first, so a refusal that stopped
		// the writing (or aborted a transaction around it) would leave the other without facts. Postgres orders
		// uuid by unsigned bytes, which is the order of the lower-case text; UUID.compareTo compares signed longs.
		boolean oneFirst = one.toString().compareTo(other.toString()) < 0;
		UUID refused = oneFirst ? one : other;
		UUID written = oneFirst ? other : one;
		jdbc.update("UPDATE assessments SET output = jsonb_set(output, '{targets,1,kind}', '\"person\"') WHERE id = ?",
				(oneFirst ? oneOk : otherOk).getId());

		PostFacts.Missing missing = facts.projectMissing();

		assertThat(missing.written()).isOne();
		assertThat(missing.refused()).singleElement().satisfies(refusal -> {
			assertThat(refusal.postId()).isEqualTo(refused);
			assertThat(refusal.cause()).hasMessageContaining("ck_post_targets_kind");
		});
		assertThat(investment(refused)).isNull();
		assertThat(targets(refused)).isEmpty();
		assertThat(investment(written)).isTrue();
		assertThat(targets(written)).hasSize(2);
	}

	@Test
	void recordWritesTheFactsOfAnOkAssessmentWithIt() {
		UUID post = seeds.post(PostStage.STORED, 0, PUBLISHED_AT);
		UUID running = runningRun();
		assertThat(transitions.claim(post, running)).contains(0);

		assertThat(transitions.record(post, running, 0, new Assessment(post, running, ContractFixtures.validInput(),
				result(model("2026-10-12T08:00:00Z"), ContractFixtures.validOutput())))).isTrue();

		assertThat(stage(post)).containsEntry("stage", PostStage.ASSESSED.value());
		assertThat(investment(post)).isTrue();
		assertThat(targets(post)).hasSize(2);
		assertThat(attempts(post)).isOne();
	}

	@Test
	void factsThatCannotBeWrittenLeaveNeitherTheAssessmentNorTheStageChange() {
		UUID post = seeds.post(PostStage.STORED, 0, PUBLISHED_AT);
		UUID running = runningRun();
		assertThat(transitions.claim(post, running)).contains(0);
		// The facts' first target cannot be inserted: its key is taken.
		jdbc.update("INSERT INTO post_targets (post_id, ordinal, published_at, quote, kind, direction)"
				+ " VALUES (?, 1, now(), 'XTB', ?, ?)", post, TargetKind.COMPANY.value(), Direction.BULLISH.value());
		Assessment assessment = new Assessment(post, running, ContractFixtures.validInput(),
				result(model("2026-10-12T08:00:00Z"), ContractFixtures.validOutput()));

		assertThatThrownBy(() -> transitions.record(post, running, 0, assessment))
			.isInstanceOf(DataIntegrityViolationException.class);

		assertThat(attempts(post)).as("the assessment rolled back with the facts").isZero();
		assertThat(stage(post)).containsEntry("stage", PostStage.ASSESSING.value())
			.containsEntry("assessing_run_id", running)
			.containsEntry("assessment_attempts", 0)
			.containsEntry("investment", null);
	}

	/** An attempt of {@code post} stored without its facts, as an older instance or a test's SQL leaves it. */
	private Assessment attempt(UUID post, Provenance provenance, AssessmentOutputV2 output) {
		return assessments.saveAndFlush(new Assessment(post, run, ContractFixtures.validInput(),
				result(provenance, output)));
	}

	private Assessment failedAttempt(UUID post, String assessedAt) {
		return assessments.saveAndFlush(new Assessment(post, run, ContractFixtures.validInput(),
				new AssessmentResult(AssessmentResult.Status.FAILED, null, FailureClass.SCHEMA_VIOLATION,
						List.of(new Violation(FailureClass.SCHEMA_VIOLATION, "schema:type", "$", "bad")),
						model(assessedAt), "{}")));
	}

	private static AssessmentResult result(Provenance provenance, AssessmentOutputV2 output) {
		return new AssessmentResult(AssessmentResult.Status.OK, output, null, List.of(), provenance,
				provenance.source() == Provenance.Source.MODEL ? "{}" : null);
	}

	private static AssessmentOutputV2 output(Relevance relevance, List<Target> targets) {
		return new AssessmentOutputV2(relevance, List.of(), targets, List.of(), List.of());
	}

	private static Provenance model(String assessedAt) {
		return new Provenance(Provenance.Source.MODEL, Provider.GEMINI, "gemini-3.1-flash-lite", null,
				ServiceTier.DEFAULT, false, null, null, "p1", "V2", Instant.parse(assessedAt), null, null, null, 1_000,
				1);
	}

	private static Provenance prefilter(String assessedAt) {
		return Provenance.prefilter("V2", Instant.parse(assessedAt));
	}

	/** The running run (at most one runs: any other is interrupted). */
	private UUID runningRun() {
		jdbc.update("UPDATE pipeline_runs SET status = ?, finished_at = now() WHERE status = ?",
				RunStatus.INTERRUPTED.value(), RunStatus.RUNNING.value());
		UUID running = runs.saveAndFlush(PipelineRun.retry(admin, null)).getId();
		jdbc.update("UPDATE pipeline_runs SET status = ?, started_at = now() WHERE id = ?", RunStatus.RUNNING.value(),
				running);
		return running;
	}

	private @Nullable Boolean investment(UUID post) {
		return jdbc.queryForObject("SELECT investment FROM posts WHERE id = ?", Boolean.class, post);
	}

	private List<TargetRow> targets(UUID post) {
		return jdbc.query("SELECT ordinal, published_at, quote, quote_lower, kind, direction FROM post_targets"
				+ " WHERE post_id = ? ORDER BY ordinal", (row, i) -> new TargetRow(row.getInt("ordinal"),
						row.getTimestamp("published_at").toInstant(), row.getString("quote"),
						row.getString("quote_lower"), row.getString("kind"), row.getString("direction")), post);
	}

	private Map<String, Object> stage(UUID post) {
		return jdbc.queryForMap("SELECT stage, assessing_run_id, assessment_attempts, investment FROM posts"
				+ " WHERE id = ?", post);
	}

	private int attempts(UUID post) {
		return jdbc.queryForObject("SELECT count(*) FROM assessments WHERE post_id = ?", Integer.class, post);
	}

	private Instant updatedAt(UUID post) {
		return jdbc.queryForObject("SELECT updated_at FROM posts WHERE id = ?", Timestamp.class, post).toInstant();
	}

	/** A row of {@code post_targets} but its post. */
	private record TargetRow(int ordinal, Instant publishedAt, String quote, String quoteLower, String kind,
			String direction) {
	}

}
