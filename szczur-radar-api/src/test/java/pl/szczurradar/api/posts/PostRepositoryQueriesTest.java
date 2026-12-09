package pl.szczurradar.api.posts;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * The text of the feed's queries, pinned as {@code measurement/ReadCostProbe} measured it when the feed began to read
 * the facts of the assessments (target-projection, phase 3): two texts chosen in Java — without a target condition
 * the index of {@code posts}, with one the table of targets alone, the pattern lower-cased once by the database —,
 * and each page choosing its posts' ids before it reads their rows. A shape that looks equal can plan otherwise (a
 * switch {@code IS NULL OR EXISTS}, {@code lower()} of the parameter at every row, the rows of {@code posts} read
 * before the page is cut), so the SQL is the same byte for byte as measured.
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
			+ " OR t.published_at < CAST(:publishedBefore AS timestamptz))";

	private static final String PAGE_END = ") page JOIN posts p ON p.id = page.id"
			+ " ORDER BY page.published_at DESC, page.id DESC";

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

}
