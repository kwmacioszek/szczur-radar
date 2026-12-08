package pl.szczurradar.api.measurement;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import pl.szczurradar.api.agents.assessor.AssessmentResult;
import pl.szczurradar.api.agents.assessor.Provenance;
import pl.szczurradar.api.agents.assessor.contract.Direction;
import pl.szczurradar.api.agents.assessor.contract.Relevance;
import pl.szczurradar.api.agents.assessor.contract.TargetKind;
import pl.szczurradar.api.posts.PostFilter;
import pl.szczurradar.api.posts.PostRepository;
import pl.szczurradar.api.posts.PostStage;
import pl.szczurradar.api.posts.ScopeCounts;
import pl.szczurradar.api.posts.TargetOrder;
import pl.szczurradar.api.posts.TargetStance;
import pl.szczurradar.api.posts.TargetTally;

/**
 * The cost of the feed's queries with a scope (S-52, plan phase 1 §7) on synthetic data: a Postgres 18 of
 * Testcontainers migrated by Flyway (no Spring), filled with {@value #SMALL} and then {@value #LARGE} posts, and
 * {@code EXPLAIN (ANALYZE, BUFFERS)} of the repository's own SQL ({@link PostRepository#FEED_PAGE},
 * {@link PostRepository#FEED_COUNTS}) with the values {@code findAssessedPage} binds, written in as literals (the
 * plan of the first executions, which Postgres makes for the values given), next to the feed's default path before
 * S-52 (the page and count of the assessed posts, without an assessment).
 *
 * <p>On the same data, the catalogue of targets (S-57, plan phase 1 §10): {@code EXPLAIN (ANALYZE, BUFFERS)} of
 * {@link PostRepository#TARGET_STANCES} and {@link PostRepository#PERIOD_COUNTS} for a window of Warsaw days, and the
 * time of the whole request as {@code TargetCatalog} makes it: the targets' query read as a stream in pages of
 * {@value PostRepository#TARGET_STANCES_FETCH_SIZE} rows, grouped by {@link TargetTally}, its first page, and the
 * counts of both scopes (no HTTP, no JSON). The posts are {@value #SPACING_SECONDS} s apart (270 a day), so a window
 * of 30 days holds a known part of them.
 *
 * <pre>
 * ./mvnw -Pmeasurement test -Dtest=FeedScopeCostProbe [-Dcost.out=&lt;path&gt;] [-Dtargets.out=&lt;path&gt;]
 * </pre>
 *
 * Needs Docker, like the integration tests. Writes the feed's result to {@code cost.out} (default
 * {@code target/feed-scope-cost.md}; the S-52 evidence is in
 * {@code context/archive/2026-12-02-investment-posts-by-default/evidence/feed-scope-cost.md}, read-only) and the
 * catalogue's to {@code targets.out} (default {@code target/targets-cost.md}; the S-57 evidence is
 * {@code context/changes/target-catalog/evidence/targets-cost.md}).
 */
@Tag("measurement")
class FeedScopeCostProbe {

	private static final int SMALL = 20_000;

	private static final int LARGE = 100_000;

	/** Runs of each query before the measured ones (a warm cache, as a live feed has). */
	private static final int WARM_UP = 2;

	/** Measured runs of each query; the median is reported. */
	private static final int RUNS = 5;

	private static final int PAGE_SIZE = 50;

	/** Seconds between two posts: 270 posts a Warsaw day. */
	private static final int SPACING_SECONDS = 320;

	/** The zone of the catalogue's days ({@code PipelineRunService.ZONE}). */
	private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");

	/** The last day of the catalogue's windows: yesterday, as the newest post is published on 2026-12-01. */
	private static final LocalDate YESTERDAY = LocalDate.parse("2026-11-30");

	/** A quote one post in a thousand has: the rare filter. */
	private static final String RARE_QUOTE = "Rzadkispol";

	private static final Pattern NAMED = Pattern.compile("(?<![:\\w]):([a-zA-Z]\\w*)");

	private static final Pattern EXECUTION_TIME = Pattern.compile("Execution Time: ([0-9.]+) ms");

	/** The feed's default path before S-52: {@code findByStageIn} with its page and Spring's count query. */
	private static final String OLD_PAGE = "SELECT p.* FROM posts p WHERE p.stage = :stage"
			+ " ORDER BY p.published_at DESC, p.id DESC LIMIT :size OFFSET :offset";

	private static final String OLD_COUNT = "SELECT count(*) FROM posts p WHERE p.stage = :stage";

	@Test
	void measure() throws Exception {
		Path out = Path.of(System.getProperty("cost.out",
				"target/feed-scope-cost.md"));
		Path targetsOut = Path.of(System.getProperty("targets.out", "target/targets-cost.md"));
		StringBuilder report = new StringBuilder();
		StringBuilder targets = new StringBuilder();
		try (PostgreSQLContainer postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:18"))) {
			postgres.start();
			Flyway.configure()
				.dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
				.load()
				.migrate();
			try (Connection db = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(),
					postgres.getPassword())) {
				header(report, db);
				targetsHeader(targets, db);
				UuidSeed seed = new UuidSeed(db);
				fill(db, seed, 1, SMALL);
				measureAt(report, db, SMALL);
				measureTargetsAt(targets, db, SMALL);
				fill(db, seed, SMALL + 1, LARGE);
				measureAt(report, db, LARGE);
				measureTargetsAt(targets, db, LARGE);
			}
		}
		Files.createDirectories(out.toAbsolutePath().getParent());
		Files.writeString(out, report.toString(), StandardCharsets.UTF_8);
		Files.createDirectories(targetsOut.toAbsolutePath().getParent());
		Files.writeString(targetsOut, targets.toString(), StandardCharsets.UTF_8);
		System.out.println(report);
		System.out.println(targets);
		System.out.println("Written to " + out.toAbsolutePath().normalize() + " and "
				+ targetsOut.toAbsolutePath().normalize());
	}

	/** The run, the user and the shape of the data: who requested the posts' run. */
	private record UuidSeed(String runId) {

		UuidSeed(Connection db) throws SQLException {
			this(seed(db));
		}

		private static String seed(Connection db) throws SQLException {
			try (Statement sql = db.createStatement()) {
				sql.execute("INSERT INTO users (id, email, password_hash, role) VALUES"
						+ " ('00000000-0000-4000-8000-0000000000f1', 'probe@example.com', NULL, 'admin')");
				sql.execute("INSERT INTO pipeline_runs (id, kind, status, requested_by) VALUES"
						+ " ('00000000-0000-4000-8000-0000000000f2', 'retry', 'succeeded',"
						+ " '00000000-0000-4000-8000-0000000000f1')");
			}
			return "00000000-0000-4000-8000-0000000000f2";
		}

	}

	/**
	 * Posts {@code from}–{@code to} (one every {@value #SPACING_SECONDS} s back from 2026-12-01) with their attempts, by
	 * {@code i}:
	 * <ul>
	 * <li>stage: {@code i % 50 == 0} failed (one failed attempt), {@code i % 50 == 1} stored (none), the rest
	 * assessed;</li>
	 * <li>the assessed post's latest {@code ok} assessment: {@code i % 10 == 2} the prefilter's, {@code i % 10 == 3}
	 * the model's {@code not_investment_related}, the rest the model's investment post with
	 * {@code 1 + i % 5} targets and as many claims ({@code i % 1000 == 7} quotes {@value #RARE_QUOTE});</li>
	 * <li>an earlier failed attempt for {@code i % 7 == 0}, a later failed one for {@code i % 11 == 0}: attempts the
	 * latest {@code ok} one has to pass.</li>
	 * </ul>
	 */
	private static void fill(Connection db, UuidSeed seed, int from, int to) throws SQLException {
		String hex = "md5(i::text) || md5(i::text)";
		String series = " FROM generate_series(" + from + ", " + to + ") i";
		try (Statement sql = db.createStatement()) {
			sql.execute("INSERT INTO raw_payloads (id, source, content_encoding, media_type, payload, sha256)"
					+ " SELECT md5('raw' || i)::uuid, 'wykop', 'gzip', 'application/json', '\\x00'::bytea, " + hex
					+ series);
			sql.execute("INSERT INTO posts (id, source, item_type, source_item_id, channel, language, published_at,"
					+ " body, author, tags, raw_payload_id, content_hash, stage, assessment_attempts, first_run_id)"
					+ " SELECT md5('post' || i)::uuid, 'wykop', 'post', i::text, 'gielda', 'pl',"
					+ " timestamptz '2026-12-01 00:00:00+00' - i * interval '" + SPACING_SECONDS + " seconds',"
					+ " repeat('Treść wpisu o spółkach i rynku. ', 8), 'uzytkownik' || (i % 997), '{gielda}',"
					+ " md5('raw' || i)::uuid, " + hex + ","
					+ " CASE i % 50 WHEN 0 THEN 'failed' WHEN 1 THEN 'stored' ELSE 'assessed' END,"
					+ " CASE i % 50 WHEN 0 THEN 1 ELSE 0 END, '" + seed.runId() + "'::uuid" + series);
			// The model's investment output: targets and claims, with a statement of a realistic length.
			String targets = "(SELECT jsonb_agg(jsonb_build_object('id', 't' || j, 'kind',"
					+ " (ARRAY['company','asset','sector','macro_topic','other'])[1 + (i + j) % 5],"
					+ " 'anchor', jsonb_build_object('document', 'item', 'field', 'body', 'quote',"
					+ " CASE WHEN i % 1000 = 7 AND j = 1 THEN '" + RARE_QUOTE + "' ELSE 'Spolka' || ((i * 7 + j) % 400) END),"
					+ " 'stance', jsonb_build_object('direction',"
					+ " (ARRAY['bullish','bearish','neutral','mixed','not_expressed','unclear'])[1 + (i + j) % 6],"
					+ " 'assertiveness', NULL, 'claim_ids', jsonb_build_array('c' || j)), 'reference', 'explicit'))"
					+ " FROM generate_series(1, 1 + i % 5) j)";
			String claims = "(SELECT jsonb_agg(jsonb_build_object('id', 'c' || j, 'kind', 'opinion', 'attribution',"
					+ " 'author', 'target_ids', jsonb_build_array('t' || j), 'evidence', jsonb_build_object('document',"
					+ " 'item', 'field', 'body', 'quote', 'Treść wpisu o spółkach'), 'statement',"
					+ " 'Autor uważa, że spółka ' || j || ' ma przed sobą dobre kwartały, a rynek tego jeszcze nie wycenił.'))"
					+ " FROM generate_series(1, 1 + i % 5) j)";
			String output = "CASE i % 10"
					+ " WHEN 2 THEN '{\"relevance\":\"unclear\",\"modifiers\":[],\"targets\":[],\"claims\":[],"
					+ "\"flags\":[\"insufficient_content\"]}'::jsonb"
					+ " WHEN 3 THEN '{\"relevance\":\"not_investment_related\",\"modifiers\":[],\"targets\":[],"
					+ "\"claims\":[],\"flags\":[]}'::jsonb"
					+ " ELSE jsonb_build_object('relevance', 'investment_related', 'modifiers', '[]'::jsonb, 'targets', "
					+ targets + ", 'claims', " + claims + ", 'flags', '[]'::jsonb) END";
			String assessedAt = "timestamptz '2026-12-02 00:00:00+00' - i * interval '" + SPACING_SECONDS + " seconds'";
			sql.execute(attempts("'ok'", "NULL", output, "CASE WHEN i % 10 = 2 THEN 'prefilter' ELSE 'model' END",
					assessedAt, "i % 50 > 1", from, to));
			sql.execute(attempts("'failed'", "'schema_violation'", "NULL", "'model'", assessedAt + " - interval '1 hour'",
					"i % 7 = 0 OR i % 50 = 0", from, to));
			sql.execute(attempts("'failed'", "'timeout'", "NULL", "'model'", assessedAt + " + interval '1 hour'",
					"i % 11 = 0 AND i % 50 > 1", from, to));
			sql.execute("ANALYZE");
		}
	}

	/** An attempt of each post {@code from}–{@code to} that meets {@code where}. */
	private static String attempts(String status, String failureClass, String output, String resultSource,
			String assessedAt, String where, int from, int to) {
		String model = "CASE WHEN rs = 'model' THEN ";
		return "INSERT INTO assessments (post_id, run_id, status, failure_class, input, input_hash, output, violations,"
				+ " raw_text, result_source, provider, model, channel, service_tier, flex_fallback, prompt_version,"
				+ " contract_version, assessed_at, input_tokens, output_tokens, duration_ms, attempts)"
				+ " SELECT md5('post' || i)::uuid, '00000000-0000-4000-8000-0000000000f2', " + status + ", "
				+ failureClass + ", '{\"schema_version\":\"AssessmentInputV1\"}'::jsonb, md5(i::text) || md5(i::text), "
				+ output + ", '[]'::jsonb, NULL, rs, " + model + "'openrouter' END, " + model + "'luna' END, " + model
				+ "'openai' END, " + model + "'default' END, false, " + model + "'p1' END, 'V2', " + assessedAt + ", "
				+ model + "1200 END, " + model + "600 END, " + model + "1500 ELSE 0 END, " + model + "1 ELSE 0 END"
				+ " FROM (SELECT i, " + resultSource + " AS rs FROM generate_series(" + from + ", " + to + ") i"
				+ " WHERE " + where + ") a";
	}

	private static void header(StringBuilder report, Connection db) throws SQLException {
		report.append("# Koszt zapytań listy z zakresem (S-52, faza 1)\n\n");
		report.append("Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/FeedScopeCostProbe.java`")
			.append(" (`./mvnw -Pmeasurement test -Dtest=FeedScopeCostProbe`), ").append(Instant.now()).append(".\n\n");
		report.append("- Postgres: `").append(single(db, "SELECT version()")).append("` (Testcontainers `postgres:18`,")
			.append(" ustawienia domyślne obrazu: `shared_buffers` = ").append(single(db, "SHOW shared_buffers"))
			.append(", `work_mem` = ").append(single(db, "SHOW work_mem")).append(").\n");
		report.append("- Maszyna: ").append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.arch"))
			.append(", ").append(Runtime.getRuntime().availableProcessors()).append(" procesorów JVM; Docker lokalnie.\n");
		report.append("- Commit: `").append(git("rev-parse", "HEAD")).append("` (gałąź `").append(git("rev-parse", "--abbrev-ref", "HEAD"))
			.append("`)").append(git("status", "--porcelain").isEmpty() ? "" : " z niezacommitowanymi zmianami fazy 1")
			.append(".\n");
		report.append("- Zapytania: stałe `PostRepository.FEED_PAGE` i `PostRepository.FEED_COUNTS` z kodu, z wartościami, które")
			.append(" wiąże `findAssessedPage`, wpisanymi jako literały (plan pierwszych wykonań, który Postgres buduje dla")
			.append(" podanych wartości). Dla porównania dawna ścieżka domyślna sprzed S-52: strona i zliczanie postów")
			.append(" `assessed` bez złączenia z oceną.\n");
		report.append("- Czas: mediana `Execution Time` z ").append(RUNS).append(" wykonań `EXPLAIN (ANALYZE, BUFFERS)` po ")
			.append(WARM_UP).append(" rozgrzewających (ciepła pamięć podręczna, jak przy żywej liście). Strona ma ")
			.append(PAGE_SIZE).append(" postów, offset 0.\n\n");
		report.append("## Dane syntetyczne\n\n");
		report.append("Posty co ").append(SPACING_SECONDS).append(" s (270 dziennie; przed S-57 co minutę, czego zapytania")
			.append(" listy bez warunku dat nie widzą) wstecz od 2026-12-01, według numeru `i`:\n\n");
		report.append("- etap: 2 % `failed` (jedna nieudana próba), 2 % `stored` (bez prób), 96 % `assessed`;\n");
		report.append("- najnowsza ocena `ok` postu `assessed`: 10 % odsiew (`prefilter`), 10 % model z")
			.append(" `not_investment_related`, 80 % model z postem inwestycyjnym, 1–5 celów i tyle samo twierdzeń")
			.append(" (`output` około 0,5–2,5 kB); 0,1 % ma cel `").append(RARE_QUOTE).append("` (rzadki filtr);\n");
		report.append("- dodatkowe próby nieudane, które LATERAL omija: wcześniejsza dla co 7. postu, późniejsza (nowsza niż")
			.append(" ocena `ok`) dla co 11. postu `assessed`.\n\n");
	}

	private static void measureAt(StringBuilder report, Connection db, int posts) throws SQLException {
		report.append("## ").append(String.format("%,d", posts).replace(',', ' ')).append(" postów\n\n");
		report.append("Wiersze: ").append(single(db, "SELECT count(*) FROM posts")).append(" postów, ")
			.append(single(db, "SELECT count(*) FROM posts WHERE stage = 'assessed'")).append(" `assessed`, ")
			.append(single(db, "SELECT count(*) FROM assessments")).append(" ocen (")
			.append(single(db, "SELECT pg_size_pretty(pg_total_relation_size('assessments'))")).append(" z TOAST i indeksami).\n\n");
		Map<String, Query> queries = new LinkedHashMap<>();
		Map<String, Object> none = filter(null);
		queries.put("dawna strona (bez oceny)", new Query(OLD_PAGE, Map.of("stage", PostStage.ASSESSED.value(), "size",
				PAGE_SIZE, "offset", 0)));
		queries.put("dawne zliczanie (bez oceny)", new Query(OLD_COUNT, Map.of("stage", PostStage.ASSESSED.value())));
		queries.put("strona, Inwestycyjne, bez filtra", page(none, true));
		queries.put("strona, Wszystkie, bez filtra", page(none, false));
		queries.put("zliczanie obu zakresów, bez filtra", counts(none));
		Map<String, Object> rare = filter("%" + RARE_QUOTE.toLowerCase() + "%");
		queries.put("strona, Inwestycyjne, rzadkie `q`", page(rare, true));
		queries.put("zliczanie, rzadkie `q`", counts(rare));
		Map<String, Object> nothing = filter("%zzz-nie-ma%");
		queries.put("strona, Inwestycyjne, `q` bez trafień", page(nothing, true));
		queries.put("zliczanie, `q` bez trafień", counts(nothing));

		Map<String, Double> medians = new LinkedHashMap<>();
		Map<String, String> plans = new LinkedHashMap<>();
		Map<String, String> results = new LinkedHashMap<>();
		for (Map.Entry<String, Query> entry : queries.entrySet()) {
			String sql = entry.getValue().sql();
			List<Double> times = new ArrayList<>();
			String plan = "";
			for (int run = 0; run < WARM_UP + RUNS; run++) {
				plan = explain(db, sql);
				if (run >= WARM_UP) {
					Matcher time = EXECUTION_TIME.matcher(plan);
					if (!time.find()) {
						throw new IllegalStateException("no execution time in:\n" + plan);
					}
					times.add(Double.parseDouble(time.group(1)));
				}
			}
			times.sort(Double::compare);
			medians.put(entry.getKey(), times.get(times.size() / 2));
			plans.put(entry.getKey(), plan);
			results.put(entry.getKey(), result(db, sql));
		}

		report.append("| Zapytanie | Mediana `Execution Time` | Wynik |\n| --- | ---: | --- |\n");
		medians.forEach((name, median) -> report.append("| ").append(name).append(" | ")
			.append(String.format("%.1f ms", median).replace('.', ',')).append(" | ").append(results.get(name)).append(" |\n"));
		double defaultRequest = medians.get("strona, Inwestycyjne, bez filtra") + medians.get("zliczanie obu zakresów, bez filtra");
		double oldRequest = medians.get("dawna strona (bez oceny)") + medians.get("dawne zliczanie (bez oceny)");
		report.append("\nDomyślne żądanie listy (strona „Inwestycyjne” + zliczanie obu zakresów, bez filtra): **")
			.append(String.format("%.1f ms", defaultRequest).replace('.', ',')).append("**; dawne domyślne żądanie: ")
			.append(String.format("%.1f ms", oldRequest).replace('.', ',')).append(".\n\n");
		report.append("### Plany w skrócie\n\n");
		report.append("Węzły planu z ostatniego wykonania (rzeczywisty czas, wiersze, pętle; `Buffers` węzła głównego).\n\n");
		plans.forEach((name, plan) -> report.append("#### ").append(name).append("\n\n```\n").append(summary(plan))
			.append("```\n\n"));
	}

	private static void targetsHeader(StringBuilder report, Connection db) throws SQLException {
		report.append("# Koszt katalogu celów (S-57, faza 1)\n\n");
		report.append("Wygenerowane przez `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/FeedScopeCostProbe.java`")
			.append(" (`./mvnw -Pmeasurement test -Dtest=FeedScopeCostProbe -Dtargets.out=…`), ").append(Instant.now())
			.append(".\n\n");
		report.append("- Postgres: `").append(single(db, "SELECT version()")).append("` (Testcontainers `postgres:18`,")
			.append(" ustawienia domyślne obrazu: `shared_buffers` = ").append(single(db, "SHOW shared_buffers"))
			.append(", `work_mem` = ").append(single(db, "SHOW work_mem")).append(").\n");
		report.append("- Maszyna: ").append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.arch"))
			.append(", ").append(Runtime.getRuntime().availableProcessors()).append(" procesorów JVM; Docker lokalnie.\n");
		report.append("- Commit: `").append(git("rev-parse", "HEAD")).append("` (gałąź `").append(git("rev-parse", "--abbrev-ref", "HEAD"))
			.append("`)").append(git("status", "--porcelain").isEmpty() ? "" : " z niezacommitowanymi zmianami fazy 1")
			.append(".\n");
		report.append("- Zapytania: stałe `PostRepository.TARGET_STANCES` i `PostRepository.PERIOD_COUNTS` z kodu, z wartościami,")
			.append(" które wiążą `findTargetStances` i `countPublishedIn`, wpisanymi jako literały; granice okna to północe")
			.append(" warszawskie jak w `TargetCatalog` (okno kończy się wczoraj, ").append(YESTERDAY).append(").\n");
		report.append("- Całe żądanie: to, co robi `TargetCatalog.page` bez HTTP i JSON — zapytanie celów czytane strumieniem")
			.append(" (JDBC, autocommit wyłączony, fetch size ").append(PostRepository.TARGET_STANCES_FETCH_SIZE)
			.append(", jak podpowiedź Hibernate), każdy wiersz przez `TargetKind.fromValue`/`Direction.fromValue` do")
			.append(" `TargetTally`, pierwsza strona (`posts`, ").append(PAGE_SIZE).append(" wierszy, bez `q`) i liczby obu")
			.append(" zakresów (`PERIOD_COUNTS`). Mediana z ").append(RUNS).append(" pomiarów po ").append(WARM_UP)
			.append(" rozgrzewających.\n");
		report.append("- `EXPLAIN (ANALYZE, BUFFERS)`: mediana `Execution Time` z ").append(RUNS).append(" wykonań po ")
			.append(WARM_UP).append(" rozgrzewających.\n\n");
		report.append("## Dane syntetyczne\n\n");
		report.append("Te same co w pomiarze listy (S-52): posty co ").append(SPACING_SECONDS)
			.append(" s, czyli 270 na dzień, wstecz od 2026-12-01; 96 % `assessed`, z nich 10 % odsiew, 10 % model z")
			.append(" `not_investment_related`, 80 % post inwestycyjny z 1–5 celami (400 nazw `SpolkaN`, 5 rodzajów, 6 kierunków);")
			.append(" nieudane próby przed i po ocenie `ok`. Okno 30 dni (")
			.append(YESTERDAY.minusDays(29)).append("…").append(YESTERDAY)
			.append(") obejmuje tę samą część postów przy 20 tys. i 100 tys.; wiersz „wszystkie posty” to okno obejmujące")
			.append(" całe dane (najgorszy przypadek dla danej liczby postów).\n\n");
	}

	/** The catalogue's queries and whole request at {@code posts} posts. */
	private static void measureTargetsAt(StringBuilder report, Connection db, int posts) throws SQLException {
		String size = posts / 1000 + "k";
		report.append("## ").append(String.format("%,d", posts).replace(',', ' ')).append(" postów\n\n");
		Map<String, LocalDate> windows = new LinkedHashMap<>();
		windows.put("7 dni", YESTERDAY.minusDays(6));
		windows.put("30 dni", YESTERDAY.minusDays(29));
		windows.put("wszystkie posty", LocalDate.parse("2020-01-01"));

		report.append("| Okno | Zakres | Posty okna (inwest. / wszystkie) | Wiersze celów | Cele (klucze) |")
			.append(" Zapytanie celów (`EXPLAIN`) | Zliczanie (`EXPLAIN`) | Całe żądanie | w tym zapytanie, strumień i grupowanie |\n")
			.append("| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |\n");
		Map<String, String> plans = new LinkedHashMap<>();
		Double request30 = null;
		for (Map.Entry<String, LocalDate> window : windows.entrySet()) {
			Instant from = window.getValue().atStartOfDay(WARSAW).toInstant();
			Instant until = YESTERDAY.plusDays(1).atStartOfDay(WARSAW).toInstant();
			for (boolean investmentOnly : List.of(true, false)) {
				String stances = stancesQuery(from, until, investmentOnly);
				String counts = countsQuery(from, until);
				Timed explainStances = explainMedian(db, stances);
				Timed explainCounts = explainMedian(db, counts);
				List<Double> totals = new ArrayList<>();
				List<Double> grouping = new ArrayList<>();
				Request last = null;
				for (int run = 0; run < WARM_UP + RUNS; run++) {
					last = request(db, stances, counts);
					if (run >= WARM_UP) {
						totals.add(last.totalMs());
						grouping.add(last.streamMs());
					}
				}
				double total = median(totals);
				String scope = investmentOnly ? "Inwestycyjne" : "Wszystkie";
				report.append("| ").append(window.getKey()).append(" | ").append(scope).append(" | ")
					.append(last.counts().investment()).append(" / ").append(last.counts().all()).append(" | ")
					.append(last.rows()).append(" | ").append(last.keys()).append(" | ").append(ms(explainStances.median()))
					.append(" | ").append(ms(explainCounts.median())).append(" | **").append(ms(total)).append("** | ")
					.append(ms(median(grouping))).append(" |\n");
				if (investmentOnly && window.getKey().equals("30 dni")) {
					request30 = total;
					plans.put("zapytanie celów, 30 dni, Inwestycyjne", explainStances.plan());
					plans.put("zliczanie okresu, 30 dni", explainCounts.plan());
				}
			}
		}
		report.append("\nDomyślne żądanie (30 dni, Inwestycyjne, bez `q`, kolejność `posts`, strona 0) przy ")
			.append(size).append(" postach: **").append(ms(request30)).append("**.\n\n");
		if (posts == SMALL) {
			report.append("request_ms_20k_30d: ").append(String.format(Locale.ROOT, "%.1f", request30)).append("\n\n");
		}
		report.append("### Plany w skrócie\n\n");
		report.append("Węzły planu z ostatniego wykonania (rzeczywisty czas, wiersze, pętle; `Buffers` węzła głównego).\n\n");
		plans.forEach((name, plan) -> report.append("#### ").append(name).append("\n\n```\n").append(summary(plan))
			.append("```\n\n"));
	}

	private static String ms(double value) {
		return String.format("%.1f ms", value).replace('.', ',');
	}

	private static double median(List<Double> values) {
		List<Double> sorted = new ArrayList<>(values);
		sorted.sort(Double::compare);
		return sorted.get(sorted.size() / 2);
	}

	/** {@link PostRepository#TARGET_STANCES} with the values {@code findTargetStances} binds. */
	private static String stancesQuery(Instant from, Instant until, boolean investmentOnly) {
		Map<String, Object> values = periodValues(from, until);
		values.put("investmentOnly", investmentOnly);
		return bind(PostRepository.TARGET_STANCES, values);
	}

	/** {@link PostRepository#PERIOD_COUNTS} with the values {@code countPublishedIn} binds. */
	private static String countsQuery(Instant from, Instant until) {
		return bind(PostRepository.PERIOD_COUNTS, periodValues(from, until));
	}

	private static Map<String, Object> periodValues(Instant from, Instant until) {
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("stage", PostStage.ASSESSED.value());
		values.put("status", AssessmentResult.Status.OK.value());
		values.put("prefilter", Provenance.Source.PREFILTER.value());
		values.put("irrelevant", Relevance.NOT_INVESTMENT_RELATED.value());
		values.put("from", from);
		values.put("until", until);
		return values;
	}

	/** The median {@code Execution Time} of {@code sql} and its last plan. */
	private record Timed(double median, String plan) {
	}

	private static Timed explainMedian(Connection db, String sql) throws SQLException {
		List<Double> times = new ArrayList<>();
		String plan = "";
		for (int run = 0; run < WARM_UP + RUNS; run++) {
			plan = explain(db, sql);
			if (run >= WARM_UP) {
				Matcher time = EXECUTION_TIME.matcher(plan);
				if (!time.find()) {
					throw new IllegalStateException("no execution time in:\n" + plan);
				}
				times.add(Double.parseDouble(time.group(1)));
			}
		}
		return new Timed(median(times), plan);
	}

	/** One whole request: its time, the time of its stream and grouping, and what it found. */
	private record Request(double totalMs, double streamMs, long rows, int keys, ScopeCounts counts) {
	}

	/**
	 * The catalogue's request as {@code TargetCatalog.page} makes it: the targets streamed into a {@link TargetTally}
	 * (a cursor of {@value PostRepository#TARGET_STANCES_FETCH_SIZE} rows, as Hibernate's fetch size), its first page
	 * and the counts of both scopes.
	 */
	private static Request request(Connection db, String stances, String counts) throws SQLException {
		long start = System.nanoTime();
		TargetTally tally = new TargetTally();
		long rows = 0;
		boolean autoCommit = db.getAutoCommit();
		db.setAutoCommit(false);
		try (Statement statement = db.createStatement()) {
			statement.setFetchSize(PostRepository.TARGET_STANCES_FETCH_SIZE);
			try (ResultSet result = statement.executeQuery(stances)) {
				while (result.next()) {
					tally.add(new TargetStance(result.getObject(1, UUID.class), result.getString(2),
							TargetKind.fromValue(result.getString(3)), Direction.fromValue(result.getString(4))));
					rows++;
				}
			}
		}
		finally {
			db.commit();
			db.setAutoCommit(autoCommit);
		}
		long streamed = System.nanoTime();
		TargetTally.Page page = tally.page(null, TargetOrder.POSTS, 0, PAGE_SIZE);
		ScopeCounts scopeCounts;
		try (Statement statement = db.createStatement(); ResultSet result = statement.executeQuery(counts)) {
			result.next();
			scopeCounts = new ScopeCounts(result.getLong(1), result.getLong(2));
		}
		long end = System.nanoTime();
		return new Request((end - start) / 1e6, (streamed - start) / 1e6, rows, (int) page.total(), scopeCounts);
	}

	private record Query(String sql) {

		Query(String sql, Map<String, Object> values) {
			this(bind(sql, values));
		}

	}

	/** The parameters of {@code findAssessedPage} for a filter of {@code pattern} alone (null = none). */
	private static Map<String, Object> filter(String pattern) {
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("stage", PostStage.ASSESSED.value());
		values.put("status", AssessmentResult.Status.OK.value());
		values.put("pattern", pattern);
		values.put("kind", null);
		values.put("direction", null);
		values.put("publishedFrom", null);
		values.put("publishedBefore", null);
		values.put("prefilter", Provenance.Source.PREFILTER.value());
		values.put("irrelevant", Relevance.NOT_INVESTMENT_RELATED.value());
		return values;
	}

	private static Query page(Map<String, Object> filter, boolean investmentOnly) {
		Map<String, Object> values = new LinkedHashMap<>(filter);
		values.put("investmentOnly", investmentOnly);
		values.put("size", PAGE_SIZE);
		values.put("offset", 0);
		return new Query(PostRepository.FEED_PAGE, values);
	}

	private static Query counts(Map<String, Object> filter) {
		return new Query(PostRepository.FEED_COUNTS, filter);
	}

	/** {@code sql} with each {@code :name} replaced by its value as a literal; an unknown name fails. */
	private static String bind(String sql, Map<String, Object> values) {
		Matcher named = NAMED.matcher(sql);
		StringBuilder bound = new StringBuilder();
		while (named.find()) {
			String name = named.group(1);
			if (!values.containsKey(name)) {
				throw new IllegalArgumentException("no value for :" + name + " in " + sql);
			}
			named.appendReplacement(bound, Matcher.quoteReplacement(literal(values.get(name))));
		}
		named.appendTail(bound);
		return bound.toString();
	}

	private static String literal(Object value) {
		if (value == null) {
			return "NULL";
		}
		if (value instanceof String text) {
			return "'" + text.replace("'", "''") + "'";
		}
		if (value instanceof Instant instant) {
			return "CAST('" + instant + "' AS timestamptz)";
		}
		return value.toString();
	}

	private static String explain(Connection db, String sql) throws SQLException {
		StringBuilder plan = new StringBuilder();
		try (Statement statement = db.createStatement();
				ResultSet rows = statement.executeQuery("EXPLAIN (ANALYZE, BUFFERS) " + sql)) {
			while (rows.next()) {
				plan.append(rows.getString(1)).append('\n');
			}
		}
		return plan.toString();
	}

	/** What the query returns: the rows of a page, or the counts. */
	private static String result(Connection db, String sql) throws SQLException {
		try (Statement statement = db.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
			int columns = rows.getMetaData().getColumnCount();
			if (columns > 2) {
				int count = 0;
				while (rows.next()) {
					count++;
				}
				return count + " wierszy";
			}
			rows.next();
			return columns == 1 ? "count = " + rows.getLong(1)
					: "Inwestycyjne = " + rows.getLong(1) + ", Wszystkie = " + rows.getLong(2);
		}
	}

	/** The plan's node lines and the top node's buffers, without the filters and sort keys. */
	private static String summary(String plan) {
		StringBuilder lines = new StringBuilder();
		boolean firstBuffers = true;
		for (String line : plan.split("\n")) {
			String trimmed = line.trim();
			boolean node = lines.isEmpty() || trimmed.startsWith("->");
			if (node || trimmed.startsWith("Planning Time") || trimmed.startsWith("Execution Time")
					|| trimmed.startsWith("Rows Removed by Filter")) {
				lines.append(line).append('\n');
			}
			else if (firstBuffers && trimmed.startsWith("Buffers:")) {
				lines.append(line).append('\n');
				firstBuffers = false;
			}
		}
		return lines.toString();
	}

	private static String single(Connection db, String sql) throws SQLException {
		try (Statement statement = db.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
			rows.next();
			return rows.getString(1);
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
