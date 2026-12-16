package pl.szczurradar.api.measurement;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Properties;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.postgresql.PGConnection;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import pl.szczurradar.api.agents.assessor.AssessmentResult;
import pl.szczurradar.api.agents.assessor.Prefilter;
import pl.szczurradar.api.agents.assessor.Provenance;
import pl.szczurradar.api.agents.assessor.contract.Anchor;
import pl.szczurradar.api.agents.assessor.contract.AssessmentInputV1;
import pl.szczurradar.api.agents.assessor.contract.AssessmentOutputV2;
import pl.szczurradar.api.agents.assessor.contract.Assertiveness;
import pl.szczurradar.api.agents.assessor.contract.Attribution;
import pl.szczurradar.api.agents.assessor.contract.Claim;
import pl.szczurradar.api.agents.assessor.contract.ClaimKind;
import pl.szczurradar.api.agents.assessor.contract.Context;
import pl.szczurradar.api.agents.assessor.contract.ContractJson;
import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.Document;
import pl.szczurradar.api.agents.assessor.contract.Evidence;
import pl.szczurradar.api.agents.assessor.contract.Field;
import pl.szczurradar.api.agents.assessor.contract.Item;
import pl.szczurradar.api.agents.assessor.contract.ItemType;
import pl.szczurradar.api.agents.assessor.contract.Reference;
import pl.szczurradar.api.agents.assessor.contract.Relevance;
import pl.szczurradar.api.agents.assessor.contract.Stance;
import pl.szczurradar.api.agents.assessor.contract.Target;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.agents.assessor.prompt.AssessmentPrompt;
import pl.szczurradar.api.agents.assessor.validation.FailureClass;
import pl.szczurradar.api.agents.assessor.validation.Violation;
import pl.szczurradar.api.llm.Channel;
import pl.szczurradar.api.llm.OutputMode;
import pl.szczurradar.api.llm.Provider;
import pl.szczurradar.api.llm.ServiceTier;
import pl.szczurradar.api.persistence.Sha256;
import pl.szczurradar.api.pipeline.PipelineRunService;
import pl.szczurradar.api.posts.AssessmentRepository;
import pl.szczurradar.api.posts.PostFilter;
import pl.szczurradar.api.posts.PostOrder;
import pl.szczurradar.api.posts.PostRepository;
import pl.szczurradar.api.posts.PostScope;
import pl.szczurradar.api.posts.PostStage;
import pl.szczurradar.api.posts.ScopeCounts;
import pl.szczurradar.api.posts.TargetCatalog;
import pl.szczurradar.api.posts.TargetOrder;
import pl.szczurradar.api.posts.TargetPeriod;
import pl.szczurradar.api.posts.TargetStance;
import pl.szczurradar.api.posts.TargetTally;
import pl.szczurradar.api.sources.Source;
import pl.szczurradar.api.text.AnchorText;
import pl.szczurradar.api.user.SystemAccount;

/**
 * The cost of the reads of the feed ({@code GET /api/posts}), the catalogue of targets ({@code GET /api/targets}) and
 * a target's card ({@code GET /api/targets/card}, S-58; both also of one {@code day}, S-59) on data shaped as
 * production's at about 200 000 posts (target-projection, plan phase 1 §1), and the gate of the measure (phase 3):
 * {@code -Dcost.threshold=<ms>} fails every route whose worse median is above it. The threshold is the measure —
 * about 1 s of server time a route on production — divided by the factor production/probe measured before the reads
 * changed ({@code context/changes/target-projection/evidence/read-cost-before.md}: 2.21, so 450 ms
 * by the owner's decision of 2026-12-09); the probe has no default. Since S-54 (post-list-sorting) the feed's routes
 * oldest first ({@link PostOrder#OLDEST}, the texts {@code _OLDEST}) are measured too. Since S-56 (post-content-search,
 * plan phase 2) the
 * texts of the posts are real ones and the feed's search routes are measured too; the routes of a search that has no
 * word the trigram index can find ({@code ai}, {@code na}, {@code s&p}) and no target condition are reported but
 * outside the gate (the owner's decision of 2026-12-10); with a target condition such a search is in the gate.
 *
 * <pre>
 * ./mvnw -Pmeasurement test -Dtest=ReadCostProbe [-Dcost.out=&lt;path&gt;] [-Dcost.threshold=&lt;ms&gt;]
 * </pre>
 *
 * <ul>
 *   <li><b>Database:</b> a Postgres 18 of Testcontainers limited to {@value #CPUS} CPU, migrated by Flyway (no
 *       Spring), without autovacuum, so the state below holds for the whole measurement.</li>
 *   <li><b>Data</b> ({@link Generator}, deterministic for {@link #SEED}): {@value #POSTS_PER_DAY} posts each Warsaw
 *       day for {@value #DAYS} days ending {@link #YESTERDAY}; their stages, assessments and targets in production's
 *       shares; the outputs built from the contract's records and written as the application writes them. The
 *       probe checks the shape of the catalogue's 30-day window against production's and fails outside it.</li>
 *   <li><b>Texts</b> ({@link Corpus}): real anonymized ones already in the repository — Wykop's from the gold set,
 *       Reddit's titles and bodies from {@link #CORPUS_DIRECTORY} —, put together as runs of 4–14 consecutive words
 *       up to a length drawn from the samples' lengths ({@value #REDDIT_SHARE} of the posts from Reddit, each with a
 *       title; Wykop's bodies scaled to production's mean of {@value #WYKOP_MEAN_BODY} characters); about
 *       {@value #RARE_WORD_SHARE} of the posts also hold the rare word {@code Żabka} ({@link #RARE_WORDS}).</li>
 *   <li><b>Facts:</b> Flyway migrated the empty database, so the backfill of {@code V17} found nothing; after the
 *       data the probe runs that backfill's own statements, read from the migration ({@link #FACTS_MIGRATION}), as
 *       production's deploy ran them.</li>
 *   <li><b>State:</b> {@code VACUUM ANALYZE}, then a change of the newest {@value #CHANGED_DAYS} days of posts (a
 *       fifth): the worst state of the visibility map, as after a night of assessments.</li>
 *   <li><b>Routes</b> ({@link #routes}): the repository's own SQL with the values {@code findAssessedPage}
 *       (a search: {@code findSearchedPage}), {@code findTargetStances} and {@code countPublishedIn} bind, as parameters of a statement prepared on the
 *       server (each occurrence of a named parameter its own, as Hibernate sends it). A route of the feed is its page
 *       and its counts (a search's: one statement for both, then its page's posts by key); one of the catalogue is
 *       {@code TargetCatalog.page} without HTTP and JSON: the targets streamed into a {@link TargetTally}, its first
 *       page and the counts of the period; one of a card is {@code TargetCatalog.card} without HTTP and JSON: the same
 *       stream into {@link TargetTally#card}, then the shown posts and their latest {@code ok} assessments by their
 *       ids; the day's overview (S-59) is {@code TargetCatalog.day} without HTTP and JSON: one pass into
 *       {@link TargetTally#day}, the counts of the day and of its sources, then the posts of its cards and their latest
 *       {@code ok} assessments. Each route runs on a connection with
 *       {@code plan_cache_mode = force_custom_plan} and on one with {@code force_generic_plan} (the plan the pool's
 *       connections reach), {@value #WARM_UP} warm-up runs and {@value #RUNS} measured ones in each; the time is the
 *       client's, from sending the first statement to reading the last row. A route knows whether it is the unindexed
 *       path of a search ({@link Route#unindexed()}); {@code cost.threshold} judges the others.</li>
 *   <li><b>Report</b> (markdown): to {@code cost.out} when given, and always to the standard output; next to each
 *       route its worse median before the reads changed ({@link #BEFORE_MS}) and after they changed to the facts
 *       ({@link #AFTER_PROJECTION_MS}); "—" for a route measured only later.</li>
 * </ul>
 */
@Tag("measurement")
class ReadCostProbe {

	/** The zone of the feed's days and the catalogue's periods. */
	private static final ZoneId ZONE = PipelineRunService.ZONE;

	/** The probe's "today": the catalogue's periods end the day before, as the route's do. */
	private static final LocalDate TODAY = LocalDate.parse("2026-12-09");

	/** The newest day with posts, the last day of the catalogue's periods. */
	private static final LocalDate YESTERDAY = TODAY.minusDays(1);

	/** Posts each Warsaw day: production's intake (frame, 2026-12-09). */
	private static final int POSTS_PER_DAY = 480;

	/** Days of posts: {@value} × {@value #POSTS_PER_DAY} = 204 000 posts. */
	private static final int DAYS = 425;

	/** The newest days whose posts change after {@code VACUUM ANALYZE}: a fifth of the posts. */
	private static final int CHANGED_DAYS = DAYS / 5;

	private static final long SEED = 20261209L;

	/** The CPUs of the database's container. */
	private static final int CPUS = 1;

	private static final int WARM_UP = 3;

	private static final int RUNS = 10;

	/** The page size of the SPA's lists and of the routes' default. */
	private static final int PAGE_SIZE = 50;

	/** The far page without a filter: from result 100 000. */
	private static final int FAR_PAGE = 100_000 / PAGE_SIZE;

	/** The far page with the rare {@code q}. */
	private static final int FAR_FILTERED_PAGE = 40;

	/** The shape of production's 30-day window (frame, 2026-12-09): target rows and keys. */
	private static final long PRODUCTION_WINDOW_ROWS = 21_867;

	private static final long PRODUCTION_WINDOW_KEYS = 7_583;

	private static final long MIN_WINDOW_ROWS = 19_000;

	private static final long MAX_WINDOW_ROWS = 24_000;

	private static final long MIN_WINDOW_KEYS = 6_500;

	private static final long MAX_WINDOW_KEYS = 8_500;

	/** Where the Reddit part of the texts' corpus is, relative to {@code szczur-radar-api/} (Maven's working directory). */
	private static final Path CORPUS_DIRECTORY = Path.of("src/test/resources/measurement/search-corpus");

	/** The Wykop part of the corpus: the gold set's posts, read in place. */
	private static final Path WYKOP_CORPUS = Path.of("src/test/resources/fixtures/assessor/gold/posts.json");

	/** The share of the posts from Reddit (production 2026-12-10: 2 693 of 25 007). */
	private static final double REDDIT_SHARE = 0.11;

	/** The mean length of a Wykop body in production's {@code posts} (2026-12-10). */
	private static final double WYKOP_MEAN_BODY = 133;

	/** The share of the posts that also hold a rare word of {@link #RARE_WORDS}. */
	private static final double RARE_WORD_SHARE = 0.005;

	/** The rare word with a Polish letter, in the spellings that must all be found by {@code zabka}. */
	private static final String[] RARE_WORDS = { "Żabka", "ŻABKA", "żabka" };

	/** The rare word as a user types it, without the Polish letter. */
	private static final String RARE_SEARCH = "zabka";

	/** No corpus text has it: the search without hits. */
	private static final String NO_HIT_SEARCH = "xiaomiq";

	/** A word in most posts of Wykop. */
	private static final String FREQUENT_SEARCH = "jest";

	/** A word with a run for the index in about 74 000 of the probe's posts, many more than {@link #FREQUENT_SEARCH}. */
	private static final String WIDE_SEARCH = "nie";

	/** A word in about half of Reddit's posts. */
	private static final String MEDIUM_SEARCH = "market";

	/** A three-letter word, the shortest the trigram index can find. */
	private static final String SHORT_SEARCH = "usd";

	/** The words of the searches of two, five and ten words: the more words, the more checks of the text. */
	private static final String TWO_WORDS = "market stock";

	private static final String FIVE_WORDS = "market stock price the to";

	private static final String TEN_WORDS = "market stock price the to of and for with this";

	/** The searches without a word the trigram index can find: a symbol, and two letters. */
	private static final String SYMBOL_SEARCH = "s&p";

	private static final String TWO_LETTERS_ENGLISH = "ai";

	private static final String TWO_LETTERS_POLISH = "na";

	/** Why the searches without a word for the index have no gate (the owner's decision of 2026-12-10). */
	private static final String UNINDEXED_REASON = "wyszukiwania bez słowa dla indeksu: decyzja właściciela z 2026-12-10,"
			+ " czytają teksty wszystkich postów filtra";

	/** The far page of a search by a frequent word. */
	private static final int SEARCH_FAR_PAGE = 40;

	/** The rank of the name the rare {@code q} is: about 2 % of the targets. */
	private static final int RARE_RANK = 4;

	/** Two letters, in many names: the wide {@code q}. */
	private static final String WIDE_Q = "ra";

	/** No generated text has an {@code x}: the {@code q} without hits. */
	private static final String NO_HIT_Q = "Xiaomi";

	/** The kind and direction of the filter of both. */
	private static final TargetKind FILTER_KIND = TargetKind.COMPANY;

	private static final Direction FILTER_DIRECTION = Direction.BULLISH;

	private static final Pattern NAMED = Pattern.compile("(?<![:\\w]):([a-zA-Z]\\w*)");

	/** The route of a target's card of the most frequent name (rank 1) in 30 days. */
	private static final String FREQUENT_CARD = "Karta celu, 30 dni, częsty cel";

	/** The route of a target's card of the rare name (rank {@value #RARE_RANK}) in 7 days. */
	private static final String RARE_CARD = "Karta celu, 7 dni, rzadki cel";

	/**
	 * The route of the catalogue of one day (S-59, the table of the day's overview). Every day of the probe has
	 * {@value #POSTS_PER_DAY} posts, so the day is {@link #DAY}.
	 */
	private static final String DAY_CATALOGUE = "Katalog, jeden dzień";

	/** The route of a target's card of the most frequent name (rank 1) in one day (S-59). */
	private static final String DAY_CARD = "Karta celu, jeden dzień, częsty cel";

	/** The route of the day's overview (S-59, {@code GET /api/overview}) of {@link #DAY}. */
	private static final String DAY_OVERVIEW = "Przegląd dnia";

	/**
	 * The day of the routes of one day: yesterday, the overview's default day, among the newest days changed after
	 * {@code VACUUM ANALYZE} (the worst state of the visibility map); every day has as many posts.
	 */
	private static final LocalDate DAY = YESTERDAY;

	/**
	 * The migration whose backfill writes the facts of the assessments ({@code posts.investment},
	 * {@code post_targets}).
	 */
	private static final String FACTS_MIGRATION = "db/migration/V17__post_facts.sql";

	/**
	 * The worse median of each route before the reads changed (the feed and the catalogue on the latest {@code ok}
	 * assessment's JSON, commit {@code 1d5a48e}), copied from the report "before",
	 * {@code context/changes/target-projection/evidence/read-cost-before.md} (2026-12-09); the routes keep their names,
	 * and a route measured only later (a target's card, S-58; the routes of one day, S-59) has none.
	 */
	private static final Map<String, OptionalDouble> BEFORE_MS = Map.ofEntries(
			Map.entry("Lista, Inwestycyjne, bez filtra", OptionalDouble.of(892.5)),
			Map.entry("Lista, Wszystkie, bez filtra", OptionalDouble.of(895.0)),
			Map.entry("Lista, rzadkie `q`", OptionalDouble.of(1220.0)),
			Map.entry("Lista, `q` bez trafień", OptionalDouble.of(2507.4)),
			Map.entry("Lista, szerokie `q`", OptionalDouble.of(1236.3)),
			Map.entry("Lista, rodzaj i kierunek", OptionalDouble.of(1159.2)),
			Map.entry("Lista, rzadkie `q` i tydzień dat", OptionalDouble.of(64.5)),
			Map.entry("Lista, daleka strona bez filtra (strona 2000)", OptionalDouble.of(1503.9)),
			Map.entry("Lista, daleka strona z rzadkim `q` (strona 40)", OptionalDouble.of(1710.8)),
			Map.entry("Katalog, 30 dni", OptionalDouble.of(278.0)), Map.entry("Katalog, 7 dni", OptionalDouble.of(57.2)),
			Map.entry("Katalog, 30 dni, szerokie `q`, kolejność po nazwie", OptionalDouble.of(197.2)),
			Map.entry(FREQUENT_CARD, OptionalDouble.empty()), Map.entry(RARE_CARD, OptionalDouble.empty()),
			Map.entry(DAY_CATALOGUE, OptionalDouble.empty()), Map.entry(DAY_CARD, OptionalDouble.empty()),
			Map.entry(DAY_OVERVIEW, OptionalDouble.empty()));

	/**
	 * The worse median of each route after the reads changed to the facts (target-projection, commit
	 * {@code 442bfb5}), copied from {@code context/archive/2026-12-09-target-projection/evidence/read-cost-after.md}:
	 * the catalogue's routes read two more columns of {@code TARGET_STANCES} since S-58, and the report shows by how
	 * much they moved. A target's card has none.
	 */
	private static final Map<String, OptionalDouble> AFTER_PROJECTION_MS = Map.ofEntries(
			Map.entry("Lista, Inwestycyjne, bez filtra", OptionalDouble.of(203.4)),
			Map.entry("Lista, Wszystkie, bez filtra", OptionalDouble.of(206.1)),
			Map.entry("Lista, rzadkie `q`", OptionalDouble.of(123.2)),
			Map.entry("Lista, `q` bez trafień", OptionalDouble.of(115.4)),
			Map.entry("Lista, szerokie `q`", OptionalDouble.of(121.9)),
			Map.entry("Lista, rodzaj i kierunek", OptionalDouble.of(100.6)),
			Map.entry("Lista, rzadkie `q` i tydzień dat", OptionalDouble.of(92.5)),
			Map.entry("Lista, daleka strona bez filtra (strona 2000)", OptionalDouble.of(291.6)),
			Map.entry("Lista, daleka strona z rzadkim `q` (strona 40)", OptionalDouble.of(119.3)),
			Map.entry("Katalog, 30 dni", OptionalDouble.of(71.0)), Map.entry("Katalog, 7 dni", OptionalDouble.of(25.2)),
			Map.entry("Katalog, 30 dni, szerokie `q`, kolejność po nazwie", OptionalDouble.of(51.8)),
			Map.entry(FREQUENT_CARD, OptionalDouble.empty()), Map.entry(RARE_CARD, OptionalDouble.empty()));

	@Test
	void measure() throws Exception {
		long started = System.nanoTime();
		Path out = System.getProperty("cost.out") == null ? null : Path.of(System.getProperty("cost.out"));
		Integer threshold = Integer.getInteger("cost.threshold");
		StringBuilder report = new StringBuilder();
		List<Measured> measured = new ArrayList<>();
		try (PostgreSQLContainer postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:18"))
			.withCommand("postgres", "-c", "fsync=off", "-c", "autovacuum=off")
			.withCreateContainerCmdModifier(command -> command.getHostConfig().withNanoCPUs(CPUS * 1_000_000_000L))) {
			postgres.start();
			Flyway.configure()
				.dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
				.load()
				.migrate();
			Generator generator = new Generator();
			List<Route> routes = routes(generator.rareName(), generator.frequentName());
			List<String> names = routes.stream().map(Route::name).toList();
			assertThat(names).as("the routes measured").doesNotHaveDuplicates();
			assertThat(names).as("the routes of the report \"before\" are among them").containsAll(BEFORE_MS.keySet());
			assertThat(names).as("the routes of the report \"after\" are among them")
				.containsAll(AFTER_PROJECTION_MS.keySet());
			assertThat(routes.stream().filter(Route::unindexed).map(Route::name).toList())
				.as("the routes outside the gate: searches without a word the index can find")
				.containsExactlyInAnyOrder(searchName(unindexedTitle(SYMBOL_SEARCH)),
						searchName(unindexedTitle(TWO_LETTERS_ENGLISH)), searchName(unindexedTitle(TWO_LETTERS_POLISH)));
			Map<PlanMode, Connection> connections = new EnumMap<>(PlanMode.class);
			try (Connection custom = connect(postgres, PlanMode.CUSTOM);
					Connection generic = connect(postgres, PlanMode.GENERIC)) {
				connections.put(PlanMode.CUSTOM, custom);
				connections.put(PlanMode.GENERIC, generic);
				generator.fill(custom);
				long[] facts = facts(custom);
				long generated = System.nanoTime();
				Shape shape = shape(custom);
				assertThat(shape.month().rows()).as("target rows of the 30-day window")
					.isBetween(MIN_WINDOW_ROWS, MAX_WINDOW_ROWS);
				assertThat(shape.month().keys()).as("keys of the 30-day window")
					.isBetween(MIN_WINDOW_KEYS, MAX_WINDOW_KEYS);
				Stats stats = stats(custom, generator.rareName());
				int changed = prepareState(custom);
				header(report, custom, postgres, generator, shape, stats, facts, changed);
				for (Route route : routes) {
					measured.add(measure(route, connections));
				}
				table(report, measured, threshold);
				report.append("Czas sondy: dane ").append(seconds(generated - started)).append(", pomiar ")
					.append(seconds(System.nanoTime() - generated)).append(".\n");
			}
		}
		System.out.println(report);
		if (out != null) {
			Files.createDirectories(out.toAbsolutePath().getParent());
			Files.writeString(out, report.toString(), StandardCharsets.UTF_8);
			System.out.println("Written to " + out.toAbsolutePath().normalize());
		}
		if (threshold != null) {
			assertThat(measured.stream()
				.filter(Measured::gated)
				.filter(route -> route.worse() > threshold)
				.map(Measured::name)
				.toList())
				.as("routes in the gate whose worse median is above %d ms", threshold)
				.isEmpty();
		}
	}

	// ---------------------------------------------------------------------------------------------------------------
	// Routes: what the application sends for each request. The routes and their names are those of the report
	// "before"; their statements are the repository's of the time.

	private static List<Route> routes(String rare, String frequent) {
		PostFilter none = filter(null, null, null, null, null);
		PostFilter rareQ = filter(rare, null, null, null, null);
		LocalDate weekFrom = YESTERDAY.minusDays(6);
		List<Route> routes = new ArrayList<>();
		routes.add(feed("Lista, Inwestycyjne, bez filtra", none, PostScope.INVESTMENT, 0));
		routes.add(feed("Lista, Wszystkie, bez filtra", none, PostScope.ALL, 0));
		routes.add(feed("Lista, rzadkie `q`", rareQ, PostScope.INVESTMENT, 0));
		routes.add(feed("Lista, `q` bez trafień", filter(NO_HIT_Q, null, null, null, null), PostScope.INVESTMENT, 0));
		routes.add(feed("Lista, szerokie `q`", filter(WIDE_Q, null, null, null, null), PostScope.INVESTMENT, 0));
		routes.add(feed("Lista, rodzaj i kierunek", filter(null, FILTER_KIND, FILTER_DIRECTION, null, null),
				PostScope.INVESTMENT, 0));
		routes.add(feed("Lista, rzadkie `q` i tydzień dat", filter(rare, null, null, weekFrom, YESTERDAY),
				PostScope.INVESTMENT, 0));
		routes.add(feed("Lista, daleka strona bez filtra (strona " + FAR_PAGE + ")", none, PostScope.INVESTMENT,
				FAR_PAGE));
		routes.add(feed("Lista, daleka strona z rzadkim `q` (strona " + FAR_FILTERED_PAGE + ")", rareQ,
				PostScope.INVESTMENT, FAR_FILTERED_PAGE));
		routes.add(catalogue("Katalog, 30 dni", TargetPeriod.LAST_30_DAYS.from(YESTERDAY), YESTERDAY, null,
				TargetOrder.POSTS));
		routes.add(catalogue("Katalog, 7 dni", TargetPeriod.LAST_7_DAYS.from(YESTERDAY), YESTERDAY, null,
				TargetOrder.POSTS));
		routes.add(catalogue("Katalog, 30 dni, szerokie `q`, kolejność po nazwie",
				TargetPeriod.LAST_30_DAYS.from(YESTERDAY), YESTERDAY, WIDE_Q, TargetOrder.NAME));
		routes.add(card(FREQUENT_CARD, TargetPeriod.LAST_30_DAYS.from(YESTERDAY), YESTERDAY,
				AnchorText.normalize(frequent)));
		routes.add(card(RARE_CARD, TargetPeriod.LAST_7_DAYS.from(YESTERDAY), YESTERDAY, AnchorText.normalize(rare)));
		// The routes of one day (S-59): the table of the day's overview and a card over it.
		routes.add(catalogue(DAY_CATALOGUE, DAY, DAY, null, TargetOrder.POSTS));
		routes.add(card(DAY_CARD, DAY, DAY, AnchorText.normalize(frequent)));
		routes.add(overview(DAY_OVERVIEW, DAY));
		// The searches of the feed (S-56, FR-036): the routes of the report "before" do not have them.
		routes.add(search(quoted(RARE_SEARCH) + ", rzadkie słowo", searching(RARE_SEARCH), PostScope.INVESTMENT, 0));
		routes.add(search(quoted(NO_HIT_SEARCH) + ", bez trafień", searching(NO_HIT_SEARCH), PostScope.INVESTMENT, 0));
		routes.add(search(quoted(FREQUENT_SEARCH) + ", częste słowo", searching(FREQUENT_SEARCH), PostScope.INVESTMENT, 0));
		routes.add(search(quoted(MEDIUM_SEARCH) + ", średnie słowo", searching(MEDIUM_SEARCH), PostScope.INVESTMENT, 0));
		routes.add(search(quoted(SHORT_SEARCH) + ", trzy litery", searching(SHORT_SEARCH), PostScope.INVESTMENT, 0));
		routes.add(search("dwa słowa (" + quoted(TWO_WORDS) + ")", searching(TWO_WORDS), PostScope.INVESTMENT, 0));
		routes.add(search("pięć słów (" + quoted(FIVE_WORDS) + ")", searching(FIVE_WORDS), PostScope.INVESTMENT, 0));
		routes.add(search("dziesięć słów (" + quoted(TEN_WORDS) + ")", searching(TEN_WORDS), PostScope.INVESTMENT, 0));
		routes.add(search(quoted(RARE_SEARCH) + " i tydzień dat", new PostFilter(null, null, null, startOf(weekFrom),
				startOf(YESTERDAY.plusDays(1)), RARE_SEARCH, null), PostScope.INVESTMENT, 0));
		routes.add(search(quoted(FREQUENT_SEARCH) + ", daleka strona (strona " + SEARCH_FAR_PAGE + ")",
				searching(FREQUENT_SEARCH), PostScope.INVESTMENT, SEARCH_FAR_PAGE));
		routes.add(search(quoted(MEDIUM_SEARCH) + " i rzadkie `q`",
				new PostFilter(rare, null, null, null, null, MEDIUM_SEARCH, null), PostScope.INVESTMENT, 0));
		routes.add(search(quoted(FREQUENT_SEARCH) + ", rodzaj i kierunek",
				new PostFilter(null, FILTER_KIND, FILTER_DIRECTION, null, null, FREQUENT_SEARCH, null),
				PostScope.INVESTMENT, 0));
		// Oldest first (S-54, FR-008): the texts _OLDEST, the index read backwards; no route "before" has them.
		routes.add(feed("Lista od najstarszych, Inwestycyjne, bez filtra", none, PostScope.INVESTMENT, PostOrder.OLDEST,
				0));
		routes.add(feed("Lista od najstarszych, daleka strona bez filtra (strona " + FAR_PAGE + ")", none,
				PostScope.INVESTMENT, PostOrder.OLDEST, FAR_PAGE));
		routes.add(feed("Lista od najstarszych, rodzaj i kierunek", filter(null, FILTER_KIND, FILTER_DIRECTION, null,
				null), PostScope.INVESTMENT, PostOrder.OLDEST, 0));
		routes.add(search(quoted(FREQUENT_SEARCH) + ", częste słowo, od najstarszych", searching(FREQUENT_SEARCH),
				PostScope.INVESTMENT, PostOrder.OLDEST, 0));
		routes.add(search(quoted(FREQUENT_SEARCH) + ", daleka strona (strona " + SEARCH_FAR_PAGE + "), od najstarszych",
				searching(FREQUENT_SEARCH), PostScope.INVESTMENT, PostOrder.OLDEST, SEARCH_FAR_PAGE));
		routes.add(search(unindexedTitle(SYMBOL_SEARCH), searching(SYMBOL_SEARCH), PostScope.INVESTMENT, 0));
		routes.add(search(unindexedTitle(TWO_LETTERS_ENGLISH), searching(TWO_LETTERS_ENGLISH), PostScope.INVESTMENT, 0));
		routes.add(search(unindexedTitle(TWO_LETTERS_POLISH), searching(TWO_LETTERS_POLISH), PostScope.INVESTMENT, 0));
		// The target's key (target-exact-feed-filter): `target`, equal to post_targets.target_key by its index; the
		// keys of the most frequent name and of the rare one, as the catalogue answers them.
		String frequentKey = AnchorText.normalize(frequent);
		String rareKey = AnchorText.normalize(rare);
		routes.add(feed("Lista, częsty `target`", targeted(frequentKey, null, null), PostScope.INVESTMENT, 0));
		routes.add(feed("Lista, rzadki `target`", targeted(rareKey, null, null), PostScope.INVESTMENT, 0));
		routes.add(feed("Lista, rzadki `target` i tydzień dat", targeted(rareKey, weekFrom, YESTERDAY),
				PostScope.INVESTMENT, 0));
		routes.add(search(quoted(FREQUENT_SEARCH) + " i częsty `target`",
				new PostFilter(null, null, null, null, null, FREQUENT_SEARCH, frequentKey), PostScope.INVESTMENT, 0));
		routes.add(feed("Lista, daleka strona z częstym `target` (strona " + FAR_FILTERED_PAGE + ")",
				targeted(frequentKey, null, null), PostScope.INVESTMENT, FAR_FILTERED_PAGE));
		routes.add(feed("Lista od najstarszych, częsty `target`", targeted(frequentKey, null, null),
				PostScope.INVESTMENT, PostOrder.OLDEST, 0));
		// A search with a wide target condition (search-target-feed-cost): the kind alone, or the kind and direction,
		// with words of every reach — also without a word for the index, which with a target condition is gated.
		routes.add(search("dziesięć słów (" + quoted(TEN_WORDS) + "), rodzaj i kierunek",
				searchingKind(TEN_WORDS, FILTER_DIRECTION), PostScope.INVESTMENT, 0));
		routes.add(search("dziesięć słów (" + quoted(TEN_WORDS) + "), sam rodzaj", searchingKind(TEN_WORDS, null),
				PostScope.INVESTMENT, 0));
		routes.add(search(quoted(FREQUENT_SEARCH) + ", sam rodzaj", searchingKind(FREQUENT_SEARCH, null),
				PostScope.INVESTMENT, 0));
		routes.add(search(quoted(RARE_SEARCH) + ", rodzaj i kierunek", searchingKind(RARE_SEARCH, FILTER_DIRECTION),
				PostScope.INVESTMENT, 0));
		routes.add(search(quoted(TWO_LETTERS_POLISH) + ", rodzaj i kierunek",
				searchingKind(TWO_LETTERS_POLISH, FILTER_DIRECTION), PostScope.INVESTMENT, 0));
		routes.add(search(quoted(TWO_LETTERS_POLISH) + ", sam rodzaj", searchingKind(TWO_LETTERS_POLISH, null),
				PostScope.INVESTMENT, 0));
		routes.add(search(quoted(WIDE_SEARCH) + ", rodzaj i kierunek", searchingKind(WIDE_SEARCH, FILTER_DIRECTION),
				PostScope.INVESTMENT, 0));
		routes.add(search(quoted(WIDE_SEARCH) + ", sam rodzaj", searchingKind(WIDE_SEARCH, null), PostScope.INVESTMENT,
				0));
		return routes;
	}

	/**
	 * The feed's filter of {@code q}, kind, direction and the Warsaw days {@code [from, to]}, as the route builds it.
	 */
	private static PostFilter filter(String q, TargetKind kind, Direction direction, LocalDate from, LocalDate to) {
		return new PostFilter(q, kind, direction, from == null ? null : startOf(from),
				to == null ? null : startOf(to.plusDays(1)), null, null);
	}

	/**
	 * The feed's filter of the target's key {@code key} and the Warsaw days {@code [from, to]}, as the route builds it.
	 */
	private static PostFilter targeted(String key, LocalDate from, LocalDate to) {
		return new PostFilter(null, null, null, from == null ? null : startOf(from),
				to == null ? null : startOf(to.plusDays(1)), null, key);
	}

	/** The feed's filter of the words {@code search} alone. */
	private static PostFilter searching(String search) {
		return new PostFilter(null, null, null, null, null, search, null);
	}

	/** The feed's filter of the words {@code search} with the kind {@link #FILTER_KIND} and {@code direction}. */
	private static PostFilter searchingKind(String search, Direction direction) {
		return new PostFilter(null, FILTER_KIND, direction, null, null, search, null);
	}

	private static String quoted(String words) {
		return "`" + words + "`";
	}

	/** The title of a search without a word the index can find: it is outside the gate, and says so. */
	private static String unindexedTitle(String words) {
		return quoted(words) + ", bez słowa dla indeksu";
	}

	/** The name of the route of the search {@code title}. */
	private static String searchName(String title) {
		return "Wyszukiwanie, " + title;
	}

	/**
	 * A route of the feed with a search: the text {@code PostRepository.findSearchedPage} chooses for the filter, with
	 * the values it binds (ten word slots, an unused one {@code ''}), one statement for the page's ids and both counts,
	 * then the page's posts read by key. A search without a target condition and without a word the trigram index can
	 * find ({@link PostFilter#searchPattern()} {@code null}) is the unindexed path ({@link Route#unindexed()}): every
	 * text of the filter's posts is read, and the gate does not judge it.
	 */
	private static Route search(String title, PostFilter filter, PostScope scope, int page) {
		return search(title, filter, scope, PostOrder.NEWEST, page);
	}

	/** {@link #search(String, PostFilter, PostScope, int)} in {@code order}: the text of that order, as the repository. */
	private static Route search(String title, PostFilter filter, PostScope scope, PostOrder order, int page) {
		List<String> words = filter.searchWords();
		assertThat(words).as("the words of " + title).isNotEmpty().hasSizeLessThanOrEqualTo(PostFilter.MAX_SEARCH_WORDS);
		Map<String, Object> values = new LinkedHashMap<>();
		for (int slot = 0; slot < PostFilter.MAX_SEARCH_WORDS; slot++) {
			values.put("w" + (slot + 1), slot < words.size() ? words.get(slot) : "");
		}
		values.put("publishedFrom", instant(filter.publishedFrom()));
		values.put("publishedBefore", instant(filter.publishedBefore()));
		values.put("investmentOnly", scope == PostScope.INVESTMENT);
		values.put("size", PAGE_SIZE);
		values.put("offset", page * PAGE_SIZE);
		String sql;
		boolean unindexed = false;
		if (filter.searchesByWordFirst()) {
			sql = switch (order) {
				case NEWEST -> PostRepository.SEARCH_TARGET_FEED_INDEXED;
				case OLDEST -> PostRepository.SEARCH_TARGET_FEED_INDEXED_OLDEST;
			};
			values.put("stage", PostStage.ASSESSED.value());
			values.put("pattern", filter.searchPattern());
			values.put("kind", text(filter.kind() == null ? null : filter.kind().value()));
			values.put("direction", text(filter.direction() == null ? null : filter.direction().value()));
		}
		else if (filter.hasTargetCondition()) {
			sql = switch (order) {
				case NEWEST -> PostRepository.SEARCH_TARGET_FEED;
				case OLDEST -> PostRepository.SEARCH_TARGET_FEED_OLDEST;
			};
			values.put("pattern", text(filter.quotePattern()));
			values.put("kind", text(filter.kind() == null ? null : filter.kind().value()));
			values.put("direction", text(filter.direction() == null ? null : filter.direction().value()));
			values.put("target", text(filter.target()));
		}
		else if (filter.searchPattern() != null) {
			sql = switch (order) {
				case NEWEST -> PostRepository.SEARCH_FEED_INDEXED;
				case OLDEST -> PostRepository.SEARCH_FEED_INDEXED_OLDEST;
			};
			values.put("stage", PostStage.ASSESSED.value());
			values.put("pattern", filter.searchPattern());
		}
		else {
			sql = switch (order) {
				case NEWEST -> PostRepository.SEARCH_FEED_SCANNED;
				case OLDEST -> PostRepository.SEARCH_FEED_SCANNED_OLDEST;
			};
			values.put("stage", PostStage.ASSESSED.value());
			unindexed = true;
		}
		Bound statement = Bound.of(sql, values);
		return new Route(searchName(title), db -> {
			ScopeCounts counts;
			List<UUID> ids = new ArrayList<>();
			try (PreparedStatement prepared = statement.prepare(db); ResultSet result = prepared.executeQuery()) {
				result.next();
				counts = new ScopeCounts(result.getLong(1), result.getLong(2));
				do {
					UUID id = result.getObject(3, UUID.class);
					if (id != null) {
						ids.add(id);
					}
				}
				while (result.next());
			}
			int rows = postsByKey(db, ids);
			return rows + " postów na stronie; Inwestycyjne " + counts.investment() + ", Wszystkie " + counts.all();
		}, unindexed);
	}

	/** The page's posts read by key, as {@code findAllById} reads them: every column of each. */
	private static int postsByKey(Connection db, List<UUID> ids) throws SQLException {
		if (ids.isEmpty()) {
			return 0;
		}
		try (PreparedStatement prepared = db.prepareStatement("SELECT p.* FROM posts p WHERE p.id = ANY (?)")) {
			prepared.setArray(1, db.createArrayOf("uuid", ids.toArray()));
			try (ResultSet result = prepared.executeQuery()) {
				int columns = result.getMetaData().getColumnCount();
				int rows = 0;
				while (result.next()) {
					for (int column = 1; column <= columns; column++) {
						result.getObject(column);
					}
					rows++;
				}
				return rows;
			}
		}
	}

	/**
	 * A route of the feed: its page and its counts, as {@code PostRepository.findAssessedPage} chooses them — without
	 * a target condition the page and the counts of both scopes, with one the page and one count, both scopes'.
	 */
	private static Route feed(String name, PostFilter filter, PostScope scope, int page) {
		return feed(name, filter, scope, PostOrder.NEWEST, page);
	}

	/**
	 * {@link #feed(String, PostFilter, PostScope, int)} in {@code order}: the page's text of that order, as the
	 * repository chooses it; the counts are the same texts in both orders.
	 */
	private static Route feed(String name, PostFilter filter, PostScope scope, PostOrder order, int page) {
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("stage", PostStage.ASSESSED.value());
		values.put("pattern", text(filter.quotePattern()));
		values.put("kind", text(filter.kind() == null ? null : filter.kind().value()));
		values.put("direction", text(filter.direction() == null ? null : filter.direction().value()));
		values.put("target", text(filter.target()));
		values.put("publishedFrom", instant(filter.publishedFrom()));
		values.put("publishedBefore", instant(filter.publishedBefore()));
		values.put("investmentOnly", scope == PostScope.INVESTMENT);
		values.put("size", PAGE_SIZE);
		values.put("offset", page * PAGE_SIZE);
		boolean targets = filter.hasTargetCondition();
		Bound pageStatement = Bound.of(switch (order) {
			case NEWEST -> targets ? PostRepository.TARGET_FEED_PAGE : PostRepository.FEED_PAGE;
			case OLDEST -> targets ? PostRepository.TARGET_FEED_PAGE_OLDEST : PostRepository.FEED_PAGE_OLDEST;
		}, values);
		Bound countStatement = Bound.of(targets ? PostRepository.TARGET_FEED_COUNT : PostRepository.FEED_COUNTS,
				values);
		return new Route(name, db -> {
			int rows = rows(db, pageStatement);
			ScopeCounts counts;
			if (targets) {
				long matching = count(db, countStatement);
				counts = new ScopeCounts(matching, matching);
			}
			else {
				counts = counts(db, countStatement);
			}
			return rows + " postów na stronie; Inwestycyjne " + counts.investment() + ", Wszystkie " + counts.all();
		});
	}

	/**
	 * A route of the catalogue: {@code TargetCatalog.page} of the Warsaw days {@code [from, to]} in the investment scope,
	 * page 0.
	 */
	private static Route catalogue(String name, LocalDate from, LocalDate to, String q, TargetOrder order) {
		return new Route(name, db -> {
			Catalogue found = catalogue(db, from, to, q, order);
			return found.rows() + " wierszy celów, " + found.keys() + " celów, " + found.page() + " na stronie;"
					+ " Inwestycyjne " + found.counts().investment() + ", Wszystkie " + found.counts().all();
		});
	}

	/** What one request of the catalogue found: the rows streamed, the keys that meet {@code q}, the page's rows. */
	private record Catalogue(long rows, long keys, int page, ScopeCounts counts) {
	}

	/**
	 * {@code TargetCatalog.page} without Spring: one transaction, the targets streamed (the repository's fetch size)
	 * into a {@link TargetTally}, its page, and the counts of the Warsaw days {@code [first, last]} — or, with a
	 * name's condition, the posts with a matching target in both scopes.
	 */
	private static Catalogue catalogue(Connection db, LocalDate first, LocalDate last, String q, TargetOrder order)
			throws SQLException {
		Instant from = startOf(first);
		Instant until = startOf(last.plusDays(1));
		db.setAutoCommit(false);
		try {
			TargetTally tally = new TargetTally();
			long rows = 0;
			try (PreparedStatement statement = targetStances(from, until).prepare(db)) {
				statement.setFetchSize(PostRepository.TARGET_STANCES_FETCH_SIZE);
				try (ResultSet result = statement.executeQuery()) {
					while (result.next()) {
						tally.add(stance(result));
						rows++;
					}
				}
			}
			TargetTally.Page page = tally.page(q, order, 0, PAGE_SIZE);
			Predicate<String> named = TargetTally.nameCondition(q);
			ScopeCounts counts;
			if (named == null) {
				counts = counts(db, periodCounts(from, until));
			}
			else {
				long matching = tally.posts(named).size();
				counts = new ScopeCounts(matching, matching);
			}
			db.commit();
			return new Catalogue(rows, page.total(), page.items().size(), counts);
		}
		finally {
			db.setAutoCommit(true);
		}
	}

	/** A row of {@link PostRepository#TARGET_STANCES} as {@code findTargetStances} maps it. */
	private static TargetStance stance(ResultSet result) throws SQLException {
		return new TargetStance(result.getObject(1, UUID.class), result.getInt(5),
				result.getObject(6, OffsetDateTime.class).toInstant(), result.getString(2), result.getString(7),
				TargetKind.fromValue(result.getString(3)), Direction.fromValue(result.getString(4)));
	}

	/**
	 * A route of a target's card: {@code TargetCatalog.card} of {@code key} in the Warsaw days {@code [from, to]}, the
	 * investment scope.
	 */
	private static Route card(String name, LocalDate from, LocalDate to, String key) {
		return new Route(name, db -> {
			Card found = card(db, from, to, key);
			return found.rows() + " wierszy celów, " + found.posts() + " postów celu, " + found.statements()
					+ " wypowiedzi, " + found.hedged() + " ostrożnych stanowisk";
		});
	}

	/**
	 * What one request of a card found: the rows streamed, the key's posts, the statements shown and their hedged
	 * stances.
	 */
	private record Card(long rows, long posts, int statements, long hedged) {
	}

	/**
	 * {@code TargetCatalog.card} without Spring: one transaction in {@code REPEATABLE READ}, the targets streamed (the
	 * repository's fetch size) into {@link TargetTally#card}, then the shown posts ({@link PostRepository#CARD_POSTS})
	 * and their latest {@code ok} assessments ({@link AssessmentRepository#LATEST_WITH_STATUS}, every column read, as
	 * Hibernate reads the entity), whose outputs say which stances are hedged ({@link TargetCatalog#hedgedAt}).
	 */
	private static Card card(Connection db, LocalDate first, LocalDate last, String key) throws SQLException {
		Instant from = startOf(first);
		Instant until = startOf(last.plusDays(1));
		db.setAutoCommit(false);
		db.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
		try {
			long[] rows = { 0 };
			Optional<TargetTally.Card> found;
			try (PreparedStatement statement = targetStances(from, until).prepare(db)) {
				statement.setFetchSize(PostRepository.TARGET_STANCES_FETCH_SIZE);
				try (ResultSet result = statement.executeQuery()) {
					found = TargetTally.card(key, stances(result).peek(any -> rows[0]++),
							TargetCatalog.CARD_STATEMENTS);
				}
			}
			if (found.isEmpty()) {
				db.commit();
				return new Card(rows[0], 0, 0, 0);
			}
			List<TargetTally.PostTargets> newest = found.get().newest();
			long hedged = hedged(db, newest);
			db.commit();
			return new Card(rows[0], found.get().row().posts(), newest.size(), hedged);
		}
		finally {
			db.setAutoCommit(true);
			db.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
		}
	}

	/**
	 * The reads of the statements of {@code newest}, as {@code TargetCatalog} sends them: the shown posts
	 * ({@link PostRepository#CARD_POSTS}) and their latest {@code ok} assessments
	 * ({@link AssessmentRepository#LATEST_WITH_STATUS}, every column read, as Hibernate reads the entity), each once
	 * for all their ids, none for no ids; the hedged stances they show ({@link TargetCatalog#hedgedAt}).
	 */
	private static long hedged(Connection db, List<TargetTally.PostTargets> newest) throws SQLException {
		List<Object> ids = newest.stream().map(TargetTally.PostTargets::postId).distinct().collect(Collectors.toList());
		if (ids.isEmpty()) {
			return 0;
		}
		rows(db, Bound.of(PostRepository.CARD_POSTS, Map.of("ids", ids)));
		Map<UUID, AssessmentOutputV2> outputs = new HashMap<>();
		try (PreparedStatement statement = Bound
			.of(AssessmentRepository.LATEST_WITH_STATUS,
					Map.of("postIds", ids, "status", AssessmentResult.Status.OK.value()))
			.prepare(db); ResultSet result = statement.executeQuery()) {
			int columns = result.getMetaData().getColumnCount();
			while (result.next()) {
				for (int column = 1; column <= columns; column++) {
					result.getObject(column);
				}
				outputs.put(result.getObject("post_id", UUID.class),
						ContractJson.MAPPER.readValue(result.getString("output"), AssessmentOutputV2.class));
			}
		}
		return newest.stream()
			.flatMap(post -> TargetTally.stances(post.targets(), TargetCatalog.hedgedAt(outputs.get(post.postId())))
				.stream())
			.filter(TargetTally.StanceFact::hedged)
			.count();
	}

	/** A route of the day's overview: {@code TargetCatalog.day} of {@code day}, the investment scope. */
	private static Route overview(String name, LocalDate day) {
		return new Route(name, db -> {
			Overview found = overview(db, day);
			return found.rows() + " wierszy celów, " + found.totals().targets() + " celów, "
					+ found.totals().stances() + " stanowisk, " + found.cards() + " kart, " + found.statements()
					+ " wypowiedzi, " + found.hedged() + " ostrożnych stanowisk; Inwestycyjne "
					+ found.counts().investment() + ", Wszystkie " + found.counts().all() + ", " + found.sources()
					+ " źródeł; wcześniejszy dzień " + (found.earlierDay() == null ? "—" : found.earlierDay());
		});
	}

	/**
	 * What one request of the day's overview found: the rows streamed, the day's totals, the cards with their
	 * statements and hedged stances, the counts of the scopes, the sources with posts and the earlier day.
	 */
	private record Overview(long rows, TargetTally.Totals totals, int cards, int statements, long hedged,
			ScopeCounts counts, int sources, LocalDate earlierDay) {
	}

	/**
	 * {@code TargetCatalog.day} without Spring: one transaction in {@code REPEATABLE READ} sending its statements in
	 * its order — the targets streamed (the repository's fetch size) into {@link TargetTally#day}, the counts of the
	 * day ({@link PostRepository#PERIOD_COUNTS}) and of its sources ({@link PostRepository#SOURCE_COUNTS}), the cards'
	 * posts and their latest {@code ok} assessments once for every card ({@link #hedged}), and only for a day
	 * without a post of either scope its earlier day ({@link PostRepository#LATEST_BEFORE}).
	 */
	private static Overview overview(Connection db, LocalDate day) throws SQLException {
		Instant from = startOf(day);
		Instant until = startOf(day.plusDays(1));
		db.setAutoCommit(false);
		db.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
		try {
			long[] rows = { 0 };
			TargetTally.Day tally;
			try (PreparedStatement statement = targetStances(from, until).prepare(db)) {
				statement.setFetchSize(PostRepository.TARGET_STANCES_FETCH_SIZE);
				try (ResultSet result = statement.executeQuery()) {
					tally = TargetTally.day(stances(result).peek(any -> rows[0]++), TargetCatalog.TOP_TARGETS,
							TargetCatalog.TOP_STATEMENTS);
				}
			}
			ScopeCounts counts = counts(db, periodCounts(from, until));
			int sources = rows(db, Bound.of(PostRepository.SOURCE_COUNTS, periodValues(from, until)));
			List<TargetTally.PostTargets> shown = tally.top().stream().flatMap(card -> card.newest().stream()).toList();
			long hedged = hedged(db, shown);
			LocalDate earlierDay = null;
			if (counts.all() == 0) {
				Map<String, Object> values = new LinkedHashMap<>();
				values.put("stage", PostStage.ASSESSED.value());
				values.put("before", from);
				try (PreparedStatement statement = Bound.of(PostRepository.LATEST_BEFORE, values).prepare(db);
						ResultSet result = statement.executeQuery()) {
					if (result.next()) {
						earlierDay = LocalDate.ofInstant(result.getObject(1, OffsetDateTime.class).toInstant(), ZONE);
					}
				}
			}
			db.commit();
			return new Overview(rows[0], tally.totals(), tally.top().size(), shown.size(), hedged, counts, sources,
					earlierDay);
		}
		finally {
			db.setAutoCommit(true);
			db.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
		}
	}

	/** The rows of {@link PostRepository#TARGET_STANCES} as a stream, read as the caller consumes it. */
	private static Stream<TargetStance> stances(ResultSet result) {
		return StreamSupport.stream(new Spliterators.AbstractSpliterator<TargetStance>(Long.MAX_VALUE,
				Spliterator.ORDERED) {

			@Override
			public boolean tryAdvance(Consumer<? super TargetStance> action) {
				try {
					if (!result.next()) {
						return false;
					}
					action.accept(stance(result));
					return true;
				}
				catch (SQLException ex) {
					throw new IllegalStateException(ex);
				}
			}

		}, false);
	}

	/** {@link PostRepository#TARGET_STANCES} with the values {@code findTargetStances} binds. */
	private static Bound targetStances(Instant from, Instant until) {
		return Bound.of(PostRepository.TARGET_STANCES, periodValues(from, until));
	}

	/** {@link PostRepository#PERIOD_COUNTS} with the values {@code countPublishedIn} binds. */
	private static Bound periodCounts(Instant from, Instant until) {
		return Bound.of(PostRepository.PERIOD_COUNTS, periodValues(from, until));
	}

	private static Map<String, Object> periodValues(Instant from, Instant until) {
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("stage", PostStage.ASSESSED.value());
		values.put("from", from);
		values.put("until", until);
		return values;
	}

	private static Instant startOf(LocalDate day) {
		return day.atStartOfDay(ZONE).toInstant();
	}

	// ---------------------------------------------------------------------------------------------------------------
	// Statements: named parameters turned into JDBC's, bound by type as the application binds them.

	/** A {@code null} of a JDBC type: a {@code String} is sent as {@code varchar}, an {@code Instant} without one. */
	private record Null(int sqlType) {
	}

	private static Object text(String value) {
		return value == null ? new Null(Types.VARCHAR) : value;
	}

	private static Object instant(Instant value) {
		return value == null ? new Null(Types.TIMESTAMP_WITH_TIMEZONE) : value;
	}

	/** An instant as pgjdbc sends a {@code timestamptz}. */
	private static OffsetDateTime timestamptz(Instant instant) {
		return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	/** A statement as the application sends it: a {@code ?} for each occurrence of a named parameter, and its value. */
	private record Bound(String sql, List<Object> values) {

		/** {@code sql} with each {@code :name} a parameter of its own; a name without a value fails. */
		static Bound of(String sql, Map<String, Object> values) {
			Matcher named = NAMED.matcher(sql);
			StringBuilder positional = new StringBuilder();
			List<Object> bound = new ArrayList<>();
			while (named.find()) {
				String name = named.group(1);
				if (!values.containsKey(name)) {
					throw new IllegalArgumentException("no value for :" + name + " in " + sql);
				}
				Object value = values.get(name);
				if (value instanceof List<?> list) {
					// A collection, as Hibernate expands it: a parameter for each element.
					bound.addAll(list);
					named.appendReplacement(positional, String.join(", ", Collections.nCopies(list.size(), "?")));
				}
				else {
					bound.add(value);
					named.appendReplacement(positional, "?");
				}
			}
			named.appendTail(positional);
			return new Bound(positional.toString(), bound);
		}

		PreparedStatement prepare(Connection db) throws SQLException {
			PreparedStatement statement = db.prepareStatement(sql);
			for (int i = 0; i < values.size(); i++) {
				Object value = values.get(i);
				int index = i + 1;
				switch (value) {
					case Null empty -> statement.setNull(index, empty.sqlType());
					case String text -> statement.setString(index, text);
					case Boolean flag -> statement.setBoolean(index, flag);
					case Integer number -> statement.setInt(index, number);
					case Instant instant -> statement.setObject(index, timestamptz(instant));
					case UUID id -> statement.setObject(index, id);
					default -> throw new IllegalArgumentException("no binding of " + value.getClass());
				}
			}
			return statement;
		}

	}

	/** The rows of {@code statement}, each column read. */
	private static int rows(Connection db, Bound statement) throws SQLException {
		try (PreparedStatement prepared = statement.prepare(db); ResultSet result = prepared.executeQuery()) {
			int columns = result.getMetaData().getColumnCount();
			int rows = 0;
			while (result.next()) {
				for (int column = 1; column <= columns; column++) {
					result.getObject(column);
				}
				rows++;
			}
			return rows;
		}
	}

	/** The one value of a count. */
	private static long count(Connection db, Bound statement) throws SQLException {
		try (PreparedStatement prepared = statement.prepare(db); ResultSet result = prepared.executeQuery()) {
			result.next();
			return result.getLong(1);
		}
	}

	/** The one row of {@code (investment, all)} of a count. */
	private static ScopeCounts counts(Connection db, Bound statement) throws SQLException {
		try (PreparedStatement prepared = statement.prepare(db); ResultSet result = prepared.executeQuery()) {
			result.next();
			return new ScopeCounts(result.getLong(1), result.getLong(2));
		}
	}

	// ---------------------------------------------------------------------------------------------------------------
	// Measurement.

	/** The plan a connection uses for its prepared statements. */
	private enum PlanMode {

		CUSTOM("force_custom_plan"),

		GENERIC("force_generic_plan");

		private final String setting;

		PlanMode(String setting) {
			this.setting = setting;
		}

	}

	/**
	 * The application's setting of the driver's {@code options} (the session's settings: {@code jit} off), read from
	 * {@code application.properties} on the class path, so the probe's sessions are the application's.
	 */
	private static final String DRIVER_OPTIONS = "spring.datasource.hikari.data-source-properties.options";

	/**
	 * A connection whose statements are prepared on the server from their first run, with {@code mode}'s plans and the
	 * application's session options ({@link #DRIVER_OPTIONS}).
	 */
	private static Connection connect(PostgreSQLContainer postgres, PlanMode mode) throws SQLException {
		Properties properties = new Properties();
		properties.setProperty("user", postgres.getUsername());
		properties.setProperty("password", postgres.getPassword());
		properties.setProperty("prepareThreshold", "1");
		properties.setProperty("options", applicationSetting(DRIVER_OPTIONS));
		Connection db = DriverManager.getConnection(postgres.getJdbcUrl(), properties);
		try (Statement statement = db.createStatement()) {
			statement.execute("SET plan_cache_mode = " + mode.setting);
		}
		return db;
	}

	/** The value of {@code key} in the application's {@code application.properties} on the class path; it must be set. */
	private static String applicationSetting(String key) {
		Properties application = new Properties();
		try (InputStream in = ReadCostProbe.class.getResourceAsStream("/application.properties")) {
			assertThat(in).as("application.properties on the class path").isNotNull();
			application.load(new InputStreamReader(in, StandardCharsets.UTF_8));
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		String value = application.getProperty(key);
		assertThat(value).as(key + " in application.properties").isNotBlank();
		return value;
	}

	/** One request: what it found, in words. */
	@FunctionalInterface
	private interface Execution {

		String run(Connection db) throws SQLException;

	}

	/**
	 * A request of the report. {@code unindexed}: a search that reads every text of the filter's posts because it has
	 * no word the trigram index can find ({@code ai}, {@code s&p}); its cost is reported, the gate leaves it out.
	 */
	private record Route(String name, Execution execution, boolean unindexed) {

		Route(String name, Execution execution) {
			this(name, execution, false);
		}

	}

	private record Timing(double median, double max) {
	}

	private record Measured(String name, String result, Timing custom, Timing generic, boolean unindexed) {

		/** Whether the threshold judges the route: all but the unindexed searches. */
		boolean gated() {
			return !unindexed;
		}

		/** The worse of the two medians: the one the threshold judges. */
		double worse() {
			return Math.max(custom.median(), generic.median());
		}

	}

	/**
	 * {@code route} in both plan modes, {@value #WARM_UP} warm-up runs and {@value #RUNS} measured ones each; every
	 * run must find the same.
	 */
	private static Measured measure(Route route, Map<PlanMode, Connection> connections) throws SQLException {
		Map<PlanMode, Timing> timings = new EnumMap<>(PlanMode.class);
		String result = null;
		for (PlanMode mode : PlanMode.values()) {
			List<Double> times = new ArrayList<>();
			for (int run = 0; run < WARM_UP + RUNS; run++) {
				long start = System.nanoTime();
				String found = route.execution().run(connections.get(mode));
				double ms = (System.nanoTime() - start) / 1e6;
				if (result == null) {
					result = found;
				}
				else if (!result.equals(found)) {
					throw new IllegalStateException(route.name() + ": " + found + " in " + mode + ", was " + result);
				}
				if (run >= WARM_UP) {
					times.add(ms);
				}
			}
			times.sort(Double::compare);
			int middle = times.size() / 2;
			double median = times.size() % 2 == 1 ? times.get(middle) : (times.get(middle - 1) + times.get(middle)) / 2;
			timings.put(mode, new Timing(median, times.getLast()));
		}
		System.out.println(route.name() + ": " + result + "; " + timings);
		return new Measured(route.name(), result, timings.get(PlanMode.CUSTOM), timings.get(PlanMode.GENERIC),
				route.unindexed());
	}

	// ---------------------------------------------------------------------------------------------------------------
	// Data: posts with their attempts, written with COPY a few days at a time.

	/** What the latest {@code ok} assessment of an assessed post is. */
	private enum Kind {

		/** The no-content prefilter's output: no model call, no targets. */
		PREFILTERED,

		/** The model's {@code not_investment_related}: no targets (contract-v2.md D15). */
		NOT_INVESTMENT,

		/** The model's investment post (mostly {@code investment_related}, some {@code unclear}) without targets. */
		WITHOUT_TARGETS,

		/** The model's investment post with 1–6 targets. */
		WITH_TARGETS

	}

	/** Posts never assessed (half stored, half failed after one attempt), of all posts. */
	private static final double UNASSESSED = 0.02;

	/** The kinds of the assessed posts' assessments, in percent: 8 + 12 + 25 + 55. */
	private static final int[] KIND_WEIGHTS = { 8, 12, 25, 55 };

	/** Of the investment posts without targets, those the model found {@code unclear}. */
	private static final double UNCLEAR = 0.2;

	/** Of the posts the model assessed, those with a failed attempt before the {@code ok} one. */
	private static final double SECOND_ATTEMPT = 0.03;

	/** How many targets a post with targets has, 1–6, in percent: 2.75 on average. */
	private static final int[] TARGET_COUNT_WEIGHTS = { 25, 25, 20, 15, 10, 5 };

	/** Targets whose anchor is a phrase of its own, no other target's. */
	private static final double ONE_OFF = 0.23;

	/** The names the other targets are drawn from, by a power law of their rank. */
	private static final int NAMES = 3000;

	/** The spellings of a name, in percent: as written, lower case, {@code #} with lower case, upper case. */
	private static final int[] SPELLING_WEIGHTS = { 55, 20, 15, 10 };

	private static final TargetKind[] KINDS = TargetKind.values();

	/** The kinds in {@link TargetKind}'s order, in percent. */
	private static final int[] KIND_OF_TARGET_WEIGHTS = { 50, 20, 10, 10, 8, 2 };

	private static final Direction[] DIRECTIONS = Direction.values();

	/** The directions in {@link Direction}'s order, in percent. */
	private static final int[] DIRECTION_WEIGHTS = { 35, 20, 15, 5, 20, 5 };

	private static final ClaimKind[] CLAIM_KINDS = { ClaimKind.OPINION, ClaimKind.INVESTMENT_THESIS,
			ClaimKind.FACTUAL_CLAIM };

	/** The days written by one round of COPY. */
	private static final int BATCH_DAYS = 10;

	private static final String CHANNEL = "gielda";

	private static final String MODEL = "openai/gpt-6-luna";

	/** Syllables of the names: Polish, without {@code q}, {@code v} and {@code x}. */
	private static final String[] SYLLABLES = { "ba", "be", "bo", "bą", "brze", "ce", "cha", "cho", "cie", "cze",
			"ćwi", "da", "do", "dzie", "dź", "fa", "ga", "go", "gró", "ja", "ję", "ka", "ke", "ko", "kra", "la", "le",
			"lo", "ła", "łę", "łu", "ma", "me", "mo", "mie", "na", "ne", "no", "nó", "pa", "pe", "po", "pię", "prze",
			"ra", "re", "ro", "rą", "rzę", "sa", "se", "so", "sie", "sko", "śla", "stra", "szy", "ta", "te", "to", "tó",
			"wa", "we", "wi", "wo", "wę", "za", "ze", "zo", "źro", "ża", "żu" };

	/** Words of the one-off phrases. */
	private static final String[] PHRASE_WORDS = { "dywidenda", "kurs", "zysk", "przychody", "obligacje", "inflacja",
			"stopy", "rynek", "akcje", "wycena", "raport", "spółki", "sektor", "paliwa", "banki", "energetyka", "złoto",
			"waluty", "giełda", "emisja", "marża", "kredyty", "długi", "ropa", "gaz", "miedź", "deweloperzy", "gry",
			"handel", "transport" };

	/** Words of the posts' text and the claims' statements. */
	private static final String[] TEXT_WORDS = { "spółka", "kurs", "akcje", "dywidenda", "wyniki", "kwartał", "zysk",
			"przychody", "rynek", "inwestorzy", "wzrost", "spadek", "cena", "wycena", "raport", "zarząd", "emisja",
			"obligacje", "inflacja", "stopy", "banki", "paliwa", "energia", "złoty", "dolar", "giełda", "portfel",
			"ryzyko", "trend", "opór", "wsparcie", "kupuję", "sprzedaję", "trzymam", "myślę", "że", "to", "jest",
			"będzie", "może", "nie", "tak", "bardzo", "dobrze", "słabo", "dzisiaj", "jutro", "tydzień", "miesiąc",
			"rok" };

	private static final String RAW_COLUMNS = "id, source, content_encoding, media_type, payload, sha256";

	private static final String POST_COLUMNS = "id, source, item_type, source_item_id, published_at, title, body,"
			+ " author, slug, web_url, tags, raw_payload_id, content_hash, stage, assessment_attempts, first_run_id,"
			+ " created_at, updated_at, channel, language";

	private static final String ASSESSMENT_COLUMNS = "id, post_id, run_id, status, failure_class, input, input_hash,"
			+ " output, violations, raw_text, result_source, provider, model, channel, service_tier, flex_fallback,"
			+ " reasoning_effort, output_mode, prompt_version, contract_version, assessed_at, input_tokens,"
			+ " output_tokens, cached_tokens, duration_ms, attempts";

	/**
	 * The words and lengths of real texts, from which the posts' titles and bodies are put together: Wykop's bodies
	 * (the gold set's posts, read in place), Reddit's bodies and titles ({@link #CORPUS_DIRECTORY}). A text is runs of
	 * 4–14 consecutive words of a corpus, taken from a random place, up to a length drawn from the lengths of its
	 * samples; Wykop's lengths are scaled to production's mean ({@link #WYKOP_MEAN_BODY}).
	 */
	private record Corpus(String[] wykopWords, int[] wykopLengths, double wykopScale, String[] redditWords,
			int[] redditLengths, String[] titleWords, int[] titleLengths) {

		private static final JsonMapper JSON = JsonMapper.builder().build();

		static Corpus load() {
			try {
				List<String> wykop = new ArrayList<>();
				for (JsonNode post : JSON.readTree(Files.readString(WYKOP_CORPUS, StandardCharsets.UTF_8))) {
					JsonNode body = post.path("input").path("item").path("body");
					if (body.isString() && !normalized(body.asString()).isEmpty()) {
						wykop.add(normalized(body.asString()));
					}
				}
				List<String> bodies = new ArrayList<>();
				List<String> titles = new ArrayList<>();
				for (JsonNode post : JSON.readTree(
						Files.readString(CORPUS_DIRECTORY.resolve("reddit-posts.json"), StandardCharsets.UTF_8))) {
					bodies.add(normalized(post.path("body").asString()));
					titles.add(normalized(post.path("title").asString()));
				}
				int[] wykopLengths = lengths(wykop);
				double wykopMean = Arrays.stream(wykopLengths).average().orElseThrow();
				return new Corpus(words(wykop), wykopLengths, WYKOP_MEAN_BODY / wykopMean, words(bodies), lengths(bodies),
						words(titles), lengths(titles));
			}
			catch (IOException ex) {
				throw new UncheckedIOException(ex);
			}
		}

		/** The text with each run of white space one space, so a word never holds white space. */
		private static String normalized(String text) {
			return String.join(" ", text.trim().split("\\s+"));
		}

		private static int[] lengths(List<String> texts) {
			return texts.stream().mapToInt(String::length).filter(length -> length > 0).toArray();
		}

		private static String[] words(List<String> texts) {
			return texts.stream().flatMap(text -> Arrays.stream(text.split(" "))).filter(word -> !word.isEmpty())
				.toArray(String[]::new);
		}

		String title(SplittableRandom random) {
			return text(titleWords, titleLengths[random.nextInt(titleLengths.length)], random);
		}

		String body(boolean reddit, SplittableRandom random) {
			return reddit ? text(redditWords, redditLengths[random.nextInt(redditLengths.length)], random)
					: text(wykopWords, Math.max(1, (int) (wykopLengths[random.nextInt(wykopLengths.length)] * wykopScale)),
							random);
		}

		private static String text(String[] words, int length, SplittableRandom random) {
			StringBuilder out = new StringBuilder();
			while (out.length() < length) {
				int at = random.nextInt(words.length);
				int run = 4 + random.nextInt(11);
				for (int i = 0; i < run && at + i < words.length && out.length() < length; i++) {
					out.append(out.isEmpty() ? "" : " ").append(words[at + i]);
				}
			}
			return out.toString();
		}

	}

	/** The data, deterministic for {@link #SEED}: one random sequence, in the order the posts are written. */
	private static final class Generator {

		private final SplittableRandom random = new SplittableRandom(SEED);

		private final List<String> names = new ArrayList<>();

		private final List<TargetKind> nameKinds = new ArrayList<>();

		private final UUID runId = uuid();

		private final Corpus corpus = Corpus.load();

		private long postNumber;

		private long phraseNumber;

		Generator() {
			Set<String> unique = new LinkedHashSet<>();
			while (unique.size() < NAMES) {
				// The rare name is long, so no other name contains it.
				int syllables = unique.size() == RARE_RANK - 1 ? 4 : 2 + random.nextInt(3);
				StringBuilder name = new StringBuilder();
				for (int i = 0; i < syllables; i++) {
					name.append(SYLLABLES[random.nextInt(SYLLABLES.length)]);
				}
				unique.add(name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1));
			}
			names.addAll(unique);
			for (int i = 0; i < NAMES; i++) {
				nameKinds.add(KINDS[pick(KIND_OF_TARGET_WEIGHTS)]);
			}
			String rare = rareName().toLowerCase(Locale.ROOT);
			long containing = names.stream().filter(name -> name.toLowerCase(Locale.ROOT).contains(rare)).count();
			if (containing != 1 || List.of(PHRASE_WORDS).stream().anyMatch(word -> word.contains(rare))) {
				throw new IllegalStateException("the rare name " + rareName() + " is in another text");
			}
		}

		/** The name of rank {@value #RARE_RANK}: the rare {@code q}. */
		String rareName() {
			return names.get(RARE_RANK - 1);
		}

		/** The name of rank 1: the most frequent target, the card of a frequent one. */
		String frequentName() {
			return names.getFirst();
		}

		/** The run that stored and assessed every post, then the posts day by day, oldest first. */
		void fill(Connection db) throws SQLException, IOException {
			try (PreparedStatement run = db.prepareStatement(
					"INSERT INTO pipeline_runs (id, kind, status, requested_by) VALUES (?, 'retry', 'succeeded', ?)")) {
				run.setObject(1, runId);
				run.setObject(2, SystemAccount.SCHEDULER.id());
				run.executeUpdate();
			}
			StringBuilder raws = new StringBuilder();
			StringBuilder posts = new StringBuilder();
			StringBuilder assessments = new StringBuilder();
			LocalDate first = YESTERDAY.minusDays(DAYS - 1);
			for (int d = 0; d < DAYS; d++) {
				LocalDate day = first.plusDays(d);
				Instant start = startOf(day);
				long seconds = Duration.between(start, startOf(day.plusDays(1))).toSeconds();
				for (int slot = 0; slot < POSTS_PER_DAY; slot++) {
					post(start.plusSeconds(slot * seconds / POSTS_PER_DAY), raws, posts, assessments);
				}
				if ((d + 1) % BATCH_DAYS == 0 || d == DAYS - 1) {
					copy(db, "raw_payloads", RAW_COLUMNS, raws);
					copy(db, "posts", POST_COLUMNS, posts);
					copy(db, "assessments", ASSESSMENT_COLUMNS, assessments);
				}
			}
		}

		/** One post published at {@code published}, its raw payload and its attempts. */
		private void post(Instant published, StringBuilder raws, StringBuilder posts, StringBuilder assessments) {
			long number = ++postNumber;
			UUID id = uuid();
			UUID rawId = uuid();
			double draw = random.nextDouble();
			PostStage stage = draw < UNASSESSED / 2 ? PostStage.STORED
					: draw < UNASSESSED ? PostStage.FAILED : PostStage.ASSESSED;
			Kind kind = stage == PostStage.ASSESSED ? Kind.values()[pick(KIND_WEIGHTS)] : null;
			boolean reddit = random.nextDouble() < REDDIT_SHARE;
			String title = reddit ? corpus.title(random) : null;
			String body = kind == Kind.PREFILTERED ? "#" + CHANNEL : corpus.body(reddit, random);
			if (kind != Kind.PREFILTERED && random.nextDouble() < RARE_WORD_SHARE) {
				body = body + " " + RARE_WORDS[random.nextInt(RARE_WORDS.length)] + " rośnie";
			}
			Source source = reddit ? Source.REDDIT : Source.WYKOP;
			String input = ContractJson.MAPPER.writeValueAsString(AssessmentInputV1.of(new Item(ItemType.POST,
					OffsetDateTime.ofInstant(published, ZONE), List.of(CHANNEL), title, body), Context.NONE));
			boolean failedFirst = stage == PostStage.FAILED
					|| (kind != null && kind != Kind.PREFILTERED && random.nextDouble() < SECOND_ATTEMPT);
			// The night after the post, and the next night after a failed attempt.
			Instant created = published.plus(Duration.ofHours(20));
			Instant failedAt = created.plus(Duration.ofMinutes(10));
			Instant okAt = failedFirst ? failedAt.plus(Duration.ofDays(1)) : failedAt;
			Instant updated = stage == PostStage.STORED ? created : stage == PostStage.FAILED ? failedAt : okAt;
			row(raws, rawId, source.value(), "gzip", "application/json", "\\x00", Sha256.hex(rawId.toString()));
			row(posts, id, source.value(), ItemType.POST.value(), Long.toString(number), published, title, body,
					"uzytkownik" + number % 997, null, "https://wykop.pl/wpis/" + number, "{" + CHANNEL + "}", rawId,
					Sha256.hex(body + number), stage.value(), failedFirst ? 1 : 0, runId, created, updated, CHANNEL,
					source.language().value());
			if (failedFirst) {
				failed(assessments, id, input, failedAt);
			}
			if (kind != null) {
				ok(assessments, id, input, kind, body, okAt);
			}
		}

		private void failed(StringBuilder assessments, UUID postId, String input, Instant at) {
			boolean timeout = random.nextBoolean();
			FailureClass failure = timeout ? FailureClass.TIMEOUT : FailureClass.SCHEMA_VIOLATION;
			String violations = ContractJson.MAPPER.writeValueAsString(
					List.of(new Violation(failure, timeout ? "timeout" : "schema", "$", "the probe's failed attempt")));
			String rawText = timeout ? null : "{\"relevance\":\"investment_related\",\"targets\":[{\"id\":\"t1\"";
			row(assessments, uuid(), postId, runId, AssessmentResult.Status.FAILED.value(), failure.value(), input,
					Sha256.hex(input), null, violations, rawText, Provenance.Source.MODEL.value(),
					Provider.OPENROUTER.id(), MODEL, Channel.OPENAI_FLEX.value(), ServiceTier.FLEX.id(), false, null,
					OutputMode.JSON_SCHEMA.value(), AssessmentPrompt.PROMPT_VERSION,
					AssessmentOutputV2.CONTRACT_VERSION, at, timeout ? null : 1800, timeout ? null : 300,
					timeout ? null : 1200, timeout ? 300_000 : 9_000, 1);
		}

		private void ok(StringBuilder assessments, UUID postId, String input, Kind kind, String body, Instant at) {
			String output = ContractJson.MAPPER.writeValueAsString(output(kind, body));
			String ok = AssessmentResult.Status.OK.value();
			if (kind == Kind.PREFILTERED) {
				row(assessments, uuid(), postId, runId, ok, null, input, Sha256.hex(input), output, "[]", null,
						Provenance.Source.PREFILTER.value(), null, null, null, null, false, null, null, null,
						AssessmentOutputV2.CONTRACT_VERSION, at, null, null, null, 0, 0);
				return;
			}
			row(assessments, uuid(), postId, runId, ok, null, input, Sha256.hex(input), output, "[]", output,
					Provenance.Source.MODEL.value(), Provider.OPENROUTER.id(), MODEL, Channel.OPENAI_FLEX.value(),
					ServiceTier.FLEX.id(), false, null, OutputMode.JSON_SCHEMA.value(), AssessmentPrompt.PROMPT_VERSION,
					AssessmentOutputV2.CONTRACT_VERSION, at, 1800 + output.length() / 2, output.length() / 3, 1200,
					8_000 + random.nextInt(20_000), 1);
		}

		/** The output of {@code kind}, built from the contract's records. */
		private AssessmentOutputV2 output(Kind kind, String body) {
			return switch (kind) {
				case PREFILTERED -> Prefilter.noContentOutput();
				case NOT_INVESTMENT -> new AssessmentOutputV2(Relevance.NOT_INVESTMENT_RELATED, List.of(), List.of(),
						List.of(), List.of());
				case WITHOUT_TARGETS -> new AssessmentOutputV2(
						random.nextDouble() < UNCLEAR ? Relevance.UNCLEAR : Relevance.INVESTMENT_RELATED, List.of(),
						List.of(), generalClaims(body), List.of());
				case WITH_TARGETS -> withTargets(body);
			};
		}

		private List<Claim> generalClaims(String body) {
			List<Claim> claims = new ArrayList<>();
			int count = 1 + random.nextInt(2);
			for (int n = 1; n <= count; n++) {
				claims.add(new Claim("c" + n, CLAIM_KINDS[random.nextInt(CLAIM_KINDS.length)], Attribution.AUTHOR,
						List.of(), new Evidence(Document.ITEM, Field.BODY, evidence(body)),
						"Autor uważa, że " + words(8 + random.nextInt(10))));
			}
			return claims;
		}

		/** An investment post's output: each target with one claim of its own. */
		private AssessmentOutputV2 withTargets(String body) {
			int count = 1 + pick(TARGET_COUNT_WEIGHTS);
			List<Target> targets = new ArrayList<>();
			List<Claim> claims = new ArrayList<>();
			for (int n = 1; n <= count; n++) {
				String quote;
				TargetKind kind;
				if (random.nextDouble() < ONE_OFF) {
					quote = PHRASE_WORDS[random.nextInt(PHRASE_WORDS.length)] + " "
							+ PHRASE_WORDS[random.nextInt(PHRASE_WORDS.length)] + " " + ++phraseNumber;
					kind = KINDS[pick(KIND_OF_TARGET_WEIGHTS)];
				}
				else {
					// Log-uniform: the share of rank r is ln((r + 1) / r) / ln(NAMES + 1), about 1 / r.
					int rank = (int) Math.exp(random.nextDouble() * Math.log(NAMES + 1));
					quote = spelling(names.get(rank - 1));
					kind = nameKinds.get(rank - 1);
				}
				Direction direction = DIRECTIONS[pick(DIRECTION_WEIGHTS)];
				boolean asserted = direction != Direction.NOT_EXPRESSED && direction != Direction.UNCLEAR;
				Assertiveness assertiveness = !asserted ? null
						: random.nextDouble() < 0.3 ? Assertiveness.HEDGED : Assertiveness.UNHEDGED;
				targets.add(new Target("t" + n, kind, new Anchor(Document.ITEM, Field.BODY, quote),
						new Stance(direction, assertiveness, List.of("c" + n)), Reference.EXPLICIT));
				claims.add(new Claim("c" + n, CLAIM_KINDS[random.nextInt(CLAIM_KINDS.length)], Attribution.AUTHOR,
						List.of("t" + n), new Evidence(Document.ITEM, Field.BODY, evidence(body)),
						"Autor uważa, że " + quote + " " + words(8 + random.nextInt(10))));
			}
			return new AssessmentOutputV2(Relevance.INVESTMENT_RELATED, List.of(), targets, claims, List.of());
		}

		private String spelling(String name) {
			return switch (pick(SPELLING_WEIGHTS)) {
				case 0 -> name;
				case 1 -> name.toLowerCase(Locale.ROOT);
				case 2 -> "#" + name.toLowerCase(Locale.ROOT);
				default -> name.toUpperCase(Locale.ROOT);
			};
		}

		/** The claim's quote: the start of the post's text. */
		private static String evidence(String body) {
			int space = body.length() <= 60 ? -1 : body.lastIndexOf(' ', 60);
			return body.length() <= 60 ? body : space > 0 ? body.substring(0, space) : body.substring(0, 60);
		}

		private String words(int count) {
			StringBuilder text = new StringBuilder();
			for (int i = 0; i < count; i++) {
				text.append(i == 0 ? "" : " ").append(TEXT_WORDS[random.nextInt(TEXT_WORDS.length)]);
			}
			return text.toString();
		}

		/** An index of {@code weights}, each as likely as its weight. */
		private int pick(int[] weights) {
			int total = 0;
			for (int weight : weights) {
				total += weight;
			}
			int draw = random.nextInt(total);
			for (int i = 0; i < weights.length; i++) {
				draw -= weights[i];
				if (draw < 0) {
					return i;
				}
			}
			throw new IllegalStateException();
		}

		/** A random UUID of version 4, as {@code gen_random_uuid()} gives. */
		private UUID uuid() {
			return new UUID((random.nextLong() & ~0xF000L) | 0x4000L,
					(random.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L);
		}

	}

	/** One row of COPY's text format: fields by tab, {@code null} as {@code \N}. */
	private static void row(StringBuilder out, Object... fields) {
		for (int i = 0; i < fields.length; i++) {
			if (i > 0) {
				out.append('\t');
			}
			Object field = fields[i];
			if (field == null) {
				out.append("\\N");
				continue;
			}
			String text = field instanceof Boolean flag ? (flag ? "t" : "f") : field.toString();
			for (int c = 0; c < text.length(); c++) {
				char character = text.charAt(c);
				switch (character) {
					case '\\' -> out.append("\\\\");
					case '\t' -> out.append("\\t");
					case '\n' -> out.append("\\n");
					case '\r' -> out.append("\\r");
					default -> out.append(character);
				}
			}
		}
		out.append('\n');
	}

	private static void copy(Connection db, String table, String columns, StringBuilder rows)
			throws SQLException, IOException {
		db.unwrap(PGConnection.class)
			.getCopyAPI()
			.copyIn("COPY " + table + " (" + columns + ") FROM STDIN", new StringReader(rows.toString()));
		rows.setLength(0);
	}

	// ---------------------------------------------------------------------------------------------------------------
	// Shape and state of the data.

	/** The catalogue's window: its posts in both scopes, its target rows and its keys. */
	private record Window(ScopeCounts posts, long rows, long keys) {
	}

	private record Shape(Window month, Window week) {
	}

	private static Shape shape(Connection db) throws SQLException {
		return new Shape(window(db, TargetPeriod.LAST_30_DAYS), window(db, TargetPeriod.LAST_7_DAYS));
	}

	private static Window window(Connection db, TargetPeriod period) throws SQLException {
		Catalogue found = catalogue(db, period.from(YESTERDAY), YESTERDAY, null, TargetOrder.POSTS);
		return new Window(found.counts(), found.rows(), found.keys());
	}

	/** What the header says of the data. */
	private record Stats(long posts, long assessed, long stored, long failed, long attempts, long ok,
			double outputBytes, double rowBytes, String postsSize, String assessmentsSize, long targets, long rare,
			long wide, long noHit, long kindDirection) {
	}

	private static Stats stats(Connection db, String rare) throws SQLException {
		long[] posts = longs(db, "SELECT count(*), count(*) FILTER (WHERE stage = 'assessed'),"
				+ " count(*) FILTER (WHERE stage = 'stored'), count(*) FILTER (WHERE stage = 'failed') FROM posts");
		long[] attempts = longs(db, "SELECT count(*), count(*) FILTER (WHERE status = 'ok') FROM assessments");
		String sizes = "SELECT avg(pg_column_size(a.output)) FILTER (WHERE a.status = 'ok'), avg(pg_column_size(a.*)),"
				+ " pg_size_pretty(pg_total_relation_size('posts')),"
				+ " pg_size_pretty(pg_total_relation_size('assessments')) FROM assessments a";
		double outputBytes;
		double rowBytes;
		String postsSize;
		String assessmentsSize;
		try (Statement statement = db.createStatement(); ResultSet result = statement.executeQuery(sizes)) {
			result.next();
			outputBytes = result.getDouble(1);
			rowBytes = result.getDouble(2);
			postsSize = result.getString(3);
			assessmentsSize = result.getString(4);
		}
		String matches = "SELECT count(*), count(*) FILTER (WHERE t -> 'anchor' ->> 'quote' ILIKE ? ESCAPE '!'),"
				+ " count(*) FILTER (WHERE t -> 'anchor' ->> 'quote' ILIKE ? ESCAPE '!'),"
				+ " count(*) FILTER (WHERE t -> 'anchor' ->> 'quote' ILIKE ? ESCAPE '!'),"
				+ " count(*) FILTER (WHERE t ->> 'kind' = ? AND t -> 'stance' ->> 'direction' = ?)"
				+ " FROM assessments a CROSS JOIN LATERAL jsonb_array_elements(a.output -> 'targets') t"
				+ " WHERE a.status = 'ok'";
		long[] targets = new long[5];
		try (PreparedStatement statement = db.prepareStatement(matches)) {
			statement.setString(1, filter(rare, null, null, null, null).quotePattern());
			statement.setString(2, filter(WIDE_Q, null, null, null, null).quotePattern());
			statement.setString(3, filter(NO_HIT_Q, null, null, null, null).quotePattern());
			statement.setString(4, FILTER_KIND.value());
			statement.setString(5, FILTER_DIRECTION.value());
			try (ResultSet result = statement.executeQuery()) {
				result.next();
				for (int i = 0; i < targets.length; i++) {
					targets[i] = result.getLong(i + 1);
				}
			}
		}
		return new Stats(posts[0], posts[1], posts[2], posts[3], attempts[0], attempts[1], outputBytes, rowBytes,
				postsSize, assessmentsSize, targets[0], targets[1], targets[2], targets[3], targets[4]);
	}

	/**
	 * The facts of the generated assessments, written by the backfill of migration {@code V17} — its own two
	 * statements, read from {@link #FACTS_MIGRATION}: {@code UPDATE posts} of {@code investment}, then
	 * {@code INSERT INTO post_targets} —, as production's deploy wrote them; Flyway ran them on the empty database.
	 * Returns the posts with facts and the target rows.
	 */
	private static long[] facts(Connection db) throws SQLException, IOException {
		String migration;
		try (InputStream in = ReadCostProbe.class.getClassLoader().getResourceAsStream(FACTS_MIGRATION)) {
			migration = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		List<String> backfill = Arrays.stream(migration.replaceAll("(?m)^\\s*--.*$", "").split(";"))
			.map(String::strip)
			.filter(statement -> statement.startsWith("UPDATE posts ")
					|| statement.startsWith("INSERT INTO post_targets "))
			.toList();
		if (backfill.size() != 2) {
			throw new IllegalStateException("no backfill of two statements in " + FACTS_MIGRATION + ": " + backfill);
		}
		try (Statement statement = db.createStatement()) {
			for (String sql : backfill) {
				statement.executeUpdate(sql);
			}
		}
		return longs(db, "SELECT count(*) FILTER (WHERE investment IS NOT NULL), (SELECT count(*) FROM post_targets)"
				+ " FROM posts");
	}

	/** {@code VACUUM ANALYZE}, then a change of the newest {@value #CHANGED_DAYS} days of posts; the posts changed. */
	private static int prepareState(Connection db) throws SQLException {
		try (Statement statement = db.createStatement()) {
			statement.execute("VACUUM ANALYZE");
		}
		try (PreparedStatement change = db.prepareStatement(
				"UPDATE posts SET updated_at = updated_at + interval '1 second' WHERE published_at >= ?")) {
			change.setObject(1, timestamptz(startOf(YESTERDAY.minusDays(CHANGED_DAYS - 1))));
			return change.executeUpdate();
		}
	}

	// ---------------------------------------------------------------------------------------------------------------
	// Report.

	private static void header(StringBuilder report, Connection db, PostgreSQLContainer postgres, Generator generator,
			Shape shape, Stats stats, long[] facts, int changed) throws SQLException {
		report.append("# Koszt odczytu listy, wyszukiwania, katalogu i karty celu (target-projection, S-56, S-58,")
			.append(" target-exact-feed-filter)\n\n");
		report.append("Wygenerowane przez")
			.append(" `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java`")
			.append(" (`./mvnw -Pmeasurement test -Dtest=ReadCostProbe`), ").append(Instant.now()).append(".\n\n");
		report.append("## Środowisko\n\n");
		report.append("- Postgres: `").append(single(db, "SELECT version()")).append("` (Testcontainers `postgres:18`,")
			.append(" `shared_buffers` = ").append(single(db, "SHOW shared_buffers")).append(", `work_mem` = ")
			.append(single(db, "SHOW work_mem")).append(", `jit` = ").append(single(db, "SHOW jit"))
			.append(" (dostępny: ").append(single(db, "SELECT pg_jit_available()")).append("), `autovacuum` = ")
			.append(single(db, "SHOW autovacuum")).append(", `fsync` = ").append(single(db, "SHOW fsync"))
			.append(").\n");
		Long nanoCpus = postgres.getContainerInfo().getHostConfig().getNanoCPUs();
		report.append("- Limit CPU kontenera bazy: ").append(nanoCpus == null ? "brak" : nanoCpus / 1e9 + " CPU")
			.append(" (`NanoCpus` = ").append(nanoCpus).append(").\n");
		report.append("- Maszyna: ").append(System.getProperty("os.name")).append(' ')
			.append(System.getProperty("os.arch")).append(", ").append(Runtime.getRuntime().availableProcessors())
			.append(" procesorów JVM; Docker lokalnie.\n");
		report.append("- Commit: `").append(git("rev-parse", "HEAD")).append("` (gałąź `")
			.append(git("rev-parse", "--abbrev-ref", "HEAD")).append("`)")
			.append(git("status", "--porcelain").isEmpty() ? "" : " z niezacommitowanymi zmianami").append(".\n\n");
		report.append("## Dane\n\n");
		report.append("Posty po ").append(POSTS_PER_DAY).append(" na dzień warszawski przez ").append(DAYS)
			.append(" dni do ").append(YESTERDAY).append(" („dziś” to ").append(TODAY)
			.append("), generator z ziarnem ").append(SEED).append(":\n\n");
		report.append("- posty: ").append(n(stats.posts())).append(", z nich `assessed` ").append(n(stats.assessed()))
			.append(", `stored` ").append(n(stats.stored())).append(", `failed` ").append(n(stats.failed()))
			.append(" (2 % nieocenionych, `failed` po jednej nieudanej próbie);\n");
		report.append("- najnowsza ocena `ok` posta `assessed`: 8 % prefiltr, 12 % `not_investment_related`, 25 %")
			.append(" inwestycyjne bez celów (z nich 20 % `unclear`), 55 % z 1–6 celami (średnio 2,75), każdy cel z")
			.append(" własnym twierdzeniem; ok. 3 % postów ocenionych przez model ma wcześniejszą, nieudaną próbę;\n");
		report.append("- oceny: ").append(n(stats.attempts())).append(" prób, z nich `ok` ").append(n(stats.ok()))
			.append("; średnio `pg_column_size(output)` ").append(dec(stats.outputBytes())).append(" B (ocen `ok`),")
			.append(" wiersz oceny ").append(dec(stats.rowBytes())).append(" B (produkcja: 596 B i ok. 1,5 kB);")
			.append(" `posts` ").append(stats.postsSize()).append(", `assessments` ").append(stats.assessmentsSize())
			.append(" z TOAST i indeksami;\n");
		long[] texts = longs(db, "SELECT count(*) FILTER (WHERE source = 'reddit'), count(*) FILTER (WHERE title IS NOT NULL),"
				+ " coalesce(sum(coalesce(length(title), 0) + length(body)), 0),"
				+ " coalesce(avg(length(body)) FILTER (WHERE source = 'wykop'), 0),"
				+ " count(*) FILTER (WHERE search_text LIKE '%" + RARE_SEARCH + "%'),"
				+ " pg_relation_size('ix_posts_search_trgm') FROM posts");
		report.append("- teksty postów (prawdziwe, zanonimizowane: Wykop z zestawu złotego `")
			.append(WYKOP_CORPUS.getFileName()).append("`, Reddit z `").append(CORPUS_DIRECTORY)
			.append("`; ciągi 4–14 kolejnych słów korpusu do długości wylosowanej z długości próbek): ")
			.append(n(texts[0])).append(" postów z Reddita (").append(percent(texts[0], stats.posts()))
			.append(", `").append(REDDIT_SHARE).append("`), każdy z tytułem (z tytułem razem ").append(n(texts[1]))
			.append("); średnia treść Wykopu ").append(dec(texts[3] / 1.0)).append(" znaku (produkcja ")
			.append(dec(WYKOP_MEAN_BODY)).append("); znaki tytułu i treści razem ").append(n(texts[2]))
			.append(" (produkcja 7,0 mln przy 25 007 postach); ").append(n(texts[4])).append(" postów z rzadkim słowem `")
			.append(String.join("`, `", RARE_WORDS)).append("` (")
			.append(percent(texts[4], stats.posts())).append("; szukane jako `").append(RARE_SEARCH)
			.append("`); indeks `ix_posts_search_trgm` ").append(n(texts[5] / (1024 * 1024))).append(" MB.\n");
		report.append("- cytaty celów: 23 % jednorazowych fraz, reszta z ").append(NAMES)
			.append(" nazw o rozkładzie potęgowym rangi (log-jednostajnym), w czterech pisowniach: jak w nazwie,")
			.append(" małymi literami, z `#` i wielkimi literami (jeden klucz). Wiersze celów w całej historii: ")
			.append(n(stats.targets())).append(";\n");
		report.append("- fakty ocen (`posts.investment`, `post_targets`) zapisane po danych poleceniami backfillu")
			.append(" migracji V17, czytanymi z `").append(FACTS_MIGRATION).append("`: posty z faktami ")
			.append(n(facts[0])).append(", wiersze `post_targets` ").append(n(facts[1])).append(".\n\n");
		report.append("Wartości filtrów (udział w wierszach celów całej historii):\n\n");
		report.append("- rzadkie `q`: `").append(generator.rareName()).append("` (nazwa rangi ").append(RARE_RANK)
			.append("): ").append(n(stats.rare())).append(" (").append(percent(stats.rare(), stats.targets()))
			.append(");\n");
		String frequentKey = AnchorText.normalize(generator.frequentName());
		String rareKey = AnchorText.normalize(generator.rareName());
		long[] keyed = keyRows(db, frequentKey, rareKey);
		report.append("- `target` (klucz, `post_targets.target_key`; udział w wierszach `post_targets`): częsty `")
			.append(frequentKey).append("` (nazwa rangi 1): ").append(n(keyed[0])).append(" (")
			.append(percent(keyed[0], facts[1])).append("), rzadki `").append(rareKey).append("` (rangi ")
			.append(RARE_RANK).append("): ").append(n(keyed[1])).append(" (").append(percent(keyed[1], facts[1]))
			.append(");\n");
		report.append("- szerokie `q`: `").append(WIDE_Q).append("`: ").append(n(stats.wide())).append(" (")
			.append(percent(stats.wide(), stats.targets())).append(");\n");
		report.append("- `q` bez trafień: `").append(NO_HIT_Q).append("`: ").append(n(stats.noHit())).append(";\n");
		report.append("- rodzaj i kierunek: `").append(FILTER_KIND.value()).append("` i `")
			.append(FILTER_DIRECTION.value()).append("`: ").append(n(stats.kindDirection())).append(" (")
			.append(percent(stats.kindDirection(), stats.targets())).append(");\n");
		report.append("- tydzień dat: ").append(YESTERDAY.minusDays(6)).append("…").append(YESTERDAY).append(";\n");
		report.append("- wyszukiwania (`search`): słowa `").append(RARE_SEARCH).append("` (rzadkie), `")
			.append(NO_HIT_SEARCH).append("` (bez trafień), `").append(FREQUENT_SEARCH).append("` (częste), `")
			.append(MEDIUM_SEARCH).append("` (średnie), `").append(WIDE_SEARCH).append("` (szerokie), `")
			.append(SHORT_SEARCH).append("`, dwa, pięć i dziesięć słów, `")
			.append(SYMBOL_SEARCH).append("`, `").append(TWO_LETTERS_ENGLISH).append("` i `")
			.append(TWO_LETTERS_POLISH).append("` (bez słowa, które znajdzie indeks: bez warunku celu ścieżka bez")
			.append(" indeksu, bez bramki; z warunkiem celu w bramce).\n\n");
		report.append("Kształt okna katalogu (zakres „Inwestycyjne”, do ").append(YESTERDAY).append("):\n\n");
		report.append("| Okno | Posty (inwest. / wszystkie) | Wiersze celów | Cele (klucze) |\n")
			.append("| --- | ---: | ---: | ---: |\n");
		window(report, "30 dni", shape.month());
		window(report, "7 dni", shape.week());
		report.append("\nOkno 30 dni sprawdzone przed pomiarem: wiersze celów ").append(n(MIN_WINDOW_ROWS))
			.append("–").append(n(MAX_WINDOW_ROWS)).append(", klucze ").append(n(MIN_WINDOW_KEYS)).append("–")
			.append(n(MAX_WINDOW_KEYS)).append(" (produkcja 2026-12-09: ").append(n(PRODUCTION_WINDOW_ROWS))
			.append(" i ").append(n(PRODUCTION_WINDOW_KEYS)).append(").\n\n");
		report.append("## Stan bazy i pomiar\n\n");
		report.append("- Przed pomiarem `VACUUM ANALYZE`, po nim zmiana (`UPDATE … updated_at`) najnowszych ")
			.append(CHANGED_DAYS).append(" dni postów: ").append(n(changed))
			.append(" postów (najgorszy stan mapy widoczności); autovacuum wyłączony, więc ten stan trwa do końca.\n");
		report.append("- Zapytania: stałe `PostRepository` i `AssessmentRepository` z wartościami, które wiążą")
			.append(" `findAssessedPage`, `findTargetStances`, `countPublishedIn`, `findCardPosts` i `findLatestOk`,")
			.append(" jako parametry polecenia przygotowanego na serwerze")
			.append(" (pgjdbc `prepareThreshold=1`; każde wystąpienie parametru nazwanego osobno, jak wysyła")
			.append(" Hibernate).\n");
		report.append("- Trasa wyszukiwania: jedno polecenie (`SEARCH_FEED_INDEXED`, `SEARCH_FEED_SCANNED` albo z warunkiem")
			.append(" celu `SEARCH_TARGET_FEED_INDEXED`, od słowa, gdy warunek celu to sam rodzaj albo sam kierunek i jest")
			.append(" słowo dla indeksu (`PostFilter.searchesByWordFirst`), a inaczej `SEARCH_TARGET_FEED`, od celów; jak")
			.append(" wybiera `findSearchedPage`) daje identyfikatory strony i liczniki obu zakresów z jednego przejścia,")
			.append(" potem posty strony czytane po kluczu.\n");
		report.append("- Sesje sondy mają ustawienia sesji aplikacji: `options` = `")
			.append(applicationSetting(DRIVER_OPTIONS)).append("` z `application.properties` (stąd `jit` = ")
			.append(single(db, "SHOW jit")).append(" w opisie środowiska).\n");
		report.append("- Trasy „od najstarszych” (S-54): ten sam wybór z tekstami `_OLDEST` (`FEED_PAGE_OLDEST`,")
			.append(" `TARGET_FEED_PAGE_OLDEST`, `SEARCH_FEED_INDEXED_OLDEST` i inne: oba `ORDER BY` rosnąco w obu")
			.append(" kolumnach), jak wybiera repozytorium według `PostOrder`; liczniki te same co „od najnowszych”.\n");
		report.append("- Trasa listy: strona (").append(PAGE_SIZE).append(" postów) i liczniki obu zakresów, bez")
			.append(" warunku celu `FEED_PAGE` i `FEED_COUNTS`, z warunkiem `TARGET_FEED_PAGE` i `TARGET_FEED_COUNT`")
			.append(" (jedna liczba obu zakresów; warunek celu to `q`, rodzaj, kierunek albo klucz `target`, równy")
			.append(" `post_targets.target_key`, a pusty warunek klucza jest w każdym tekście z warunkiem celu).")
			.append(" Trasa katalogu: jedna transakcja, strumień wierszy celów")
			.append(" (`TARGET_STANCES`, fetch size ")
			.append(PostRepository.TARGET_STANCES_FETCH_SIZE).append(") do `TargetTally`, pierwsza strona (")
			.append(PAGE_SIZE).append(") i liczniki okresu (`PERIOD_COUNTS`, a z `q` liczba postów z tally), bez HTTP")
			.append(" i JSON. Trasa karty celu: jedna transakcja `REPEATABLE READ`, ten sam strumień do")
			.append(" `TargetTally.card` (klucz częstego celu, nazwy rangi 1, albo rzadkiego, rangi ").append(RARE_RANK)
			.append("), potem szczegóły ").append(TargetCatalog.CARD_STATEMENTS)
			.append(" najnowszych postów (`CARD_POSTS`) i ich najnowsze oceny `ok` (`LATEST_WITH_STATUS`, każda")
			.append(" kolumna, JSON wyniku czytany), bez HTTP i JSON.\n");
		report.append("- Każda trasa na połączeniu z `plan_cache_mode = force_custom_plan` i osobno z")
			.append(" `force_generic_plan`, w każdym ").append(WARM_UP).append(" wykonania rozgrzewki i ").append(RUNS)
			.append(" mierzonych. Czas klienta: od wysłania pierwszego polecenia do odczytu ostatniego wiersza.\n");
		report.append("- „Przed”: gorsza mediana tej samej trasy w raporcie sprzed zmiany odczytu")
			.append(" (`context/changes/target-projection/evidence/read-cost-before.md`, 2026-12-09); „Po")
			.append(" target-projection”: w raporcie po niej")
			.append(" (`context/archive/2026-12-09-target-projection/evidence/read-cost-after.md`), przed dwiema")
			.append(" kolumnami więcej w `TARGET_STANCES` (S-58); „—” dla trasy mierzonej dopiero teraz.\n\n");
	}

	private static void window(StringBuilder report, String name, Window window) {
		report.append("| ").append(name).append(" | ").append(n(window.posts().investment())).append(" / ")
			.append(n(window.posts().all())).append(" | ").append(n(window.rows())).append(" | ")
			.append(n(window.keys())).append(" |\n");
	}

	private static void table(StringBuilder report, List<Measured> measured, Integer threshold) {
		report.append("## Trasy\n\n");
		report.append("| Trasa | Wynik | Plan niestandardowy: mediana | maks. | Plan ogólny: mediana | maks. |")
			.append(" Gorsza mediana | Przed (gorsza mediana) | Po target-projection (gorsza mediana) | Bramka |\n")
			.append("| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |\n");
		for (Measured route : measured) {
			report.append("| ").append(route.name()).append(" | ").append(route.result()).append(" | ")
				.append(ms(route.custom().median())).append(" | ").append(ms(route.custom().max())).append(" | ")
				.append(ms(route.generic().median())).append(" | ").append(ms(route.generic().max())).append(" | **")
				.append(ms(route.worse())).append("** | ")
				.append(ms(BEFORE_MS.getOrDefault(route.name(), OptionalDouble.empty()))).append(" | ")
				.append(ms(AFTER_PROJECTION_MS.getOrDefault(route.name(), OptionalDouble.empty()))).append(" | ")
				.append(route.gated() ? "w bramce" : "bez bramki").append(" |\n");
		}
		report.append('\n');
		if (threshold != null) {
			List<String> over = measured.stream()
				.filter(Measured::gated)
				.filter(route -> route.worse() > threshold)
				.map(Measured::name)
				.toList();
			List<String> outside = measured.stream()
				.filter(route -> !route.gated())
				.map(route -> route.name() + ": " + ms(route.worse()))
				.toList();
			report.append("Próg: ").append(threshold).append(" ms gorszej mediany tras w bramce. ")
				.append(over.isEmpty() ? "Każda trasa w bramce się mieści." : "Ponad progiem: " + String.join("; ", over) + ".")
				.append(" Bez bramki (").append(UNINDEXED_REASON).append("): ").append(String.join("; ", outside))
				.append(".\n\n");
		}
	}

	// ---------------------------------------------------------------------------------------------------------------
	// Helpers.

	private static String ms(double value) {
		return dec(value) + " ms";
	}

	/** An earlier median, or "—" for a route not measured then. */
	private static String ms(OptionalDouble value) {
		return value.isPresent() ? ms(value.getAsDouble()) : "—";
	}

	private static String dec(double value) {
		return String.format(Locale.ROOT, "%.1f", value).replace('.', ',');
	}

	private static String n(long value) {
		return String.format(Locale.ROOT, "%,d", value).replace(',', ' ');
	}

	private static String percent(long part, long whole) {
		return String.format(Locale.ROOT, "%.1f %%", 100.0 * part / whole).replace('.', ',');
	}

	private static String seconds(long nanos) {
		return String.format(Locale.ROOT, "%.0f s", nanos / 1e9);
	}

	/** The rows of {@code post_targets} whose key is each of {@code keys}, in their order. */
	private static long[] keyRows(Connection db, String... keys) throws SQLException {
		long[] rows = new long[keys.length];
		String sql = "SELECT count(*) FROM post_targets WHERE target_key = ?";
		try (PreparedStatement statement = db.prepareStatement(sql)) {
			for (int i = 0; i < keys.length; i++) {
				statement.setString(1, keys[i]);
				try (ResultSet result = statement.executeQuery()) {
					result.next();
					rows[i] = result.getLong(1);
				}
			}
		}
		return rows;
	}

	private static long[] longs(Connection db, String sql) throws SQLException {
		try (Statement statement = db.createStatement(); ResultSet result = statement.executeQuery(sql)) {
			result.next();
			long[] values = new long[result.getMetaData().getColumnCount()];
			for (int i = 0; i < values.length; i++) {
				values[i] = result.getLong(i + 1);
			}
			return values;
		}
	}

	private static String single(Connection db, String sql) throws SQLException {
		try (Statement statement = db.createStatement(); ResultSet result = statement.executeQuery(sql)) {
			result.next();
			return result.getString(1);
		}
	}

	private static String git(String... args) {
		List<String> command = new ArrayList<>(List.of("git"));
		command.addAll(List.of(args));
		try {
			Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
			String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
			process.waitFor();
			return output;
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return "?";
		}
	}

}
