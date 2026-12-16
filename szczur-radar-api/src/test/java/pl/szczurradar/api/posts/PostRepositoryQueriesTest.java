package pl.szczurradar.api.posts;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The text of the feed's queries, pinned as {@code measurement/ReadCostProbe} measured it when the feed began to read
 * the facts of the assessments (target-projection, phase 3): two texts chosen in Java — without a target condition
 * the index of {@code posts}, with one the table of targets alone, the pattern lower-cased once by the database —,
 * and each page choosing its posts' ids before it reads their rows. A shape that looks equal can plan otherwise (a
 * switch {@code IS NULL OR EXISTS}, {@code lower()} of the parameter at every row, the rows of {@code posts} read
 * before the page is cut), so the SQL is the same byte for byte as measured.
 * <p>
 * Since S-54 each page has a text oldest first too ({@link PostOrder#OLDEST}): the same text with both columns of both
 * {@code ORDER BY} ascending, and nothing else changed, so the index is read backwards and the page's posts come in
 * the order of its ids.
 * <p>
 * Since {@code target-exact-feed-filter} the targets' conditions end with the target's key, equal to
 * {@code target_key} (the feed's {@code target}), in the same text as the others: an empty condition like
 * {@code :kind}'s, measured again by {@code ReadCostProbe} on every route with a target condition.
 * <p>
 * This copy pins the measured text only; it is not a second definition of the feed. A change of the feed's SQL made
 * on purpose updates the copy here in the same commit, after measuring its routes again with {@code ReadCostProbe}.
 */
class PostRepositoryQueriesTest {

	private static final String FEED_POSTS = " FROM posts p WHERE p.stage = :stage AND p.investment IS NOT NULL"
			+ " AND (CAST(:publishedFrom AS timestamptz) IS NULL"
			+ " OR p.published_at >= CAST(:publishedFrom AS timestamptz))"
			+ " AND (CAST(:publishedBefore AS timestamptz) IS NULL"
			+ " OR p.published_at < CAST(:publishedBefore AS timestamptz))";

	private static final String MATCHING_TARGETS = " FROM post_targets t WHERE (CAST(:pattern AS text) IS NULL"
			+ " OR t.quote_lower LIKE (SELECT lower(CAST(:pattern AS text))) ESCAPE '!')"
			+ " AND (CAST(:kind AS text) IS NULL OR t.kind = CAST(:kind AS text))"
			+ " AND (CAST(:direction AS text) IS NULL OR t.direction = CAST(:direction AS text))"
			+ " AND (CAST(:publishedFrom AS timestamptz) IS NULL"
			+ " OR t.published_at >= CAST(:publishedFrom AS timestamptz))"
			+ " AND (CAST(:publishedBefore AS timestamptz) IS NULL"
			+ " OR t.published_at < CAST(:publishedBefore AS timestamptz))"
			+ " AND (CAST(:target AS text) IS NULL OR t.target_key = CAST(:target AS text))";

	private static final String PAGE_END = ") page JOIN posts p ON p.id = page.id"
			+ " ORDER BY page.published_at DESC, page.id DESC";

	private static final String PAGE_END_OLDEST = ") page JOIN posts p ON p.id = page.id"
			+ " ORDER BY page.published_at ASC, page.id ASC";

	/** Each page's text newest first, by the text of the same page oldest first. */
	private static final Map<String, String> OLDEST = Map.of(PostRepository.FEED_PAGE_OLDEST, PostRepository.FEED_PAGE,
			PostRepository.TARGET_FEED_PAGE_OLDEST, PostRepository.TARGET_FEED_PAGE,
			PostRepository.SEARCH_FEED_INDEXED_OLDEST, PostRepository.SEARCH_FEED_INDEXED,
			PostRepository.SEARCH_FEED_SCANNED_OLDEST, PostRepository.SEARCH_FEED_SCANNED,
			PostRepository.SEARCH_TARGET_FEED_OLDEST, PostRepository.SEARCH_TARGET_FEED);

	@Test
	void theFeedsPageWithoutATargetConditionIsTheSameText() {
		assertThat(PostRepository.FEED_PAGE).isEqualTo("SELECT p.* FROM (SELECT p.id, p.published_at" + FEED_POSTS
				+ " AND (p.investment OR NOT CAST(:investmentOnly AS boolean))"
				+ " ORDER BY p.published_at DESC, p.id DESC LIMIT :size OFFSET :offset" + PAGE_END);
	}

	@Test
	void theFeedsCountsWithoutATargetConditionAreTheSameText() {
		assertThat(PostRepository.FEED_COUNTS)
			.isEqualTo("SELECT count(*) FILTER (WHERE p.investment), count(*)" + FEED_POSTS);
	}

	@Test
	void theFeedsPageWithATargetConditionIsTheSameText() {
		assertThat(PostRepository.TARGET_FEED_PAGE).isEqualTo("SELECT p.* FROM (SELECT t.post_id AS id, t.published_at"
				+ MATCHING_TARGETS + " GROUP BY t.post_id, t.published_at"
				+ " ORDER BY t.published_at DESC, t.post_id DESC LIMIT :size OFFSET :offset" + PAGE_END);
	}

	@Test
	void theFeedsCountWithATargetConditionIsTheSameText() {
		assertThat(PostRepository.TARGET_FEED_COUNT).isEqualTo("SELECT count(DISTINCT t.post_id)" + MATCHING_TARGETS);
	}

	/**
	 * The end shared by the three searches' texts newest first, which orders and cuts their page (S-56), as measured:
	 * built from smaller constants since S-54, but the same bytes.
	 */
	@Test
	void theSearchesPageEndIsTheSameText() {
		assertThat(PostRepository.SEARCH_PAGE_END).isEqualTo("), counts AS (SELECT count(*) FILTER (WHERE investment)"
				+ " AS investment, count(*) AS all_posts FROM matching),"
				+ " page AS (SELECT id, published_at FROM matching WHERE investment OR NOT CAST(:investmentOnly AS boolean)"
				+ " ORDER BY published_at DESC, id DESC LIMIT :size OFFSET :offset)"
				+ " SELECT c.investment, c.all_posts, page.id FROM counts c LEFT JOIN page ON true"
				+ " ORDER BY page.published_at DESC, page.id DESC");
	}

	@Test
	void theFeedsPageWithoutATargetConditionOldestFirstIsTheSameTextAscending() {
		assertThat(PostRepository.FEED_PAGE_OLDEST).isEqualTo("SELECT p.* FROM (SELECT p.id, p.published_at"
				+ FEED_POSTS + " AND (p.investment OR NOT CAST(:investmentOnly AS boolean))"
				+ " ORDER BY p.published_at ASC, p.id ASC LIMIT :size OFFSET :offset" + PAGE_END_OLDEST);
	}

	@Test
	void theFeedsPageWithATargetConditionOldestFirstIsTheSameTextAscending() {
		assertThat(PostRepository.TARGET_FEED_PAGE_OLDEST).isEqualTo("SELECT p.* FROM (SELECT t.post_id AS id,"
				+ " t.published_at" + MATCHING_TARGETS + " GROUP BY t.post_id, t.published_at"
				+ " ORDER BY t.published_at ASC, t.post_id ASC LIMIT :size OFFSET :offset" + PAGE_END_OLDEST);
	}

	/**
	 * Every text oldest first, the three searches' too, is its text newest first with each {@code DESC} ascending:
	 * both columns of the page's ids and of its rows, nothing else.
	 */
	@Test
	void eachPageOldestFirstDiffersFromItsTextNewestFirstOnlyInTheOrder() {
		OLDEST.forEach((oldest, newest) -> {
			assertThat(newest).as(newest).doesNotContain(" ASC");
			// Four: both columns of both ORDER BY.
			assertThat(newest.split(" DESC", -1)).as(newest).hasSize(5);
			assertThat(oldest).as(oldest).doesNotContain("DESC").isEqualTo(newest.replace(" DESC", " ASC"));
		});
	}

}
