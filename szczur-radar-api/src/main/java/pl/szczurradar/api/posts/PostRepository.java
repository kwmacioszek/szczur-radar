package pl.szczurradar.api.posts;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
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
 * equal times); index {@code ix_posts_stage_published}. The feed may also be oldest first ({@link PostOrder}), the
 * same index read backwards.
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
	 * A page of the feed (FR-006, FR-007, FR-008, FR-011a, FR-035) in {@code order} ({@link PostOrder}: newest or
	 * oldest first, equal times by id in the same direction), with the counts of both scopes after the filter, which
	 * the order never changes. It reads the facts of the posts' assessments ({@link PostFacts}), never the
	 * assessments: a post is in the feed only if it is assessed and has its facts ({@code posts.investment} set; a post
	 * without them is in no scope), and they are the facts of its latest {@code ok} assessment, the one the feed shows
	 * ({@link AssessmentRepository#findLatestOk}).
	 * <ul>
	 * <li>{@code scope} — {@link PostScope#INVESTMENT} keeps only the investment posts ({@code posts.investment},
	 * {@link PostFacts}' rule), {@link PostScope#ALL} keeps every one;</li>
	 * <li>the filter's target conditions, only when it has one ({@link PostFilter#hasTargetCondition()}) — one target
	 * of the post ({@code post_targets}) meets every given condition itself (its quote, kind, direction and key,
	 * {@link #MATCHING_TARGETS}), so a quote of one target and the direction of another never make a match. Only an
	 * investment post has targets (contract-v2.md D15 on the facts), so the scope changes nothing then: both counts are
	 * the posts that match;</li>
	 * <li>the filter's publication bounds, each only when given — {@code published_at} from
	 * {@link PostFilter#publishedFrom()} (inclusive) and before {@link PostFilter#publishedBefore()}
	 * (exclusive), whatever the targets;</li>
	 * <li>the filter's search, only when given ({@link PostFilter#search()}, FR-036) — every word of it
	 * ({@link PostFilter#searchWords()}) is a part of the post's title or body, ignoring case and Polish letters
	 * ({@code posts.search_text}, folded by {@code search_fold}); with a target condition the scope changes nothing
	 * either, without one both counts may differ.</li>
	 * </ul>
	 * Without a search, two queries, from two texts chosen here — without a target condition the index of
	 * {@code posts} ({@link #FEED_PAGE}, {@link #FEED_COUNTS}), with one the table of targets alone
	 * ({@link #TARGET_FEED_PAGE}, {@link #TARGET_FEED_COUNT}) —, never one text with a switch, whose generic plan would
	 * probe the targets of every post. With a search, one query reads the texts once for the page's ids and both
	 * counts, from one of four texts chosen there ({@link #findSearchedPage}): without a target condition by the
	 * trigram index or by every post of the filter, with one from the word or from the targets. Each page has a text of
	 * each order ({@link #FEED_PAGE} and
	 * {@link #FEED_PAGE_OLDEST}, and so on), chosen here too: an order in a switch ({@code CASE} in {@code ORDER BY})
	 * would sort what the index gives in order.
	 */
	default FeedPage findAssessedPage(PostFilter filter, PostScope scope, PostOrder order, int page, int size) {
		if (filter.search() != null) {
			return findSearchedPage(filter, scope, order, page, size);
		}
		if (!filter.hasTargetCondition()) {
			String stage = PostStage.ASSESSED.value();
			boolean investmentOnly = scope == PostScope.INVESTMENT;
			List<Post> found = switch (order) {
				case NEWEST -> findFeedPage(stage, filter.publishedFrom(), filter.publishedBefore(), investmentOnly, size,
						page * size);
				case OLDEST -> findFeedPageOldest(stage, filter.publishedFrom(), filter.publishedBefore(), investmentOnly,
						size, page * size);
			};
			Object[] counts = countFeed(stage, filter.publishedFrom(), filter.publishedBefore()).getFirst();
			return new FeedPage(found,
					new ScopeCounts(((Number) counts[0]).longValue(), ((Number) counts[1]).longValue()));
		}
		String kind = filter.kind() == null ? null : filter.kind().value();
		String direction = filter.direction() == null ? null : filter.direction().value();
		List<Post> found = switch (order) {
			case NEWEST -> findTargetFeedPage(filter.quotePattern(), kind, direction, filter.publishedFrom(),
					filter.publishedBefore(), filter.target(), size, page * size);
			case OLDEST -> findTargetFeedPageOldest(filter.quotePattern(), kind, direction, filter.publishedFrom(),
					filter.publishedBefore(), filter.target(), size, page * size);
		};
		long matching = countTargetFeed(filter.quotePattern(), kind, direction, filter.publishedFrom(),
				filter.publishedBefore(), filter.target());
		return new FeedPage(found, new ScopeCounts(matching, matching));
	}

	/**
	 * The posts of the feed, of a period of the catalogue of targets and of the day's overview: those in
	 * {@code :stage} with the facts of their assessment ({@code posts.investment} set, {@link PostFacts}), by the index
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

	/** The rows of a page: {@code :size} rows from {@code :offset}, after the page's order. */
	String PAGE_LIMIT = " LIMIT :size OFFSET :offset";

	/**
	 * The rows of the feed without a target condition, in no order: the posts of {@link #WITH_FACTS} in
	 * {@link #FEED_PUBLISHED}, only the investment ones while {@code :investmentOnly}, as {@code (id, published_at)}.
	 */
	String FEED_ROWS = "SELECT p.id, p.published_at" + WITH_FACTS + FEED_PUBLISHED
			+ " AND (p.investment OR NOT CAST(:investmentOnly AS boolean))";

	/**
	 * The ids of a page of the feed without a target condition, newest first, ties by id: {@link #FEED_ROWS},
	 * {@code :size} rows from {@code :offset}, read from the index alone.
	 */
	String FEED_IDS = FEED_ROWS + " ORDER BY p.published_at DESC, p.id DESC" + PAGE_LIMIT;

	/** {@link #FEED_IDS} oldest first, ties by id: the same index read backwards. */
	String FEED_IDS_OLDEST = FEED_ROWS + " ORDER BY p.published_at ASC, p.id ASC" + PAGE_LIMIT;

	/**
	 * The posts of a page whose ids, with their {@code published_at}, a subquery between this and {@link #PAGE_END}
	 * (newest first) or {@link #PAGE_END_OLDEST} (oldest first) chose ({@code page}): the rows of {@code posts} are read
	 * only for them, in the subquery's order, ties by id.
	 */
	String PAGE_START = "SELECT p.* FROM (";

	/** The rows of {@code posts} of the page of {@link #PAGE_START}, in no order. */
	String PAGE_JOIN = ") page JOIN posts p ON p.id = page.id";

	/** The end of {@link #PAGE_START}, newest first. */
	String PAGE_END = PAGE_JOIN + " ORDER BY page.published_at DESC, page.id DESC";

	/** The end of {@link #PAGE_START}, oldest first. */
	String PAGE_END_OLDEST = PAGE_JOIN + " ORDER BY page.published_at ASC, page.id ASC";

	/** A page of the feed without a target condition: the posts of {@link #FEED_IDS}. */
	String FEED_PAGE = PAGE_START + FEED_IDS + PAGE_END;

	/** {@link #FEED_PAGE} oldest first: the posts of {@link #FEED_IDS_OLDEST}. */
	String FEED_PAGE_OLDEST = PAGE_START + FEED_IDS_OLDEST + PAGE_END_OLDEST;

	/** The counts of the feed without a target condition, of both scopes in one pass over the index. */
	String FEED_COUNTS = SCOPE_COUNTS + WITH_FACTS + FEED_PUBLISHED;

	/** {@link #FEED_PAGE}, with the values {@link #findAssessedPage} binds. */
	@Query(value = FEED_PAGE, nativeQuery = true)
	List<Post> findFeedPage(String stage, @Nullable Instant publishedFrom, @Nullable Instant publishedBefore,
			boolean investmentOnly, int size, int offset);

	/** {@link #FEED_PAGE_OLDEST}, with the values {@link #findAssessedPage} binds. */
	@Query(value = FEED_PAGE_OLDEST, nativeQuery = true)
	List<Post> findFeedPageOldest(String stage, @Nullable Instant publishedFrom, @Nullable Instant publishedBefore,
			boolean investmentOnly, int size, int offset);

	/** {@link #FEED_COUNTS}: one row of {@code (investment, all)}. */
	@Query(value = FEED_COUNTS, nativeQuery = true)
	List<Object[]> countFeed(String stage, @Nullable Instant publishedFrom, @Nullable Instant publishedBefore);

	/**
	 * The targets that meet the feed's target conditions, from the table of targets alone, each condition only when
	 * given ({@code null} is none; cast, so Postgres knows its type even when it is {@code null}): {@code :pattern}
	 * — the quote's lower-case copy {@code LIKE} the pattern, lower-cased by the database once per query (the scalar
	 * subquery) with the function of that copy, escape {@link PostFilter#LIKE_ESCAPE} —, {@code :kind},
	 * {@code :direction}, the publication bounds on the copy of the post's {@code published_at}, as
	 * {@link #FEED_PUBLISHED}, and {@code :target} — the target's key {@code target_key} (V19, the anchor normalized
	 * by {@code text/AnchorText}'s rule in the database) equal to it, by the index {@code ix_post_targets_target_key}:
	 * the posts a target's card counts. One row is one target, so every condition holds for the same target.
	 */
	String MATCHING_TARGETS = " FROM post_targets t WHERE (CAST(:pattern AS text) IS NULL"
			+ " OR t.quote_lower LIKE (SELECT lower(CAST(:pattern AS text))) ESCAPE '" + PostFilter.LIKE_ESCAPE + "')"
			+ " AND (CAST(:kind AS text) IS NULL OR t.kind = CAST(:kind AS text))"
			+ " AND (CAST(:direction AS text) IS NULL OR t.direction = CAST(:direction AS text))"
			+ " AND (CAST(:publishedFrom AS timestamptz) IS NULL"
			+ " OR t.published_at >= CAST(:publishedFrom AS timestamptz))"
			+ " AND (CAST(:publishedBefore AS timestamptz) IS NULL"
			+ " OR t.published_at < CAST(:publishedBefore AS timestamptz))"
			+ " AND (CAST(:target AS text) IS NULL OR t.target_key = CAST(:target AS text))";

	/**
	 * The rows of the feed with a target condition, in no order: the posts of {@link #MATCHING_TARGETS}, each once
	 * however many of its targets match, as {@code (id, published_at)}.
	 */
	String TARGET_FEED_ROWS = "SELECT t.post_id AS id, t.published_at" + MATCHING_TARGETS
			+ " GROUP BY t.post_id, t.published_at";

	/**
	 * The ids of a page of the feed with a target condition: {@link #TARGET_FEED_ROWS} newest first, ties by id;
	 * {@code :size} rows from {@code :offset}.
	 */
	String TARGET_FEED_IDS = TARGET_FEED_ROWS + " ORDER BY t.published_at DESC, t.post_id DESC" + PAGE_LIMIT;

	/** {@link #TARGET_FEED_IDS} oldest first, ties by id. */
	String TARGET_FEED_IDS_OLDEST = TARGET_FEED_ROWS + " ORDER BY t.published_at ASC, t.post_id ASC" + PAGE_LIMIT;

	/** A page of the feed with a target condition: the posts of {@link #TARGET_FEED_IDS}. */
	String TARGET_FEED_PAGE = PAGE_START + TARGET_FEED_IDS + PAGE_END;

	/** {@link #TARGET_FEED_PAGE} oldest first: the posts of {@link #TARGET_FEED_IDS_OLDEST}. */
	String TARGET_FEED_PAGE_OLDEST = PAGE_START + TARGET_FEED_IDS_OLDEST + PAGE_END_OLDEST;

	/** The posts of {@link #MATCHING_TARGETS}, each once: the count of both scopes. */
	String TARGET_FEED_COUNT = "SELECT count(DISTINCT t.post_id)" + MATCHING_TARGETS;

	/** {@link #TARGET_FEED_PAGE}, with the values {@link #findAssessedPage} binds. */
	@Query(value = TARGET_FEED_PAGE, nativeQuery = true)
	List<Post> findTargetFeedPage(@Nullable String pattern, @Nullable String kind, @Nullable String direction,
			@Nullable Instant publishedFrom, @Nullable Instant publishedBefore, @Nullable String target, int size,
			int offset);

	/** {@link #TARGET_FEED_PAGE_OLDEST}, with the values {@link #findAssessedPage} binds. */
	@Query(value = TARGET_FEED_PAGE_OLDEST, nativeQuery = true)
	List<Post> findTargetFeedPageOldest(@Nullable String pattern, @Nullable String kind, @Nullable String direction,
			@Nullable Instant publishedFrom, @Nullable Instant publishedBefore, @Nullable String target, int size,
			int offset);

	/** {@link #TARGET_FEED_COUNT}. */
	@Query(value = TARGET_FEED_COUNT, nativeQuery = true)
	long countTargetFeed(@Nullable String pattern, @Nullable String kind, @Nullable String direction,
			@Nullable Instant publishedFrom, @Nullable Instant publishedBefore, @Nullable String target);

	/**
	 * A page of the feed with a search ({@link PostFilter#search()}) and the counts of both scopes, from one of four
	 * texts chosen here, never one text with a switch:
	 * <ul>
	 * <li>with a target condition, the posts with a matching target whose text has every word; both counts are the
	 * posts that match, as without a search. From the word, {@link #SEARCH_TARGET_FEED_INDEXED} — the trigram index
	 * finds the posts with the word, then each is kept if it has a target of the kind or the direction —, when the
	 * condition is one of those two alone and a word has a run of three letters or digits
	 * ({@link PostFilter#searchesByWordFirst()}); otherwise from the targets, {@link #SEARCH_TARGET_FEED} — the posts
	 * of the matching targets, then each one's text by its key. Each text has one way for the planner, so its custom
	 * and its generic plan cost alike;</li>
	 * <li>without one, if a word has a run of three letters or digits ({@link PostFilter#indexWord()}),
	 * {@link #SEARCH_FEED_INDEXED}: the trigram index finds the posts with that word, then every word is checked;</li>
	 * <li>otherwise {@link #SEARCH_FEED_SCANNED}: every word is checked on the posts of the filter.</li>
	 * </ul>
	 * Each has a text of each {@link PostOrder} ({@link #SEARCH_FEED_INDEXED_OLDEST} and so on). Each reads the texts
	 * once, for the page's ids and both counts; then the page's posts are read by key and put in the order of those ids
	 * ({@code order}, ties by id).
	 *
	 * @throws IllegalArgumentException for more than {@link PostFilter#MAX_SEARCH_WORDS} words, which have no slot
	 */
	default FeedPage findSearchedPage(PostFilter filter, PostScope scope, PostOrder order, int page, int size) {
		List<String> words = filter.searchWords();
		if (words.size() > PostFilter.MAX_SEARCH_WORDS) {
			throw new IllegalArgumentException(
					"a search has at most " + PostFilter.MAX_SEARCH_WORDS + " words, not " + words.size());
		}
		String[] w = new String[PostFilter.MAX_SEARCH_WORDS];
		for (int i = 0; i < w.length; i++) {
			w[i] = i < words.size() ? words.get(i) : "";
		}
		boolean investmentOnly = scope == PostScope.INVESTMENT;
		int offset = page * size;
		String searchPattern = filter.searchPattern();
		List<Object[]> rows;
		if (filter.searchesByWordFirst()) {
			String stage = PostStage.ASSESSED.value();
			String kind = filter.kind() == null ? null : filter.kind().value();
			String direction = filter.direction() == null ? null : filter.direction().value();
			rows = switch (order) {
				case NEWEST -> findSearchTargetFeedIndexed(stage, searchPattern, filter.publishedFrom(),
						filter.publishedBefore(), kind, direction, w[0], w[1], w[2], w[3], w[4], w[5], w[6], w[7], w[8],
						w[9], investmentOnly, size, offset);
				case OLDEST -> findSearchTargetFeedIndexedOldest(stage, searchPattern, filter.publishedFrom(),
						filter.publishedBefore(), kind, direction, w[0], w[1], w[2], w[3], w[4], w[5], w[6], w[7], w[8],
						w[9], investmentOnly, size, offset);
			};
		}
		else if (filter.hasTargetCondition()) {
			String kind = filter.kind() == null ? null : filter.kind().value();
			String direction = filter.direction() == null ? null : filter.direction().value();
			rows = switch (order) {
				case NEWEST -> findSearchTargetFeed(filter.quotePattern(), kind, direction, filter.publishedFrom(),
						filter.publishedBefore(), filter.target(), w[0], w[1], w[2], w[3], w[4], w[5], w[6], w[7], w[8],
						w[9], investmentOnly, size, offset);
				case OLDEST -> findSearchTargetFeedOldest(filter.quotePattern(), kind, direction, filter.publishedFrom(),
						filter.publishedBefore(), filter.target(), w[0], w[1], w[2], w[3], w[4], w[5], w[6], w[7], w[8],
						w[9], investmentOnly, size, offset);
			};
		}
		else if (searchPattern != null) {
			String stage = PostStage.ASSESSED.value();
			rows = switch (order) {
				case NEWEST -> findSearchFeedIndexed(stage, searchPattern, filter.publishedFrom(),
						filter.publishedBefore(), w[0], w[1], w[2], w[3], w[4], w[5], w[6], w[7], w[8], w[9],
						investmentOnly, size, offset);
				case OLDEST -> findSearchFeedIndexedOldest(stage, searchPattern, filter.publishedFrom(),
						filter.publishedBefore(), w[0], w[1], w[2], w[3], w[4], w[5], w[6], w[7], w[8], w[9],
						investmentOnly, size, offset);
			};
		}
		else {
			String stage = PostStage.ASSESSED.value();
			rows = switch (order) {
				case NEWEST -> findSearchFeedScanned(stage, filter.publishedFrom(), filter.publishedBefore(), w[0], w[1],
						w[2], w[3], w[4], w[5], w[6], w[7], w[8], w[9], investmentOnly, size, offset);
				case OLDEST -> findSearchFeedScannedOldest(stage, filter.publishedFrom(), filter.publishedBefore(), w[0],
						w[1], w[2], w[3], w[4], w[5], w[6], w[7], w[8], w[9], investmentOnly, size, offset);
			};
		}
		Object[] counts = rows.getFirst();
		List<UUID> ids = rows.stream().map(row -> (UUID) row[2]).filter(Objects::nonNull).toList();
		Map<UUID, Post> found = findAllById(ids).stream().collect(Collectors.toMap(Post::getId, Function.identity()));
		return new FeedPage(ids.stream().map(found::get).toList(),
				new ScopeCounts(((Number) counts[0]).longValue(), ((Number) counts[1]).longValue()));
	}

	/**
	 * The words of a search on {@code posts p}, each a part of its {@code search_text}: ten fixed slots {@code :w1} …
	 * {@code :w10}, the words in the order typed and an unused slot {@code ''}, which the comparison of the parameter
	 * decides without reading the text. Each word is folded once per query (the scalar subquery) by the function of the
	 * column, {@code search_fold}; {@code strpos} has no wildcards, so a word is not escaped.
	 */
	String SEARCH_WORDS = "(CAST(:w1 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w1 AS text)))) > 0)"
			+ " AND (CAST(:w2 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w2 AS text)))) > 0)"
			+ " AND (CAST(:w3 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w3 AS text)))) > 0)"
			+ " AND (CAST(:w4 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w4 AS text)))) > 0)"
			+ " AND (CAST(:w5 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w5 AS text)))) > 0)"
			+ " AND (CAST(:w6 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w6 AS text)))) > 0)"
			+ " AND (CAST(:w7 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w7 AS text)))) > 0)"
			+ " AND (CAST(:w8 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w8 AS text)))) > 0)"
			+ " AND (CAST(:w9 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w9 AS text)))) > 0)"
			+ " AND (CAST(:w10 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w10 AS text)))) > 0)";

	/**
	 * The start of a search's one pass: the CTE {@code matching} of rows {@code (id, published_at, investment)} that a
	 * text puts between this and {@link #SEARCH_PAGE_END}, computed once.
	 */
	String SEARCH_PAGE_START = "WITH matching AS MATERIALIZED (";

	/**
	 * The start of the end of {@link #SEARCH_PAGE_START}: the counts of {@code matching} and the rows its page is cut
	 * from, in no order; {@link #SEARCH_PAGE_END} and {@link #SEARCH_PAGE_END_OLDEST} order and cut them.
	 */
	String SEARCH_PAGE_ROWS = "), counts AS (SELECT count(*) FILTER (WHERE investment) AS investment,"
			+ " count(*) AS all_posts FROM matching),"
			+ " page AS (SELECT id, published_at FROM matching WHERE investment OR NOT CAST(:investmentOnly AS boolean)";

	/** The rows of a search's one pass: the counts, with each id of the page, in no order. */
	String SEARCH_PAGE_RESULT = " SELECT c.investment, c.all_posts, page.id FROM counts c LEFT JOIN page ON true";

	/**
	 * The end of {@link #SEARCH_PAGE_START}: both counts of {@code matching} ({@link PostScope#INVESTMENT}'s, then
	 * {@link PostScope#ALL}'s) and the ids of its page — only the investment rows while {@code :investmentOnly}, newest
	 * first, ties by id, {@code :size} rows from {@code :offset} —; rows of {@code (investment, all, id)} in the page's
	 * order, or one row with the counts and a {@code null} id for an empty page.
	 */
	String SEARCH_PAGE_END = SEARCH_PAGE_ROWS + " ORDER BY published_at DESC, id DESC" + PAGE_LIMIT + ")"
			+ SEARCH_PAGE_RESULT + " ORDER BY page.published_at DESC, page.id DESC";

	/** {@link #SEARCH_PAGE_END} oldest first, ties by id. */
	String SEARCH_PAGE_END_OLDEST = SEARCH_PAGE_ROWS + " ORDER BY published_at ASC, id ASC" + PAGE_LIMIT + ")"
			+ SEARCH_PAGE_RESULT + " ORDER BY page.published_at ASC, page.id ASC";

	/** The posts of {@link #WITH_FACTS} in {@link #FEED_PUBLISHED}, as the rows of {@code matching}. */
	String SEARCH_POSTS = "SELECT p.id, p.published_at, p.investment" + WITH_FACTS + FEED_PUBLISHED;

	/**
	 * The rows of {@code matching} of a search without a target condition whose word {@code :pattern} the trigram
	 * index can find ({@code ix_posts_search_trgm}): {@code search_text} {@code LIKE} the pattern
	 * ({@link PostFilter#searchPattern()}, escape {@link PostFilter#LIKE_ESCAPE}), folded by the column's function, then
	 * {@link #SEARCH_WORDS}. Unlike the words, the pattern is folded in place, not in a scalar subquery: so a custom
	 * plan folds it to a constant while planning and estimates from the index how many posts have it
	 * ({@code ReadCostProbe} measures both plans).
	 */
	String SEARCH_INDEXED_ROWS = SEARCH_POSTS
			+ " AND p.search_text LIKE search_fold(CAST(:pattern AS text)) ESCAPE '" + PostFilter.LIKE_ESCAPE + "'"
			+ " AND " + SEARCH_WORDS;

	/** The search of {@link #SEARCH_INDEXED_ROWS}, newest first. */
	String SEARCH_FEED_INDEXED = SEARCH_PAGE_START + SEARCH_INDEXED_ROWS + SEARCH_PAGE_END;

	/** {@link #SEARCH_FEED_INDEXED} oldest first. */
	String SEARCH_FEED_INDEXED_OLDEST = SEARCH_PAGE_START + SEARCH_INDEXED_ROWS + SEARCH_PAGE_END_OLDEST;

	/**
	 * The rows of {@code matching} of a search without a target condition and without a word the index can find:
	 * {@link #SEARCH_WORDS} alone.
	 */
	String SEARCH_SCANNED_ROWS = SEARCH_POSTS + " AND " + SEARCH_WORDS;

	/** The search of {@link #SEARCH_SCANNED_ROWS}, newest first. */
	String SEARCH_FEED_SCANNED = SEARCH_PAGE_START + SEARCH_SCANNED_ROWS + SEARCH_PAGE_END;

	/** {@link #SEARCH_FEED_SCANNED} oldest first. */
	String SEARCH_FEED_SCANNED_OLDEST = SEARCH_PAGE_START + SEARCH_SCANNED_ROWS + SEARCH_PAGE_END_OLDEST;

	/**
	 * The rows of {@code matching} of a search with a target condition that starts from the targets: the posts of
	 * {@link #MATCHING_TARGETS}, each once ({@code GROUP BY}, so each post's text is checked once however many of its
	 * targets match), whose text has {@link #SEARCH_WORDS}, read by the post's key. The {@code OFFSET 0} of the lateral
	 * subquery looks needless but is the shape: it keeps the planner from flattening the subquery, which leaves it one
	 * way, the text of each such post by its key; without it the planner, which cannot tell how many posts the words
	 * keep, may read the texts of every post instead, in the custom plan or the generic one
	 * ({@code context/changes/search-target-feed-cost/research.md}).
	 */
	String SEARCH_TARGET_ROWS = "SELECT t.post_id AS id, t.published_at, true AS investment"
			+ " FROM (SELECT t.post_id, t.published_at" + MATCHING_TARGETS + " GROUP BY t.post_id, t.published_at) t"
			+ " CROSS JOIN LATERAL (SELECT 1 FROM posts p WHERE p.id = t.post_id AND " + SEARCH_WORDS + " OFFSET 0) found";

	/**
	 * A search with a target condition that starts from the targets: {@link #SEARCH_TARGET_ROWS}; only an investment
	 * post has targets, so both counts are equal. Its cost grows with the posts of the matching targets.
	 */
	String SEARCH_TARGET_FEED = SEARCH_PAGE_START + SEARCH_TARGET_ROWS + SEARCH_PAGE_END;

	/** {@link #SEARCH_TARGET_FEED} oldest first. */
	String SEARCH_TARGET_FEED_OLDEST = SEARCH_PAGE_START + SEARCH_TARGET_ROWS + SEARCH_PAGE_END_OLDEST;

	/**
	 * The start of a search with a target condition that starts from the word: the CTE {@code searched} of the rows of
	 * {@link #SEARCH_INDEXED_ROWS} — the posts the trigram index finds by {@code :pattern}, the word's pattern, with
	 * every word —, then {@code matching}: those of them with a target of {@code :kind} and {@code :direction}, each a
	 * condition only when given ({@code null} is none). {@code AS MATERIALIZED} looks needless but is the shape: it
	 * keeps the planner from merging the search into the targets' condition, which would give it the way through the
	 * texts of every post again ({@code context/changes/search-target-feed-cost/research.md}). Its own conditions on
	 * the targets, not {@link #MATCHING_TARGETS}, whose {@code :pattern} is the quote's: a filter with a quote never
	 * takes this text ({@link PostFilter#searchesByWordFirst()}).
	 */
	String SEARCH_TARGET_INDEXED_START = "WITH searched AS MATERIALIZED (" + SEARCH_INDEXED_ROWS + "),"
			+ " matching AS MATERIALIZED (SELECT s.id, s.published_at, s.investment FROM searched s"
			+ " WHERE EXISTS (SELECT 1 FROM post_targets t WHERE t.post_id = s.id"
			+ " AND (CAST(:kind AS text) IS NULL OR t.kind = CAST(:kind AS text))"
			+ " AND (CAST(:direction AS text) IS NULL OR t.direction = CAST(:direction AS text)))";

	/**
	 * A search with a target condition that starts from the word: {@link #SEARCH_TARGET_INDEXED_START}; each post once,
	 * however many of its targets match, and only an investment post has targets, so both counts are equal. Its cost
	 * grows with the posts with the word.
	 */
	String SEARCH_TARGET_FEED_INDEXED = SEARCH_TARGET_INDEXED_START + SEARCH_PAGE_END;

	/** {@link #SEARCH_TARGET_FEED_INDEXED} oldest first. */
	String SEARCH_TARGET_FEED_INDEXED_OLDEST = SEARCH_TARGET_INDEXED_START + SEARCH_PAGE_END_OLDEST;

	/** {@link #SEARCH_FEED_INDEXED}, with the values {@link #findSearchedPage} binds. */
	@Query(value = SEARCH_FEED_INDEXED, nativeQuery = true)
	List<Object[]> findSearchFeedIndexed(String stage, String pattern, @Nullable Instant publishedFrom,
			@Nullable Instant publishedBefore, String w1, String w2, String w3, String w4, String w5, String w6,
			String w7, String w8, String w9, String w10, boolean investmentOnly, int size, int offset);

	/** {@link #SEARCH_FEED_INDEXED_OLDEST}, with the values {@link #findSearchedPage} binds. */
	@Query(value = SEARCH_FEED_INDEXED_OLDEST, nativeQuery = true)
	List<Object[]> findSearchFeedIndexedOldest(String stage, String pattern, @Nullable Instant publishedFrom,
			@Nullable Instant publishedBefore, String w1, String w2, String w3, String w4, String w5, String w6,
			String w7, String w8, String w9, String w10, boolean investmentOnly, int size, int offset);

	/** {@link #SEARCH_FEED_SCANNED}, with the values {@link #findSearchedPage} binds. */
	@Query(value = SEARCH_FEED_SCANNED, nativeQuery = true)
	List<Object[]> findSearchFeedScanned(String stage, @Nullable Instant publishedFrom,
			@Nullable Instant publishedBefore, String w1, String w2, String w3, String w4, String w5, String w6,
			String w7, String w8, String w9, String w10, boolean investmentOnly, int size, int offset);

	/** {@link #SEARCH_FEED_SCANNED_OLDEST}, with the values {@link #findSearchedPage} binds. */
	@Query(value = SEARCH_FEED_SCANNED_OLDEST, nativeQuery = true)
	List<Object[]> findSearchFeedScannedOldest(String stage, @Nullable Instant publishedFrom,
			@Nullable Instant publishedBefore, String w1, String w2, String w3, String w4, String w5, String w6,
			String w7, String w8, String w9, String w10, boolean investmentOnly, int size, int offset);

	/** {@link #SEARCH_TARGET_FEED}, with the values {@link #findSearchedPage} binds. */
	@Query(value = SEARCH_TARGET_FEED, nativeQuery = true)
	List<Object[]> findSearchTargetFeed(@Nullable String pattern, @Nullable String kind, @Nullable String direction,
			@Nullable Instant publishedFrom, @Nullable Instant publishedBefore, @Nullable String target, String w1,
			String w2, String w3, String w4, String w5, String w6, String w7, String w8, String w9, String w10,
			boolean investmentOnly, int size, int offset);

	/** {@link #SEARCH_TARGET_FEED_OLDEST}, with the values {@link #findSearchedPage} binds. */
	@Query(value = SEARCH_TARGET_FEED_OLDEST, nativeQuery = true)
	List<Object[]> findSearchTargetFeedOldest(@Nullable String pattern, @Nullable String kind,
			@Nullable String direction, @Nullable Instant publishedFrom, @Nullable Instant publishedBefore,
			@Nullable String target, String w1, String w2, String w3, String w4, String w5, String w6, String w7,
			String w8, String w9, String w10, boolean investmentOnly, int size, int offset);

	/** {@link #SEARCH_TARGET_FEED_INDEXED}, with the values {@link #findSearchedPage} binds. */
	@Query(value = SEARCH_TARGET_FEED_INDEXED, nativeQuery = true)
	List<Object[]> findSearchTargetFeedIndexed(String stage, String pattern, @Nullable Instant publishedFrom,
			@Nullable Instant publishedBefore, @Nullable String kind, @Nullable String direction, String w1, String w2,
			String w3, String w4, String w5, String w6, String w7, String w8, String w9, String w10,
			boolean investmentOnly, int size, int offset);

	/** {@link #SEARCH_TARGET_FEED_INDEXED_OLDEST}, with the values {@link #findSearchedPage} binds. */
	@Query(value = SEARCH_TARGET_FEED_INDEXED_OLDEST, nativeQuery = true)
	List<Object[]> findSearchTargetFeedIndexedOldest(String stage, String pattern, @Nullable Instant publishedFrom,
			@Nullable Instant publishedBefore, @Nullable String kind, @Nullable String direction, String w1, String w2,
			String w3, String w4, String w5, String w6, String w7, String w8, String w9, String w10,
			boolean investmentOnly, int size, int offset);

	/**
	 * Every target of the posts published in {@code [from, until)}, one row each ({@link TargetStance}: the post, the
	 * target's position, the post's publication, the anchor's text, its key — {@code post_targets.target_key}, the
	 * anchor normalized by {@code text/AnchorText}'s rule in the database (V19) —, the target's kind and the direction
	 * of the author's stance), for the catalogue of targets and a target's card ({@link TargetCatalog}): the facts of
	 * the posts' latest {@code ok} assessments ({@code post_targets}, {@link PostFacts}), which only an assessed
	 * investment post has, so no scope changes the rows. The kind and the direction are their table's closed sets.
	 * <p>
	 * A stream read in pages of {@value #TARGET_STANCES_FETCH_SIZE} rows, so the caller groups the targets without
	 * holding the rows: it needs an open transaction and must be closed.
	 */
	default Stream<TargetStance> findTargetStances(Instant from, Instant until) {
		return findTargetStancesWith(from, until)
			.map(row -> new TargetStance((UUID) row[0], ((Number) row[4]).intValue(), (Instant) row[5],
					(String) row[1], (String) row[6], TargetKind.fromValue((String) row[2]),
					Direction.fromValue((String) row[3])));
	}

	/** The rows {@link #findTargetStances} fetches from Postgres at a time. */
	int TARGET_STANCES_FETCH_SIZE = 500;

	/**
	 * {@link #findTargetStances}: the targets whose copy of the post's {@code published_at} is in
	 * {@code [:from, :until)}, from the table of targets alone; rows of {@code (post id, anchor's text, kind,
	 * direction, ordinal, published_at, key)}, the key the column {@code target_key} (V19).
	 */
	String TARGET_STANCES = "SELECT t.post_id, t.quote, t.kind, t.direction, t.ordinal, t.published_at,"
			+ " t.target_key FROM post_targets t WHERE t.published_at >= :from AND t.published_at < :until";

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
	 * How many assessed posts with facts published in {@code [from, until)} each source has in each
	 * {@link PostScope}, for the day's overview (S-59): a source with at least one such post, in {@link Source}'s
	 * order ({@link #SOURCE_COUNTS}).
	 */
	default List<SourceScopeCounts> countPublishedInBySource(Instant from, Instant until) {
		return countSourcesWith(PostStage.ASSESSED.value(), from, until).stream()
			.map(row -> new SourceScopeCounts(Source.fromValue((String) row[0]),
					new ScopeCounts(((Number) row[1]).longValue(), ((Number) row[2]).longValue())))
			.sorted(Comparator.comparing(SourceScopeCounts::source))
			.toList();
	}

	/**
	 * The counts of {@link #PERIOD_COUNTS} per source: rows of {@code (source, investment, all)}. The range of the
	 * index {@code ix_posts_stage_published}, and the rows of {@code posts} it finds, as {@code source} is not in the
	 * index (a day's posts: about 480).
	 */
	String SOURCE_COUNTS = "SELECT p.source, count(*) FILTER (WHERE p.investment), count(*)" + WITH_FACTS
			+ " AND p.published_at >= :from AND p.published_at < :until GROUP BY p.source";

	/** {@link #SOURCE_COUNTS}: rows of {@code (source, investment, all)}. */
	@Query(value = SOURCE_COUNTS, nativeQuery = true)
	List<Object[]> countSourcesWith(String stage, Instant from, Instant until);

	/**
	 * The latest {@code published_at} of an assessed post with facts published before {@code before}, of either
	 * scope: the day's overview's earlier day with posts (S-59, {@link #LATEST_BEFORE}); empty when there is none.
	 */
	default Optional<Instant> findLatestPublishedBefore(Instant before) {
		return findLatestPublishedBeforeWith(PostStage.ASSESSED.value(), before).stream().findFirst();
	}

	/**
	 * The {@code published_at} of the newest post of {@link #WITH_FACTS} published before {@code :before}, from the
	 * index {@code ix_posts_stage_published} alone ({@code investment} is in its {@code INCLUDE}); no row when there
	 * is none.
	 */
	String LATEST_BEFORE = "SELECT p.published_at" + WITH_FACTS
			+ " AND p.published_at < :before ORDER BY p.published_at DESC LIMIT 1";

	/** {@link #LATEST_BEFORE}, with the values {@link #findLatestPublishedBefore} binds. */
	@Query(value = LATEST_BEFORE, nativeQuery = true)
	List<Instant> findLatestPublishedBeforeWith(String stage, Instant before);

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
