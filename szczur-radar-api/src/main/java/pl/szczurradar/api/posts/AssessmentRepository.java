package pl.szczurradar.api.posts;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import jakarta.persistence.QueryHint;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;

import pl.szczurradar.api.agents.assessor.AssessmentResult;
import pl.szczurradar.api.agents.assessor.Provenance;
import pl.szczurradar.api.sources.Source;
import pl.szczurradar.api.text.Language;

/**
 * Assessment attempts. The latest attempt of a post is the one with the latest {@code assessed_at},
 * then the greatest {@code id}: equal times never leave the choice to chance (index
 * {@code ix_assessments_post_latest}).
 */
public interface AssessmentRepository extends JpaRepository<Assessment, UUID> {

	/** The latest {@code ok} attempt of each of {@code postIds} that has one. */
	default List<Assessment> findLatestOk(Collection<UUID> postIds) {
		return postIds.isEmpty() ? List.of() : findLatestWithStatusOf(postIds, AssessmentResult.Status.OK.value());
	}

	/** The latest attempt, ok or failed, of each of {@code postIds} that has one. */
	default List<Assessment> findLatest(Collection<UUID> postIds) {
		return postIds.isEmpty() ? List.of() : findLatestOf(postIds);
	}

	/**
	 * The latest attempt with the status {@code :status} of each of {@code :postIds} that has one: the rule of
	 * {@link #findLatestOk}, a constant so the read-cost probe sends the same statement.
	 */
	String LATEST_WITH_STATUS = "SELECT DISTINCT ON (a.post_id) a.* FROM assessments a WHERE a.post_id IN (:postIds)"
			+ " AND a.status = :status ORDER BY a.post_id, a.assessed_at DESC, a.id DESC";

	@Query(value = LATEST_WITH_STATUS, nativeQuery = true)
	List<Assessment> findLatestWithStatusOf(Collection<UUID> postIds, String status);

	@Query(value = "SELECT DISTINCT ON (a.post_id) a.* FROM assessments a WHERE a.post_id IN (:postIds)"
			+ " ORDER BY a.post_id, a.assessed_at DESC, a.id DESC", nativeQuery = true)
	List<Assessment> findLatestOf(Collection<UUID> postIds);

	/**
	 * How many different posts of each source {@code runId} assessed (a post with two attempts in the run
	 * counts once; one it put back without an attempt not at all) — the leftovers a retry run took, for the
	 * night's summary.
	 */
	@Query("select new pl.szczurradar.api.posts.SourceCount(p.source, count(distinct a.postId))"
			+ " from Assessment a join Post p on p.id = a.postId where a.runId = :runId group by p.source")
	List<SourceCount> countDistinctPostsBySource(UUID runId);

	/**
	 * The assessments of {@code runIds} summed per source of their posts ({@link SourceAssessmentTotals}): the
	 * {@code ok} and {@code failed} ones and their tokens, a {@code NULL} count as 0. A source without an
	 * assessment in them is missing.
	 */
	default List<SourceAssessmentTotals> sumBySource(Collection<UUID> runIds) {
		return runIds.isEmpty() ? List.of()
				: sumWithStatusesBySource(runIds, AssessmentResult.Status.OK, AssessmentResult.Status.FAILED);
	}

	@Query("select new pl.szczurradar.api.posts.SourceAssessmentTotals(p.source,"
			+ " sum(case when a.status = :ok then 1L else 0L end), sum(case when a.status = :failed then 1L else 0L end),"
			+ " coalesce(sum(a.inputTokens), 0L), coalesce(sum(a.cachedTokens), 0L), coalesce(sum(a.outputTokens), 0L))"
			+ " from Assessment a join Post p on p.id = a.postId where a.runId in :runIds group by p.source")
	List<SourceAssessmentTotals> sumWithStatusesBySource(Collection<UUID> runIds, AssessmentResult.Status ok,
			AssessmentResult.Status failed);

	/**
	 * The attempts with a model call assessed in {@code [from, until)}, counted per source of their posts and
	 * failure class ({@link SourceClassCount}; the {@code ok} ones with the class {@code null}), whoever's run
	 * made them; the prefilter's are left out. The quality window of {@link AssessmentQuality}, by the index
	 * {@code ix_assessments_assessed_at}.
	 */
	default List<SourceClassCount> countModelAttemptsBySourceAndClass(Instant from, Instant until) {
		return countBySourceAndClass(Provenance.Source.MODEL, from, until);
	}

	@Query("select new pl.szczurradar.api.posts.SourceClassCount(p.source, a.failureClass, count(a))"
			+ " from Assessment a join Post p on p.id = a.postId where a.resultSource = :resultSource"
			+ " and a.assessedAt >= :from and a.assessedAt < :until group by p.source, a.failureClass")
	List<SourceClassCount> countBySourceAndClass(Provenance.Source resultSource, Instant from, Instant until);

	/**
	 * Every thesis ({@code output.claims[].statement}) of the {@code ok} attempts with a model call assessed in
	 * {@code [from, until)}, with its post's source and language ({@link PostStatement}), whoever's run made them;
	 * the prefilter's and the failed ones are left out. An attempt without theses gives no row, and so does one
	 * whose {@code claims} is not an array or a claim whose {@code statement} is not a string. The language
	 * window of {@link AssessmentQuality}, by the index {@code ix_assessments_assessed_at}.
	 * <p>
	 * A stream read in pages of {@value #STATEMENTS_FETCH_SIZE} rows, so the caller counts the theses without
	 * holding them all (review F4): it needs an open transaction and must be closed.
	 */
	default Stream<PostStatement> findModelStatements(Instant from, Instant until) {
		return findStatementsWith(AssessmentResult.Status.OK.value(), Provenance.Source.MODEL.value(), from, until)
			.map(row -> new PostStatement(Source.fromValue((String) row[0]), Language.fromValue((String) row[1]),
					(String) row[2]));
	}

	/** The rows {@link #findModelStatements} fetches from Postgres at a time. */
	int STATEMENTS_FETCH_SIZE = 500;

	/**
	 * {@link #findModelStatements}, with the status and the result source bound as stored; rows of
	 * {@code (source, language, statement)}. The {@code CASE} keeps {@code jsonb_array_elements} off anything but
	 * an array, whatever order Postgres evaluates the conditions in.
	 */
	@Query(value = "SELECT p.source, p.language, c ->> 'statement' FROM assessments a JOIN posts p ON p.id = a.post_id"
			+ " CROSS JOIN LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(a.output -> 'claims') = 'array'"
			+ " THEN a.output -> 'claims' ELSE CAST('[]' AS jsonb) END) c"
			+ " WHERE a.status = :status AND a.result_source = :resultSource"
			+ " AND a.assessed_at >= :from AND a.assessed_at < :until AND jsonb_typeof(c -> 'statement') = 'string'",
			nativeQuery = true)
	@QueryHints(@QueryHint(name = HibernateHints.HINT_FETCH_SIZE, value = "" + STATEMENTS_FETCH_SIZE))
	Stream<Object[]> findStatementsWith(String status, String resultSource, Instant from, Instant until);

	/**
	 * Every target ({@code output.targets[]}) of the {@code ok} attempts with a model call assessed in
	 * {@code [from, until)}, with its anchor's text and its post's source and channel ({@link PostTarget}), whoever's
	 * run made them; the prefilter's and the failed ones are left out. An attempt without targets gives no row, and
	 * so does one whose {@code targets} is not an array or a target whose {@code anchor.quote} is not a string. The
	 * channel is the post's ({@code posts.channel}), never {@code assessments.channel} (the LLM provider's route).
	 * The channel window of {@link AssessmentQuality}, by the index {@code ix_assessments_assessed_at}.
	 * <p>
	 * A stream read in pages of {@value #TARGETS_FETCH_SIZE} rows, as {@link #findModelStatements}: it needs an
	 * open transaction and must be closed.
	 */
	default Stream<PostTarget> findModelTargets(Instant from, Instant until) {
		return findTargetsWith(AssessmentResult.Status.OK.value(), Provenance.Source.MODEL.value(), from, until)
			.map(row -> new PostTarget(Source.fromValue((String) row[0]), (String) row[1], (String) row[2]));
	}

	/** The rows {@link #findModelTargets} fetches from Postgres at a time. */
	int TARGETS_FETCH_SIZE = 500;

	/**
	 * {@link #findModelTargets}, with the status and the result source bound as stored; rows of
	 * {@code (source, channel, quote)}. The {@code CASE} keeps {@code jsonb_array_elements} off anything but an
	 * array, whatever order Postgres evaluates the conditions in.
	 */
	@Query(value = "SELECT p.source, p.channel, t -> 'anchor' ->> 'quote' FROM assessments a"
			+ " JOIN posts p ON p.id = a.post_id"
			+ " CROSS JOIN LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(a.output -> 'targets') = 'array'"
			+ " THEN a.output -> 'targets' ELSE CAST('[]' AS jsonb) END) t"
			+ " WHERE a.status = :status AND a.result_source = :resultSource"
			+ " AND a.assessed_at >= :from AND a.assessed_at < :until"
			+ " AND jsonb_typeof(t -> 'anchor' -> 'quote') = 'string'",
			nativeQuery = true)
	@QueryHints(@QueryHint(name = HibernateHints.HINT_FETCH_SIZE, value = "" + TARGETS_FETCH_SIZE))
	Stream<Object[]> findTargetsWith(String status, String resultSource, Instant from, Instant until);

}
