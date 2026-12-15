package pl.szczurradar.api.text;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** The text of an anchor as targets are compared and whether it names its post's channel ({@link AnchorText}, S-60). */
class AnchorTextTest {

	@ParameterizedTest(name = "\"{0}\" on \"{1}\" → {2}")
	@MethodSource("anchorsOnChannels")
	void anAnchorNamesItsChannelOnlyAsTheWholeTextWithoutCaseLeadingHashesOrASubredditPrefix(String quote,
			String channel, boolean names) {
		assertThat(AnchorText.namesChannel(quote, channel)).isEqualTo(names);
	}

	static Stream<Arguments> anchorsOnChannels() {
		return Stream.of(
				// Wykop's tag, as the model may write it.
				Arguments.of("#gielda", "gielda", true),
				Arguments.of("gielda", "gielda", true),
				Arguments.of("Gielda", "gielda", true),
				Arguments.of("##gielda", "gielda", true),
				Arguments.of("# gielda", "gielda", true),
				Arguments.of("# #gielda", "gielda", true),
				// A decomposed anchor (NFD: S + U+0301, z + U+0307) names a composed channel: NFC first.
				Arguments.of("#S\u0301niez\u0307ka", "\u015bnie\u017cka", true),
				// No-break spaces (U+00A0) at both ends: the white space of contract-v2.md §10.
				Arguments.of(" gielda ", "gielda", true),
				// I and i in Locale.ROOT, not in a Turkish one (dotless ı).
				Arguments.of("GIELDA", "gielda", true),
				Arguments.of("INVESTING", "investing", true),
				// A subreddit, with or without Reddit's prefix.
				Arguments.of("r/stocks", "stocks", true),
				Arguments.of("/r/stocks", "stocks", true),
				Arguments.of("R/Stocks", "stocks", true),
				Arguments.of("Stocks", "stocks", true),
				Arguments.of("r/valueinvesting", "ValueInvesting", true),
				// Diacritics, forms, punctuation and a longer word stay apart.
				Arguments.of("giełda", "gielda", false),
				Arguments.of("giełdzie", "gielda", false),
				Arguments.of("#gielda.", "gielda", false),
				Arguments.of("gieldowe", "gielda", false),
				// A space inside stays.
				Arguments.of("value investing", "ValueInvesting", false),
				// Another subreddit, and a prefix that is not Reddit's.
				Arguments.of("stocks", "investing", false),
				Arguments.of("rr/stocks", "stocks", false));
	}

	@Test
	void normalizingLowersTakesOffLeadingHashesAndWhiteSpaceButNoSubredditPrefix() {
		assertThat(AnchorText.normalize("r/stocks")).isEqualTo("r/stocks");
		assertThat(AnchorText.normalize("/r/Stocks")).isEqualTo("/r/stocks");
		assertThat(AnchorText.normalize(" ## Gielda  Warszawska ")).isEqualTo("gielda warszawska");
		assertThat(AnchorText.normalize("CD#Projekt")).as("only leading hashes").isEqualTo("cd#projekt");
		assertThat(AnchorText.normalize("# #gielda")).as("idempotent: hashes with white space between them")
				.isEqualTo(AnchorText.normalize("#gielda")).isEqualTo("gielda");
		assertThat(AnchorText.normalize("Giełda")).as("no diacritics folded").isEqualTo("giełda");
		assertThat(AnchorText.normalize("S\u0301niez\u0307ka")).as("NFC: decomposed is composed")
				.isEqualTo(AnchorText.normalize("\u015anie\u017cka")).isEqualTo("\u015bnie\u017cka");
		assertThat(AnchorText.normalize("###")).isEmpty();
	}

	/**
	 * Lower case can leave a text that is not NFC; the last NFC makes the rule a fixed point, so a key the SPA sends
	 * back from {@code /api/targets} normalizes to itself (random texts of {@code TargetKeyRuleIT}'s corpus).
	 */
	@ParameterizedTest
	@MethodSource("textsNotNfcAfterLowerCase")
	void normalizingIsAFixedPointWhereLowerCaseLeavesATextNotNfc(String text, String key) {
		assertThat(AnchorText.normalize(text)).isEqualTo(key);
		assertThat(AnchorText.normalize(AnchorText.normalize(text))).isEqualTo(AnchorText.normalize(text));
	}

	static Stream<Arguments> textsNotNfcAfterLowerCase() {
		return Stream.of(
				// İ + U+033B lowers to i U+0307 U+033B, out of canonical order.
				Arguments.of("\u03e5\u1edcW\u0130\u033b",
						"\u03e5\u1eddwi\u033b\u0307"),
				// H + U+0331 lowers to h + U+0331, which composes to ẖ.
				Arguments.of("\u0453H\u0331\ud83a\udd26",
						"\u0453\u1e96\ud83a\udd26"),
				// W + U+030A lowers to w + U+030A, which composes to ẘ.
				Arguments.of("W\u030a\u1ed8#\ud801\udc32\u206c\ud801\udc18\ud801\udc1e\u03c4\u3038",
						"\u1e98\u1ed9#\ud801\udc32\u206c\ud801\udc40\ud801\udc46\u03c4\u3038"));
	}

	@Test
	void theCaseIsLoweredInTheRootLocaleWhateverTheDefault() {
		Locale before = Locale.getDefault();
		Locale.setDefault(Locale.forLanguageTag("tr"));
		try {
			assertThat(AnchorText.normalize("GIELDA")).isEqualTo("gielda");
			assertThat(AnchorText.namesChannel("INVESTING", "investing")).isTrue();
		}
		finally {
			Locale.setDefault(before);
		}
	}

	@Test
	void onlyOneSubredditPrefixIsTakenOffTheAnchorAndNoneOffTheChannel() {
		assertThat(AnchorText.namesChannel("r/r/stocks", "stocks")).isFalse();
		assertThat(AnchorText.namesChannel("r/ stocks", "stocks")).isTrue();
		assertThat(AnchorText.namesChannel("stocks", "r/stocks")).isFalse();
		assertThat(AnchorText.namesChannel("#r/stocks", "stocks")).isTrue();
	}

}
