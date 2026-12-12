package pl.szczurradar.api.posts;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import pl.szczurradar.api.agents.assessor.contract.Assertiveness;
import pl.szczurradar.api.agents.assessor.contract.AssessmentOutputV2;
import pl.szczurradar.api.agents.assessor.contract.Target;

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

	/** The most statements a target's card shows: its newest posts. */
	public static final int CARD_STATEMENTS = 20;

	/**
	 * The most UTF-16 units a card's {@code key} may have before it is normalized. Loose on purpose: an anchor has
	 * up to {@link PostFilter#MAX_QUERY_LENGTH} code points (contract-v2, counted as code points, never
	 * {@code String.length()}), and its key may grow in normalizing ({@code İ} lower-cased is two code points), so a
	 * key of the catalogue never reaches it, while a request cannot send an unbounded text. The SPA's
	 * {@code TARGET_KEY_MAX_LENGTH} copies it ({@code rules.json}).
	 */
	public static final int MAX_KEY_LENGTH = 4 * PostFilter.MAX_QUERY_LENGTH;

	private final PostRepository posts;

	private final AssessmentRepository assessments;

	public TargetCatalog(PostRepository posts, AssessmentRepository assessments) {
		this.posts = posts;
		this.assessments = assessments;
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

	/**
	 * The card of the key {@code key} in {@code [from, to]} in {@code zone} (S-58): the key's row of the catalogue
	 * ({@link TargetTally#card}, the same targets streamed, only the key's held), the counts of both scopes (the
	 * key's posts in each, equal by D15) and its {@value #CARD_STATEMENTS} newest posts, each with what the card
	 * shows of it ({@link PostRepository#findCardPosts}) and the author's different stances on the key — whether one
	 * is hedged comes from the post's latest {@code ok} assessment ({@link AssessmentRepository#findLatestOk},
	 * {@link #hedgedAt}), the only read of the assessments. One read-only transaction in {@code REPEATABLE READ}, so
	 * the facts and the assessments are of one snapshot (the facts are always those of that assessment: a cheap
	 * safeguard). A key no post of the period names is a card without a row, with zero counts and no statements.
	 *
	 * @param scope the scope the route shows; the same card in both (above)
	 * @param key a key: normalized by {@code text/AnchorText.normalize}
	 */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public TargetCatalogCard card(LocalDate from, LocalDate to, ZoneId zone, PostScope scope, String key) {
		Instant start = AssessmentQuality.startOf(from, zone);
		Instant until = AssessmentQuality.startOf(to.plusDays(1), zone);
		Optional<TargetTally.Card> found;
		try (Stream<TargetStance> targets = posts.findTargetStances(start, until)) {
			found = TargetTally.card(key, targets, CARD_STATEMENTS);
		}
		if (found.isEmpty()) {
			return new TargetCatalogCard(null, new ScopeCounts(0, 0), List.of());
		}
		TargetTally.Card card = found.get();
		List<UUID> ids = card.newest().stream().map(TargetTally.PostTargets::postId).toList();
		Map<UUID, CardPost> shown = posts.findCardPosts(ids)
			.stream()
			.collect(Collectors.toMap(CardPost::id, Function.identity()));
		Map<UUID, Assessment> latestOk = assessments.findLatestOk(ids)
			.stream()
			.collect(Collectors.toMap(Assessment::getPostId, Function.identity()));
		List<TargetCatalogCard.Statement> statements = card.newest().stream().map(post -> {
			Assessment latest = latestOk.get(post.postId());
			IntPredicate hedged = hedgedAt(latest == null ? null : latest.getOutput());
			return new TargetCatalogCard.Statement(
					Objects.requireNonNull(shown.get(post.postId()), "the post of a target"),
					TargetTally.stances(post.targets(), hedged));
		}).toList();
		long named = card.row().posts();
		return new TargetCatalogCard(card.row(), new ScopeCounts(named, named), statements);
	}

	/**
	 * Whether the target at {@code ordinal} (from 1, {@code post_targets.ordinal}) of {@code output} is hedged:
	 * {@code targets[ordinal - 1].stance.assertiveness} is {@link Assertiveness#HEDGED}. Its {@code null}
	 * (contract-v2.md §7.2: {@code mixed}, {@code unclear}, {@code not_expressed}), no output and no such target are
	 * not hedged.
	 */
	public static IntPredicate hedgedAt(@Nullable AssessmentOutputV2 output) {
		if (output == null) {
			return ordinal -> false;
		}
		List<Target> targets = output.targets();
		return ordinal -> ordinal >= 1 && ordinal <= targets.size()
				&& targets.get(ordinal - 1).stance().assertiveness() == Assertiveness.HEDGED;
	}

}
