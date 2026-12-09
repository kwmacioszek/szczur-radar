package pl.szczurradar.api.posts;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * The text of the feed's queries, pinned as it was before the catalogue of targets (S-57) split their shared
 * part ("posts with their latest {@code ok} assessment") into a constant of its own: the feed's SQL is the same
 * byte for byte, so its plans and costs (S-52) still hold. The copy has the publication bounds of S-55 (FR-035),
 * which changed the feed's SQL on purpose and measured it in its own change.
 * <p>
 * This copy pins that refactor only; it is not a second definition of the feed. A change of the feed's SQL made on
 * purpose updates the copy here in the same commit, after measuring its plans again as S-52 did.
 */
class PostRepositoryQueriesTest {

	private static final String FEED = " FROM posts p CROSS JOIN LATERAL (SELECT a.output, a.result_source"
			+ " FROM assessments a WHERE a.post_id = p.id AND a.status = :status"
			+ " ORDER BY a.assessed_at DESC, a.id DESC LIMIT 1) latest"
			+ " WHERE p.stage = :stage AND ((CAST(:pattern AS text) IS NULL AND CAST(:kind AS text) IS NULL"
			+ " AND CAST(:direction AS text) IS NULL)"
			+ " OR EXISTS (SELECT 1 FROM jsonb_array_elements(latest.output -> 'targets') t"
			+ " WHERE (CAST(:pattern AS text) IS NULL"
			+ " OR t -> 'anchor' ->> 'quote' ILIKE CAST(:pattern AS text) ESCAPE '!')"
			+ " AND (CAST(:kind AS text) IS NULL OR t ->> 'kind' = CAST(:kind AS text))"
			+ " AND (CAST(:direction AS text) IS NULL OR t -> 'stance' ->> 'direction' = CAST(:direction AS text))))"
			+ " AND (CAST(:publishedFrom AS timestamptz) IS NULL"
			+ " OR p.published_at >= CAST(:publishedFrom AS timestamptz))"
			+ " AND (CAST(:publishedBefore AS timestamptz) IS NULL"
			+ " OR p.published_at < CAST(:publishedBefore AS timestamptz))";

	private static final String INVESTMENT = "(latest.result_source <> CAST(:prefilter AS text)"
			+ " AND (latest.output ->> 'relevance') IS DISTINCT FROM CAST(:irrelevant AS text))";

	@Test
	void theFeedIsTheSameText() {
		assertThat(PostRepository.FEED).isEqualTo(FEED);
	}

	@Test
	void theInvestmentRuleIsTheSameText() {
		assertThat(PostRepository.INVESTMENT).isEqualTo(INVESTMENT);
	}

	@Test
	void theFeedsPageIsTheSameText() {
		assertThat(PostRepository.FEED_PAGE).isEqualTo("SELECT p.*" + FEED + " AND (NOT CAST(:investmentOnly AS boolean)"
				+ " OR " + INVESTMENT + ") ORDER BY p.published_at DESC, p.id DESC LIMIT :size OFFSET :offset");
	}

	@Test
	void theFeedsCountIsTheSameText() {
		assertThat(PostRepository.FEED_COUNTS).isEqualTo("SELECT count(*) FILTER (WHERE " + INVESTMENT + "), count(*)"
				+ FEED);
	}

}
