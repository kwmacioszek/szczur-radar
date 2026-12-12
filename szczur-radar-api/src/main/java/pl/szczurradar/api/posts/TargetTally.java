package pl.szczurradar.api.posts;

import java.text.CollationKey;
import java.text.Collator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.text.AnchorText;
import pl.szczurradar.api.text.Whitespace;

/**
 * The one place of the catalogue's rules (FR-037, FR-038): targets grouped by their anchor text, with the posts and
 * the stances of each, in plain Java, without Spring or a database. The catalogue of targets (S-57) pages its rows,
 * a target's card (S-58) takes one key of the same stream of a period, and the day's overview (S-59) is to take the
 * same tally of one day.
 *
 * <ul>
 *   <li><b>Key:</b> the anchor text normalized as FR-011a compares anchors ({@link AnchorText#normalize}: without
 *       case and without a leading {@code #}, so {@code #orlen}, {@code Orlen} and {@code ORLEN} are one target,
 *       {@code Orlenu} another). A target whose key is empty ({@code #} alone) is left out.</li>
 *   <li><b>Unit:</b> the pair (post, key). A post counts once for a key however many of its targets have it, in
 *       one stance: {@code bullish} → bullish, {@code bearish} → bearish, every other direction ({@code neutral},
 *       {@code mixed}, {@code unclear}, {@code not_expressed}) → other; {@code hedged} changes nothing. Targets of
 *       one post with the same key in different stances make it other. So a row's posts are its three stances'
 *       sum.</li>
 *   <li><b>Name and kind:</b> counted over the targets, not the pairs, as they describe the text, not a stance:
 *       the most frequent form of the anchor text ({@link Whitespace#strip stripped}), on a tie the first by
 *       {@link String#compareTo}; the most frequent kind, on a tie the first in {@link TargetKind}'s order.</li>
 * </ul>
 *
 * <p>Fed one target at a time ({@link #add}), so a stream of targets is grouped without being held. Not
 * thread-safe: one tally per request. A target's card takes one key of a stream ({@link #card}): the same rules for
 * its row, so the card's numbers are the catalogue's row, and its newest posts with their stances ({@link #stances}).
 * Whether a stance is hedged is not in the facts: the caller reads it from the latest {@code ok} assessments of the
 * posts it shows ({@code TargetCatalog.card}, at most 20) and gives it by the target's {@code ordinal}; the row's
 * buckets never depend on it.
 */
public final class TargetTally {

	/** The collation of names: Polish, so {@code ć} follows {@code c} and {@code ś} follows {@code s}. */
	private static final Locale POLISH = Locale.forLanguageTag("pl");

	/** Each key's targets, in the order the keys came. */
	private final Map<String, Targets> byKey = new LinkedHashMap<>();

	/** Counts {@code target} under its key; a target whose key is empty is left out. */
	public void add(TargetStance target) {
		String key = AnchorText.normalize(target.quote());
		if (key.isEmpty()) {
			return;
		}
		byKey.computeIfAbsent(key, any -> new Targets()).add(target);
	}

	/** One row per key, in the order the keys came. */
	public List<TargetRow> rows() {
		return byKey.entrySet().stream().map(entry -> entry.getValue().row(entry.getKey())).toList();
	}

	/** The posts with a target whose key {@code key} accepts, each once. */
	public Set<UUID> posts(Predicate<String> key) {
		Set<UUID> posts = new HashSet<>();
		byKey.forEach((candidate, targets) -> {
			if (key.test(candidate)) {
				posts.addAll(targets.stances.keySet());
			}
		});
		return posts;
	}

	/**
	 * The name's condition of {@code q}: a key matches when it contains {@code q} normalized as a key
	 * ({@link AnchorText#normalize}, so {@code #ORLEN} finds {@code orlen} and {@code pkn orlen}); {@code null}
	 * — no condition — when {@code q} is {@code null} or nothing is left of it.
	 */
	public static @Nullable Predicate<String> nameCondition(@Nullable String q) {
		if (q == null) {
			return null;
		}
		String needle = AnchorText.normalize(q);
		return needle.isEmpty() ? null : key -> key.contains(needle);
	}

	/**
	 * A page of the rows: those whose key meets the name's condition of {@code q} ({@link #nameCondition}), in
	 * {@code order}, {@code size} rows from row {@code page × size}; past the end none, with the same total.
	 * Both orders are total, so the pages never overlap: {@link TargetOrder#POSTS} — the most posts first, then
	 * by name in Polish collation, then by key; {@link TargetOrder#NAME} — by name in Polish collation, then by
	 * key.
	 *
	 * @param page from 0
	 * @param size from 1
	 */
	public Page page(@Nullable String q, TargetOrder order, int page, int size) {
		Predicate<String> named = nameCondition(q);
		Collator collator = Collator.getInstance(POLISH);
		List<TargetRow> rows = rows().stream()
			.filter(row -> named == null || named.test(row.key()))
			.map(row -> new Collated(row, collator.getCollationKey(row.name())))
			.sorted(order(order))
			.map(Collated::row)
			.toList();
		int start = (int) Math.min((long) page * size, rows.size());
		int end = (int) Math.min((long) start + size, rows.size());
		return new Page(rows.subList(start, end), rows.size());
	}

	/** The comparator of {@code order} over collated rows. */
	private static Comparator<Collated> order(TargetOrder order) {
		Comparator<Collated> byName = Comparator.comparing(Collated::name).thenComparing(Collated::key);
		Comparator<Collated> byPosts = Comparator.comparingLong(Collated::posts).reversed();
		return order == TargetOrder.NAME ? byName : byPosts.thenComparing(byName);
	}

	/**
	 * A page of the tally.
	 *
	 * @param items the rows of the page
	 * @param total the rows that meet the name's condition, on every page
	 */
	public record Page(List<TargetRow> items, long total) {
	}

	/**
	 * The card of one key (S-58): of {@code stances}, only the targets whose key is {@code key}, counted by the rules
	 * of {@link #add} into the key's row, and its posts newest first ({@code publishedAt} descending, then the post's
	 * id descending in Postgres' order of a {@code uuid}, its hex text), each with its targets of the key in the order
	 * of their {@code ordinal}, at most {@code limit} posts. Only those targets are held, not the other keys'.
	 * Empty when no target has the key, or when {@code key} is empty (a target whose key is empty counts nowhere).
	 *
	 * @param key a key: normalized by {@link AnchorText#normalize}
	 * @param limit from 0
	 */
	public static Optional<Card> card(String key, Stream<TargetStance> stances, int limit) {
		if (key.isEmpty()) {
			return Optional.empty();
		}
		Targets targets = new Targets();
		Map<UUID, Keyed> posts = new LinkedHashMap<>();
		stances.filter(target -> AnchorText.normalize(target.quote()).equals(key)).forEach(target -> {
			targets.add(target);
			posts.computeIfAbsent(target.postId(), any -> new Keyed(target.publishedAt(), new ArrayList<>()))
				.targets()
				.add(new KeyTarget(target.ordinal(), target.direction()));
		});
		if (posts.isEmpty()) {
			return Optional.empty();
		}
		List<PostTargets> newest = posts.entrySet()
			.stream()
			.map(entry -> new PostTargets(entry.getKey(), entry.getValue().publishedAt(),
					entry.getValue().targets().stream().sorted(Comparator.comparingInt(KeyTarget::ordinal)).toList()))
			.sorted(Comparator.comparing(PostTargets::publishedAt)
				.thenComparing(post -> post.postId().toString())
				.reversed())
			.limit(limit)
			.toList();
		return Optional.of(new Card(targets.row(key), newest));
	}

	/**
	 * The different stances of an author's targets of one key in one post ({@link PostTargets#targets}), in their
	 * order: a direction with whether it is hedged, which {@code hedgedAt} tells by the target's {@code ordinal}. Two
	 * targets in the same direction, both hedged or both not, are one stance; otherwise two.
	 */
	public static List<StanceFact> stances(List<KeyTarget> targets, IntPredicate hedgedAt) {
		return targets.stream()
			.map(target -> new StanceFact(target.direction(), hedgedAt.test(target.ordinal())))
			.distinct()
			.toList();
	}

	/**
	 * One key's card ({@link #card}).
	 *
	 * @param row the key's row, as the catalogue counts it
	 * @param newest the key's posts, newest first, at most the limit asked for
	 */
	public record Card(TargetRow row, List<PostTargets> newest) {
	}

	/**
	 * A post of a card with its targets of the card's key.
	 *
	 * @param targets in the order of their {@code ordinal}
	 */
	public record PostTargets(UUID postId, Instant publishedAt, List<KeyTarget> targets) {
	}

	/** One target of a card's key in a post: its position in the assessment, from 1, and its direction. */
	public record KeyTarget(int ordinal, Direction direction) {
	}

	/** An author's stance on a target: its direction, and whether it is hedged. */
	public record StanceFact(Direction direction, boolean hedged) {
	}

	/** The post's {@code published_at} and its targets of a card's key, in the order they came. */
	private record Keyed(Instant publishedAt, List<KeyTarget> targets) {
	}

	/** A row with its name's collation key, computed once per row rather than at every comparison. */
	private record Collated(TargetRow row, CollationKey name) {

		long posts() {
			return row.posts();
		}

		String key() {
			return row.key();
		}

	}

	/** The stance of a pair (post, key), one of three. */
	private enum Stance {

		BULLISH, BEARISH, OTHER;

		static Stance of(Direction direction) {
			return direction == Direction.BULLISH ? BULLISH : direction == Direction.BEARISH ? BEARISH : OTHER;
		}

		/** The stance of two targets of one post with one key: the same one, else other. */
		static Stance merge(Stance first, Stance next) {
			return first == next ? first : OTHER;
		}

	}

	/** One key's targets: each post's stance, and the forms and kinds of its targets. */
	private static final class Targets {

		private final Map<UUID, Stance> stances = new LinkedHashMap<>();

		private final Map<String, Long> forms = new LinkedHashMap<>();

		private final Map<TargetKind, Long> kinds = new EnumMap<>(TargetKind.class);

		void add(TargetStance target) {
			stances.merge(target.postId(), Stance.of(target.direction()), Stance::merge);
			forms.merge(Whitespace.strip(target.quote()), 1L, Long::sum);
			kinds.merge(target.kind(), 1L, Long::sum);
		}

		TargetRow row(String key) {
			return new TargetRow(key, name(), kind(), stances.size(), count(Stance.BULLISH), count(Stance.BEARISH),
					count(Stance.OTHER));
		}

		private long count(Stance stance) {
			return stances.values().stream().filter(stance::equals).count();
		}

		/** The most frequent form, on a tie the first by {@link String#compareTo}. */
		private String name() {
			return forms.entrySet()
				.stream()
				.max(Map.Entry.<String, Long>comparingByValue()
					.thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
				.orElseThrow()
				.getKey();
		}

		/** The most frequent kind, on a tie the first in {@link TargetKind}'s order. */
		private TargetKind kind() {
			return kinds.entrySet()
				.stream()
				.max(Map.Entry.<TargetKind, Long>comparingByValue()
					.thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
				.orElseThrow()
				.getKey();
		}

	}

}
