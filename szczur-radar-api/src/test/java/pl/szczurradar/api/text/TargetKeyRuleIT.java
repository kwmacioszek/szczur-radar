package pl.szczurradar.api.text;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Array;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import pl.szczurradar.api.TestcontainersConfiguration;
import pl.szczurradar.api.cli.MigrateCommand;

/**
 * The database's key of a target, {@code target_key()} of V19 ({@code post_targets.target_key}), is the rule of
 * {@link AnchorText#normalize}, which stays the definition: the catalogue, a target's card and the list of posts
 * filtered by a target read the database's, a key in a request and the measure S-60 compute Java's. Both run over one
 * deterministic corpus — hand-made cases, every code point of the BMP alone and random texts of a fixed seed (the
 * corpus of {@code context/changes/target-exact-feed-filter/evidence/key-rule-sql/}, smaller) — sent in batches as
 * arrays, compared here.
 *
 * <ul>
 *   <li>Every input without a capital sigma, or without a code point outside the BMP, has the same key; one with
 *       both has the same key but for the choice of final {@code ς} or {@code σ}.</li>
 *   <li>Every key of the database is a fixed point of Java's rule: a key the SPA sends back from
 *       {@code /api/targets} normalizes to itself, so it finds the rows that gave it.</li>
 *   <li>The one known difference is pinned, an input of the corpus: a capital sigma after a cased letter and a
 *       capital outside the BMP is final {@code ς} in the database and {@code σ} in Java, so an upgrade of Postgres
 *       or the JDK that changes it shows here.</li>
 * </ul>
 *
 * The same in a database of the locale C, where {@code lower()} under the database's collation leaves the Polish
 * capitals as they are: the function is created there from the text of V19 itself, on a connection of its own.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = MigrateCommand.ENABLE_FLYWAY)
@Import(TestcontainersConfiguration.class)
class TargetKeyRuleIT {

	private static final Path MIGRATION = Path.of("src/main/resources/db/migration/V19__post_target_key.sql");

	/** The inputs sent in one statement. */
	private static final int BATCH = 5_000;

	/** The random texts of the corpus. */
	private static final int RANDOM_TEXTS = 20_000;

	private static final String CAPITAL_SIGMA = "\u03a3";

	private static final char FINAL_SIGMA = '\u03c2';

	private static final char SIGMA = '\u03c3';

	/**
	 * The known difference, a random text of the corpus: K, a fraction slash, ê, Deseret's capital short I (U+10406),
	 * a capital sigma, a postal mark.
	 */
	private static final String SIGMA_AFTER_A_SUPPLEMENTARY_CAPITAL = "K\u2044\u00ea\ud801\udc06\u03a3\u3012";

	/** Its key in the database: the small short I (U+1042E), then final sigma (U+03C2). */
	private static final String SIGMA_KEY_IN_THE_DATABASE = "k\u2044\u00ea\ud801\udc2e\u03c2\u3012";

	/** Its key in Java: the small short I (U+1042E), then sigma (U+03C3). */
	private static final String SIGMA_KEY_IN_JAVA = "k\u2044\u00ea\ud801\udc2e\u03c3\u3012";

	/** The white space of contract-v2.md §10, each code point ({@link Whitespace#isWhitespace}). */
	private static final List<String> WHITE_SPACE = whiteSpace();

	@Autowired
	DataSource dataSource;

	@Test
	void theDatabasesKeyIsJavasInTheMigratedDatabase() throws SQLException {
		try (Connection connection = dataSource.getConnection()) {
			assertTheRulesAgree(connection);
		}
	}

	@Test
	void theDatabasesKeyIsJavasInADatabaseOfTheLocaleC() throws Exception {
		String migration = Files.readString(MIGRATION);
		Matcher function = Pattern.compile("(?s)CREATE FUNCTION target_key.*?;").matcher(migration);
		assertThat(function.find()).isTrue();
		HikariDataSource source = (HikariDataSource) dataSource;
		String url = source.getJdbcUrl();
		String database = "key_locale_c_" + UUID.randomUUID().toString().replace("-", "");
		String other = url.replaceFirst("/[^/?]+(?=\\?|$)", "/" + database);
		try (Connection server = DriverManager.getConnection(url, source.getUsername(), source.getPassword());
				Statement admin = server.createStatement()) {
			admin.execute("CREATE DATABASE " + database + " TEMPLATE template0 ENCODING 'UTF8' LOCALE 'C'");
			try (Connection c = DriverManager.getConnection(other, source.getUsername(), source.getPassword());
					Statement statement = c.createStatement()) {
				statement.execute(function.group());
				try (ResultSet lowered = statement.executeQuery("SELECT lower('ĄŻŁ')")) {
					lowered.next();
					assertThat(lowered.getString(1)).as("lower() in the locale C").isEqualTo("ĄŻŁ");
				}
				assertTheRulesAgree(c);
			}
			finally {
				admin.execute("DROP DATABASE IF EXISTS " + database);
			}
		}
	}

	/** The corpus's keys in the database of {@code connection} against Java's. */
	private static void assertTheRulesAgree(Connection connection) throws SQLException {
		List<String> inputs = corpus();
		List<String> keys = databaseKeys(connection, inputs);
		List<String> differences = new ArrayList<>();
		List<String> notFixed = new ArrayList<>();
		for (int i = 0; i < inputs.size(); i++) {
			String input = inputs.get(i);
			String key = keys.get(i);
			String java = AnchorText.normalize(input);
			boolean same = knownToDiffer(input) ? sigmaAsOne(key).equals(sigmaAsOne(java)) : key.equals(java);
			if (!same) {
				differences.add(escaped(input) + " → database " + escaped(key) + ", Java " + escaped(java));
			}
			if (!AnchorText.normalize(key).equals(key)) {
				notFixed.add(escaped(input) + " → database " + escaped(key) + " → Java "
						+ escaped(AnchorText.normalize(key)));
			}
		}

		assertThat(inputs).hasSizeGreaterThan(80_000);
		assertThat(differences).as("inputs whose keys differ").isEmpty();
		assertThat(notFixed).as("keys of the database Java's rule changes").isEmpty();
		// The hand-made cases, by value.
		assertThat(databaseKeys(connection, List.of("ŁÓDŹ", "#Giełda", "# #gielda", "\u00a0#  #  Orlen\u3000 SA ",
				"S\u0301niez\u0307ka", "#gielda.", "r/stocks", "ΟΔΟΣ", "#")))
			.containsExactly("łódź", "giełda", "gielda", "orlen sa", "śnieżka", "gielda.", "r/stocks",
					"\u03bf\u03b4\u03bf\u03c2", "");
		// The known difference, both sides by value.
		assertThat(databaseKeys(connection, List.of(SIGMA_AFTER_A_SUPPLEMENTARY_CAPITAL)))
			.containsExactly(SIGMA_KEY_IN_THE_DATABASE);
		assertThat(AnchorText.normalize(SIGMA_AFTER_A_SUPPLEMENTARY_CAPITAL)).isEqualTo(SIGMA_KEY_IN_JAVA);
	}

	/** {@code key} with every final sigma as a sigma: the keys of an input {@link #knownToDiffer} equal so. */
	private static String sigmaAsOne(String key) {
		return key.replace(FINAL_SIGMA, SIGMA);
	}

	/**
	 * Whether {@code input} may have another key in the database than in Java: the final sigma's context is told
	 * apart only around a code point outside the BMP, so an input needs both a capital sigma and such a code point;
	 * the keys may differ only in final sigma.
	 */
	private static boolean knownToDiffer(String input) {
		return input.contains(CAPITAL_SIGMA) && input.codePoints().anyMatch(Character::isSupplementaryCodePoint);
	}

	/**
	 * The database's key of each input, in their order, {@value #BATCH} inputs a statement; the input read back too,
	 * so a text the driver changed on its way is red here, not a difference of the rules.
	 */
	private static List<String> databaseKeys(Connection connection, List<String> inputs) throws SQLException {
		List<String> keys = new ArrayList<>(inputs.size());
		try (PreparedStatement statement = connection.prepareStatement("SELECT c.x, target_key(c.x)"
				+ " FROM unnest(?::text[]) WITH ORDINALITY AS c (x, n) ORDER BY c.n")) {
			for (int start = 0; start < inputs.size(); start += BATCH) {
				List<String> batch = inputs.subList(start, Math.min(start + BATCH, inputs.size()));
				Array array = connection.createArrayOf("text", batch.toArray());
				statement.setArray(1, array);
				try (ResultSet result = statement.executeQuery()) {
					for (String input : batch) {
						assertThat(result.next()).isTrue();
						assertThat(result.getString(1)).as("the input as the database read it").isEqualTo(input);
						keys.add(result.getString(2));
					}
					assertThat(result.next()).isFalse();
				}
				array.free();
			}
		}
		return keys;
	}

	/**
	 * The corpus: the hand-made cases, every code point of the BMP alone, and {@value #RANDOM_TEXTS} random texts of
	 * 1–12 code points from the ranges of the measurement ({@code evidence/key-rule-sql/Gen.java}, seed 42). Without
	 * U+0000, which a {@code text} cannot hold, and without lone surrogates, which the driver sends as {@code ?}.
	 */
	private static List<String> corpus() {
		List<String> inputs = new ArrayList<>(handMade());
		for (int codePoint = 1; codePoint <= 0xFFFF; codePoint++) {
			if (sendable(codePoint)) {
				inputs.add(Character.toString(codePoint));
			}
		}
		int[][] ranges = { { 0x20, 0x7E }, { 0xA0, 0x24F }, { 0x370, 0x3FF }, { 0x400, 0x4FF }, { 0x300, 0x36F },
				{ 0x1E00, 0x1FFF }, { 0x2000, 0x206F }, { 0x3000, 0x303F }, { 0x10400, 0x1044F }, { 0x1E900, 0x1E95F },
				{ 0x23, 0x23 } };
		Random random = new Random(42);
		for (int i = 0; i < RANDOM_TEXTS; i++) {
			StringBuilder text = new StringBuilder();
			int length = 1 + random.nextInt(12);
			for (int j = 0; j < length; j++) {
				int[] range = ranges[random.nextInt(ranges.length)];
				text.appendCodePoint(range[0] + random.nextInt(range[1] - range[0] + 1));
			}
			inputs.add(text.toString());
		}
		return inputs;
	}

	/** The cases by hand: Polish capitals, leading hashes, each white space around and inside a text, case mappings. */
	private static List<String> handMade() {
		List<String> cases = new ArrayList<>(List.of("ŁÓDŹ", "ŻABKA", "#Giełda", "# #gielda", " #  #  Orlen  SA ",
				"S\u0301", "S\u0301niez\u0307ka", "İstanbul", "İ\u0307", "ẞ", "Ǆ", "ǅ", "ᾼ", "ΐ", "Å", "ΟΔΟΣ",
				"ΟΔΟΣ ΚΑΙ", "Σ", "aΣ", "aΣb", "ΣΑ", "r/stocks", "#gielda.", "PKN ORLEN", "#", "##", "  ",
				SIGMA_AFTER_A_SUPPLEMENTARY_CAPITAL));
		for (String space : WHITE_SPACE) {
			cases.add(space + "Orlen" + space);
			cases.add("PKN" + space + "ORLEN");
			cases.add("PKN" + space + space + "ORLEN");
			cases.add("#" + space + "#Giełda" + space);
			cases.add(space + "#" + space);
		}
		return cases;
	}

	private static boolean sendable(int codePoint) {
		return codePoint != 0 && !(codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE);
	}

	private static List<String> whiteSpace() {
		List<String> spaces = new ArrayList<>();
		for (int codePoint = 1; codePoint <= 0xFFFF; codePoint++) {
			if (Whitespace.isWhitespace(codePoint)) {
				spaces.add(Character.toString(codePoint));
			}
		}
		return spaces;
	}

	/** {@code text} as code points, so a difference in a report is readable whatever it holds. */
	private static String escaped(String text) {
		StringBuilder escaped = new StringBuilder("\"");
		text.codePoints().forEach(codePoint -> escaped.append(String.format("U+%04X ", codePoint)));
		return escaped.append('"').toString();
	}

}
