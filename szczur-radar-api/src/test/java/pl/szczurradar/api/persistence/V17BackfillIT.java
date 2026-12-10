package pl.szczurradar.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pl.szczurradar.api.agents.assessor.ContractFixtures.target;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import pl.szczurradar.api.TestcontainersConfiguration;
import pl.szczurradar.api.agents.assessor.ContractFixtures;
import pl.szczurradar.api.agents.assessor.Prefilter;
import pl.szczurradar.api.agents.assessor.contract.Assertiveness;
import pl.szczurradar.api.agents.assessor.contract.AssessmentOutputV2;
import pl.szczurradar.api.agents.assessor.contract.ContractJson;
import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.Relevance;
import pl.szczurradar.api.agents.assessor.contract.Target;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.posts.PostFacts;

/**
 * {@code V17__post_facts.sql} gives every assessed post with an {@code ok} assessment the facts of its latest one,
 * and {@link PostFacts} gives the same posts the same facts: the database is emptied and migrated to V16 (this
 * context leaves Flyway off, as the server does), posts of every shape from before V17 are inserted with SQL, every
 * migration is applied and the facts are read; then the facts are cleared, {@link PostFacts#projectMissing} writes
 * them again, and both are equal. The migration keeps its own copy of the scope rule and the target's shape, so a
 * change of either side alone is red here. {@link pl.szczurradar.api.MigrationsIT} cannot show this: it migrates
 * everything when its context starts.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(TestcontainersConfiguration.class)
class V17BackfillIT {

	/** The greater of two ids: with equal {@code assessed_at}, its assessment is the latest. */
	private static final String GREATER_ID = "ffffffff-0000-0000-0000-000000000000";

	private static final String LESSER_ID = "00000000-0000-0000-0000-000000000001";

	@Autowired
	DataSource dataSource;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	PostFacts facts;

	private UUID run;

	@Test
	void everyAssessedPostGetsTheFactsOfItsLatestOkAssessmentAsPostFactsWritesThem() {
		Flyway.configure().dataSource(dataSource).cleanDisabled(false).load().clean();
		Flyway.configure().dataSource(dataSource).target("16").load().migrate();
		UUID admin = jdbc.queryForObject("INSERT INTO users (email, role) VALUES ('facts-backfill@example.com',"
				+ " 'admin') RETURNING id", UUID.class);
		run = jdbc.queryForObject("INSERT INTO pipeline_runs (kind, status, requested_by) VALUES ('retry',"
				+ " 'succeeded', ?) RETURNING id", UUID.class, admin);

		UUID model = post("assessed", 0, "2026-10-01T08:00:00Z");
		ok(model, "model", ContractFixtures.validOutput(), "2026-10-02T08:00:00Z");
		UUID prefiltered = post("assessed", 0, "2026-10-01T09:00:00Z");
		ok(prefiltered, "prefilter", Prefilter.noContentOutput(), "2026-10-02T08:00:00Z");
		// The prefilter's decision is never an investment post, whatever its output holds.
		UUID prefilteredWithTargets = post("assessed", 0, "2026-10-01T10:00:00Z");
		ok(prefilteredWithTargets, "prefilter", ContractFixtures.validOutput(), "2026-10-02T08:00:00Z");
		UUID irrelevant = post("assessed", 0, "2026-10-01T11:00:00Z");
		ok(irrelevant, "model", output(Relevance.NOT_INVESTMENT_RELATED, List.of()), "2026-10-02T08:00:00Z");
		// D15 forbids it; stored anyway, its targets are not written.
		UUID irrelevantWithTargets = post("assessed", 0, "2026-10-01T12:00:00Z");
		ok(irrelevantWithTargets, "model",
				output(Relevance.NOT_INVESTMENT_RELATED, ContractFixtures.validOutput().targets()),
				"2026-10-02T08:00:00Z");
		// A model's unclear relevance stays in the investment scope.
		UUID unclear = post("assessed", 0, "2026-10-01T13:00:00Z");
		ok(unclear, "model", output(Relevance.UNCLEAR,
				List.of(target("t1", TargetKind.MACRO_TOPIC, "stopy", Direction.BEARISH, Assertiveness.HEDGED))),
				"2026-10-02T08:00:00Z");
		// Two ok attempts and a later failed one: the newer ok decides.
		UUID twoOk = post("assessed", 0, "2026-10-01T14:00:00Z");
		ok(twoOk, "prefilter", Prefilter.noContentOutput(), "2026-10-02T08:00:00Z");
		ok(twoOk, "model", ContractFixtures.validOutput(), "2026-10-02T09:00:00Z");
		failed(twoOk, "2026-10-02T10:00:00Z");
		UUID newestPrefiltered = post("assessed", 0, "2026-10-01T15:00:00Z");
		ok(newestPrefiltered, "model", ContractFixtures.validOutput(), "2026-10-02T08:00:00Z");
		ok(newestPrefiltered, "prefilter", Prefilter.noContentOutput(), "2026-10-02T09:00:00Z");
		// Two ok attempts at the same instant: the greater id decides.
		UUID tie = post("assessed", 0, "2026-10-01T16:00:00Z");
		ok(tie, "model", ContractFixtures.validOutput(), "2026-10-02T08:00:00Z", LESSER_ID);
		ok(tie, "prefilter", Prefilter.noContentOutput(), "2026-10-02T08:00:00Z", GREATER_ID);
		// Characters a pattern would read: the quote keeps them, its lower-case copy too.
		UUID polish = post("assessed", 0, "2026-10-01T17:00:00Z");
		ok(polish, "model", ContractFixtures.investment(List.of(target("t1", TargetKind.ASSET, "ŻÓŁĆ 100% _x_ !",
				Direction.NEUTRAL, Assertiveness.UNHEDGED)), List.of()), "2026-10-02T08:00:00Z");
		// Not assessed (a stage of its own), or assessed without an ok attempt: no facts.
		UUID failedStage = post("failed", 1, "2026-10-01T18:00:00Z");
		ok(failedStage, "model", ContractFixtures.validOutput(), "2026-10-02T08:00:00Z");
		failed(failedStage, "2026-10-02T09:00:00Z");
		UUID withoutOk = post("assessed", 0, "2026-10-01T19:00:00Z");
		failed(withoutOk, "2026-10-02T08:00:00Z");
		UUID stored = post("stored", 0, "2026-10-01T20:00:00Z");

		Flyway.configure().dataSource(dataSource).load().migrate();

		assertThat(investment(model)).isTrue();
		assertThat(targets(model)).containsExactly(
				"1|2026-10-01 08:00:00+00|XTB|xtb|company|bullish",
				"2|2026-10-01 08:00:00+00|CDR|cdr|company|not_expressed");
		for (UUID outside : List.of(prefiltered, prefilteredWithTargets, irrelevant, irrelevantWithTargets,
				newestPrefiltered, tie)) {
			assertThat(investment(outside)).as(outside.toString()).isFalse();
			assertThat(targets(outside)).as(outside.toString()).isEmpty();
		}
		assertThat(investment(unclear)).isTrue();
		assertThat(targets(unclear)).containsExactly("1|2026-10-01 13:00:00+00|stopy|stopy|macro_topic|bearish");
		assertThat(investment(twoOk)).isTrue();
		assertThat(targets(twoOk)).containsExactly(
				"1|2026-10-01 14:00:00+00|XTB|xtb|company|bullish",
				"2|2026-10-01 14:00:00+00|CDR|cdr|company|not_expressed");
		assertThat(investment(polish)).isTrue();
		assertThat(targets(polish))
			.containsExactly("1|2026-10-01 17:00:00+00|ŻÓŁĆ 100% _x_ !|żółć 100% _x_ !|asset|neutral");
		for (UUID without : List.of(failedStage, withoutOk, stored)) {
			assertThat(investment(without)).as(without.toString()).isNull();
			assertThat(targets(without)).as(without.toString()).isEmpty();
		}

		List<Map<String, Object>> flags = flags();
		List<String> targets = allTargets();
		jdbc.update("DELETE FROM post_targets");
		jdbc.update("UPDATE posts SET investment = NULL");

		assertThat(facts.projectMissing()).isEqualTo(new PostFacts.Missing(10, List.of()));

		assertThat(flags()).as("the flags PostFacts writes").isEqualTo(flags);
		assertThat(allTargets()).as("the targets PostFacts writes").isEqualTo(targets);
	}

	@Test
	void theFactsSchemaHoldsTheStageRuleAStoredLowerCaseQuoteAndTheFlagInTheListsIndex() {
		Flyway.configure().dataSource(dataSource).cleanDisabled(false).load().clean();
		Flyway.configure().dataSource(dataSource).load().migrate();
		UUID admin = jdbc.queryForObject("INSERT INTO users (email, role) VALUES ('facts-schema@example.com',"
				+ " 'admin') RETURNING id", UUID.class);
		run = jdbc.queryForObject("INSERT INTO pipeline_runs (kind, status, requested_by) VALUES ('retry',"
				+ " 'succeeded', ?) RETURNING id", UUID.class, admin);
		UUID stored = post("stored", 0, "2026-10-01T08:00:00Z");

		assertThatThrownBy(() -> jdbc.update("UPDATE posts SET investment = false WHERE id = ?", stored))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("ck_posts_investment_stage");
		// 's': stored, computed once at the row's write; Postgres 18 makes a generated column virtual by default.
		assertThat(jdbc.queryForObject("SELECT attgenerated::text FROM pg_attribute"
				+ " WHERE attrelid = 'post_targets'::regclass AND attname = 'quote_lower'", String.class))
			.isEqualTo("s");
		assertThat(jdbc.queryForObject("SELECT indexdef FROM pg_indexes WHERE indexname = 'ix_posts_stage_published'",
				String.class)).endsWith("(stage, published_at DESC, id DESC) INCLUDE (investment)");
	}

	private @Nullable Boolean investment(UUID post) {
		return jdbc.queryForObject("SELECT investment FROM posts WHERE id = ?", Boolean.class, post);
	}

	/** A post's targets as {@code ordinal|published_at|quote|quote_lower|kind|direction}, in their order. */
	private List<String> targets(UUID post) {
		return jdbc.queryForList("SELECT concat_ws('|', ordinal, to_char(published_at AT TIME ZONE 'UTC',"
				+ " 'YYYY-MM-DD HH24:MI:SS') || '+00', quote, quote_lower, kind, direction) FROM post_targets"
				+ " WHERE post_id = ? ORDER BY ordinal", String.class, post);
	}

	private List<Map<String, Object>> flags() {
		return jdbc.queryForList("SELECT id, investment FROM posts ORDER BY id");
	}

	private List<String> allTargets() {
		return jdbc.queryForList("SELECT concat_ws('|', post_id, ordinal, published_at, quote, quote_lower, kind,"
				+ " direction) FROM post_targets ORDER BY post_id, ordinal", String.class);
	}

	/** A post in {@code stage} with its raw payload, as V16 knew it. */
	private UUID post(String stage, int attempts, String publishedAt) {
		String hash = "0".repeat(64);
		return jdbc.queryForObject("WITH raw AS (INSERT INTO raw_payloads (source, content_encoding, media_type,"
				+ " payload, sha256) VALUES ('wykop', 'gzip', 'application/json', '\\x00', ?) RETURNING id)"
				+ " INSERT INTO posts (source, item_type, source_item_id, channel, language, published_at,"
				+ " raw_payload_id, content_hash, first_run_id, stage, assessment_attempts) SELECT 'wykop', 'post', ?,"
				+ " 'gielda', 'pl', CAST(? AS timestamptz), raw.id, ?, ?, ?, ? FROM raw RETURNING id", UUID.class, hash,
				UUID.randomUUID().toString(), publishedAt, hash, run, stage, attempts);
	}

	private void ok(UUID post, String resultSource, AssessmentOutputV2 output, String assessedAt) {
		ok(post, resultSource, output, assessedAt, UUID.randomUUID().toString());
	}

	/** An {@code ok} attempt of {@code post} with {@code output}, by the model or the prefilter. */
	private void ok(UUID post, String resultSource, AssessmentOutputV2 output, String assessedAt, String id) {
		jdbc.update("INSERT INTO assessments (id, post_id, run_id, status, input, input_hash, output, violations,"
				+ " result_source, contract_version, assessed_at, duration_ms, attempts, flex_fallback)"
				+ " VALUES (CAST(? AS uuid), ?, ?, 'ok', '{}', ?, CAST(? AS jsonb), '[]', ?, 'V2',"
				+ " CAST(? AS timestamptz), 0, 0, false)", id, post, run, "0".repeat(64),
				ContractJson.MAPPER.writeValueAsString(output), resultSource, assessedAt);
	}

	/** A failed attempt of {@code post} by the model. */
	private void failed(UUID post, String assessedAt) {
		jdbc.update("INSERT INTO assessments (post_id, run_id, status, failure_class, input, input_hash, violations,"
				+ " result_source, contract_version, assessed_at, duration_ms, attempts, flex_fallback)"
				+ " VALUES (?, ?, 'failed', 'schema_violation', '{}', ?, '[]', 'model', 'V2', CAST(? AS timestamptz),"
				+ " 0, 1, false)", post, run, "0".repeat(64), assessedAt);
	}

	private static AssessmentOutputV2 output(Relevance relevance, List<Target> targets) {
		return new AssessmentOutputV2(relevance, List.of(), targets, List.of(), List.of());
	}

}
