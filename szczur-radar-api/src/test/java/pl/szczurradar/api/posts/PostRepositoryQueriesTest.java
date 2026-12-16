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
 * Since {@code search-target-feed-cost} a search with a target condition has two texts, from the targets and from the
 * word, each with one way for the planner ({@code OFFSET 0}, {@code AS MATERIALIZED}), so that both plans cost alike.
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

	private static final String SEARCH_WORDS = "(CAST(:w1 AS text) = '' OR strpos(p.search_text,"
			+ " (SELECT search_fold(CAST(:w1 AS text)))) > 0)"
			+ " AND (CAST(:w2 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w2 AS text)))) > 0)"
			+ " AND (CAST(:w3 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w3 AS text)))) > 0)"
			+ " AND (CAST(:w4 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w4 AS text)))) > 0)"
			+ " AND (CAST(:w5 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w5 AS text)))) > 0)"
			+ " AND (CAST(:w6 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w6 AS text)))) > 0)"
			+ " AND (CAST(:w7 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w7 AS text)))) > 0)"
			+ " AND (CAST(:w8 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w8 AS text)))) > 0)"
			+ " AND (CAST(:w9 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w9 AS text)))) > 0)"
			+ " AND (CAST(:w10 AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:w10 AS text)))) > 0)";

	private static final String SEARCH_PAGE_END = "), counts AS (SELECT count(*) FILTER (WHERE investment)"
			+ " AS investment, count(*) AS all_posts FROM matching),"
			+ " page AS (SELECT id, published_at FROM matching WHERE investment OR NOT CAST(:investmentOnly AS boolean)"
			+ " ORDER BY published_at DESC, id DESC LIMIT :size OFFSET :offset)"
			+ " SELECT c.investment, c.all_posts, page.id FROM counts c LEFT JOIN page ON true"
			+ " ORDER BY page.published_at DESC, page.id DESC";

	/** Each page's text newest first, by the text of the same page oldest first. */
	private static final Map<String, String> OLDEST = Map.of(PostRepository.FEED_PAGE_OLDEST, PostRepository.FEED_PAGE,
			PostRepository.TARGET_FEED_PAGE_OLDEST, PostRepository.TARGET_FEED_PAGE,
			PostRepository.SEARCH_FEED_INDEXED_OLDEST, PostRepository.SEARCH_FEED_INDEXED,
			PostRepository.SEARCH_FEED_SCANNED_OLDEST, PostRepository.SEARCH_FEED_SCANNED,
			PostRepository.SEARCH_TARGET_FEED_OLDEST, PostRepository.SEARCH_TARGET_FEED,
			PostRepository.SEARCH_TARGET_FEED_INDEXED_OLDEST, PostRepository.SEARCH_TARGET_FEED_INDEXED);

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
	 * The end shared by the four searches' texts newest first, which orders and cuts their page (S-56), as measured:
	 * built from smaller constants since S-54, but the same bytes.
	 */
	@Test
	void theSearchesPageEndIsTheSameText() {
		assertThat(PostRepository.SEARCH_PAGE_END).isEqualTo(SEARCH_PAGE_END);
	}

	/**
	 * The search with a target condition from the targets (search-target-feed-cost, shape E), as measured: the posts of
	 * the matching targets, each once, then each one's text by its key behind {@code OFFSET 0}, without which the
	 * planner may read the texts of every post.
	 */
	@Test
	void theSearchWithATargetConditionFromTheTargetsIsTheSameText() {
		assertThat(PostRepository.SEARCH_TARGET_FEED).isEqualTo("WITH matching AS MATERIALIZED (SELECT t.post_id AS id,"
				+ " t.published_at, true AS investment FROM (SELECT t.post_id, t.published_at" + MATCHING_TARGETS
				+ " GROUP BY t.post_id, t.published_at) t CROSS JOIN LATERAL (SELECT 1 FROM posts p"
				+ " WHERE p.id = t.post_id AND " + SEARCH_WORDS + " OFFSET 0) found" + SEARCH_PAGE_END);
	}

	/**
	 * The search with a target condition from the word (search-target-feed-cost, shape G), as measured: the posts the
	 * trigram index finds with every word, materialized, then those with a target of the kind or the direction; without
	 * {@code AS MATERIALIZED} the planner may read the texts of every post.
	 */
	@Test
	void theSearchWithATargetConditionFromTheWordIsTheSameText() {
		assertThat(PostRepository.SEARCH_TARGET_FEED_INDEXED).isEqualTo("WITH searched AS MATERIALIZED"
				+ " (SELECT p.id, p.published_at, p.investment" + FEED_POSTS
				+ " AND p.search_text LIKE search_fold(CAST(:pattern AS text)) ESCAPE '!' AND " + SEARCH_WORDS + "),"
				+ " matching AS MATERIALIZED (SELECT s.id, s.published_at, s.investment FROM searched s"
				+ " WHERE EXISTS (SELECT 1 FROM post_targets t WHERE t.post_id = s.id"
				+ " AND (CAST(:kind AS text) IS NULL OR t.kind = CAST(:kind AS text))"
				+ " AND (CAST(:direction AS text) IS NULL OR t.direction = CAST(:direction AS text)))"
				+ SEARCH_PAGE_END);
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
	 * Every text oldest first, the four searches' too, is its text newest first with each {@code DESC} ascending:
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
