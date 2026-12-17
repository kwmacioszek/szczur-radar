package pl.szczurradar.api.posts;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;

/**
 * The feed filter's rules without the database: the texts stripped by the §10 set, which conditions make a filter
 * and a target condition, the words of a search, the word the trigram index can find and the escaped {@code LIKE}
 * patterns.
 */
class PostFilterTest {

	private static final Instant AT = Instant.parse("2026-10-11T22:00:00Z");

	@Test
	void theQuoteAndTheSearchAreStrippedOfTheWhiteSpaceSetAndNothingLeftIsNoText() {
		PostFilter filter = new PostFilter("  xtb ", null, null, null, null, "　zabka lodz\n", null);

		assertThat(filter.quote()).isEqualTo("xtb");
		assertThat(filter.search()).isEqualTo("zabka lodz");
		assertThat(new PostFilter("  \t", null, null, null, null, " \u0085 ", null).quote()).isNull();
		assertThat(new PostFilter("  \t", null, null, null, null, " \u0085 ", null).search()).isNull();
		assertThat(new PostFilter("", null, null, null, null, "", null).search()).isNull();
	}

	/** The target's key too: the caller normalizes it as a key, so the filter neither strips nor changes it. */
	@Test
	void theOtherComponentsAreKeptAsGiven() {
		PostFilter filter = new PostFilter(null, TargetKind.COMPANY, Direction.BULLISH, AT, AT.plusSeconds(1), null,
				" pkn orlen ");

		assertThat(filter.kind()).isEqualTo(TargetKind.COMPANY);
		assertThat(filter.direction()).isEqualTo(Direction.BULLISH);
		assertThat(filter.publishedFrom()).isEqualTo(AT);
		assertThat(filter.publishedBefore()).isEqualTo(AT.plusSeconds(1));
		assertThat(filter.target()).isEqualTo(" pkn orlen ");
	}

	@Test
	void anyOneConditionMakesAFilterAndOnlyTheTargetsOnesATargetCondition() {
		PostFilter none = new PostFilter(null, null, null, null, null, null, null);
		PostFilter blank = new PostFilter(" ", null, null, null, null, " ", null);

		assertThat(none.isEmpty()).isTrue();
		assertThat(none.hasTargetCondition()).isFalse();
		assertThat(blank.isEmpty()).isTrue();
		assertThat(blank.hasTargetCondition()).isFalse();
		// Each condition on a target alone, the target's key too, is a target condition and so a filter.
		for (PostFilter target : new PostFilter[] { new PostFilter("xtb", null, null, null, null, null, null),
				new PostFilter(null, TargetKind.ASSET, null, null, null, null, null),
				new PostFilter(null, null, Direction.BEARISH, null, null, null, null),
				new PostFilter(null, null, null, null, null, null, "orlen") }) {
			assertThat(target.isEmpty()).as("%s", target).isFalse();
			assertThat(target.hasTargetCondition()).as("%s", target).isTrue();
		}
		for (PostFilter other : new PostFilter[] { new PostFilter(null, null, null, AT, null, null, null),
				new PostFilter(null, null, null, null, AT, null, null),
				new PostFilter(null, null, null, null, null, "zabka", null) }) {
			assertThat(other.isEmpty()).as("%s", other).isFalse();
			assertThat(other.hasTargetCondition()).as("%s", other).isFalse();
		}
	}

	@Test
	void theWordsAreSplitAtEveryWhiteSpaceOfTheSetInTheOrderTyped() {
		assertThat(search("orlen").searchWords()).containsExactly("orlen");
		assertThat(search("zabka  lodz\nkghm\t c++  s&p").searchWords())
			.containsExactly("zabka", "lodz", "kghm", "c++", "s&p");
		assertThat(search("ŁÓDŹ Żabka").searchWords()).containsExactly("ŁÓDŹ", "Żabka");
		assertThat(new PostFilter(null, null, null, null, null, null, null).searchWords()).isEmpty();
		assertThat(search(" ").searchWords()).isEmpty();
	}

	@Test
	void theIndexWordHasTheLongestRunOfAtLeastThreeLettersOrDigits() {
		assertThat(search("ab orlen").indexWord()).isEqualTo("orlen");
		assertThat(search("s&p ai").indexWord()).isNull();
		assertThat(search("c++ kghm").indexWord()).isEqualTo("kghm");
		assertThat(search("usd").indexWord()).isEqualTo("usd");
		assertThat(search("ab").indexWord()).isNull();
		assertThat(search("a1b2").indexWord()).isEqualTo("a1b2");
		assertThat(search("łódź").indexWord()).isEqualTo("łódź");
		assertThat(new PostFilter(null, null, null, null, null, null, null).indexWord()).isNull();
	}

	/**
	 * The longest run, not the longest word: {@code a-b-c-d-e-f} is longer than {@code kghm}, but its runs are one
	 * letter each, which give the index no trigram.
	 */
	@Test
	void theIndexWordIsChosenByItsRunNotByItsLength() {
		assertThat(search("a-b-c-d-e-f kghm").indexWord()).isEqualTo("kghm");
		assertThat(search("ab-cd-ef-gh xyz").indexWord()).isEqualTo("xyz");
		assertThat(search("ab-cd-ef-gh").indexWord()).isNull();
		assertThat(search("x-orl kghm1").indexWord()).isEqualTo("kghm1");
	}

	@Test
	void theFirstOfEqualRunsIsTheIndexWord() {
		assertThat(search("abc xyz").indexWord()).isEqualTo("abc");
		assertThat(search("ab xyz abc").indexWord()).isEqualTo("xyz");
	}

	@Test
	void theLongestRunCountsLettersAndDigitsInARowByCodePoint() {
		assertThat(PostFilter.longestAlphanumericRun("")).isZero();
		assertThat(PostFilter.longestAlphanumericRun("+-")).isZero();
		assertThat(PostFilter.longestAlphanumericRun("a")).isEqualTo(1);
		assertThat(PostFilter.longestAlphanumericRun("ab-cde-f")).isEqualTo(3);
		assertThat(PostFilter.longestAlphanumericRun("abcd-e")).isEqualTo(4);
		assertThat(PostFilter.longestAlphanumericRun("wig20")).isEqualTo(5);
		// Three mathematical letters outside the BMP: three code points, six UTF-16 units.
		assertThat(PostFilter.longestAlphanumericRun("𝐀𝐁𝐂")).isEqualTo(3);
	}

	@Test
	void theSearchPatternContainsTheIndexWordWithTheWildcardsAndTheEscapeEscaped() {
		assertThat(search("ab orlen").searchPattern()).isEqualTo("%orlen%");
		assertThat(search("wig20% x").searchPattern()).isEqualTo("%wig20!%%");
		assertThat(search("ab_cde").searchPattern()).isEqualTo("%ab!_cde%");
		assertThat(search("kupuj!").searchPattern()).isEqualTo("%kupuj!!%");
		assertThat(search("s&p ai").searchPattern()).isNull();
		assertThat(new PostFilter(null, null, null, null, null, null, null).searchPattern()).isNull();
	}

	/**
	 * A search with a target condition starts from the word only with an index word and one wide condition, the kind
	 * alone or the direction alone: both of them, a quote, a key or either bound narrow the targets, and without an
	 * index word there is nothing for the index to find.
	 */
	@Test
	void aSearchStartsFromTheWordOnlyWithAnIndexWordAndTheKindOrTheDirectionAlone() {
		assertThat(new PostFilter(null, TargetKind.COMPANY, null, null, null, "zabka", null).searchesByWordFirst())
			.isTrue();
		assertThat(new PostFilter(null, null, Direction.BULLISH, null, null, "zabka", null).searchesByWordFirst())
			.isTrue();
		assertThat(new PostFilter(null, null, Direction.BULLISH, null, null, "ai zabka", null).searchesByWordFirst())
			.isTrue();
		for (PostFilter fromTheTargets : new PostFilter[] {
				new PostFilter(null, TargetKind.COMPANY, Direction.BULLISH, null, null, "zabka", null),
				new PostFilter("xtb", TargetKind.COMPANY, null, null, null, "zabka", null),
				new PostFilter("xtb", null, null, null, null, "zabka", null),
				new PostFilter(null, TargetKind.COMPANY, null, null, null, "zabka", "orlen"),
				new PostFilter(null, null, null, null, null, "zabka", "orlen"),
				new PostFilter(null, TargetKind.COMPANY, null, AT, null, "zabka", null),
				new PostFilter(null, null, Direction.BULLISH, null, AT, "zabka", null),
				new PostFilter(null, TargetKind.COMPANY, null, null, null, "ai", null),
				new PostFilter(null, null, Direction.BULLISH, null, null, "s&p ai", null) }) {
			assertThat(fromTheTargets.hasTargetCondition()).as("%s", fromTheTargets).isTrue();
			assertThat(fromTheTargets.searchesByWordFirst()).as("%s", fromTheTargets).isFalse();
		}
		// Without a target condition, or without a search: no search with a target condition at all.
		assertThat(search("zabka").searchesByWordFirst()).isFalse();
		assertThat(new PostFilter(null, null, null, AT, AT.plusSeconds(1), "zabka", null).searchesByWordFirst())
			.isFalse();
		assertThat(new PostFilter(null, TargetKind.COMPANY, null, null, null, null, null).searchesByWordFirst())
			.isFalse();
		assertThat(new PostFilter(null, null, Direction.BULLISH, null, null, " ", null).searchesByWordFirst())
			.isFalse();
	}

	@Test
	void theQuotePatternContainsTheQuoteWithTheWildcardsAndTheEscapeEscaped() {
		assertThat(quote("xtb").quotePattern()).isEqualTo("%xtb%");
		assertThat(quote("5%").quotePattern()).isEqualTo("%5!%%");
		assertThat(quote("PKO_BP").quotePattern()).isEqualTo("%PKO!_BP%");
		assertThat(quote("O!").quotePattern()).isEqualTo("%O!!%");
		assertThat(quote("!%_").quotePattern()).isEqualTo("%!!!%!_%");
		assertThat(quote(null).quotePattern()).isNull();
	}

	private static PostFilter search(String search) {
		return new PostFilter(null, null, null, null, null, search, null);
	}

	private static PostFilter quote(@Nullable String quote) {
		return new PostFilter(quote, null, null, null, null, null, null);
	}

}
