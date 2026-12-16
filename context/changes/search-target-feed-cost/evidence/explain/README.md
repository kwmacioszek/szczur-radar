# EXPLAIN i czasy `SEARCH_TARGET_FEED` na danych sondy (research, 2026-12-16)

Jak to zmierzono:

- `SearchTargetExplainHold.patch` to różnica tymczasowej kopii `measurement/ReadCostProbe` względem oryginału (commit `0bb1e748`): `cp ReadCostProbe.java SearchTargetExplainHold.java && patch SearchTargetExplainHold.java < SearchTargetExplainHold.patch`. Kopia leżała w `src/test/java/pl/szczurradar/api/measurement/` tylko na czas pomiaru, potem ją usunięto; nie należy do kodu.
  - Buduje te same dane co sonda: generator, ziarno `20261209`, 204 000 postów, `VACUUM ANALYZE`, a potem zmianę 40 800 postów z ostatnich 85 dni (`probe-data-header.md`).
  - Zamiast pomiaru wypisuje polecenia `PREPARE` / `EXECUTE` siedmiu tras do `routes-current.sql`. Wartości i typy parametrów są takie, jakie wiąże pgjdbc: `varchar`, `int4`, `bool`, `timestamptz`; każde wystąpienie parametru nazwanego jest osobnym parametrem.
  - Na koniec trzyma kontener Postgresa (1 CPU, `fsync=off`, `autovacuum=off`).
- Uruchomienie z `szczur-radar-api/` (Docker przez OrbStack):
  `DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock ./mvnw -q -Pmeasurement test -Dtest=SearchTargetExplainHold -Dsurefire.failIfNoSpecifiedTests=false -Dhold.dir=<katalog>`.
- `variant.py` tworzy z `routes-current.sql` warianty A–D (`variant-*.sql`):
  - A: w podzapytaniu dodatkowo `p.search_text LIKE search_fold(CAST($36 AS text)) ESCAPE '!'`, czyli wzorzec trygramów z `PostFilter.searchPattern()`; to Fix A z S-56;
  - B: `EXISTS (SELECT 1 FROM posts p WHERE p.id = t.post_id AND <słowa>)` zamiast `IN`;
  - C: to samo `EXISTS` z `OFFSET 0`, czyli bariera wymuszająca sprawdzenie tekstów tylko postów pasujących celów;
  - D: najpierw CTE `searched AS MATERIALIZED` z postami ze wzorca trygramów i słów, potem `t.post_id IN (SELECT id FROM searched)`.
  - A i D wymagają słowa dla indeksu, więc nie mają trasy r5 (`na`).
- `explain.sh <plik> <trasa> <custom|generic>`: `SET plan_cache_mode = force_<tryb>_plan`, `PREPARE`, 3 wykonania rozgrzewki, potem `EXPLAIN (ANALYZE, BUFFERS) EXECUTE`. Wyniki są w plikach `<wariant>-<trasa>-<tryb>.txt`.
- `timing.sh`: po 3 wykonaniach rozgrzewki 10 wykonań z `\timing` psql w kontenerze, mediana i maksimum. Te same zasady co w sondzie, ale czas liczy psql, nie JDBC, i bez odczytu postów strony po kluczu.
- `result.sh` sprawdza, że każdy wariant daje te same wiersze co tekst obecny: liczniki i md5 wyniku są równe dla tras r1–r7 we wszystkich wariantach.
- W skryptach zostały ścieżki katalogu tymczasowego sesji. Przy powtórzeniu trzeba podać własny katalog.

Trasy (zakres „Inwestycyjne”, strona 1, „od najnowszych”):

| Trasa | Filtr | Posty (oba zakresy) |
| --- | --- | ---: |
| r1 | `jest`, rodzaj `company`, kierunek `bullish` (trasa #217 w sondzie) | 3602 |
| r2 | `jest`, częsty `target` `łęto` (trasa sondy „`jest` i częsty `target`”) | 1585 |
| r3 | `zabka`, rodzaj i kierunek (nie ma jej w sondzie) | 206 |
| r4 | `market`, rzadkie `q` `Szyrapelo` (trasa sondy „`market` i rzadkie `q`”) | 413 |
| r5 | `na` (bez słowa dla indeksu), rodzaj i kierunek (nie ma jej w sondzie) | 21498 |
| r6 | dziesięć słów (`market stock price the to of and for with this`), rodzaj i kierunek (nie ma jej w sondzie) | 881 |
| r7 | `jest`, rzadki `target` `szyrapelo` (nie ma jej w sondzie) | 513 |

Czasy:

- `timings-psql.txt` to pierwsza baza, wszystkie warianty;
- `timings-psql-run2.txt` to druga baza (te same dane zbudowane od nowa), tylko tekst obecny i wariant A.

Zgodność z sondą: r1 tekstu obecnego daje tu 394,9 / 200,5 ms (pierwsza baza) i 383,0 / 188,6 ms (druga baza). Sonda z 2026-12-15 podaje 395,9 / 187,5 ms (`context/archive/2026-12-15-target-exact-feed-filter/evidence/read-cost-target.md`).

## Trzecia baza (planowanie, 2026-12-16)

- `variant-E.sql`, `variant-F.sql`: unikalne posty pasujących celów, potem teksty przez `LATERAL` z `OFFSET 0` (F: cele w zmaterializowanym CTE).
- `final-routes.sql`, `final-E.sql`, `final-G.sql`, `final-Gflat.sql`: tekst obecny i kształty końcowe na trasach r1, r3, r6, r8–r10 i r14–r18. G to `SEARCH_INDEXED_ROWS` w zmaterializowanym CTE, potem `EXISTS` po celach; `Gflat` to samo bez CTE.
- `*-wide.sql`: najszersze warunki celu: r8 `jest` + `company`, r9 `jest` + `bullish`, r10 dziesięć słów + `company`, r11 `zabka` + `company`, r12 `na` + `company`, r13 `jest` + `q` = `ra`.
- r14 `jest` + `q` = `a`; r15 jak r1 z tygodniem dat; r16 jak r8 od 2026-01-01; r17 jak r12 z tygodniem dat; r18 `market` + `company`.
- `timings-psql-run3-3.txt` … `run3-6.txt`: czasy; `jit=on|off` oznacza `SET jit`, bez oznaczenia JIT jest włączony (domyślnie).
- Plany tej bazy: `final-*-r*.txt`, `variant-C-r1-generic.txt`, `variant-E-r12-custom.txt`, `variant-A-third-database-r1-custom.txt`.
