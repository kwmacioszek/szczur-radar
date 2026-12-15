package pl.szczurradar.api.text;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The text of a target's anchor ({@code target.anchor.quote}) as targets are compared (FR-011a,
 * {@code context/foundation/prd.md:140}): without case and without leading {@code #}, so {@code #Gielda} and
 * {@code gielda} are one text, while forms ({@code Orlen}, {@code Orlenu}), diacritics ({@code giełda}) and
 * punctuation ({@code #gielda.}) stay apart — a match of text, not a recognition of companies. The one definition:
 * the function {@code target_key()} of migration V19 is its copy in the database, stored as
 * {@code post_targets.target_key}, which the catalogue of targets (S-57), a target's card (S-58), the day's overview
 * (S-59) and the list of posts filtered by a target read, and which {@code TargetKeyRuleIT} keeps equal to this one;
 * the measure "channel as target" (S-60) and the key of a request compute it here, in Java.
 *
 * <p>{@link #namesChannel} is that measure's predicate (FR-033, {@code context/foundation/prd.md:282}): the channel
 * tags of a post — {@code item.channels}, the post's {@code posts.channel} — are never a target
 * ({@code context/foundation/llm-assessment/contract-v2.md} §6.4).
 */
public final class AnchorText {

	/** Leading {@code #} with any §10 white space between them ({@code # #gielda}), taken off together. */
	private static final Pattern LEADING_HASHES = Pattern.compile("^[#" + Whitespace.regexClass() + "]+");

	private static final Pattern SUBREDDIT_PREFIX = Pattern.compile("^/?r/");

	private AnchorText() {
	}

	/**
	 * {@code text} normalized as FR-011a compares anchors: Unicode NFC first, as {@link LanguageEvidence} does (a
	 * decomposed {@code Ś}, {@code S} + U+0301, is the composed one), white space of contract-v2.md §10 normalized
	 * ({@link Whitespace#normalize}), lower case in {@link Locale#ROOT}, every leading {@code #} taken off, also with
	 * white space between them, white space normalized again (so {@code # gielda} and {@code # #gielda} are
	 * {@code gielda}), and NFC again at the end. Nothing else changes: no diacritics folded, no
	 * punctuation taken off, no {@code r/} taken off ({@code r/stocks} stays {@code r/stocks}).
	 *
	 * <p>The last NFC makes the rule a fixed point ({@code normalize(normalize(x))} is {@code normalize(x)}), on which
	 * a key sent back by the SPA relies — a target's card and the list of posts filtered by a target normalize it
	 * again and compare it with {@code post_targets.target_key}: lower case can leave a text that is not NFC
	 * ({@code İ} + U+033B becomes {@code i} U+0307 U+033B, out of canonical order; {@code H} + U+0331 becomes
	 * {@code h} + U+0331, which composes to {@code ẖ}; {@code W} + U+030A becomes {@code ẘ}). It comes last, after
	 * the white space and the leading {@code #}, which NFC neither makes nor takes: the database's copy
	 * {@code target_key()} (V19) applies it at the same place.
	 */
	public static String normalize(String text) {
		String composed = Normalizer.normalize(text, Normalizer.Form.NFC);
		String lower = Whitespace.normalize(composed).toLowerCase(Locale.ROOT);
		String key = Whitespace.normalize(LEADING_HASHES.matcher(lower).replaceFirst(""));
		return Normalizer.normalize(key, Normalizer.Form.NFC);
	}

	/**
	 * Whether the anchor {@code quote} names the post's {@code channel} (S-60): both {@link #normalize normalized},
	 * then one leading {@code r/} or {@code /r/} taken off the anchor (a subreddit written as Reddit writes it; the
	 * owner's decision of 2026-12-03, only for this measure), then the whole texts equal — never a part of one, so
	 * {@code gieldowe} does not name {@code gielda}.
	 */
	public static boolean namesChannel(String quote, String channel) {
		String anchor = Whitespace.strip(SUBREDDIT_PREFIX.matcher(normalize(quote)).replaceFirst(""));
		return anchor.equals(normalize(channel));
	}

}
