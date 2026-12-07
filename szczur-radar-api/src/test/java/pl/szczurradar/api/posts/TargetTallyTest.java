package pl.szczurradar.api.posts;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;

/**
 * {@link TargetTally}: the key of a target, the pair (post, key) with its stance, the name and kind of a key, the
 * posts of matching keys, and a page — the name's condition, both orders and the cut. The stance's
 * {@code hedged} is not in a {@link TargetStance} at all, so it cannot change a stance here ({@code TargetsApiIT}
 * counts hedged targets through the route).
 */
class TargetTallyTest {

	private static final UUID A = UUID.fromString("00000000-0000-4000-8000-00000000000a");

	private static final UUID B = UUID.fromString("00000000-0000-4000-8000-00000000000b");

	private static final UUID C = UUID.fromString("00000000-0000-4000-8000-00000000000c");

	private static final UUID D = UUID.fromString("00000000-0000-4000-8000-00000000000d");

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
		tally.add(new TargetStance(post, quote, kind, direction));
	}

}
