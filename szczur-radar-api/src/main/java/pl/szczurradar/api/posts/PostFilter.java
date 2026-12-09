package pl.szczurradar.api.posts;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.text.Whitespace;

/**
 * The feed filter: conditions on one target of a post's latest {@code ok} assessment (FR-011a) and bounds of
 * the post's publication time (FR-035), each {@code null} when not given. A filter without conditions is no
 * filter ({@link #isEmpty()}). The bounds are instants: the caller turns its calendar's days into them.
 *
 * @param quote text the target's {@code anchor.quote} contains, case-insensitively; stripped of white space
 *     (§10 set) at both ends, and {@code null} when nothing is left
 * @param kind the target's {@code kind}
 * @param direction the {@code direction} of the author's stance on that target
 * @param publishedFrom the earliest {@code published_at} kept, inclusive
 * @param publishedBefore the end of the kept {@code published_at}, exclusive
 */
public record PostFilter(@Nullable String quote, @Nullable TargetKind kind, @Nullable Direction direction,
		@Nullable Instant publishedFrom, @Nullable Instant publishedBefore) {

	/**
	 * The most characters (UTF-16 units, before white space is stripped) the feed's {@code q} may have; the
	 * {@code @Size} of the route. The SPA's {@code MAX_QUERY_LENGTH} copies it ({@code rules.json}).
	 */
	public static final int MAX_QUERY_LENGTH = 100;

	/** The escape character of {@link #quotePattern()}, named in the query's {@code ESCAPE}. */
	public static final String LIKE_ESCAPE = "!";

	public PostFilter {
		if (quote != null) {
			quote = Whitespace.strip(quote);
			if (quote.isEmpty()) {
				quote = null;
			}
		}
	}

	/** Whether no condition is given: the feed as without a filter. */
	public boolean isEmpty() {
		return !hasTargetCondition() && publishedFrom == null && publishedBefore == null;
	}

	/** Whether a condition on a target is given ({@link #quote()}, {@link #kind()} or {@link #direction()}). */
	public boolean hasTargetCondition() {
		return quote != null || kind != null || direction != null;
	}

	/**
	 * The {@code LIKE} pattern "contains {@link #quote()}": {@code %}, {@code _} and {@link #LIKE_ESCAPE}
	 * escaped, so they match only themselves; {@code null} without a quote. The query compares it, lower-cased by
	 * the database, with the quote's lower-case copy, so case does not matter.
	 */
	public @Nullable String quotePattern() {
		if (quote == null) {
			return null;
		}
		String escaped = quote.replace(LIKE_ESCAPE, LIKE_ESCAPE + LIKE_ESCAPE)
			.replace("%", LIKE_ESCAPE + "%")
			.replace("_", LIKE_ESCAPE + "_");
		return "%" + escaped + "%";
	}

}
