package pl.szczurradar.api.posts;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import pl.szczurradar.api.agents.assessor.AssessmentResult;
import pl.szczurradar.api.agents.assessor.Provenance;
import pl.szczurradar.api.agents.assessor.contract.Relevance;

/**
 * The facts of a post's assessment (target-projection), which the list of posts and the catalogue of targets read
 * instead of the latest {@code ok} assessment's JSON, and the one place in the code that derives them:
 * <ul>
 *   <li>{@code posts.investment} — the one rule of {@link PostScope#INVESTMENT}: the assessment is not the
 *   prefilter's and its relevance is not {@code not_investment_related} ({@code IS DISTINCT FROM}, so an output
 *   without one is in; a model's {@code unclear} is in); {@code NULL} is no facts;</li>
 *   <li>{@code post_targets} — only for an investment post (contract-v2.md D15 on the facts): each element of the
 *   assessment's {@code targets}, its position ({@code ordinal}, from 1), the anchor's text, the kind, the direction
 *   of the author's stance and a copy of the post's {@code published_at}; {@code quote_lower} is the database's.</li>
 * </ul>
 * Only an {@code assessed} post has facts ({@code ck_posts_investment_stage}), written once: the application never
 * deletes or overwrites them ({@code PostTransitions.record} writes them with the assessment, the server's start
 * the missing ones). Migration {@code V17} has its own frozen copy of these statements for its backfill, which
 * {@code persistence/V17BackfillIT} compares with this class. Values are bound from their enums, never written
 * into the SQL. Besides {@code PostTransitions}, this is the only writer of {@code posts}, and only of
 * {@code investment}: {@code updated_at} stays.
 */
@Component
public class PostFacts {

	/** How many posts' latest assessments {@link #projectMissing} reads at a time (one bound parameter each). */
	static final int MISSING_CHUNK = 1_000;

	/**
	 * One statement, so the facts are written whole or not at all, also outside a transaction: the post's flag from
	 * the assessment {@code :assessment} — only for an {@code assessed} post without facts and an {@code ok}
	 * assessment of that post —, then, for an investment post, its targets; it returns the posts it gave facts
	 * (0 or 1). The {@code CASE} keeps {@code jsonb_array_elements} off anything but an array. A target the
	 * table refuses (a kind or direction outside its {@code CHECK}, no anchor's text) fails the whole statement.
	 */
	private static final String PROJECT = "WITH projected AS (UPDATE posts p SET investment ="
			+ " (a.result_source <> :prefilter AND (a.output ->> 'relevance') IS DISTINCT FROM :irrelevant)"
			+ " FROM assessments a WHERE p.id = :post AND p.stage = :assessed AND p.investment IS NULL"
			+ " AND a.id = :assessment AND a.post_id = p.id AND a.status = :ok"
			+ " RETURNING p.id, p.investment, p.published_at, a.output),"
			+ " targets AS (INSERT INTO post_targets (post_id, ordinal, published_at, quote, kind, direction)"
			+ " SELECT projected.id, t.ordinal, projected.published_at, t.target -> 'anchor' ->> 'quote',"
			+ " t.target ->> 'kind', t.target -> 'stance' ->> 'direction' FROM projected"
			+ " CROSS JOIN LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(projected.output -> 'targets') = 'array'"
			+ " THEN projected.output -> 'targets' ELSE CAST('[]' AS jsonb) END) WITH ORDINALITY AS t (target, ordinal)"
			+ " WHERE projected.investment)"
			+ " SELECT count(*) FROM projected";

	private final JdbcClient jdbc;

	private final AssessmentRepository assessments;

	PostFacts(JdbcClient jdbc, AssessmentRepository assessments) {
		this.jdbc = jdbc;
		this.assessments = assessments;
	}

	/**
	 * Writes the facts of the post {@code postId} from its {@code ok} assessment {@code assessmentId}: its
	 * investment flag and, for an investment post, its targets. A post that already has facts, is not
	 * {@code assessed}, or whose {@code ok} assessment this is not stays as it is. One statement: a database error
	 * leaves no fact.
	 *
	 * @return whether it wrote the facts
	 */
	public boolean project(UUID postId, UUID assessmentId) {
		return jdbc.sql(PROJECT)
			.param("prefilter", Provenance.Source.PREFILTER.value())
			.param("irrelevant", Relevance.NOT_INVESTMENT_RELATED.value())
			.param("post", postId)
			.param("assessed", PostStage.ASSESSED.value())
			.param("assessment", assessmentId)
			.param("ok", AssessmentResult.Status.OK.value())
			.query(Long.class)
			.single() == 1;
	}

	/**
	 * Writes the facts of every {@code assessed} post that has none (one an older instance assessed during a
	 * deploy) from its latest {@code ok} assessment ({@link AssessmentRepository#findLatestOk}, the one rule of
	 * "latest"); a post without one is left as it is. In the caller's transaction, if any.
	 *
	 * @return how many posts got their facts
	 */
	public int projectMissing() {
		List<UUID> missing = jdbc.sql("SELECT id FROM posts WHERE stage = :assessed AND investment IS NULL ORDER BY id")
			.param("assessed", PostStage.ASSESSED.value())
			.query(UUID.class)
			.list();
		int projected = 0;
		for (int from = 0; from < missing.size(); from += MISSING_CHUNK) {
			for (Assessment latest : assessments
				.findLatestOk(missing.subList(from, Math.min(from + MISSING_CHUNK, missing.size())))) {
				if (project(latest.getPostId(), latest.getId())) {
					projected++;
				}
			}
		}
		return projected;
	}

}
