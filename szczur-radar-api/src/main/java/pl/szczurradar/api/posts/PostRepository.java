package pl.szczurradar.api.posts;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import jakarta.persistence.QueryHint;
import org.hibernate.jpa.HibernateHints;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;

import pl.szczurradar.api.agents.assessor.AssessmentResult;
import pl.szczurradar.api.agents.assessor.Provenance;
import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.Relevance;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.sources.Source;

/**
 * Posts. Lists are newest first, by {@code published_at} and then {@code id} (a stable order for
 * equal times); index {@code ix_posts_stage_published}.
 */
public interface PostRepository extends JpaRepository<Post, UUID> {

	/** Newest first, ties broken by id. */
	Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("publishedAt"), Sort.Order.desc("id"));

	/** The keys among {@code sourceItemIds} already stored for {@code source} (any item type). */
	@Query("select new pl.szczurradar.api.posts.PostKey(p.itemType, p.sourceItemId) from Post p"
			+ " where p.source = :source and p.sourceItemId in :sourceItemIds")
	List<PostKey> findKeys(Source source, Collection<String> sourceItemIds);

	/**
	 * The leftovers of earlier runs, oldest first: stored posts never assessed (including those put back
	 * after an interruption) and failed posts with attempts left — except posts on hold
	 * ({@link Post#MAX_TECHNICAL_FAILURES} technical failures in a row), which only an admin's run of
	 * chosen posts takes.
	 */
	default List<UUID> findLeftoverIds() {
		return findIdsInStageOrFailedBelow(PostStage.STORED, PostStage.FAILED, Post.MAX_ASSESSMENT_ATTEMPTS,
				Post.MAX_TECHNICAL_FAILURES);
	}

	@Query("select p.id from Post p where (p.stage = :stage or (p.stage = :failed and p.assessmentAttempts < :maxAttempts))"
			+ " and p.technicalFailures < :maxTechnicalFailures order by p.publishedAt, p.id")
	List<UUID> findIdsInStageOrFailedBelow(PostStage stage, PostStage failed, int maxAttempts, int maxTechnicalFailures);

	/**
	 * Whether there is any leftover ({@link #findLeftoverIds()} is not empty); a post on hold alone queues
	 * no retry run.
	 */
	default boolean existsLeftover() {
		return existsInStageOrFailedBelow(PostStage.STORED, PostStage.FAILED, Post.MAX_ASSESSMENT_ATTEMPTS,
				Post.MAX_TECHNICAL_FAILURES);
	}

	@Query("select count(p) > 0 from Post p where (p.stage = :stage or (p.stage = :failed and p.assessmentAttempts < :maxAttempts))"
			+ " and p.technicalFailures < :maxTechnicalFailures")
	boolean existsInStageOrFailedBelow(PostStage stage, PostStage failed, int maxAttempts, int maxTechnicalFailures);

	/** Those of {@code ids} in {@code stage}. */
	@Query("select p.id from Post p where p.id in :ids and p.stage = :stage order by p.id")
	List<UUID> findIdsInStage(Collection<UUID> ids, PostStage stage);

	/** The ids of the posts {@code runId} stored first that are in {@code stage}, oldest first. */
	@Query("select p.id from Post p where p.firstRunId = :runId and p.stage = :stage order by p.publishedAt, p.id")
	List<UUID> findIdsFirstStoredBy(UUID runId, PostStage stage);

	/** How many posts of each source {@code runId} stored first (its new posts); a source without one is missing. */
	@Query("select new pl.szczurradar.api.posts.SourceCount(p.source, count(p)) from Post p"
			+ " where p.firstRunId = :runId group by p.source")
	List<SourceCount> countFirstStoredBySource(UUID runId);

	/**
	 * How many {@link PostStage#DEAD dead} posts of each source one of {@code runIds} killed: the post's
	 * latest assessment (latest {@code assessed_at}, then greatest id, as {@link AssessmentRepository#findLatest})
	 * belongs to one of them. A source without one is missing; nothing for no runs.
	 */
	default List<SourceCount> countDeadKilledBySource(Collection<UUID> runIds) {
		if (runIds.isEmpty()) {
			return List.of();
		}
		return countWhoseLatestAssessmentIsIn(PostStage.DEAD.value(), runIds).stream()
			.map(row -> new SourceCount(Source.fromValue((String) row[0]), ((Number) row[1]).longValue()))
			.toList();
	}

	/** {@link #countDeadKilledBySource}, with the stage bound as stored; rows of {@code (source, count)}. */
	@Query(value = "SELECT p.source, count(*) FROM posts p CROSS JOIN LATERAL (SELECT a.run_id FROM assessments a"
			+ " WHERE a.post_id = p.id ORDER BY a.assessed_at DESC, a.id DESC LIMIT 1) latest"
			+ " WHERE p.stage = :stage AND latest.run_id IN (:runIds) GROUP BY p.source", nativeQuery = true)
	List<Object[]> countWhoseLatestAssessmentIsIn(String stage, Collection<UUID> runIds);

	/**
	 * A page of the admin's failed list, newest first: failed and dead posts, and stored posts on hold
	 * ({@link Post#MAX_TECHNICAL_FAILURES} technical failures in a row, never assessed since). A failed post on
	 * hold is in by its stage.
	 */
	default Page<Post> findFailedPage(int page, int size) {
		return findInStagesOrOnHold(List.of(PostStage.FAILED, PostStage.DEAD), PostStage.STORED,
				Post.MAX_TECHNICAL_FAILURES, PageRequest.of(page, size, NEWEST_FIRST));
	}

	@Query("select p from Post p where p.stage in :stages"
			+ " or (p.stage = :stored and p.technicalFailures >= :maxTechnicalFailures)")
	Page<Post> findInStagesOrOnHold(Collection<PostStage> stages, PostStage stored, int maxTechnicalFailures,
			Pageable page);

	/**
	 * A page of the feed (FR-006, FR-007, FR-011a, FR-035), newest first, with the counts of both scopes after the
	 * filter. A post is in the feed only if it is assessed and has an {@code ok} assessment; its latest one
	 * (the one the feed shows: latest {@code assessed_at}, then greatest id, as
	 * {@link AssessmentRepository#findLatestOk}) decides the rest, so a post without one is in no scope:
	 * <ul>
	 * <li>{@code scope} — {@link PostScope#INVESTMENT} keeps only the posts that assessment finds investment
	 * posts ({@link #INVESTMENT}: not the prefilter's, not {@code not_investment_related}; a model's
	 * {@code unclear} is in), {@link PostScope#ALL} keeps every one;</li>
	 * <li>the filter's target conditions, only when it has one — one target of that assessment meets every
	 * given condition itself: the same element of {@code targets[]}, so a quote of one target and the direction of
	 * another never make a match, and a post without targets (the prefilter's output) never matches;</li>
	 * <li>the filter's publication bounds, each only when given — {@code published_at} from
	 * {@link PostFilter#publishedFrom()} (inclusive) and before {@link PostFilter#publishedBefore()}
	 * (exclusive), whatever the targets.</li>
	 * </ul>
	 * Two queries: the page ({@link #FEED_PAGE}) and one count of both scopes ({@link #FEED_COUNTS}).
	 */
	default FeedPage findAssessedPage(PostFilter filter, PostScope scope, int page, int size) {
		String stage = PostStage.ASSESSED.value();
		String status = AssessmentResult.Status.OK.value();
		String kind = filter.kind() == null ? null : filter.kind().value();
		String direction = filter.direction() == null ? null : filter.direction().value();
		String prefilter = Provenance.Source.PREFILTER.value();
		String irrelevant = Relevance.NOT_INVESTMENT_RELATED.value();
		List<Post> found = findFeedPage(stage, status, filter.quotePattern(), kind, direction, filter.publishedFrom(),
				filter.publishedBefore(), prefilter, irrelevant, scope == PostScope.INVESTMENT, size, page * size);
		Object[] counts = countFeed(stage, status, filter.quotePattern(), kind, direction, filter.publishedFrom(),
				filter.publishedBefore(), prefilter, irrelevant)
			.getFirst();
		return new FeedPage(found,
				new ScopeCounts(((Number) counts[0]).longValue(), ((Number) counts[1]).longValue()));
	}

	/**
	 * The one rule of "a post with its latest {@code ok} assessment": every post joined with its latest attempt
	 * in {@code :status} ({@code latest}: its {@code output} and {@code result_source}; latest {@code assessed_at},
	 * then greatest id, index {@code ix_assessments_post_latest}), a post without one left out. The feed
	 * ({@link #FEED}) and the catalogue of targets ({@link #TARGET_STANCES}, {@link #PERIOD_COUNTS}) are built on
	 * it, never on a copy; {@link #INVESTMENT} reads its {@code latest}. No condition on the post: each query adds
	 * its own {@code WHERE}.
	 */
	String LATEST_OK = " FROM posts p CROSS JOIN LATERAL (SELECT a.output, a.result_source FROM assessments a"
			+ " WHERE a.post_id = p.id AND a.status = :status ORDER BY a.assessed_at DESC, a.id DESC LIMIT 1) latest";

	/**
	 * The rows of the feed, for both of its queries: posts in {@code :stage} joined with their latest assessment
	 * in {@code :status} ({@link #LATEST_OK}), and the target condition of {@link #findAssessedPage} — only when
	 * the filter has a condition: a {@code null} parameter is no condition (cast, so Postgres knows its type
	 * even when it is {@code null}), and with none the posts without targets stay. Then, outside the target
	 * condition, the publication bounds {@code :publishedFrom} (inclusive) and {@code :publishedBefore}
	 * (exclusive), as {@code timestamptz}, each no condition when {@code null}. No scope condition: the page
	 * adds it, the count counts both.
	 */
	String FEED = LATEST_OK
			+ " WHERE p.stage = :stage AND ((CAST(:pattern AS text) IS NULL AND CAST(:kind AS text) IS NULL"
			+ " AND CAST(:direction AS text) IS NULL)"
			+ " OR EXISTS (SELECT 1 FROM jsonb_array_elements(latest.output -> 'targets') t"
			+ " WHERE (CAST(:pattern AS text) IS NULL"
			+ " OR t -> 'anchor' ->> 'quote' ILIKE CAST(:pattern AS text) ESCAPE '" + PostFilter.LIKE_ESCAPE + "')"
			+ " AND (CAST(:kind AS text) IS NULL OR t ->> 'kind' = CAST(:kind AS text))"
			+ " AND (CAST(:direction AS text) IS NULL OR t -> 'stance' ->> 'direction' = CAST(:direction AS text))))"
			+ " AND (CAST(:publishedFrom AS timestamptz) IS NULL"
			+ " OR p.published_at >= CAST(:publishedFrom AS timestamptz))"
			+ " AND (CAST(:publishedBefore AS timestamptz) IS NULL"
			+ " OR p.published_at < CAST(:publishedBefore AS timestamptz))";

	/**
	 * The one rule of {@link PostScope#INVESTMENT} on a row of {@link #FEED}: its latest {@code ok} assessment
	 * is not the prefilter's ({@code :prefilter}) and its relevance is not {@code :irrelevant}
	 * ({@code not_investment_related}; {@code IS DISTINCT FROM}, so an output without one stays in). The page's
	 * condition and the count's filter alike. Another query (the catalogue of targets, a target's card, the
	 * day's overview) reuses it, never a copy: it needs the lateral {@code latest} of {@link #LATEST_OK}
	 * ({@code output} and {@code result_source} of the latest {@code ok} assessment) and binds
	 * {@code :prefilter} and {@code :irrelevant} as {@link #findAssessedPage} does.
	 */
	String INVESTMENT = "(latest.result_source <> CAST(:prefilter AS text)"
			+ " AND (latest.output ->> 'relevance') IS DISTINCT FROM CAST(:irrelevant AS text))";

	/**
	 * A page of {@link #FEED}, newest first, ties by id: only {@link #INVESTMENT} rows while
	 * {@code :investmentOnly}; {@code :size} rows from {@code :offset}.
	 */
	String FEED_PAGE = "SELECT p.*" + FEED + " AND (NOT CAST(:investmentOnly AS boolean) OR " + INVESTMENT + ")"
			+ " ORDER BY p.published_at DESC, p.id DESC LIMIT :size OFFSET :offset";

	/** The counts of {@link #FEED} in one pass: {@link PostScope#INVESTMENT}'s, then {@link PostScope#ALL}'s. */
	String FEED_COUNTS = "SELECT count(*) FILTER (WHERE " + INVESTMENT + "), count(*)" + FEED;

	/** {@link #FEED_PAGE}, with the values {@link #findAssessedPage} binds. */
	@Query(value = FEED_PAGE, nativeQuery = true)
	List<Post> findFeedPage(String stage, String status, @Nullable String pattern, @Nullable String kind,
			@Nullable String direction, @Nullable Instant publishedFrom, @Nullable Instant publishedBefore,
			String prefilter, String irrelevant, boolean investmentOnly, int size, int offset);

	/** {@link #FEED_COUNTS}: one row of {@code (investment, all)}. */
	@Query(value = FEED_COUNTS, nativeQuery = true)
	List<Object[]> countFeed(String stage, String status, @Nullable String pattern, @Nullable String kind,
			@Nullable String direction, @Nullable Instant publishedFrom, @Nullable Instant publishedBefore,
			String prefilter, String irrelevant);

	/**
	 * Every target of the latest {@code ok} assessment of the assessed posts published in {@code [from, until)},
	 * one row each ({@link TargetStance}: the post, the anchor's text, the target's kind and the direction of the
	 * author's stance), for the catalogue of targets ({@link TargetCatalog}); only the posts of
	 * {@link PostScope#INVESTMENT} ({@link #INVESTMENT}) while {@code investmentOnly}. A post without targets gives
	 * no row, and so does one whose {@code targets} is not an array or a target whose anchor's text, kind or
	 * direction is not a string. An unknown kind or direction is an error, not a row left out: the rows come only
	 * from {@code ok} assessments, which the validator passed.
	 * <p>
	 * A stream read in pages of {@value #TARGET_STANCES_FETCH_SIZE} rows, so the caller groups the targets without
	 * holding the rows: it needs an open transaction and must be closed.
	 */
	default Stream<TargetStance> findTargetStances(Instant from, Instant until, boolean investmentOnly) {
		return findTargetStancesWith(PostStage.ASSESSED.value(), AssessmentResult.Status.OK.value(),
				Provenance.Source.PREFILTER.value(), Relevance.NOT_INVESTMENT_RELATED.value(), investmentOnly, from,
				until)
			.map(row -> new TargetStance((UUID) row[0], (String) row[1], TargetKind.fromValue((String) row[2]),
					Direction.fromValue((String) row[3])));
	}

	/** The rows {@link #findTargetStances} fetches from Postgres at a time. */
	int TARGET_STANCES_FETCH_SIZE = 500;

	/**
	 * The posts of {@link #LATEST_OK} in {@code :stage} published in {@code [:from, :until)}, by the index
	 * {@code ix_posts_stage_published}: the period of the catalogue of targets.
	 */
	String PERIOD = " WHERE p.stage = :stage AND p.published_at >= :from AND p.published_at < :until";

	/**
	 * {@link #findTargetStances}: the targets of {@link #LATEST_OK} in {@link #PERIOD}, only {@link #INVESTMENT}
	 * rows while {@code :investmentOnly}; rows of {@code (post id, anchor's text, kind, direction)}. The
	 * {@code CASE} keeps {@code jsonb_array_elements} off anything but an array, whatever order Postgres evaluates
	 * the conditions in (as {@code AssessmentRepository.findTargetsWith}).
	 */
	String TARGET_STANCES = "SELECT p.id, t -> 'anchor' ->> 'quote', t ->> 'kind', t -> 'stance' ->> 'direction'"
			+ LATEST_OK
			+ " CROSS JOIN LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(latest.output -> 'targets') = 'array'"
			+ " THEN latest.output -> 'targets' ELSE CAST('[]' AS jsonb) END) t"
			+ PERIOD + " AND (NOT CAST(:investmentOnly AS boolean) OR " + INVESTMENT + ")"
			+ " AND jsonb_typeof(t -> 'anchor' -> 'quote') = 'string' AND jsonb_typeof(t -> 'kind') = 'string'"
			+ " AND jsonb_typeof(t -> 'stance' -> 'direction') = 'string'";

	/** {@link #TARGET_STANCES}, with the values {@link #findTargetStances} binds. */
	@Query(value = TARGET_STANCES, nativeQuery = true)
	@QueryHints(@QueryHint(name = HibernateHints.HINT_FETCH_SIZE, value = "" + TARGET_STANCES_FETCH_SIZE))
	Stream<Object[]> findTargetStancesWith(String stage, String status, String prefilter, String irrelevant,
			boolean investmentOnly, Instant from, Instant until);

	/**
	 * How many assessed posts published in {@code [from, until)} each {@link PostScope} has, with targets or
	 * without: the posts of a period of the catalogue of targets, in one pass ({@link #PERIOD_COUNTS}).
	 */
	default ScopeCounts countPublishedIn(Instant from, Instant until) {
		Object[] counts = countPeriodWith(PostStage.ASSESSED.value(), AssessmentResult.Status.OK.value(),
				Provenance.Source.PREFILTER.value(), Relevance.NOT_INVESTMENT_RELATED.value(), from, until)
			.getFirst();
		return new ScopeCounts(((Number) counts[0]).longValue(), ((Number) counts[1]).longValue());
	}

	/**
	 * The counts of {@link #LATEST_OK} in {@link #PERIOD} in one pass: {@link PostScope#INVESTMENT}'s
	 * ({@link #INVESTMENT}), then {@link PostScope#ALL}'s.
	 */
	String PERIOD_COUNTS = "SELECT count(*) FILTER (WHERE " + INVESTMENT + "), count(*)" + LATEST_OK + PERIOD;

	/** {@link #PERIOD_COUNTS}: one row of {@code (investment, all)}. */
	@Query(value = PERIOD_COUNTS, nativeQuery = true)
	List<Object[]> countPeriodWith(String stage, String status, String prefilter, String irrelevant, Instant from,
			Instant until);

}
