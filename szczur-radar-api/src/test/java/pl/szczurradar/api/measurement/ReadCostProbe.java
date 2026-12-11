package pl.szczurradar.api.measurement;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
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
 * a target's card ({@code GET /api/targets/card}, S-58) on data shaped as production's at about 200 000 posts (target-projection, plan phase 1 §1), and the gate of the
 * measure (phase 3): {@code -Dcost.threshold=<ms>} fails every route whose worse median is above it. The threshold is
 * the measure — about 1 s of server time a route on production — divided by the factor production/probe measured
 * before the reads changed ({@code context/changes/target-projection/evidence/read-cost-before.md}: 2.21, so 450 ms
 * by the owner's decision of 2026-12-09); the probe has no default.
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
 *   <li><b>Facts:</b> Flyway migrated the empty database, so the backfill of {@code V17} found nothing; after the
 *       data the probe runs that backfill's own statements, read from the migration ({@link #FACTS_MIGRATION}), as
 *       production's deploy ran them.</li>
 *   <li><b>State:</b> {@code VACUUM ANALYZE}, then a change of the newest {@value #CHANGED_DAYS} days of posts (a
 *       fifth): the worst state of the visibility map, as after a night of assessments.</li>
 *   <li><b>Routes</b> ({@link #routes}): the repository's own SQL with the values {@code findAssessedPage},
 *       {@code findTargetStances} and {@code countPublishedIn} bind, as parameters of a statement prepared on the
 *       server (each occurrence of a named parameter its own, as Hibernate sends it). A route of the feed is its page
 *       and its counts; one of the catalogue is {@code TargetCatalog.page} without HTTP and JSON: the targets streamed
 *       into a {@link TargetTally}, its first page and the counts of the period; one of a card is {@code TargetCatalog.card}
 *       without HTTP and JSON: the same stream into {@link TargetTally#card}, then the shown posts and their latest
 *       {@code ok} assessments by their ids. Each route runs on a connection with
 *       {@code plan_cache_mode = force_custom_plan} and on one with {@code force_generic_plan} (the plan the pool's
 *       connections reach), {@value #WARM_UP} warm-up runs and {@value #RUNS} measured ones in each; the time is the
 *       client's, from sending the first statement to reading the last row.</li>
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
	 * The migration whose backfill writes the facts of the assessments ({@code posts.investment},
	 * {@code post_targets}).
	 */
	private static final String FACTS_MIGRATION = "db/migration/V17__post_facts.sql";

	/**
	 * The worse median of each route before the reads changed (the feed and the catalogue on the latest {@code ok}
	 * assessment's JSON, commit {@code 1d5a48e}), copied from the report "before",
	 * {@code context/changes/target-projection/evidence/read-cost-before.md} (2026-12-09); the routes keep their names,
	 * and a route measured only later (a target's card, S-58) has none.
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
			Map.entry(FREQUENT_CARD, OptionalDouble.empty()), Map.entry(RARE_CARD, OptionalDouble.empty()));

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
			assertThat(routes.stream().map(Route::name).toList()).as("the routes of the report \"before\"")
				.containsExactlyInAnyOrderElementsOf(BEFORE_MS.keySet());
			assertThat(routes.stream().map(Route::name).toList()).as("the routes of the report \"after\"")
				.containsExactlyInAnyOrderElementsOf(AFTER_PROJECTION_MS.keySet());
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
			assertThat(measured.stream().filter(route -> route.worse() > threshold).map(Measured::name).toList())
				.as("routes whose worse median is above %d ms", threshold)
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
		routes.add(catalogue("Katalog, 30 dni", TargetPeriod.LAST_30_DAYS, null, TargetOrder.POSTS));
		routes.add(catalogue("Katalog, 7 dni", TargetPeriod.LAST_7_DAYS, null, TargetOrder.POSTS));
		routes.add(catalogue("Katalog, 30 dni, szerokie `q`, kolejność po nazwie", TargetPeriod.LAST_30_DAYS, WIDE_Q,
				TargetOrder.NAME));
		routes.add(card(FREQUENT_CARD, TargetPeriod.LAST_30_DAYS, AnchorText.normalize(frequent)));
		routes.add(card(RARE_CARD, TargetPeriod.LAST_7_DAYS, AnchorText.normalize(rare)));
		return routes;
	}

	/**
	 * The feed's filter of {@code q}, kind, direction and the Warsaw days {@code [from, to]}, as the route builds it.
	 */
	private static PostFilter filter(String q, TargetKind kind, Direction direction, LocalDate from, LocalDate to) {
		return new PostFilter(q, kind, direction, from == null ? null : startOf(from),
				to == null ? null : startOf(to.plusDays(1)));
	}

	/**
	 * A route of the feed: its page and its counts, as {@code PostRepository.findAssessedPage} chooses them — without
	 * a target condition the page and the counts of both scopes, with one the page and one count, both scopes'.
	 */
	private static Route feed(String name, PostFilter filter, PostScope scope, int page) {
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("stage", PostStage.ASSESSED.value());
		values.put("pattern", text(filter.quotePattern()));
		values.put("kind", text(filter.kind() == null ? null : filter.kind().value()));
		values.put("direction", text(filter.direction() == null ? null : filter.direction().value()));
		values.put("publishedFrom", instant(filter.publishedFrom()));
		values.put("publishedBefore", instant(filter.publishedBefore()));
		values.put("investmentOnly", scope == PostScope.INVESTMENT);
		values.put("size", PAGE_SIZE);
		values.put("offset", page * PAGE_SIZE);
		boolean targets = filter.hasTargetCondition();
		Bound pageStatement = Bound.of(targets ? PostRepository.TARGET_FEED_PAGE : PostRepository.FEED_PAGE, values);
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

	/** A route of the catalogue: {@code TargetCatalog.page} of {@code period} in the investment scope, page 0. */
	private static Route catalogue(String name, TargetPeriod period, String q, TargetOrder order) {
		return new Route(name, db -> {
			Catalogue found = catalogue(db, period, q, order);
			return found.rows() + " wierszy celów, " + found.keys() + " celów, " + found.page() + " na stronie;"
					+ " Inwestycyjne " + found.counts().investment() + ", Wszystkie " + found.counts().all();
		});
	}

	/** What one request of the catalogue found: the rows streamed, the keys that meet {@code q}, the page's rows. */
	private record Catalogue(long rows, long keys, int page, ScopeCounts counts) {
	}

	/**
	 * {@code TargetCatalog.page} without Spring: one transaction, the targets streamed (the repository's fetch size)
	 * into a {@link TargetTally}, its page, and the counts of the period — or, with a name's condition, the posts
	 * with a matching target in both scopes.
	 */
	private static Catalogue catalogue(Connection db, TargetPeriod period, String q, TargetOrder order)
			throws SQLException {
		Instant from = startOf(period.from(YESTERDAY));
		Instant until = startOf(YESTERDAY.plusDays(1));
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
				result.getObject(6, OffsetDateTime.class).toInstant(), result.getString(2),
				TargetKind.fromValue(result.getString(3)), Direction.fromValue(result.getString(4)));
	}

	/**
	 * A route of a target's card: {@code TargetCatalog.card} of {@code key} in {@code period}, the investment scope.
	 */
	private static Route card(String name, TargetPeriod period, String key) {
		return new Route(name, db -> {
			Card found = card(db, period, key);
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
	private static Card card(Connection db, TargetPeriod period, String key) throws SQLException {
		Instant from = startOf(period.from(YESTERDAY));
		Instant until = startOf(YESTERDAY.plusDays(1));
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
			List<Object> ids = newest.stream().map(TargetTally.PostTargets::postId).collect(Collectors.toList());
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
			long hedged = newest.stream()
				.flatMap(post -> TargetTally.stances(post.targets(), TargetCatalog.hedgedAt(outputs.get(post.postId())))
					.stream())
				.filter(TargetTally.StanceFact::hedged)
				.count();
			db.commit();
			return new Card(rows[0], found.get().row().posts(), newest.size(), hedged);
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

	/** A connection whose statements are prepared on the server from their first run, with {@code mode}'s plans. */
	private static Connection connect(PostgreSQLContainer postgres, PlanMode mode) throws SQLException {
		Properties properties = new Properties();
		properties.setProperty("user", postgres.getUsername());
		properties.setProperty("password", postgres.getPassword());
		properties.setProperty("prepareThreshold", "1");
		Connection db = DriverManager.getConnection(postgres.getJdbcUrl(), properties);
		try (Statement statement = db.createStatement()) {
			statement.execute("SET plan_cache_mode = " + mode.setting);
		}
		return db;
	}

	/** One request: what it found, in words. */
	@FunctionalInterface
	private interface Execution {

		String run(Connection db) throws SQLException;

	}

	private record Route(String name, Execution execution) {
	}

	private record Timing(double median, double max) {
	}

	private record Measured(String name, String result, Timing custom, Timing generic) {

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
		return new Measured(route.name(), result, timings.get(PlanMode.CUSTOM), timings.get(PlanMode.GENERIC));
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

	/** The data, deterministic for {@link #SEED}: one random sequence, in the order the posts are written. */
	private static final class Generator {

		private final SplittableRandom random = new SplittableRandom(SEED);

		private final List<String> names = new ArrayList<>();

		private final List<TargetKind> nameKinds = new ArrayList<>();

		private final UUID runId = uuid();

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
			String body = kind == Kind.PREFILTERED ? "#" + CHANNEL
					: words(4 + (int) (Math.pow(random.nextDouble(), 2) * 90));
			String input = ContractJson.MAPPER.writeValueAsString(AssessmentInputV1.of(new Item(ItemType.POST,
					OffsetDateTime.ofInstant(published, ZONE), List.of(CHANNEL), null, body), Context.NONE));
			boolean failedFirst = stage == PostStage.FAILED
					|| (kind != null && kind != Kind.PREFILTERED && random.nextDouble() < SECOND_ATTEMPT);
			// The night after the post, and the next night after a failed attempt.
			Instant created = published.plus(Duration.ofHours(20));
			Instant failedAt = created.plus(Duration.ofMinutes(10));
			Instant okAt = failedFirst ? failedAt.plus(Duration.ofDays(1)) : failedAt;
			Instant updated = stage == PostStage.STORED ? created : stage == PostStage.FAILED ? failedAt : okAt;
			row(raws, rawId, Source.WYKOP.value(), "gzip", "application/json", "\\x00", Sha256.hex(rawId.toString()));
			row(posts, id, Source.WYKOP.value(), ItemType.POST.value(), Long.toString(number), published, null, body,
					"uzytkownik" + number % 997, null, "https://wykop.pl/wpis/" + number, "{" + CHANNEL + "}", rawId,
					Sha256.hex(body + number), stage.value(), failedFirst ? 1 : 0, runId, created, updated, CHANNEL,
					Source.WYKOP.language().value());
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
			return body.length() <= 60 ? body : body.substring(0, body.lastIndexOf(' ', 60));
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
		Catalogue found = catalogue(db, period, null, TargetOrder.POSTS);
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
		report.append("# Koszt odczytu listy, katalogu i karty celu (target-projection, S-58)\n\n");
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
		report.append("- szerokie `q`: `").append(WIDE_Q).append("`: ").append(n(stats.wide())).append(" (")
			.append(percent(stats.wide(), stats.targets())).append(");\n");
		report.append("- `q` bez trafień: `").append(NO_HIT_Q).append("`: ").append(n(stats.noHit())).append(";\n");
		report.append("- rodzaj i kierunek: `").append(FILTER_KIND.value()).append("` i `")
			.append(FILTER_DIRECTION.value()).append("`: ").append(n(stats.kindDirection())).append(" (")
			.append(percent(stats.kindDirection(), stats.targets())).append(");\n");
		report.append("- tydzień dat: ").append(YESTERDAY.minusDays(6)).append("…").append(YESTERDAY).append(".\n\n");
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
		report.append("- Trasa listy: strona (").append(PAGE_SIZE).append(" postów) i liczniki obu zakresów, bez")
			.append(" warunku celu `FEED_PAGE` i `FEED_COUNTS`, z warunkiem `TARGET_FEED_PAGE` i `TARGET_FEED_COUNT`")
			.append(" (jedna liczba obu zakresów). Trasa katalogu: jedna transakcja, strumień wierszy celów")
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
			.append(" Gorsza mediana | Przed (gorsza mediana) | Po target-projection (gorsza mediana) |\n")
			.append("| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |\n");
		for (Measured route : measured) {
			report.append("| ").append(route.name()).append(" | ").append(route.result()).append(" | ")
				.append(ms(route.custom().median())).append(" | ").append(ms(route.custom().max())).append(" | ")
				.append(ms(route.generic().median())).append(" | ").append(ms(route.generic().max())).append(" | **")
				.append(ms(route.worse())).append("** | ").append(ms(BEFORE_MS.get(route.name()))).append(" | ")
				.append(ms(AFTER_PROJECTION_MS.get(route.name()))).append(" |\n");
		}
		report.append('\n');
		if (threshold != null) {
			List<String> over = measured.stream()
				.filter(route -> route.worse() > threshold)
				.map(Measured::name)
				.toList();
			report.append("Próg: ").append(threshold).append(" ms gorszej mediany. ")
				.append(over.isEmpty() ? "Każda trasa się mieści." : "Ponad progiem: " + String.join("; ", over) + ".")
				.append("\n\n");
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
