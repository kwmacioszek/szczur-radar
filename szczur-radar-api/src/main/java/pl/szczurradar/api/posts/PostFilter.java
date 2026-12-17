package pl.szczurradar.api.posts;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.text.Whitespace;

/**
 * The feed filter: conditions on one target of a post's latest {@code ok} assessment (FR-011a: its text, kind,
 * direction and key), bounds of the post's publication time (FR-035) and words of its title and body (FR-036), each
 * {@code null} when not given. A filter without conditions is no filter ({@link #isEmpty()}). The bounds are instants:
 * the caller turns its calendar's days into them.
 *
 * @param quote text the target's {@code anchor.quote} contains, case-insensitively; stripped of white space
 *     (§10 set) at both ends, and {@code null} when nothing is left
 * @param kind the target's {@code kind}
 * @param direction the {@code direction} of the author's stance on that target
 * @param publishedFrom the earliest {@code published_at} kept, inclusive
 * @param publishedBefore the end of the kept {@code published_at}, exclusive
 * @param search the words the post's title or body contains, each as a part of it, ignoring case and Polish letters
 *     ({@link #searchWords()}); stripped of white space (§10 set) at both ends, and {@code null} when nothing is left
 * @param target the target's key, equal to it, not contained: {@code post_targets.target_key}, the anchor normalized by
 *     {@code text/AnchorText}'s rule ({@code orlen} is neither {@code pkn orlen} nor {@code orlenu}); the caller
 *     normalizes it ({@code posts/api/TargetKey}), so it is kept as given
 */
public record PostFilter(@Nullable String quote, @Nullable TargetKind kind, @Nullable Direction direction,
		@Nullable Instant publishedFrom, @Nullable Instant publishedBefore, @Nullable String search,
		@Nullable String target) {

	/**
	 * The most characters (UTF-16 units, before white space is stripped) the feed's {@code q} and {@code search} may
	 * have; the {@code @Size} of the route. The SPA's {@code MAX_QUERY_LENGTH} copies it ({@code rules.json}).
	 */
	public static final int MAX_QUERY_LENGTH = 100;

	/**
	 * The most words {@link #searchWords()} may have: the word slots of the feed's search queries
	 * ({@link PostRepository#findAssessedPage}). The SPA's copy is {@code feedSearchMaxWords} in {@code rules.json}.
	 */
	public static final int MAX_SEARCH_WORDS = 10;

	/**
	 * The shortest run of letters or digits a word needs to be searched by the trigram index: {@code pg_trgm} takes
	 * its trigrams from such runs alone, so a word without one would read almost every row from the index.
	 */
	static final int MIN_INDEXED_RUN = 3;

	/** The escape character of {@link #quotePattern()}, named in the query's {@code ESCAPE}. */
	public static final String LIKE_ESCAPE = "!";

	public PostFilter {
		quote = stripped(quote);
		search = stripped(search);
	}

	/** {@code text} without white space (§10 set) at both ends; {@code null} for nothing left. */
	private static @Nullable String stripped(@Nullable String text) {
		if (text == null) {
			return null;
		}
		String stripped = Whitespace.strip(text);
		return stripped.isEmpty() ? null : stripped;
	}

	/** Whether no condition is given: the feed as without a filter. */
	public boolean isEmpty() {
		return !hasTargetCondition() && publishedFrom == null && publishedBefore == null && search == null;
	}

	/**
	 * Whether a condition on a target is given ({@link #quote()}, {@link #kind()}, {@link #direction()} or
	 * {@link #target()}).
	 */
	public boolean hasTargetCondition() {
		return quote != null || kind != null || direction != null || target != null;
	}

	/**
	 * The {@code LIKE} pattern "contains {@link #quote()}": {@code %}, {@code _} and {@link #LIKE_ESCAPE}
	 * escaped, so they match only themselves; {@code null} without a quote. The query compares it, lower-cased by
	 * the database, with the quote's lower-case copy, so case does not matter.
	 */
	public @Nullable String quotePattern() {
		return quote == null ? null : contains(quote);
	}

	/**
	 * The words of {@link #search()} in the order typed: its white space (§10 set) normalized
	 * ({@link Whitespace#normalize}), then split at each space, so no word holds white space; none without a search.
	 */
	public List<String> searchWords() {
		return search == null ? List.of() : List.of(Whitespace.normalize(search).split(" "));
	}

	/**
	 * The word of {@link #searchWords()} the trigram index can find: the one with the longest run of letters or
	 * digits ({@link Character#isLetterOrDigit(int)}), the first of equal ones, if that run has at least
	 * {@value #MIN_INDEXED_RUN} of them; {@code null} when no word has such a run ({@code ai}, {@code s&p},
	 * {@code c++}). The longest run, not the longest word: its trigrams are the fewest posts to read.
	 */
	public @Nullable String indexWord() {
		String chosen = null;
		int longest = MIN_INDEXED_RUN - 1;
		for (String word : searchWords()) {
			int run = longestAlphanumericRun(word);
			if (run > longest) {
				chosen = word;
				longest = run;
			}
		}
		return chosen;
	}

	/**
	 * The {@code LIKE} pattern "contains {@link #indexWord()}", escaped as {@link #quotePattern()}; {@code null}
	 * without an index word. The database folds it as the searched text ({@code search_fold}) after the escape:
	 * folding makes none of {@code %}, {@code _} or {@link #LIKE_ESCAPE}.
	 */
	public @Nullable String searchPattern() {
		String word = indexWord();
		return word == null ? null : contains(word);
	}

	/**
	 * Whether a search with a target condition starts from the posts with the word the trigram index can find
	 * ({@link PostRepository#SEARCH_TARGET_FEED_INDEXED}), not from the matching targets
	 * ({@link PostRepository#SEARCH_TARGET_FEED}): only with an index word ({@link #searchPattern()}) and exactly one
	 * condition on a target, its {@link #kind()} or its {@link #direction()}, without {@link #quote()},
	 * {@link #target()} or a publication bound. One such condition can be wide (the kind {@code company} alone: two in
	 * five of the probe's posts), and then the posts with the word are usually fewer to read than the posts of the
	 * matching targets; both of them, a quote, a key or the bounds narrow the targets, which are then the cheaper start.
	 * The rule does not know how wide the value is, so a narrow one pays for every post with a frequent word:
	 * {@code nie} with the kind {@code unknown} went from 50 to about 399 ms (psql on the probe's data), accepted
	 * because it stays under the probe's threshold. The kind alone is measured by {@code measurement/ReadCostProbe} on
	 * both plans ({@code context/changes/search-target-feed-cost/evidence/read-cost-after.md}), the direction alone and
	 * the narrow kinds once in psql ({@code research.md} and {@code reviews/plan-review.md} there).
	 */
	public boolean searchesByWordFirst() {
		return searchPattern() != null && quote == null && target == null && publishedFrom == null
				&& publishedBefore == null && (kind == null) != (direction == null);
	}

	/** The most letters or digits in a row in {@code word}, by code point. */
	static int longestAlphanumericRun(String word) {
		int longest = 0;
		int run = 0;
		for (int i = 0; i < word.length();) {
			int codePoint = word.codePointAt(i);
			i += Character.charCount(codePoint);
			run = Character.isLetterOrDigit(codePoint) ? run + 1 : 0;
			longest = Math.max(longest, run);
		}
		return longest;
	}

	/** The {@code LIKE} pattern "contains {@code text}", with {@code %}, {@code _} and {@link #LIKE_ESCAPE} escaped. */
	private static String contains(String text) {
		String escaped = text.replace(LIKE_ESCAPE, LIKE_ESCAPE + LIKE_ESCAPE)
			.replace("%", LIKE_ESCAPE + "%")
			.replace("_", LIKE_ESCAPE + "_");
		return "%" + escaped + "%";
	}

}
