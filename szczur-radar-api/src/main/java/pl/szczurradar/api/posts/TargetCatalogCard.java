package pl.szczurradar.api.posts;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * One target's card ({@link TargetCatalog#card}, S-58).
 *
 * @param row the key's row, as the catalogue counts it; {@code null} when no post of the period names the key
 * @param counts the posts of each scope naming the key: equal in both (contract-v2.md D15), as the catalogue's
 *     counts with a name's condition
 * @param statements the key's newest posts, newest first, at most {@link TargetCatalog#CARD_STATEMENTS}
 */
public record TargetCatalogCard(@Nullable TargetRow row, ScopeCounts counts, List<Statement> statements) {

	/**
	 * A post naming the key, with the author's different stances on it.
	 *
	 * @param stances in the order of the targets in the assessment
	 */
	public record Statement(CardPost post, List<TargetTally.StanceFact> stances) {
	}

}
