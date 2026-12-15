package pl.szczurradar.api.posts;

import java.time.LocalDate;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * One day's overview ({@link TargetCatalog#day}, S-59), all of one snapshot.
 *
 * @param counts the day's posts in each scope, with targets or without
 * @param sources the day's posts of each source in each scope: a source with at least one post of the day, in
 *     {@code Source}'s order; the counts of a scope add up to {@code counts}'s
 * @param totals the sums of the rows of the day's catalogue
 * @param top the first {@link TargetCatalog#TOP_TARGETS} rows of the day's catalogue in the order
 *     {@link TargetOrder#POSTS}, each with its {@link TargetCatalog#TOP_STATEMENTS} newest posts
 * @param earlierDay the latest day before it with a post of either scope, in the caller's zone; {@code null} when
 *     the day has a post of either scope, or when no earlier day has one
 */
public record TargetCatalogDay(ScopeCounts counts, List<SourceScopeCounts> sources, TargetTally.Totals totals,
		List<Top> top, @Nullable LocalDate earlierDay) {

	/**
	 * One of the day's first targets.
	 *
	 * @param row its row of the day's catalogue
	 * @param statements its newest posts, newest first, as a card's ({@link TargetCatalogCard.Statement})
	 */
	public record Top(TargetRow row, List<TargetCatalogCard.Statement> statements) {
	}

}
