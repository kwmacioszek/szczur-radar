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

import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.ItemType;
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
	 * filter. It reads the facts of the posts' assessments ({@link PostFacts}), never the assessments: a post is in
	 * the feed only if it is assessed and has its facts ({@code posts.investment} set; a post without them is in no
	 * scope), and they are the facts of its latest {@code ok} assessment, the one the feed shows
	 * ({@link AssessmentRepository#findLatestOk}).
	 * <ul>
	 * <li>{@code scope} — {@link PostScope#INVESTMENT} keeps only the investment posts ({@code posts.investment},
	 * {@link PostFacts}' rule), {@link PostScope#ALL} keeps every one;</li>
	 * <li>the filter's target conditions, only when it has one ({@link PostFilter#hasTargetCondition()}) — one target
	 * of the post ({@code post_targets}) meets every given condition itself, so a quote of one target and the
	 * direction of another never make a match. Only an investment post has targets (contract-v2.md D15 on the facts),
	 * so the scope changes nothing then: both counts are the posts that match;</li>
	 * <li>the filter's publication bounds, each only when given — {@code published_at} from
	 * {@link PostFilter#publishedFrom()} (inclusive) and before {@link PostFilter#publishedBefore()}
	 * (exclusive), whatever the targets.</li>
	 * </ul>
	 * Two queries, from two texts chosen here — without a target condition the index of {@code posts}
	 * ({@link #FEED_PAGE}, {@link #FEED_COUNTS}), with one the table of targets alone ({@link #TARGET_FEED_PAGE},
	 * {@link #TARGET_FEED_COUNT}) —, never one text with a switch, whose generic plan would probe the targets of
	 * every post.
	 */
	default FeedPage findAssessedPage(PostFilter filter, PostScope scope, int page, int size) {
		if (!filter.hasTargetCondition()) {
			String stage = PostStage.ASSESSED.value();
			List<Post> found = findFeedPage(stage, filter.publishedFrom(), filter.publishedBefore(),
					scope == PostScope.INVESTMENT, size, page * size);
			Object[] counts = countFeed(stage, filter.publishedFrom(), filter.publishedBefore()).getFirst();
			return new FeedPage(found,
					new ScopeCounts(((Number) counts[0]).longValue(), ((Number) counts[1]).longValue()));
		}
		String kind = filter.kind() == null ? null : filter.kind().value();
		String direction = filter.direction() == null ? null : filter.direction().value();
		List<Post> found = findTargetFeedPage(filter.quotePattern(), kind, direction, filter.publishedFrom(),
				filter.publishedBefore(), size, page * size);
		long matching = countTargetFeed(filter.quotePattern(), kind, direction, filter.publishedFrom(),
				filter.publishedBefore());
		return new FeedPage(found, new ScopeCounts(matching, matching));
	}

	/**
	 * The posts of the feed and of a period of the catalogue of targets: those in {@code :stage} with the facts of
	 * their assessment ({@code posts.investment} set, {@link PostFacts}), by the index
	 * {@code ix_posts_stage_published}, which carries {@code investment}, so the counts read the index alone. Each
	 * query adds its own conditions.
	 */
	String WITH_FACTS = " FROM posts p WHERE p.stage = :stage AND p.investment IS NOT NULL";

	/**
	 * The counts of the rows of {@link #WITH_FACTS} in one pass: {@link PostScope#INVESTMENT}'s, then
	 * {@link PostScope#ALL}'s.
	 */
	String SCOPE_COUNTS = "SELECT count(*) FILTER (WHERE p.investment), count(*)";

	/**
	 * The feed's publication bounds on {@link #WITH_FACTS}: {@code :publishedFrom} (inclusive) and
	 * {@code :publishedBefore} (exclusive), as {@code timestamptz} (cast, so Postgres knows their type even when they
	 * are {@code null}), each no condition when {@code null}.
	 */
	String FEED_PUBLISHED = " AND (CAST(:publishedFrom AS timestamptz) IS NULL"
			+ " OR p.published_at >= CAST(:publishedFrom AS timestamptz))"
			+ " AND (CAST(:publishedBefore AS timestamptz) IS NULL"
			+ " OR p.published_at < CAST(:publishedBefore AS timestamptz))";

	/**
	 * The ids of a page of the feed without a target condition, newest first, ties by id: the posts of
	 * {@link #WITH_FACTS} in {@link #FEED_PUBLISHED}, only the investment ones while {@code :investmentOnly};
	 * {@code :size} rows from {@code :offset}, read from the index alone.
	 */
	String FEED_IDS = "SELECT p.id, p.published_at" + WITH_FACTS + FEED_PUBLISHED
			+ " AND (p.investment OR NOT CAST(:investmentOnly AS boolean))"
			+ " ORDER BY p.published_at DESC, p.id DESC LIMIT :size OFFSET :offset";

	/**
	 * The posts of a page whose ids, with their {@code published_at}, a subquery between this and {@link #PAGE_END}
	 * chose ({@code page}): the rows of {@code posts} are read only for them, newest first, ties by id.
	 */
	String PAGE_START = "SELECT p.* FROM (";

	/** The end of {@link #PAGE_START}. */
	String PAGE_END = ") page JOIN posts p ON p.id = page.id ORDER BY page.published_at DESC, page.id DESC";

	/** A page of the feed without a target condition: the posts of {@link #FEED_IDS}. */
	String FEED_PAGE = PAGE_START + FEED_IDS + PAGE_END;

	/** The counts of the feed without a target condition, of both scopes in one pass over the index. */
	String FEED_COUNTS = SCOPE_COUNTS + WITH_FACTS + FEED_PUBLISHED;

	/** {@link #FEED_PAGE}, with the values {@link #findAssessedPage} binds. */
	@Query(value = FEED_PAGE, nativeQuery = true)
	List<Post> findFeedPage(String stage, @Nullable Instant publishedFrom, @Nullable Instant publishedBefore,
			boolean investmentOnly, int size, int offset);

	/** {@link #FEED_COUNTS}: one row of {@code (investment, all)}. */
	@Query(value = FEED_COUNTS, nativeQuery = true)
	List<Object[]> countFeed(String stage, @Nullable Instant publishedFrom, @Nullable Instant publishedBefore);

	/**
	 * The targets that meet the feed's target conditions, from the table of targets alone, each condition only when
	 * given ({@code null} is none; cast, so Postgres knows its type even when it is {@code null}): {@code :pattern}
	 * — the quote's lower-case copy {@code LIKE} the pattern, lower-cased by the database once per query (the scalar
	 * subquery) with the function of that copy, escape {@link PostFilter#LIKE_ESCAPE} —, {@code :kind},
	 * {@code :direction}, and the publication bounds on the copy of the post's {@code published_at}, as
	 * {@link #FEED_PUBLISHED}. One row is one target, so every condition holds for the same target.
	 */
	String MATCHING_TARGETS = " FROM post_targets t WHERE (CAST(:pattern AS text) IS NULL"
			+ " OR t.quote_lower LIKE (SELECT lower(CAST(:pattern AS text))) ESCAPE '" + PostFilter.LIKE_ESCAPE + "')"
			+ " AND (CAST(:kind AS text) IS NULL OR t.kind = CAST(:kind AS text))"
			+ " AND (CAST(:direction AS text) IS NULL OR t.direction = CAST(:direction AS text))"
			+ " AND (CAST(:publishedFrom AS timestamptz) IS NULL"
			+ " OR t.published_at >= CAST(:publishedFrom AS timestamptz))"
			+ " AND (CAST(:publishedBefore AS timestamptz) IS NULL"
			+ " OR t.published_at < CAST(:publishedBefore AS timestamptz))";

	/**
	 * The ids of a page of the feed with a target condition: the posts of {@link #MATCHING_TARGETS}, each once however
	 * many of its targets match, newest first, ties by id; {@code :size} rows from {@code :offset}.
	 */
	String TARGET_FEED_IDS = "SELECT t.post_id AS id, t.published_at" + MATCHING_TARGETS
			+ " GROUP BY t.post_id, t.published_at ORDER BY t.published_at DESC, t.post_id DESC"
			+ " LIMIT :size OFFSET :offset";

	/** A page of the feed with a target condition: the posts of {@link #TARGET_FEED_IDS}. */
	String TARGET_FEED_PAGE = PAGE_START + TARGET_FEED_IDS + PAGE_END;

	/** The posts of {@link #MATCHING_TARGETS}, each once: the count of both scopes. */
	String TARGET_FEED_COUNT = "SELECT count(DISTINCT t.post_id)" + MATCHING_TARGETS;

	/** {@link #TARGET_FEED_PAGE}, with the values {@link #findAssessedPage} binds. */
	@Query(value = TARGET_FEED_PAGE, nativeQuery = true)
	List<Post> findTargetFeedPage(@Nullable String pattern, @Nullable String kind, @Nullable String direction,
			@Nullable Instant publishedFrom, @Nullable Instant publishedBefore, int size, int offset);

	/** {@link #TARGET_FEED_COUNT}. */
	@Query(value = TARGET_FEED_COUNT, nativeQuery = true)
	long countTargetFeed(@Nullable String pattern, @Nullable String kind, @Nullable String direction,
			@Nullable Instant publishedFrom, @Nullable Instant publishedBefore);

	/**
	 * Every target of the posts published in {@code [from, until)}, one row each ({@link TargetStance}: the post, the
	 * target's position, the post's publication, the anchor's text, the target's kind and the direction of the
	 * author's stance), for the catalogue of targets and a target's card ({@link TargetCatalog}): the facts of the posts' latest {@code ok} assessments ({@code post_targets},
	 * {@link PostFacts}), which only an assessed investment post has, so no scope changes the rows. The kind and the
	 * direction are their table's closed sets.
	 * <p>
	 * A stream read in pages of {@value #TARGET_STANCES_FETCH_SIZE} rows, so the caller groups the targets without
	 * holding the rows: it needs an open transaction and must be closed.
	 */
	default Stream<TargetStance> findTargetStances(Instant from, Instant until) {
		return findTargetStancesWith(from, until)
			.map(row -> new TargetStance((UUID) row[0], ((Number) row[4]).intValue(), (Instant) row[5],
					(String) row[1], TargetKind.fromValue((String) row[2]), Direction.fromValue((String) row[3])));
	}

	/** The rows {@link #findTargetStances} fetches from Postgres at a time. */
	int TARGET_STANCES_FETCH_SIZE = 500;

	/**
	 * {@link #findTargetStances}: the targets whose copy of the post's {@code published_at} is in
	 * {@code [:from, :until)}, from the table of targets alone; rows of {@code (post id, anchor's text, kind,
	 * direction, ordinal, published_at)}.
	 */
	String TARGET_STANCES = "SELECT t.post_id, t.quote, t.kind, t.direction, t.ordinal, t.published_at"
			+ " FROM post_targets t WHERE t.published_at >= :from AND t.published_at < :until";

	/** {@link #TARGET_STANCES}, with the values {@link #findTargetStances} binds. */
	@Query(value = TARGET_STANCES, nativeQuery = true)
	@QueryHints(@QueryHint(name = HibernateHints.HINT_FETCH_SIZE, value = "" + TARGET_STANCES_FETCH_SIZE))
	Stream<Object[]> findTargetStancesWith(Instant from, Instant until);

	/**
	 * How many assessed posts with facts published in {@code [from, until)} each {@link PostScope} has, with targets
	 * or without: the posts of a period of the catalogue of targets, in one pass ({@link #PERIOD_COUNTS}).
	 */
	default ScopeCounts countPublishedIn(Instant from, Instant until) {
		Object[] counts = countPeriodWith(PostStage.ASSESSED.value(), from, until).getFirst();
		return new ScopeCounts(((Number) counts[0]).longValue(), ((Number) counts[1]).longValue());
	}

	/**
	 * The counts of {@link #WITH_FACTS} published in {@code [:from, :until)} in one pass, by the index:
	 * {@link PostScope#INVESTMENT}'s, then {@link PostScope#ALL}'s.
	 */
	String PERIOD_COUNTS = SCOPE_COUNTS + WITH_FACTS + " AND p.published_at >= :from AND p.published_at < :until";

	/** {@link #PERIOD_COUNTS}: one row of {@code (investment, all)}. */
	@Query(value = PERIOD_COUNTS, nativeQuery = true)
	List<Object[]> countPeriodWith(String stage, Instant from, Instant until);

	/**
	 * What a target's card shows of each of {@code ids} that exists ({@link CardPost}), in no order; nothing for no
	 * ids. Not the entity: its text is not read.
	 */
	default List<CardPost> findCardPosts(Collection<UUID> ids) {
		if (ids.isEmpty()) {
			return List.of();
		}
		return findCardPostsWith(ids).stream()
			.map(row -> new CardPost((UUID) row[0], Source.fromValue((String) row[1]), (String) row[2],
					ItemType.fromValue((String) row[3]), (Instant) row[4], (String) row[5], (String) row[6]))
			.toList();
	}

	/**
	 * {@link #findCardPosts}: the posts {@code :ids}, by their primary key; rows of {@code (id, source, channel,
	 * item type, published_at, title, author)}.
	 */
	String CARD_POSTS = "SELECT p.id, p.source, p.channel, p.item_type, p.published_at, p.title, p.author"
			+ " FROM posts p WHERE p.id IN (:ids)";

	/** {@link #CARD_POSTS}, with the ids {@link #findCardPosts} binds. */
	@Query(value = CARD_POSTS, nativeQuery = true)
	List<Object[]> findCardPostsWith(Collection<UUID> ids);

}
