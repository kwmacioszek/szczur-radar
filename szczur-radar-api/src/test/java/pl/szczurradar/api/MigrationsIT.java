package pl.szczurradar.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import pl.szczurradar.api.cli.MigrateCommand;
import pl.szczurradar.api.user.SystemAccount;

/**
 * Migrations from scratch on an empty database (replaces the Python upgrade/downgrade round trip:
 * Flyway Community has no undo, the rule is fix-forward + PITR).
 *
 * <p>The context enables Flyway with the same override the {@code migrate} command uses, so Spring
 * Boot's Flyway auto-configuration migrates this context's fresh container on startup.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = MigrateCommand.ENABLE_FLYWAY)
@Import(TestcontainersConfiguration.class)
class MigrationsIT {

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void allMigrationsApplyOnEmptyDatabase() {
		List<Map<String, Object>> history = jdbc.queryForList(
				"SELECT version, success FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank");
		assertThat(history).extracting(row -> row.get("version")).containsExactly("1", "2", "3", "4", "5", "6", "7",
				"8", "9", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20");
		assertThat(history).allSatisfy(row -> assertThat(row.get("success")).isEqualTo(true));
	}

	@Test
	void usersTableHasNamedConstraints() {
		List<String> constraints = jdbc.queryForList(
				"SELECT conname FROM pg_constraint WHERE conrelid = 'public.users'::regclass", String.class);
		assertThat(constraints).contains("uq_users_email", "ck_users_email_lower", "ck_users_role",
				"ck_users_login_password");
	}

	@Test
	void usersDefaultsAndNoTokenVersion() {
		Map<String, Object> row = jdbc.queryForMap(
				"INSERT INTO users (email) VALUES ('defaults@example.com')"
						+ " RETURNING id, role, password_hash, login_enabled, created_at");
		assertThat(row.get("id")).isNotNull();
		assertThat(row.get("role")).isEqualTo("user");
		assertThat(row.get("password_hash")).isNull();
		assertThat(row.get("login_enabled")).isEqualTo(true);
		assertThat(row.get("created_at")).isNotNull();

		Integer tokenVersionColumns = jdbc.queryForObject(
				"SELECT count(*) FROM information_schema.columns WHERE table_name = 'users' AND column_name = 'token_version'",
				Integer.class);
		assertThat(tokenVersionColumns).isZero();
	}

	@Test
	void unknownRoleIsRejected() {
		assertRejected("INSERT INTO users (email, role) VALUES ('root@example.com', 'root')", "ck_users_role");
	}

	@Test
	void nonLowercaseEmailIsRejected() {
		assertRejected("INSERT INTO users (email) VALUES ('Admin@Example.com')", "ck_users_email_lower");
	}

	@Test
	void duplicateEmailIsRejected() {
		jdbc.update("INSERT INTO users (email) VALUES ('dup@example.com')");
		assertRejected("INSERT INTO users (email) VALUES ('dup@example.com')", "uq_users_email");
	}

	@Test
	void theSchedulerIsASystemAccountThatCannotLogInNorGetAPassword() {
		SystemAccount scheduler = SystemAccount.SCHEDULER;
		Map<String, Object> row = jdbc.queryForMap(
				"SELECT email, role, password_hash, login_enabled FROM users WHERE id = ?", scheduler.id());
		assertThat(row).containsEntry("email", scheduler.email())
			.containsEntry("role", "user")
			.containsEntry("password_hash", null)
			.containsEntry("login_enabled", false);

		assertRejected("UPDATE users SET password_hash = '$argon2id$x' WHERE id = '" + scheduler.id() + "'",
				"ck_users_login_password");
		assertRejected("INSERT INTO users (email, password_hash, login_enabled)"
				+ " VALUES ('no-login@example.com', '$argon2id$x', false)", "ck_users_login_password");
	}

	@Test
	void springSessionTablesExist() {
		assertThat(jdbc.queryForObject("SELECT to_regclass('public.spring_session')::text", String.class))
				.isEqualTo("spring_session");
		assertThat(jdbc.queryForObject("SELECT to_regclass('public.spring_session_attributes')::text", String.class))
				.isEqualTo("spring_session_attributes");
		List<String> indexes = jdbc.queryForList(
				"SELECT indexname FROM pg_indexes WHERE tablename = 'spring_session'", String.class);
		assertThat(indexes).contains("spring_session_ix1", "spring_session_ix2", "spring_session_ix3");
	}

	@Test
	void pipelineTablesHaveNamedConstraintsAndIndexes() {
		assertThat(constraintsOf("pipeline_runs")).contains("ck_pipeline_runs_kind", "ck_pipeline_runs_status",
				"ck_pipeline_runs_range", "ck_pipeline_runs_requested_posts", "fk_pipeline_runs_requested_by",
				"ck_pipeline_runs_interruption_cause", "ck_pipeline_runs_interruption_status");
		assertThat(constraintsOf("posts")).contains("uq_posts_source_item", "uq_posts_raw_payload", "ck_posts_stage",
				"ck_posts_stage_attempts", "ck_posts_assessing_owner", "fk_posts_raw_payload", "ck_posts_item_type",
				"ck_posts_source", "ck_posts_technical_failures", "ck_posts_channel", "ck_posts_language")
			.doesNotContain("ck_posts_resource");
		assertThat(constraintsOf("assessments")).contains("ck_assessments_outcome", "ck_assessments_failure_class",
				"ck_assessments_provider", "fk_assessments_post", "fk_assessments_run");
		assertThat(constraintsOf("raw_payloads")).contains("ck_raw_payloads_content_encoding", "ck_raw_payloads_sha256");
		assertThat(jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'", String.class))
			.contains("uq_pipeline_runs_one_running", "ix_pipeline_runs_created", "ix_posts_stage_published",
					"ix_assessments_post_latest", "ix_pipeline_run_steps_run", "ix_posts_assessing_run",
					"ix_assessments_run", "ix_posts_first_run", "ix_assessments_assessed_at", "ix_posts_search_trgm",
					"ix_post_targets_target_key");
	}

	@Test
	void aRunsProgressStartsAtZeroAndOnlyAnInterruptedRunHasACause() {
		UUID admin = user("run-progress@example.com");
		UUID run = run(admin, "queued");
		assertThat(jdbc.queryForMap("SELECT llm_retries, flex_fallbacks, last_activity_at, deployment_id,"
				+ " interruption_cause FROM pipeline_runs WHERE id = ?", run)).containsEntry("llm_retries", 0)
			.containsEntry("flex_fallbacks", 0)
			.containsEntry("last_activity_at", null)
			.containsEntry("deployment_id", null)
			.containsEntry("interruption_cause", null);

		assertRejected("INSERT INTO pipeline_runs (kind, status, requested_by, interruption_cause) VALUES ('retry',"
				+ " 'interrupted', '" + admin + "', 'crash')", "ck_pipeline_runs_interruption_cause");
		assertRejected("INSERT INTO pipeline_runs (kind, status, requested_by, interruption_cause) VALUES ('retry',"
				+ " 'failed', '" + admin + "', 'deploy')", "ck_pipeline_runs_interruption_status");
		assertRejected("UPDATE pipeline_runs SET interruption_cause = 'restart' WHERE id = '" + run + "'",
				"ck_pipeline_runs_interruption_status");
		// V11 adds lost: a run another instance found without its executor (S-11).
		for (String cause : List.of("deploy", "restart", "shutdown", "lost")) {
			jdbc.update("INSERT INTO pipeline_runs (kind, status, requested_by, interruption_cause, deployment_id)"
					+ " VALUES ('retry', 'interrupted', ?, ?, 'deployment-1')", admin, cause);
		}
	}

	@Test
	void anInterruptedRunsStepIsInterrupted() {
		UUID run = run(user("step-status@example.com"), "interrupted");
		jdbc.update("INSERT INTO pipeline_run_steps (run_id, step, status, finished_at) VALUES (?, 'assess',"
				+ " 'interrupted', now())", run);
		assertRejected("INSERT INTO pipeline_run_steps (run_id, step, status) VALUES ('" + run + "', 'assess',"
				+ " 'stopped')", "ck_pipeline_run_steps_status");
	}

	@Test
	void onlyOneRunIsRunning() {
		UUID admin = user("one-running@example.com");
		run(admin, "running");
		run(admin, "queued");
		assertRejected("INSERT INTO pipeline_runs (kind, status, requested_by) VALUES ('retry', 'running', '" + admin
				+ "')", "uq_pipeline_runs_one_running");
		jdbc.update("UPDATE pipeline_runs SET status = 'interrupted' WHERE status = 'running'");
	}

	@Test
	void unknownRunStatusAndARangeRunWithoutARangeAreRejected() {
		UUID admin = user("run-checks@example.com");
		assertRejected("INSERT INTO pipeline_runs (kind, status, requested_by) VALUES ('retry', 'done', '" + admin + "')",
				"ck_pipeline_runs_status");
		assertRejected("INSERT INTO pipeline_runs (kind, requested_by) VALUES ('range', '" + admin + "')",
				"ck_pipeline_runs_range");
		assertRejected("INSERT INTO pipeline_runs (kind, requested_by, range_from, range_to) VALUES ('range', '" + admin
				+ "', '2026-10-02T00:00:00Z', '2026-10-01T00:00:00Z')", "ck_pipeline_runs_range");
		// A range run names its sources (V5), only registered ones (V12 registers reddit); other runs name none.
		assertRejected("INSERT INTO pipeline_runs (kind, requested_by, range_from, range_to, sources) VALUES ('range', '"
				+ admin + "', '2026-10-01T00:00:00Z', '2026-10-01T23:59:59Z', ARRAY['twitter'])", "ck_pipeline_runs_sources");
		assertRejected("INSERT INTO pipeline_runs (kind, requested_by, range_from, range_to, sources) VALUES ('range', '"
				+ admin + "', '2026-10-01T00:00:00Z', '2026-10-01T23:59:59Z', ARRAY[]::TEXT[])", "ck_pipeline_runs_sources");
		assertRejected("INSERT INTO pipeline_runs (kind, requested_by, sources) VALUES ('retry', '" + admin
				+ "', ARRAY['wykop'])", "ck_pipeline_runs_sources");
		// A run of another kind carries no half of a range (V4).
		assertRejected("INSERT INTO pipeline_runs (kind, requested_by, range_from) VALUES ('retry', '" + admin
				+ "', '2026-10-01T00:00:00Z')", "ck_pipeline_runs_range");
		assertRejected("INSERT INTO pipeline_runs (kind, requested_by, range_to) VALUES ('retry', '" + admin
				+ "', '2026-10-01T00:00:00Z')", "ck_pipeline_runs_range");
	}

	@Test
	void redditIsARegisteredSource() {
		UUID admin = user("reddit-registered@example.com");
		for (String sources : List.of("ARRAY['reddit']", "ARRAY['wykop', 'reddit']")) {
			jdbc.update("INSERT INTO pipeline_runs (kind, status, requested_by, range_from, range_to, sources) VALUES"
					+ " ('range', 'succeeded', ?, '2026-10-01T00:00:00Z', '2026-10-01T23:59:59Z', " + sources + ")",
					admin);
		}
		UUID run = run(admin, "queued");
		String hash = "'" + "0".repeat(64) + "'";
		jdbc.update("WITH raw AS (INSERT INTO raw_payloads (source, content_encoding, media_type, payload, sha256)"
				+ " VALUES ('reddit', 'gzip', 'application/json', '\\x00', " + hash + ") RETURNING id)"
				+ " INSERT INTO posts (source, item_type, source_item_id, channel, language, published_at, raw_payload_id,"
				+ " content_hash, first_run_id) SELECT 'reddit', 'post', '70401', 'ValueInvesting', 'en', now(), raw.id, " + hash
				+ ", ? FROM raw", run);
		assertRejected("INSERT INTO raw_payloads (source, content_encoding, media_type, payload, sha256) VALUES"
				+ " ('twitter', 'gzip', 'application/json', '\\x00', " + hash + ")", "ck_raw_payloads_source");
	}

	@Test
	void aSourcesResultHasAKnownSourceAndStatusSaneCountsAnErrorOnlyWhenFailedAndIsOncePerRun() {
		assertThat(constraintsOf("pipeline_run_sources")).contains("pipeline_run_sources_pkey",
				"fk_pipeline_run_sources_run", "ck_pipeline_run_sources_source", "ck_pipeline_run_sources_status",
				"ck_pipeline_run_sources_counts", "ck_pipeline_run_sources_error",
				"uq_pipeline_run_sources_run_source");
		UUID run = run(user("run-sources@example.com"), "succeeded");
		String insert = "INSERT INTO pipeline_run_sources (run_id, source, status, fetched, skipped, error) VALUES ('"
				+ run + "', '%s', '%s', %d, %d, %s)";

		assertRejected(insert.formatted("wykop", "skipped", 1, 0, "NULL"), "ck_pipeline_run_sources_status");
		assertRejected(insert.formatted("twitter", "succeeded", 1, 0, "NULL"), "ck_pipeline_run_sources_source");
		assertRejected(insert.formatted("wykop", "succeeded", 1, 2, "NULL"), "ck_pipeline_run_sources_counts");
		assertRejected(insert.formatted("wykop", "empty", -1, 0, "NULL"), "ck_pipeline_run_sources_counts");
		assertRejected(insert.formatted("wykop", "failed", 0, 0, "NULL"), "ck_pipeline_run_sources_error");
		assertRejected(insert.formatted("wykop", "succeeded", 1, 0, "'boom'"), "ck_pipeline_run_sources_error");
		assertRejected(insert.formatted("wykop", "succeeded", 1, 0, "NULL").replace("'" + run + "'",
				"'" + UUID.randomUUID() + "'"), "fk_pipeline_run_sources_run");

		jdbc.update(insert.formatted("wykop", "succeeded", 16, 2, "NULL"));
		jdbc.update(insert.formatted("reddit", "failed", 0, 0, "'RedditApiException: 503'"));
		assertThat(jdbc.queryForObject("SELECT finished_at IS NOT NULL FROM pipeline_run_sources WHERE run_id = ?"
				+ " AND source = 'wykop'", Boolean.class, run)).as("finished_at default").isTrue();
		assertRejected(insert.formatted("wykop", "empty", 0, 0, "NULL"), "uq_pipeline_run_sources_run_source");
		// The run's counters start at zero; only RunRecorder.source moves them, with the row.
		assertThat(jdbc.queryForMap("SELECT sources_failed, sources_empty FROM pipeline_runs WHERE id = ?", run))
			.containsEntry("sources_failed", 0)
			.containsEntry("sources_empty", 0);
	}

	@Test
	void aPostIsStoredOncePerSourceResourceAndId() {
		UUID run = run(user("post-key@example.com"), "queued");
		insertPost("post", "70001", "stored", 0, null, run);
		// The same id as a link is another post.
		insertPost("link", "70001", "stored", 0, null, run);
		assertRejected(postInsert("post", "70001", "stored", 0, null, run), "uq_posts_source_item");
		// The shared model's types only (V4), never a source's own names.
		assertRejected(postInsert("entry", "70002", "stored", 0, null, run), "ck_posts_item_type");
	}

	@Test
	void aPostsStageAgreesWithItsAttemptsAndItsOwner() {
		UUID run = run(user("post-stage@example.com"), "queued");
		assertRejected(postInsert("post", "70101", "dead", 2, null, run), "ck_posts_stage_attempts");
		assertRejected(postInsert("post", "70102", "failed", 0, null, run), "ck_posts_stage_attempts");
		assertRejected(postInsert("post", "70103", "stored", 1, null, run), "ck_posts_stage_attempts");
		assertRejected(postInsert("post", "70104", "assessing", 0, null, run), "ck_posts_assessing_owner");
		assertRejected(postInsert("post", "70105", "stored", 0, run, run), "ck_posts_assessing_owner");
		insertPost("post", "70106", "assessing", 1, run, run);
		insertPost("post", "70107", "dead", 3, null, run);
	}

	@Test
	void aNewPostHasNoTechnicalFailureAndTheCountIsNeverNegative() {
		UUID run = run(user("post-technical@example.com"), "queued");
		UUID post = insertPost("post", "70301", "stored", 0, null, run);

		assertThat(jdbc.queryForMap("SELECT technical_failures, last_technical_error FROM posts WHERE id = ?", post))
			.containsEntry("technical_failures", 0)
			.containsEntry("last_technical_error", null);
		assertRejected("UPDATE posts SET technical_failures = -1 WHERE id = '" + post + "'", "ck_posts_technical_failures");
	}

	@Test
	void aPostHasAChannelAndNeverAnEmptyOne() {
		UUID run = run(user("post-channel@example.com"), "queued");
		UUID post = insertPost("post", "70501", "stored", 0, null, run);

		assertThat(jdbc.queryForObject("SELECT channel FROM posts WHERE id = ?", String.class, post))
			.isEqualTo("gielda");
		// V13: an open set (Wykop's tag, any subreddit), so only an empty value is rejected; no default.
		assertRejected("UPDATE posts SET channel = '' WHERE id = '" + post + "'", "ck_posts_channel");
		assertThatThrownBy(() -> jdbc.update("UPDATE posts SET channel = NULL WHERE id = ?", post))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("channel");
	}

	@Test
	void anAssessmentIsOkWithAnOutputOrFailedWithAClass() {
		UUID run = run(user("assessment@example.com"), "queued");
		UUID post = insertPost("post", "70201", "stored", 0, null, run);
		String insert = "INSERT INTO assessments (post_id, run_id, status, failure_class, input, input_hash, output,"
				+ " violations, result_source, flex_fallback, contract_version, assessed_at, duration_ms, attempts)"
				+ " VALUES ('" + post + "', '" + run + "', '%s', %s, '{}', '" + "0".repeat(64) + "', %s, '[]', 'prefilter',"
				+ " false, 'V2', now(), 0, 0)";
		assertRejected(insert.formatted("ok", "NULL", "NULL"), "ck_assessments_outcome");
		assertRejected(insert.formatted("failed", "NULL", "NULL"), "ck_assessments_outcome");
		assertRejected(insert.formatted("failed", "'refused'", "NULL"), "ck_assessments_failure_class");
		jdbc.update(insert.formatted("ok", "NULL", "'{}'"));
		jdbc.update(insert.formatted("failed", "'timeout'", "NULL"));
	}

	@Test
	void activationTokensHaveNamedConstraints() {
		assertThat(constraintsOf("activation_tokens")).contains("activation_tokens_pkey", "fk_activation_tokens_user",
				"uq_activation_tokens_token_hash", "ck_activation_tokens_token_hash");
	}

	@Test
	void anActivationTokenHashIsLowerCaseHexSha256() {
		UUID account = user("token-format@example.com");
		assertRejected(tokenInsert(account, "abc"), "ck_activation_tokens_token_hash");
		assertRejected(tokenInsert(account, "A".repeat(64)), "ck_activation_tokens_token_hash");
		assertRejected(tokenInsert(account, "0".repeat(65)), "ck_activation_tokens_token_hash");
		jdbc.update(tokenInsert(account, "0123456789abcdef".repeat(4)));
	}

	@Test
	void anActivationTokenIsUniqueAndAnAccountHasAtMostOne() {
		UUID first = user("token-first@example.com");
		UUID second = user("token-second@example.com");
		jdbc.update(tokenInsert(first, "1".repeat(64)));
		assertRejected(tokenInsert(second, "1".repeat(64)), "uq_activation_tokens_token_hash");
		assertRejected(tokenInsert(first, "2".repeat(64)), "activation_tokens_pkey");
		assertRejected(tokenInsert(UUID.randomUUID(), "3".repeat(64)), "fk_activation_tokens_user");
	}

	@Test
	void deletingAnAccountDeletesItsActivationToken() {
		UUID account = user("token-cascade@example.com");
		jdbc.update(tokenInsert(account, "4".repeat(64)));
		assertThat(jdbc.queryForObject("SELECT created_at IS NOT NULL FROM activation_tokens WHERE user_id = ?",
				Boolean.class, account)).as("created_at default").isTrue();

		jdbc.update("DELETE FROM users WHERE id = ?", account);

		assertThat(jdbc.queryForObject("SELECT count(*) FROM activation_tokens WHERE user_id = ?", Integer.class,
				account)).isZero();
	}

	@Test
	void notificationsHaveNamedConstraintsAndTheirIndex() {
		assertThat(constraintsOf("notifications")).contains("notifications_pkey", "fk_notifications_recipient",
				"fk_notifications_run", "ck_notifications_kind", "ck_notifications_run",
				"uq_notifications_recipient_kind_run", "ck_notifications_deleted_read");
		assertThat(jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'", String.class))
			.contains("ix_notifications_recipient_created");
	}

	@Test
	void aRunNotificationNamesItsRunAndARecipientHasOneOfAKindPerRun() {
		UUID recipient = user("notified@example.com");
		UUID run = run(user("notified-run@example.com"), "failed");
		Map<String, Object> row = jdbc.queryForMap("INSERT INTO notifications (recipient_id, kind, run_id)"
				+ " VALUES (?, 'run_attention', ?) RETURNING id, created_at, read_at", recipient, run);
		assertThat(row.get("id")).isNotNull();
		assertThat(row.get("created_at")).isNotNull();
		assertThat(row.get("read_at")).isNull();

		assertRejected(notificationInsert(recipient, "run_attention", run), "uq_notifications_recipient_kind_run");
		assertRejected(notificationInsert(recipient, "run_failed", run), "ck_notifications_kind");
		assertRejected(notificationInsert(recipient, "run_attention", null), "ck_notifications_run");
		assertRejected(notificationInsert(recipient, "run_attention", UUID.randomUUID()), "fk_notifications_run");
		assertRejected(notificationInsert(UUID.randomUUID(), "run_attention", run), "fk_notifications_recipient");
	}

	@Test
	void onlyAReadNotificationIsDismissedAndItsRowKeepsTheKey() {
		UUID recipient = user("notification-dismissed@example.com");
		UUID run = run(user("notification-dismissed-run@example.com"), "failed");
		jdbc.update(notificationInsert(recipient, "run_attention", run));
		assertThat(jdbc.queryForMap("SELECT deleted_at FROM notifications WHERE recipient_id = ?", recipient))
			.containsEntry("deleted_at", null);

		assertRejected("UPDATE notifications SET deleted_at = now() WHERE recipient_id = '" + recipient + "'",
				"ck_notifications_deleted_read");
		jdbc.update("UPDATE notifications SET read_at = now(), deleted_at = now() WHERE recipient_id = ?", recipient);

		assertRejected(notificationInsert(recipient, "run_attention", run), "uq_notifications_recipient_kind_run");
	}

	@Test
	void deletingAnAccountDeletesItsNotifications() {
		UUID recipient = user("notification-cascade@example.com");
		UUID run = run(user("notification-cascade-run@example.com"), "interrupted");
		jdbc.update(notificationInsert(recipient, "run_attention", run));

		jdbc.update("DELETE FROM users WHERE id = ?", recipient);

		assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE run_id = ?", Integer.class, run))
			.isZero();
	}

	private static String notificationInsert(UUID recipientId, String kind, UUID runId) {
		return "INSERT INTO notifications (recipient_id, kind, run_id) VALUES ('" + recipientId + "', '" + kind + "', "
				+ (runId == null ? "NULL" : "'" + runId + "'") + ")";
	}

	private static String tokenInsert(UUID userId, String tokenHash) {
		return "INSERT INTO activation_tokens (user_id, token_hash, expires_at) VALUES ('" + userId + "', '" + tokenHash
				+ "', now() + interval '12 hours')";
	}

	private List<String> constraintsOf(String table) {
		return jdbc.queryForList("SELECT conname FROM pg_constraint WHERE conrelid = ?::regclass", String.class,
				"public." + table);
	}

	private UUID user(String email) {
		return jdbc.queryForObject("INSERT INTO users (email, role) VALUES (?, 'admin') RETURNING id", UUID.class, email);
	}

	private UUID run(UUID requestedBy, String status) {
		return jdbc.queryForObject(
				"INSERT INTO pipeline_runs (kind, status, requested_by) VALUES ('retry', ?, ?) RETURNING id", UUID.class,
				status, requestedBy);
	}

	private UUID insertPost(String itemType, String sourceItemId, String stage, int attempts, UUID assessingRun,
			UUID firstRun) {
		return jdbc.queryForObject(postInsert(itemType, sourceItemId, stage, attempts, assessingRun, firstRun) + " RETURNING id",
				UUID.class);
	}

	/** A post with its own raw payload, inserted by the same statement. */
	private String postInsert(String itemType, String sourceItemId, String stage, int attempts, UUID assessingRun,
			UUID firstRun) {
		String hash = "'" + "0".repeat(64) + "'";
		return "WITH raw AS (INSERT INTO raw_payloads (source, content_encoding, media_type, payload, sha256)"
				+ " VALUES ('wykop', 'gzip', 'application/json', '\\x00', " + hash + ") RETURNING id)"
				+ " INSERT INTO posts (source, item_type, source_item_id, channel, language, published_at, raw_payload_id,"
				+ " content_hash, stage, assessment_attempts, assessing_run_id, first_run_id) SELECT 'wykop', '" + itemType
				+ "', '" + sourceItemId + "', 'gielda', 'pl', now(), raw.id, " + hash + ", '" + stage + "', " + attempts + ", "
				+ (assessingRun == null ? "NULL" : "'" + assessingRun + "'") + ", '" + firstRun + "' FROM raw";
	}

	private void assertRejected(String sql, String constraint) {
		assertThatThrownBy(() -> jdbc.update(sql))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining(constraint);
	}

}
