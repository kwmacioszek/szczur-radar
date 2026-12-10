package pl.szczurradar.api.posts;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The catalogue of targets (FR-037, FR-038, S-57): the targets of the latest {@code ok} assessments of the posts
 * published in a period, counted by {@link TargetTally}. It reads their facts ({@link PostFacts}: the table of
 * targets and the posts' investment flag), never the assessments. Read only; nothing here is stored.
 *
 * <ul>
 *   <li><b>Period:</b> the calendar days {@code [from, to]} in the caller's zone, as
 *       {@code [start of from, start of to + 1)} of {@code posts.published_at}. The zone comes from the caller
 *       ({@code pipeline/PipelineRunService.ZONE}): {@code posts/} imports nothing from {@code pipeline/}.</li>
 *   <li><b>Scope:</b> it changes nothing here. Only an investment post has targets ({@link PostFacts}:
 *       contract-v2.md D15 on the facts — a post {@code not_investment_related} has none, nor has the prefilter's),
 *       so the rows are the same in both scopes, and the counts of both scopes come together.</li>
 *   <li><b>Counts of the scopes:</b> without a name's condition, the posts of the period in each scope, with
 *       targets or without ({@link PostRepository#countPublishedIn}); with one, the posts with a target whose key
 *       meets it, counted from the tally, equal in both scopes by D15.</li>
 * </ul>
 */
@Component
public class TargetCatalog {

	private final PostRepository posts;

	public TargetCatalog(PostRepository posts) {
		this.posts = posts;
	}

	/**
	 * A page of the catalogue of {@code [from, to]} in {@code zone}: the targets grouped by key, filtered by
	 * {@code q}, in {@code order}, and the counts of both scopes; one read-only transaction, the targets read as a
	 * stream and counted as they come, none of them held.
	 *
	 * @param scope the scope the route shows; the same rows and counts in both (above)
	 * @param q the name's condition ({@link TargetTally#nameCondition}); {@code null} or blank is none
	 * @param page from 0
	 * @param size from 1
	 */
	@Transactional(readOnly = true)
	public TargetCatalogPage page(LocalDate from, LocalDate to, ZoneId zone, PostScope scope, @Nullable String q,
			TargetOrder order, int page, int size) {
		Instant start = AssessmentQuality.startOf(from, zone);
		Instant until = AssessmentQuality.startOf(to.plusDays(1), zone);
		TargetTally tally = new TargetTally();
		try (Stream<TargetStance> targets = posts.findTargetStances(start, until)) {
			targets.forEach(tally::add);
		}
		TargetTally.Page found = tally.page(q, order, page, size);
		Predicate<String> named = TargetTally.nameCondition(q);
		ScopeCounts counts;
		if (named == null) {
			counts = posts.countPublishedIn(start, until);
		}
		else {
			long matching = tally.posts(named).size();
			counts = new ScopeCounts(matching, matching);
		}
		return new TargetCatalogPage(found.items(), found.total(), counts);
	}

}
