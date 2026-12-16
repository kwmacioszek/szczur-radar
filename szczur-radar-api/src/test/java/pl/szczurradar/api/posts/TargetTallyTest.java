package pl.szczurradar.api.posts;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.IntPredicate;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.text.AnchorText;

/**
 * {@link TargetTally}: the key of a target, the pair (post, key) with its stance, the name and kind of a key, the
 * posts of matching keys, a page — the name's condition, both orders and the cut —, a target's card and a day's
 * totals and first cards. A target's key is the database's ({@link TargetStance#key}); the helpers give it
 * {@link AnchorText#normalize} of the quote, as the database's copy of the rule does. The stance's
 * {@code hedged} is not in a {@link TargetStance} at all, so it cannot change a stance here ({@code TargetsApiIT}
 * counts hedged targets through the route).
 */
class TargetTallyTest {

	private static final UUID A = UUID.fromString("00000000-0000-4000-8000-00000000000a");

	private static final UUID B = UUID.fromString("00000000-0000-4000-8000-00000000000b");

	private static final UUID C = UUID.fromString("00000000-0000-4000-8000-00000000000c");

	private static final UUID D = UUID.fromString("00000000-0000-4000-8000-00000000000d");

	private static final Instant NOON = Instant.parse("2026-10-15T10:00:00Z");

	private final TargetTally tally = new TargetTally();

	@Test
	void caseAndALeadingHashMakeOneTargetWhileFormsStayApart() {
		add(A, "#orlen", Direction.BULLISH);
		add(B, "Orlen", Direction.BULLISH);
		add(C, "ORLEN", Direction.BEARISH);
		add(D, "Orlenu", Direction.NEUTRAL);

		assertThat(tally.rows()).containsExactly(new TargetRow("orlen", "#orlen", TargetKind.COMPANY, 3, 2, 1, 0),
				new TargetRow("orlenu", "Orlenu", TargetKind.COMPANY, 1, 0, 0, 1));
	}

	@ParameterizedTest
	@CsvSource({ "BULLISH, 1, 0, 0", "BEARISH, 0, 1, 0", "NEUTRAL, 0, 0, 1", "MIXED, 0, 0, 1", "UNCLEAR, 0, 0, 1",
			"NOT_EXPRESSED, 0, 0, 1" })
	void eachDirectionHasItsStance(Direction direction, long bullish, long bearish, long other) {
		add(A, "XTB", direction);

		assertThat(tally.rows()).containsExactly(new TargetRow("xtb", "XTB", TargetKind.COMPANY, 1, bullish, bearish,
				other));
	}

	@ParameterizedTest
	@CsvSource({ "BULLISH, BULLISH, 1, 0, 0", "BEARISH, BEARISH, 0, 1, 0", "NEUTRAL, MIXED, 0, 0, 1" })
	void twoTargetsOfAPostInOneStanceCountOnceInIt(Direction first, Direction second, long bullish, long bearish,
			long other) {
		add(A, "XTB", first);
		add(A, "#xtb", second);

		assertThat(tally.rows()).containsExactly(new TargetRow("xtb", "#xtb", TargetKind.COMPANY, 1, bullish, bearish,
				other));
	}

	/** Whichever comes first: the second target's stance never overwrites the first. */
	@ParameterizedTest
	@CsvSource({ "BULLISH, BEARISH", "BEARISH, BULLISH", "BULLISH, NEUTRAL", "NOT_EXPRESSED, BEARISH" })
	void twoTargetsOfAPostInDifferentStancesAreOther(Direction first, Direction second) {
		add(A, "XTB", first);
		add(A, "XTB", second);
		add(B, "XTB", Direction.BULLISH);

		assertThat(tally.rows()).singleElement().satisfies(row -> {
			assertThat(row.posts()).isEqualTo(2);
			assertThat(row.bullish()).isEqualTo(1);
			assertThat(row.bearish()).isZero();
			assertThat(row.other()).isEqualTo(1);
			assertThat(row.posts()).isEqualTo(row.bullish() + row.bearish() + row.other());
		});
	}

	@Test
	void theStancesOfManyPostsAddUpToThePosts() {
		add(A, "CDR", Direction.BULLISH);
		add(B, "CDR", Direction.BULLISH);
		add(C, "CDR", Direction.BEARISH);
		add(D, "CDR", Direction.UNCLEAR);
		add(D, "CDR", Direction.UNCLEAR);

		assertThat(tally.rows()).containsExactly(new TargetRow("cdr", "CDR", TargetKind.COMPANY, 4, 2, 1, 1));
	}

	/**
	 * The name is the most frequent form over the targets, not the pairs: {@code orlen} twice in one post beats
	 * {@code Orlen} once, though {@code Orlen} comes first by {@link String#compareTo}; white space at the ends is
	 * no part of a form.
	 */
	@Test
	void theNameIsTheMostFrequentFormOfTheTargets() {
		add(A, " orlen", Direction.BULLISH);
		add(A, "orlen ", Direction.BULLISH);
		add(B, "Orlen", Direction.BULLISH);

		assertThat(tally.rows()).extracting(TargetRow::name).containsExactly("orlen");
	}

	/** {@code ORLEN} before {@code Orlen} by {@link String#compareTo}, whichever came first. */
	@Test
	void aTieOfFormsIsTheFirstByCompareTo() {
		add(A, "Orlen", Direction.BULLISH);
		add(B, "ORLEN", Direction.BULLISH);

		assertThat(tally.rows()).extracting(TargetRow::name).containsExactly("ORLEN");
	}

	@Test
	void theKindIsTheMostFrequentKindOfTheTargets() {
		add(A, "Złoto", TargetKind.COMPANY, Direction.BULLISH);
		add(A, "Złoto", TargetKind.ASSET, Direction.BULLISH);
		add(B, "złoto", TargetKind.ASSET, Direction.BULLISH);

		assertThat(tally.rows()).extracting(TargetRow::kind).containsExactly(TargetKind.ASSET);
	}

	/** {@code company} before {@code sector} in {@link TargetKind}'s order, whichever came first. */
	@Test
	void aTieOfKindsIsTheFirstInTheirOrder() {
		add(A, "Banki", TargetKind.SECTOR, Direction.BULLISH);
		add(B, "Banki", TargetKind.COMPANY, Direction.BULLISH);

		assertThat(tally.rows()).extracting(TargetRow::kind).containsExactly(TargetKind.COMPANY);
	}

	@ParameterizedTest
	@ValueSource(strings = { "#", "##", " # # ", " " })
	void aTargetWithoutAKeyIsLeftOut(String quote) {
		add(A, quote, Direction.BULLISH);

		assertThat(tally.rows()).isEmpty();
		assertThat(tally.posts(key -> true)).isEmpty();
	}

	@Test
	void thePostsOfTheMatchingKeysAreEachOnce() {
		add(A, "Orlen", Direction.BULLISH);
		add(A, "PKN Orlen", Direction.BULLISH);
		add(B, "PKN Orlen", Direction.BEARISH);
		add(C, "XTB", Direction.BULLISH);

		assertThat(tally.posts(key -> key.contains("orlen"))).containsExactlyInAnyOrder(A, B);
		assertThat(tally.posts(key -> key.equals("xtb"))).containsExactly(C);
		assertThat(tally.posts(key -> false)).isEmpty();
	}

	/** {@code q} is normalized as a key: case and a leading {@code #} do not matter, a part of a key matches. */
	@ParameterizedTest
	@ValueSource(strings = { "#ORLEN", "orlen", " Orlen ", "# orlen", "RLE" })
	void theNamesConditionFindsTheKeysContainingIt(String q) {
		add(A, "Orlen", Direction.BULLISH);
		add(B, "PKN Orlen", Direction.BULLISH);
		add(C, "XTB", Direction.BULLISH);

		TargetTally.Page page = tally.page(q, TargetOrder.NAME, 0, 10);

		assertThat(page.items()).extracting(TargetRow::key).containsExactly("orlen", "pkn orlen");
		assertThat(page.total()).isEqualTo(2);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "  ", "#", " # " })
	void aBlankNameIsNoCondition(String q) {
		add(A, "Orlen", Direction.BULLISH);
		add(B, "XTB", Direction.BULLISH);

		assertThat(TargetTally.nameCondition(q)).isNull();
		assertThat(tally.page(q, TargetOrder.NAME, 0, 10).total()).isEqualTo(2);
	}

	@Test
	void aNameWithoutAMatchingKeyIsAnEmptyPage() {
		add(A, "Orlen", Direction.BULLISH);

		TargetTally.Page page = tally.page("kghm", TargetOrder.POSTS, 0, 10);

		assertThat(page.items()).isEmpty();
		assertThat(page.total()).isZero();
	}

	/**
	 * The most posts first; equal counts by name in Polish collation ({@code lotos} before {@code łódź} and
	 * {@code Ćma} before {@code Dino}, case not first).
	 */
	@Test
	void thePostsOrderBreaksTiesByPolishName() {
		add(A, "Dino", Direction.BULLISH);
		add(A, "łódź", Direction.BULLISH);
		add(A, "Ćma", Direction.BULLISH);
		add(A, "lotos", Direction.BULLISH);
		add(A, "XTB", Direction.BULLISH);
		add(B, "XTB", Direction.BULLISH);
		add(A, "Zabka", Direction.BULLISH);
		add(B, "Zabka", Direction.BULLISH);
		add(C, "Zabka", Direction.BULLISH);

		assertThat(tally.page(null, TargetOrder.POSTS, 0, 10).items()).extracting(TargetRow::name)
			.containsExactly("Zabka", "XTB", "Ćma", "Dino", "lotos", "łódź");
	}

	/**
	 * By name in Polish collation, whatever the posts: {@code ś} after {@code s} and {@code ł} after {@code l} as
	 * letters of their own, {@code ć} before {@code d}, lower and upper case together.
	 */
	@Test
	void theNameOrderIsPolish() {
		add(A, "Śnieżka", Direction.BULLISH);
		add(B, "Śnieżka", Direction.BULLISH);
		add(A, "Sztab", Direction.BULLISH);
		add(A, "łódź", Direction.BULLISH);
		add(A, "lotos", Direction.BULLISH);
		add(A, "Dino", Direction.BULLISH);
		add(A, "Ćma", Direction.BULLISH);
		add(A, "cdr", Direction.BULLISH);

		assertThat(tally.page(null, TargetOrder.NAME, 0, 10).items()).extracting(TargetRow::name)
			.containsExactly("cdr", "Ćma", "Dino", "lotos", "łódź", "Sztab", "Śnieżka");
	}

	/**
	 * Two names the collation finds equal (a control character is ignorable in it) are two keys, ordered by key,
	 * whichever came first: the order is total, so pages never overlap.
	 */
	@Test
	void aTieOfNamesIsBrokenByTheKey() {
		add(A, "ab", Direction.BULLISH);
		add(A, "a\u0001b", Direction.BULLISH);

		assertThat(tally.page(null, TargetOrder.NAME, 0, 10).items()).extracting(TargetRow::key)
			.containsExactly("a\u0001b", "ab");
		assertThat(tally.page(null, TargetOrder.POSTS, 0, 10).items()).extracting(TargetRow::key)
			.containsExactly("a\u0001b", "ab");
	}

	@Test
	void pagesCutTheOrderedRows() {
		for (String name : List.of("e", "d", "c", "b", "a")) {
			add(A, name, Direction.BULLISH);
		}

		assertThat(page(0, 2)).containsExactly("a", "b");
		assertThat(page(1, 2)).containsExactly("c", "d");
		assertThat(page(2, 2)).containsExactly("e");
		assertThat(page(0, 5)).containsExactly("a", "b", "c", "d", "e");
		assertThat(page(1, 4)).containsExactly("e");
	}

	@Test
	void aPagePastTheEndIsEmptyWithTheSameTotal() {
		add(A, "a", Direction.BULLISH);
		add(A, "b", Direction.BULLISH);
		add(A, "c", Direction.BULLISH);

		for (int page : List.of(1, 2, 21474836)) {
			TargetTally.Page past = tally.page(null, TargetOrder.NAME, page, 3);
			assertThat(past.items()).as("page %d", page).isEmpty();
			assertThat(past.total()).as("page %d", page).isEqualTo(3);
		}
		assertThat(tally.page(null, TargetOrder.NAME, 21474836, 100).items()).isEmpty();
	}

	@Test
	void anEmptyTallyIsAnEmptyPage() {
		TargetTally.Page page = tally.page(null, TargetOrder.POSTS, 0, 50);

		assertThat(page.items()).isEmpty();
		assertThat(page.total()).isZero();
	}

	private List<String> page(int page, int size) {
		return tally.page(null, TargetOrder.NAME, page, size).items().stream().map(TargetRow::name).toList();
	}

	private void add(UUID post, String quote, Direction direction) {
		add(post, quote, TargetKind.COMPANY, direction);
	}

	private void add(UUID post, String quote, TargetKind kind, Direction direction) {
		tally.add(new TargetStance(post, 1, NOON, quote, AnchorText.normalize(quote), kind, direction));
	}

	// -----------------------------------------------------------------------------------------------------------
	// A target's card: one key of a stream.

	/** The card's row is the catalogue's row of its key, from the same targets. */
	@Test
	void aCardsRowIsTheCataloguesRowOfItsKey() {
		List<TargetStance> targets = List.of(target(A, 1, NOON, "#orlen", Direction.BULLISH),
				target(B, 1, NOON, "Orlen", Direction.BULLISH), target(B, 2, NOON, "ORLEN", Direction.BEARISH),
				target(C, 1, NOON, "Orlenu", Direction.BEARISH), target(C, 2, NOON, "PKN Orlen", Direction.BULLISH),
				target(D, 1, NOON, "Orlen", TargetKind.ASSET, Direction.NEUTRAL));
		targets.forEach(tally::add);

		TargetTally.Card card = card("orlen", targets);

		assertThat(card.row()).isEqualTo(tally.rows().getFirst())
			.isEqualTo(new TargetRow("orlen", "Orlen", TargetKind.COMPANY, 3, 1, 0, 2));
		assertThat(card.newest()).extracting(TargetTally.PostTargets::postId).containsExactlyInAnyOrder(A, B, D);
		assertThat(card("orlenu", targets).row()).isEqualTo(new TargetRow("orlenu", "Orlenu", TargetKind.COMPANY, 1, 0,
				1, 0));
		assertThat(card("pkn orlen", targets).newest()).extracting(TargetTally.PostTargets::postId).containsExactly(C);
	}

	/**
	 * A target counts under its key, the database's column, never under its quote normalized again here: two quotes of
	 * one key are one row and one card, the name still the most frequent quote, and a key that is not a quote's own has
	 * neither row nor card; a target whose key is empty counts nowhere, whatever its quote.
	 */
	@Test
	void aTargetCountsUnderItsKeyNotUnderItsQuote() {
		List<TargetStance> targets = List.of(keyed(A, "Orlen", "pkn orlen", Direction.BULLISH),
				keyed(B, "PKN Orlen", "pkn orlen", Direction.BEARISH), keyed(C, "XTB", "", Direction.BULLISH));
		targets.forEach(tally::add);

		TargetRow row = new TargetRow("pkn orlen", "Orlen", TargetKind.COMPANY, 2, 1, 1, 0);
		assertThat(tally.rows()).containsExactly(row);
		assertThat(card("pkn orlen", targets).row()).isEqualTo(row);
		assertThat(card("pkn orlen", targets).newest()).extracting(TargetTally.PostTargets::postId)
			.containsExactlyInAnyOrder(A, B);
		assertThat(TargetTally.card("orlen", targets.stream(), 20)).isEmpty();
		assertThat(TargetTally.card("xtb", targets.stream(), 20)).isEmpty();
		assertThat(TargetTally.day(targets.stream(), 3, 3).top()).extracting(TargetTally.Card::row)
			.containsExactly(row);
	}

	/** A post with targets of the key in two stances is one post of the card, other, with both its targets. */
	@Test
	void aPostWithTwoStancesIsOneOtherPostWithBothTargets() {
		TargetTally.Card card = card("xtb", List.of(target(A, 3, NOON, "XTB", Direction.BEARISH),
				target(A, 1, NOON, "#xtb", Direction.BULLISH), target(A, 2, NOON, "PKO", Direction.BULLISH)));

		assertThat(card.row()).isEqualTo(new TargetRow("xtb", "#xtb", TargetKind.COMPANY, 1, 0, 0, 1));
		assertThat(card.newest()).containsExactly(new TargetTally.PostTargets(A, NOON,
				List.of(new TargetTally.KeyTarget(1, Direction.BULLISH), new TargetTally.KeyTarget(3, Direction.BEARISH))));
	}

	/**
	 * Newest first; a tie by the post's id descending in Postgres' order of a {@code uuid} (its hex text), which is
	 * not {@link UUID#compareTo}'s: {@code 8…} after {@code 0…}.
	 */
	@Test
	void aCardsPostsAreNewestFirstWithTiesByIdDescending() {
		UUID high = UUID.fromString("80000000-0000-4000-8000-000000000001");
		UUID low = UUID.fromString("00000000-0000-4000-8000-000000000002");
		Instant earlier = NOON.minusSeconds(60);
		Instant later = NOON.plusSeconds(60);

		TargetTally.Card card = card("cdr", List.of(target(A, 1, earlier, "CDR", Direction.BULLISH),
				target(low, 1, NOON, "CDR", Direction.BULLISH), target(B, 1, later, "CDR", Direction.BULLISH),
				target(high, 1, NOON, "CDR", Direction.BULLISH)));
		TargetTally.Card reversed = card("cdr", List.of(target(high, 1, NOON, "CDR", Direction.BULLISH),
				target(low, 1, NOON, "CDR", Direction.BULLISH)));

		assertThat(card.newest()).extracting(TargetTally.PostTargets::postId).containsExactly(B, high, low, A);
		assertThat(card.newest()).extracting(TargetTally.PostTargets::publishedAt)
			.containsExactly(later, NOON, NOON, earlier);
		assertThat(reversed.newest()).as("whichever came first").extracting(TargetTally.PostTargets::postId)
			.containsExactly(high, low);
	}

	/** At most {@code limit} posts, the newest; the row counts them all. */
	@Test
	void aCardKeepsTheNewestPostsUpToTheLimit() {
		List<TargetStance> targets = List.of(target(A, 1, NOON.plusSeconds(1), "CDR", Direction.BULLISH),
				target(B, 1, NOON.plusSeconds(2), "CDR", Direction.BULLISH),
				target(C, 1, NOON.plusSeconds(3), "CDR", Direction.BEARISH));

		TargetTally.Card two = TargetTally.card("cdr", targets.stream(), 2).orElseThrow();

		assertThat(two.newest()).extracting(TargetTally.PostTargets::postId).containsExactly(C, B);
		assertThat(two.row().posts()).isEqualTo(3);
		assertThat(TargetTally.card("cdr", targets.stream(), 3).orElseThrow().newest()).hasSize(3);
		assertThat(TargetTally.card("cdr", targets.stream(), 0).orElseThrow().newest()).isEmpty();
	}

	/** No target of the key, or an empty key ({@code #} alone, which counts nowhere): no card. */
	@Test
	void aKeyWithoutTargetsHasNoCard() {
		List<TargetStance> targets = List.of(target(A, 1, NOON, "Orlen", Direction.BULLISH),
				target(B, 1, NOON, "#", Direction.BULLISH));

		assertThat(TargetTally.card("kghm", targets.stream(), 20)).isEmpty();
		assertThat(TargetTally.card("orl", targets.stream(), 20)).as("a part of a key is not the key").isEmpty();
		assertThat(TargetTally.card("", targets.stream(), 20)).isEmpty();
		assertThat(TargetTally.card("kghm", Stream.empty(), 20)).isEmpty();
	}

	/**
	 * The stances of a post's targets: one per different direction and hedging, in the targets' order; whether a
	 * target is hedged is asked by its {@code ordinal}.
	 */
	@Test
	void theStancesOfAPostAreItsDifferentDirectionsAndHedging() {
		List<TargetTally.KeyTarget> targets = List.of(new TargetTally.KeyTarget(2, Direction.BULLISH),
				new TargetTally.KeyTarget(4, Direction.BULLISH), new TargetTally.KeyTarget(5, Direction.BULLISH),
				new TargetTally.KeyTarget(7, Direction.BEARISH), new TargetTally.KeyTarget(9, Direction.BULLISH));
		IntPredicate hedged = ordinal -> ordinal == 4 || ordinal == 9;

		assertThat(TargetTally.stances(targets, hedged)).containsExactly(
				new TargetTally.StanceFact(Direction.BULLISH, false), new TargetTally.StanceFact(Direction.BULLISH, true),
				new TargetTally.StanceFact(Direction.BEARISH, false));
		assertThat(TargetTally.stances(targets, ordinal -> false)).containsExactly(
				new TargetTally.StanceFact(Direction.BULLISH, false), new TargetTally.StanceFact(Direction.BEARISH, false));
		assertThat(TargetTally.stances(List.of(), ordinal -> true)).isEmpty();
	}

	// -----------------------------------------------------------------------------------------------------------
	// The day's overview: the totals and the first cards of one pass.

	/**
	 * The totals are the sums of the rows: one target per key, one stance per pair (post, key) in one of three
	 * buckets, so {@code stances = bullish + bearish + other}; a post with targets of one key in two stances is one
	 * other stance.
	 */
	@Test
	void aDaysTotalsAreTheSumsOfItsRows() {
		List<TargetStance> targets = List.of(target(A, 1, NOON, "#orlen", Direction.BULLISH),
				target(A, 2, NOON, "XTB", Direction.BEARISH), target(B, 1, NOON, "Orlen", Direction.BULLISH),
				target(B, 2, NOON, "ORLEN", Direction.BEARISH), target(C, 1, NOON, "Orlen", Direction.BULLISH),
				target(C, 2, NOON, "CDR", Direction.BULLISH), target(D, 1, NOON, "XTB", Direction.BEARISH),
				target(D, 2, NOON, "PKO", Direction.BULLISH), target(D, 3, NOON, "Dino", Direction.BEARISH));
		targets.forEach(tally::add);

		TargetTally.Day day = TargetTally.day(targets.stream(), 3, 3);

		assertThat(day.totals()).isEqualTo(new TargetTally.Totals(5, 8, 4, 3, 1));
		assertThat(day.totals().stances()).isEqualTo(tally.rows().stream().mapToLong(TargetRow::posts).sum())
			.isEqualTo(day.totals().bullish() + day.totals().bearish() + day.totals().other());
		assertThat(day.totals().targets()).isEqualTo(tally.rows().size());
	}

	/**
	 * The cards are the first rows of the catalogue's order {@code posts}: a tie on the third place goes to the first
	 * name in Polish collation ({@code Ćma} before {@code Dino}, though {@code D} comes before {@code Ć} by
	 * {@link String#compareTo}), whichever came first.
	 */
	@Test
	void aDaysCardsAreTheFirstRowsOfThePostsOrder() {
		List<TargetStance> targets = List.of(target(A, 1, NOON, "Dino", Direction.BULLISH),
				target(A, 2, NOON, "lotos", Direction.BULLISH), target(A, 3, NOON, "Ćma", Direction.BEARISH),
				target(A, 4, NOON, "XTB", Direction.BULLISH), target(B, 1, NOON, "XTB", Direction.BULLISH),
				target(A, 5, NOON, "Zabka", Direction.BULLISH), target(B, 2, NOON, "Zabka", Direction.BULLISH),
				target(C, 1, NOON, "Zabka", Direction.BEARISH));
		targets.forEach(tally::add);

		TargetTally.Day day = TargetTally.day(targets.stream(), 3, 3);

		assertThat(day.top()).extracting(TargetTally.Card::row)
			.containsExactly(new TargetRow("zabka", "Zabka", TargetKind.COMPANY, 3, 2, 1, 0),
					new TargetRow("xtb", "XTB", TargetKind.COMPANY, 2, 2, 0, 0),
					new TargetRow("ćma", "Ćma", TargetKind.COMPANY, 1, 0, 1, 0))
			.isEqualTo(tally.page(null, TargetOrder.POSTS, 0, 3).items());
		assertThat(TargetTally.day(targets.reversed().stream(), 3, 3).top()).extracting(card -> card.row().key())
			.containsExactly("zabka", "xtb", "ćma");
	}

	/** Two names the collation finds equal tie on the third place too: the key decides, whichever came first. */
	@Test
	void aTieOfNamesOnTheLastPlaceIsBrokenByTheKey() {
		List<TargetStance> targets = List.of(target(A, 1, NOON, "XTB", Direction.BULLISH),
				target(B, 1, NOON, "XTB", Direction.BULLISH), target(A, 2, NOON, "CDR", Direction.BULLISH),
				target(B, 2, NOON, "CDR", Direction.BULLISH), target(A, 3, NOON, "ab", Direction.BULLISH),
				target(A, 4, NOON, "a\u0001b", Direction.BULLISH));

		assertThat(TargetTally.day(targets.stream(), 3, 3).top()).extracting(card -> card.row().key())
			.containsExactly("cdr", "xtb", "a\u0001b");
		assertThat(TargetTally.day(targets.reversed().stream(), 3, 3).top()).extracting(card -> card.row().key())
			.containsExactly("cdr", "xtb", "a\u0001b");
	}

	/** At most {@code top} cards; fewer keys are fewer cards, none for {@code top} 0; the totals count every key. */
	@Test
	void aDayHasAtMostTopCards() {
		List<TargetStance> targets = List.of(target(A, 1, NOON, "a", Direction.BULLISH),
				target(A, 2, NOON, "b", Direction.BULLISH), target(A, 3, NOON, "c", Direction.BULLISH),
				target(A, 4, NOON, "d", Direction.BULLISH));

		assertThat(TargetTally.day(targets.stream(), 3, 3).top()).extracting(card -> card.row().key())
			.containsExactly("a", "b", "c");
		assertThat(TargetTally.day(targets.stream(), 5, 3).top()).hasSize(4);
		TargetTally.Day none = TargetTally.day(targets.stream(), 0, 3);
		assertThat(none.top()).isEmpty();
		assertThat(none.totals()).isEqualTo(new TargetTally.Totals(4, 4, 4, 0, 0));
	}

	/**
	 * A day's card holds its key's newest posts by the rule of a card: newest first, a tie by the id descending in
	 * Postgres' order, each post's targets of the key by their {@code ordinal}, at most {@code newest}; the other keys'
	 * posts are not in it.
	 */
	@Test
	void aDaysCardKeepsTheNewestPostsAsACard() {
		UUID high = UUID.fromString("80000000-0000-4000-8000-000000000001");
		UUID low = UUID.fromString("00000000-0000-4000-8000-000000000002");
		Instant later = NOON.plusSeconds(60);
		List<TargetStance> targets = List.of(target(A, 1, NOON.minusSeconds(60), "CDR", Direction.BULLISH),
				target(low, 1, NOON, "CDR", Direction.BULLISH), target(B, 3, later, "CDR", Direction.BEARISH),
				target(B, 1, later, "#cdr", Direction.BULLISH), target(high, 1, NOON, "CDR", Direction.BULLISH),
				target(C, 1, NOON.plusSeconds(120), "XTB", Direction.BULLISH));

		TargetTally.Card card = TargetTally.day(targets.stream(), 1, 3).top().getFirst();

		assertThat(card.newest()).containsExactly(
				new TargetTally.PostTargets(B, later,
						List.of(new TargetTally.KeyTarget(1, Direction.BULLISH),
								new TargetTally.KeyTarget(3, Direction.BEARISH))),
				new TargetTally.PostTargets(high, NOON, List.of(new TargetTally.KeyTarget(1, Direction.BULLISH))),
				new TargetTally.PostTargets(low, NOON, List.of(new TargetTally.KeyTarget(1, Direction.BULLISH))));
		assertThat(card).isEqualTo(TargetTally.card("cdr", targets.stream(), 3).orElseThrow());
		assertThat(card.row()).isEqualTo(new TargetRow("cdr", "CDR", TargetKind.COMPANY, 4, 3, 0, 1));
		assertThat(TargetTally.day(targets.stream(), 1, 0).top().getFirst().newest()).isEmpty();
		assertThat(TargetTally.day(targets.stream(), 2, 5).top()).extracting(TargetTally.Card::newest)
			.extracting(List::size)
			.containsExactly(4, 1);
	}

	@Test
	void anEmptyDayIsZerosWithoutCards() {
		TargetTally.Day day = TargetTally.day(Stream.empty(), 3, 3);

		assertThat(day.totals()).isEqualTo(new TargetTally.Totals(0, 0, 0, 0, 0));
		assertThat(day.top()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "#", "##", " # # ", " " })
	void aTargetWithoutAKeyCountsNowhereInADay(String quote) {
		TargetTally.Day day = TargetTally.day(Stream.of(target(A, 1, NOON, quote, Direction.BULLISH),
				target(B, 1, NOON, "XTB", Direction.BEARISH)), 3, 3);

		assertThat(day.totals()).isEqualTo(new TargetTally.Totals(1, 1, 0, 1, 0));
		assertThat(day.top()).extracting(card -> card.row().key()).containsExactly("xtb");
	}

	private static TargetTally.Card card(String key, List<TargetStance> targets) {
		return TargetTally.card(key, targets.stream(), 20).orElseThrow();
	}

	/** A target of {@code post} whose key is {@code key}, whatever its quote. */
	private static TargetStance keyed(UUID post, String quote, String key, Direction direction) {
		return new TargetStance(post, 1, NOON, quote, key, TargetKind.COMPANY, direction);
	}

	private static TargetStance target(UUID post, int ordinal, Instant publishedAt, String quote, Direction direction) {
		return target(post, ordinal, publishedAt, quote, TargetKind.COMPANY, direction);
	}

	private static TargetStance target(UUID post, int ordinal, Instant publishedAt, String quote, TargetKind kind,
			Direction direction) {
		return new TargetStance(post, ordinal, publishedAt, quote, AnchorText.normalize(quote), kind, direction);
	}

}
