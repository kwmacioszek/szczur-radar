---
date: 2026-12-15T07:31:34Z
researcher: Claude (Opus 5.5) z podagentami (lokalizowanie: Haiku, analiza: Sonnet)
git_commit: b386ed31c4f8ee1b8919e8af8d786c8ce2625f66
branch: feature/target-exact-feed-filter
repository: szczur-radar
topic: "Lista postów celu po dokładnym kluczu: odnośniki z karty celu i z „Najczęściej omawiane” do zbioru, który liczy karta (#214, wpływ na #217)"
tags: [research, posts, post_targets, AnchorText, TargetTally, PostRepository, feedFilter, TargetCardContent, OverviewView, ReadCostProbe]
status: complete
last_updated: 2026-12-15
last_updated_by: Claude (Opus 5.5)
---

# Research: lista postów celu po dokładnym kluczu (#214)

**Date**: 2026-12-15T07:31:34Z
**Researcher**: Claude (Opus 5.5) z podagentami (lokalizowanie: Haiku, analiza: Sonnet)
**Git Commit**: b386ed31c4f8ee1b8919e8af8d786c8ce2625f66
**Branch**: feature/target-exact-feed-filter
**Repository**: szczur-radar

## Research Question

Jak sprawić, żeby odnośniki prowadziły do listy postów z dokładnie tym samym zbiorem, który liczy karta (`TargetTally`: `text/AnchorText.normalize(quote)` równe kluczowi), a nie do filtra „zawiera” `q` (`quote_lower LIKE`, `PostRepository.MATCHING_TARGETS`)? Chodzi o odnośniki z trzech miejsc: z karty celu nad katalogiem (S-58), z karty nad przeglądem (S-59) i z kart „Najczęściej omawiane” (`DayTargetCard`).

Do zbadania:
1. Reguła klucza w bazie: kolumna `STORED` albo kolumna pisana przez `PostFacts` z backfillem.
2. Kontrakt API (`target=` obok `q`).
3. SPA.
4. Koszt, w tym wpływ na #217.
5. Runbook i komentarze mówiące „co najmniej”.

Wynik ma być rekomendacją z kosztem migracji i pomiarem oraz wnioskiem, co zostaje dla #217.

## Summary

**Rekomendacja:**
- Klucz celu trafia do bazy jako kolumna generowana `post_targets.<klucz> GENERATED ALWAYS AS (<funkcja>(quote)) STORED` z indeksem btree. `<funkcja>` to nowa funkcja SQL `IMMUTABLE`: NFC, potem `lower(… COLLATE pg_unicode_fast)`, zdjęcie wiodących `#` i białych znaków, normalizacja białych znaków §10.
- Lista dostaje parametr `target=<klucz>`. Jego warunek równości trafia do `MATCHING_TARGETS`, a `q` zostaje filtrem „zawiera”.
- Karta, katalog i przegląd czytają klucz z tej kolumny (`TARGET_STANCES`) zamiast liczyć go w Javie. Wtedy karta i lista porównują te same bajty, a równość zbiorów wynika z budowy, nie z testu zgodności dwóch kopii reguły.
- Kolumny pisanej przez `PostFacts` (wariant B) nie polecam. `PostFacts.PROJECT` jest jednym poleceniem SQL, które wyciąga cytaty z JSON-a oceny (`posts/PostFacts.java:52-63`). Klucz liczony w Javie wymagałby rozbicia tego polecenia albo zapisu kolumny po wstawieniu wiersza, a to łamie regułę „zapisane raz, nigdy nie nadpisane”. Do tego backfill i tak potrzebowałby kopii reguły w SQL.

**Pomiar reguły w SQL** (`evidence/key-rule-sql/README.md`, 1 606 649 wejść, Postgres 18.7 i JDK 25.0.4.1):
- Funkcja z `lower(… COLLATE pg_unicode_fast)` daje inny klucz niż `AnchorText.normalize` dla 105 wejść. Wynik jest ten sam w każdej z czterech baz (`en_US.utf8`, `C.UTF-8` libc, `C.UTF-8` builtin, `C`).
- Każde z tych 105 wejść zawiera `Σ`: Java daje `σ`, Postgres `ς` (sigma końcowa). W obejrzanych przykładach przed `Σ` stoi litera spoza BMP. Dla wejść bez `Σ` różnic jest 0, także dla polskich liter i spacji z zestawu §10.
- Wariant z samym `lower()` w collation bazy różni się 686 razy w trzech bazach UTF-8 i 226 313 razy w bazie `C`. W bazie `C` są wśród nich 104 z 2 123 wierszy złożonych tylko z ASCII i polskich liter.
- Kolumna `STORED` z tą funkcją i indeks na niej powstają bez błędu.

**Koszt migracji:**
- Jedna migracja `V19` (najnowsza jest `V18__post_search_text.sql`): funkcja, `ALTER TABLE post_targets ADD COLUMN … STORED` i `CREATE INDEX`.
- Kolumna generowana sama wypełnia istniejące wiersze, więc nie trzeba zamrożonej kopii backfillu ani odpowiednika `V17BackfillIT`.
- `ALTER` przepisuje `post_targets` pod blokadą `ACCESS EXCLUSIVE`. Wielkość tabeli na produkcji nie jest zapisana. Jest tylko liczba 21 867 celów z 30 dni (`read-cost-before.md:36`, wg podagenta) i 25 007 postów 2026-12-10 (`production-stats.md`), więc rząd wielkości to dziesiątki tysięcy wierszy i spodziewany czas to sekundy. To szacunek, nie pomiar.

**#217:**
- Ta zmiana go nie rozwiązuje.
- Pogarsza go najwyżej o jeden dodatkowy warunek `CAST(:target AS text) IS NULL OR …` w `MATCHING_TARGETS`, który w trasie #217 jest pusty. Plan niestandardowy go zwija; dopiero pomiar pokaże, czy w planie ogólnym coś kosztuje.
- Obie zmiany edytują te same teksty (`MATCHING_TARGETS`, `SEARCH_TARGET_ROWS`) i obie wymagają przebiegu `ReadCostProbe`. Kolejność należy więc ustalić z góry (sekcja „#217”).

**„Co najmniej” jest nieścisłe także dziś:**
- Runbook S-58 obiecuje, że lista ma co najmniej tyle postów co karta (`context/deployment/deploy-plan.md:3244`).
- Brief planu S-58 sam zapisał, że lista może mieć też mniej postów: cytat różniący się NFC albo białymi znakami nie pasuje do `LIKE` (`context/archive/2026-12-10-target-card-stance-shares/plan-brief.md:80`).
- W bazie z lokalizacją `C` `quote_lower` nie zmienia też polskich wielkich liter (pomiar `key_db`).
- Dokładny klucz usuwa oba odchylenia.

## Detailed Findings

### 1. Reguła klucza i jej miejsce w bazie

**Reguła dziś:**
- Reguła to `AnchorText.normalize` (`szczur-radar-api/src/main/java/pl/szczurradar/api/text/AnchorText.java:36-40`). Kolejne kroki: NFC (`java.text.Normalizer`), `Whitespace.normalize` (zestaw §10, `text/Whitespace.java:17-30`, `:36-53`), `toLowerCase(Locale.ROOT)`, zdjęcie wiodących `[#<białe znaki §10>]+` (`AnchorText.java:21`), ponownie `Whitespace.normalize`.
- Reguła nie składa znaków diakrytycznych, nie usuwa interpunkcji i nie zdejmuje `r/`. Zdjęcie `r/` jest tylko w `namesChannel` (`:48-51`), czyli w mierze S-60.

**Gdzie reguła jest używana** (sprawdzone ścieżki):
- `TargetTally.add` liczy klucz w Javie z `target.quote()` i pomija pusty (`posts/TargetTally.java:76-81`).
- `TargetController.card` normalizuje klucz z żądania tą samą regułą i odrzuca klucz dłuższy niż 400 jednostek UTF-16 albo pusty po normalizacji (`posts/api/TargetController.java:129-140`).
- `AssessmentQuality` używa `AnchorText.namesChannel` (wg podagenta: `:271-278`).
- `TARGET_STANCES` czyta surowe `t.quote` (`posts/PostRepository.java:549-550`).

**Kopie reguły poza Javą:**
- Kopia w JS w mocku: `targetKey` (`szczur-radar-web/dev/mock-api.js:769-771`).
- `rules.json` nie ma reguły klucza, tylko zestaw białych znaków i `targetKeyMaxLength`.
- Żaden kod w repozytorium nie liczy dziś klucza w SQL. Wniosek opiera się na raporcie podagenta (grep po `normalize`, `AnchorText`, `quote_lower`) i na `post_targets` w `V17__post_facts.sql:24-37`.

**Precedensy w bazie:**
- `quote_lower` to `lower(quote)` w collation bazy (`db/migration/V17__post_facts.sql:29`).
- `search_fold` z V18 omija zależność od lokalizacji jawną mapą polskich liter. W komentarzu migracji jest to uzasadnione tym, że w bazie `C` `lower()` może zostawić polskie wielkie litery (`V18__post_search_text.sql:4-9`, `:20-22`).
- `PostRepositoryIT` sprawdza to w bazie `LOCALE 'C'` (wg podagenta: `:584-610`).
- `restore-check.sh` odtwarza kopię w `C.UTF-8` (wg podagenta: `tools/db-backup/restore-check.sh:69`). W pomiarze `C.UTF-8` (libc i builtin) zachowuje się jak `en_US.utf8`; tylko `C` gubi polskie litery.

**Wariant A: kolumna `STORED` z funkcją SQL**
- Pomiar: `evidence/key-rule-sql/README.md`, skrypty `Gen.java` i `rule.sql` obok.
- Z `COLLATE pg_unicode_fast` wynik nie zależy od lokalizacji bazy. Liczba różnic wynosi 105 w każdej z czterech baz i każda dotyczy sigmy końcowej.
- To jedyny znany wyjątek dla korpusu z tego pomiaru. Losowe wejścia obejmowały wybrane zakresy (ASCII, łacina rozszerzona, greka, cyrylica, znaki łączące, spacje, `#`, Deseret, Adlam), a pojedyncze znaki cały zakres Unicode. Inne pisma w napisach wieloznakowych nie były losowane.
- Ryzyko długoterminowe: mapowanie wielkości liter w `pg_unicode_fast` zależy od wersji Unicode Postgresa, tak jak reguła Javy zależy od wersji JDK. Aktualizacja jednego z nich może przesunąć klucz egzotycznego znaku. Kolumna `STORED` nie przelicza się sama po aktualizacji Postgresa. Nie sprawdzano, co mówi o tym dokumentacja Postgresa.

**Wariant B: kolumna pisana przez `PostFacts`**
- `PostFacts.PROJECT` to jedno polecenie z CTE: `UPDATE posts … RETURNING`, potem `INSERT INTO post_targets … SELECT … jsonb_array_elements(…)` (`posts/PostFacts.java:52-63`). Cytat nigdy nie przechodzi przez Javę.
- Wariant B wymaga jednego z dwóch:
  - odczytu cytatów do Javy przed wstawieniem: dwa polecenia w transakcji oceny i zmiana ścieżki `projectMissing` przy starcie;
  - `UPDATE` klucza po wstawieniu: łamie regułę „nigdy nie nadpisywane” z Javadoc `PostFacts` (wg podagenta: `:26-37`).
- Backfill istniejących wierszy potrzebowałby albo kopii reguły w SQL (problem z wariantu A, tyle że bez kolumny generowanej), albo zadania w Javie przy starcie.

**Werdykt:** wariant A jest tańszy i nie zmienia ścieżki zapisu faktów. Rozbieżność z Javą (sigma końcowa) usuwa przejście karty i katalogu na klucz z kolumny (rekomendacja, sekcja 2).

### 2. Kontrakt API

**`PostFilter`**
- To rekord `(quote, kind, direction, publishedFrom, publishedBefore, search)` (`posts/PostFilter.java:27-28`).
- `hasTargetCondition()` = `quote != null || kind != null || direction != null` (`:71-73`), a `isEmpty()` z niego korzysta (`:66`).
- Nowe pole `target` zmienia każde `new PostFilter(...)`: `PostController.java:125`, `PostRepositoryIT`, `PostFilterTest` i `ReadCostProbe` (lista wg podagenta).

**`PostController.list`**
- `q` ma `@Size(max = PostFilter.MAX_QUERY_LENGTH)` (100) i `@Pattern("[^\\x00]*")` (`posts/api/PostController.java:108-112`).
- Klucz celu może być dłuższy: `TargetCatalog.MAX_KEY_LENGTH` = 400 jednostek UTF-16, w `rules.json` `limits.targetKeyMaxLength`. Parametr `target` powinien więc dostać regułę klucza z `TargetController.card` (`:132-137`: limit 400, normalizacja, pusty = 400 `invalid_request`), a nie limit `q`.
- Do decyzji w planie: czy lista normalizuje `target` w Javie (`AnchorText.normalize`), czy w SQL (`<funkcja>(:target)`). Rozbieżność dotyczy wyłącznie sigmy końcowej, bo SPA przekazuje klucze, które API samo zwróciło.

**SQL**
- Wszystkie teksty z warunkiem celu dzielą stałą `MATCHING_TARGETS` (`posts/PostRepository.java:272-279`). Według podagenta korzystają z niej:
  - `TARGET_FEED_ROWS`, `TARGET_FEED_PAGE(_OLDEST)`, `TARGET_FEED_COUNT`;
  - `SEARCH_TARGET_ROWS` (`:474-476`) i za nim `SEARCH_TARGET_FEED(_OLDEST)`.
- Warunek `AND (CAST(:target AS text) IS NULL OR t.<klucz> = CAST(:target AS text))` w tej stałej obejmuje wszystkie te teksty.
- Każda metoda `@Query` z tym tekstem dostaje parametr. Wywołania są w `findAssessedPage` (`:169-179`) i `findSearchedPage` (wg podagenta `:351-362`).
- `FEED_PAGE`, `FEED_COUNTS` i `SEARCH_FEED_INDEXED/SCANNED` nie czytają `post_targets` i się nie zmieniają.

**`scopeCounts`**
- Z warunkiem celu `new ScopeCounts(matching, matching)` (`PostRepository.java:177-179`). W wyszukiwaniu `true AS investment` (`:474`). Obie liczby są równe zgodnie z D15.
- `target` tego nie zmienia: `post_targets` ma wiersze tylko postów inwestycyjnych.

**Przypięte teksty**
- `PostRepositoryQueriesTest` trzyma dosłowną kopię `MATCHING_TARGETS` i porównuje z nią `TARGET_FEED_PAGE`, `TARGET_FEED_COUNT` i `TARGET_FEED_PAGE_OLDEST` bajt w bajt (wg podagenta: `:32-39`, `:69-76`, `:102-104`).
- Nowy warunek zmienia tę kopię. Wiersz `CLAUDE.md`/`REPOSITORY_GUIDELINES.md` o tekstach `newest` „bajt w bajt jak wcześniej” dotyczy relacji `newest`–`oldest` z S-54, nie zamrożenia na zawsze.

**Odpowiedź API**
- `PostPage` nie odsyła z powrotem `q`, `kind`, `direction`, `from`, `to` ani `search` (`PostController.java`, rekord `PostPage`, wg podagenta `:190`).
- Parametr `target` nie zmienia więc kształtu odpowiedzi, `posts-page.json`, `samples.ts` ani `ContractRegistry`.
- `rules.json` nie potrzebuje nowej reguły: `targetKeyMaxLength` już istnieje i `SpaRulesTest` wiąże go z `TargetCatalog.MAX_KEY_LENGTH`.
- Klucz zwracany przez katalog i kartę nie wymaga zmiany kontraktu. Javadoc `TargetController` mówi jednak, że klucz to „`q` listy jego postów” (`posts/api/TargetController.java:194`, `:228`), i trzeba go poprawić.

**Klucz z kolumny dla karty i katalogu (rekomendacja)**
- `TARGET_STANCES` dostaje kolumnę klucza.
- `TargetStance` niesie klucz, a `TargetTally.add` bierze go zamiast `AnchorText.normalize(target.quote())`.
- `TargetTally` jest objęty PIT (profil `mutation`), więc zmiana dotknie jego testów i ewentualnie `AcceptedMutants`.
- `AnchorText.normalize` zostaje dla klucza z żądania (karta, `target` listy, `q` katalogu) i dla miary S-60.
- Wtedy:
  - zdanie „jedna definicja” w Javadoc `AnchorText` (`:11-12`) trzeba przepisać: regułą katalogu staje się funkcja SQL;
  - test zgodności SQL–Java (korpus w IT, jak `SpaRulesTest` dla `searchFold`) pilnuje, że obie kopie zgadzają się poza znanym wyjątkiem sigmy.

**Mock i jego strażnik**
- `/api/posts` w mocku filtruje `q` jako „zawiera” na jednym celu (`dev/mock-api.js:616-619`). Parametry czyta i sprawdza około `:1073-1130` (wg podagenta).
- `target` potrzebuje tam nowego parametru, warunku `targetKey(t.anchor.quote) === key` na tym samym celu i gałęzi walidacji.
- `src/contract/mockApi.test.ts` ma wiersze dozwolonych i błędnych parametrów listy około `:802-848`. Nowe wiersze: `target` za długi, z NUL, pusty po normalizacji.

### 3. SPA

**Budowa odnośników.** Są dokładnie dwa miejsca, które budują odnośnik listy z kluczem celu:
- `TargetCardContent.vue:56-60`: `listQuery = { ...filterToQuery({ q: key, from, to }), ...scopeToQuery(scope) }`. Używają go „Wszystkie posty o …” (`:124`) i tytuły wypowiedzi (`postOf`, `:62-64`). Ten komponent rysuje kartę nad katalogiem i nad przeglądem (`TargetPanel` przez `TargetCardContent`).
- `OverviewView.vue:255-260`: `postOf(key)` dla `DayTargetCard`, `filterToQuery({ q: key, from: day, to: day })`.

`TargetsView.vue`, `TargetPanel.vue`, `overviewQuery.ts` i `targetsQuery.ts` nie budują odnośników do `/posts` (wg podagenta: `TargetsView` prowadzi tylko do `target`). Przejście na `target` to więc zmiana tych dwóch miejsc.

**Filtr w adresie** (`src/feedFilter.ts`):
- `FILTER_KEYS = ['search', 'q', 'kind', 'direction', 'date', 'order']` (`:153`), `filterFromQuery` (`q` w `:112`), `filterToQuery`, `isFilterActive`, `activeFilterKeys` i `panelFilterKeys` (`:158-168`), `withoutFilterKey`, `sameFilter`.
- Typ `PostFilter` żyje w `src/api/posts.ts` (`q` przy `:185`). `fetchPosts` wysyła `q` w `:236`.
- Nowy klucz `target` musi trafić do wszystkich tych miejsc. Kolejność kluczy w `FILTER_KEYS` decyduje o kolejności znaczników.

**Znacznik i panel**
- Znacznik celu jest w `FilterChips.vue:22-28` (`q: 'Cel'`), a tekst „Cel: <q>” w `:34-36`.
- Pole panelu dla `q` ma etykietę „Spółka lub temat” (`FeedFilter.vue:278`).
- Do decyzji w planie (produkt):
  - Jak nazwać znacznik `target`. Issue: „znacznik filtra »Cel: …« i jego zdjęcie bez zmian dla użytkownika”. Jeśli `target` też dostanie „Cel: …”, `q` i `target` na raz dają dwa takie same znaczniki.
  - Czy `target` liczy się do „Filtry: N” (`panelFilterKeys`), skoro nie jest polem panelu, jak `search`.
  - Co pokazuje pole „Spółka lub temat”, gdy w adresie jest `target`.

**Sąsiednie posty (S-53)**
- `FeedView.vue:133-143` przekazuje do `useListSteps` `list: () => ({ filter, scope })` z porównaniem `sameFilter`.
- Strony ładuje `fetchPosts(target, FEED_PAGE_SIZE, conditions, within)` (`FeedView.vue:212`) z filtrem z adresu.
- Kroki panelu idą więc za nowym kluczem same, jeśli `target` jest w `PostFilter`, w adresie i w `sameFilter`.

**Testy z adresami `q=` do zmiany**
- `e2e/overview.spec.ts:191`.
- `e2e/target.spec.ts:153`, `:172`, `:202`, plus komentarz `:178-179`.
- `src/components/DayTargetCard.test.ts:116`.
- `src/views/OverviewView.test.ts:375`.
- `src/views/TargetPanel.test.ts:302`, `:305`, `:617`, `:618`.
- `e2e/scope.spec.ts:110` ma `q=orlen`, ale z filtra wpisanego w panelu („Filtruj”, `:108`), więc zostaje.
- `e2e/feed.spec.ts` (wiele wierszy) testuje sam filtr `q` i zostaje.

### 4. Koszt i #217

**Indeksy dziś**
- `post_targets` ma tylko klucz główny `(post_id, ordinal)` i klucz obcy (`V17__post_facts.sql:24-37`).
- Na `quote_lower`, `kind`, `direction` i `published_at` nie ma indeksu, więc każdy warunek celu czyta całe `post_targets` (wg podagenta: brak migracji po V17 dotykającej tej tabeli; V18 dotyczy `posts`).
- Indeks btree na kolumnie klucza obsłuży równość `target=`. Czy lepszy jest `(klucz)` czy `(klucz, published_at)`, rozstrzyga pomiar w planie.

**Sonda `ReadCostProbe`**
- Wypełnia 301 743 wiersze celów na 200 030 ocenionych postów przez prawdziwy SQL backfillu V17 (wg podagenta: `ReadCostProbe.java:1440-1490`, `:1642-1653`).
- 23% celów to frazy jednorazowe. Reszta to 3000 syntetycznych nazw z rozkładem ok. 1/ranga, w czterech zapisach (jak napisano, małe, `#małe`, wielkie).
- `orlen` nie występuje, więc trasy `target=` muszą użyć wygenerowanej nazwy (np. rangi 1 i `RARE_RANK` = 4, `:270`).
- Kolumna generowana policzy klucz sama przy wstawieniu sondy. Cztery zapisy jednej nazwy dadzą jeden klucz, co jest realistyczne dla `target=`.

**Proponowane trasy sondy:**
- `target` częsty;
- `target` rzadki;
- `target` z tygodniem dni;
- `target` z wyszukiwaniem częstego słowa;
- daleka strona;
- wariant `oldest`.

Zmiana `MATCHING_TARGETS` zmienia też istniejące trasy z warunkiem celu. Wymaga to pełnego przebiegu sondy z `-Dcost.threshold=450`.

**Dzisiejsze liczby tras z warunkiem celu** (`context/archive/2026-12-12-post-list-sorting/evidence/read-cost-order.md`, gorsza mediana, wg podagenta; wiersz #217 sprawdzony w `:80`):

| Trasa | Gorsza mediana |
| --- | --- |
| rzadkie `q` | 118,9 ms |
| `q` bez trafień | 118,3 ms |
| szerokie `q` | 116,3 ms |
| rodzaj i kierunek | 100,7 ms |
| rzadkie `q` z tygodniem | 92,1 ms |
| daleka strona z rzadkim `q` | 118,6 ms |
| wyszukiwanie `jest` z rodzajem i kierunkiem (#217) | 405,1 ms (niestandardowy 405,1, ogólny 287,8) |

**#217**
- Trasa `search=jest&kind=company&direction=bullish` nie ma `q` ani `target`.
- Jej czas to przegląd całego `post_targets` po rodzaju i kierunku oraz półzłączenie `t.post_id IN (SELECT p.id FROM posts p WHERE strpos…)` (`PostRepository.java:474-476`). Plan tego półzłączenia zmienia się z parametrami: 405–604 ms w planie niestandardowym, ok. 290–310 ms w ogólnym (issue #217).
- Indeks na kluczu nic tej trasie nie daje, bo jej warunek `target` jest pusty.

**Wniosek co do #217:**
- Ta zmiana #217 nie rozwiązuje.
- Pogorszenie jest możliwe tylko przez dodatkowy pusty warunek w planie ogólnym; pokaże to sonda.
- #217 dalej wymaga przebudowy `SEARCH_TARGET_ROWS` (np. `EXISTS`/`JOIN` zamiast `IN`, najpierw posty z indeksu trigramów, indeks `(kind, direction, published_at)`) z `EXPLAIN (ANALYZE, BUFFERS)` i sondą przed i po.
- Wyjaśnienie półzłączeniem to wniosek z SQL i liczb, nie z `EXPLAIN`. Podagent nie uruchamiał planów.

### 5. Runbook i komentarze „co najmniej”

Miejsca do zmiany po wprowadzeniu `target`:
- `context/deployment/deploy-plan.md:3244` (S-58, krok 2 runbooka): „its „Inwestycyjne N” is at least the card's count … a larger number is expected, not a finding”. Po zmianie: równe liczbie karty.
- `szczur-radar-web/src/components/TargetCardContent.vue:5-10` (komentarz: „list may show more posts than the card counted”) i `:55` (Javadoc `listQuery`: „filter by target ("contains")”).
- `szczur-radar-web/e2e/target.spec.ts:178-179` (komentarz o „contains”).
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/TargetController.java:194`, `:228` (klucz jako „`q` listy”).
- `REPOSITORY_GUIDELINES.md`: opis `GET /api/posts` (parametry listy) i zdania o odnośnikach z karty z `q=<key>`. Teraz mówią „with `q=<key>`” dla odnośników z karty i z przeglądu dnia, więc trzeba je przepisać na `target`.
- `deploy-plan.md:2806`, `:2817` (S-57) opisują stan sprzed S-58. Według lekcji „Status zmiany w deploy-plan.md…” sekcja ma być prawdziwa po merge'u, więc te zdania zostają jako historia slice'u; najwyżej z dopiskiem.

W `szczur-radar-api/src/main` nie ma komentarza produkcyjnego z „co najmniej” ani „at least” o liczbach karty i listy (wg podagenta; grep po `co najmniej`, `at least as many`, `zawiera`).

## Code References

- `szczur-radar-api/src/main/java/pl/szczurradar/api/text/AnchorText.java:21,36-40` — reguła klucza (NFC, białe znaki, `Locale.ROOT`, wiodące `#`)
- `szczur-radar-api/src/main/java/pl/szczurradar/api/text/Whitespace.java:17-30,36-53` — zestaw §10 i normalizacja
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetTally.java:76-81` — klucz liczony w Javie dla katalogu, karty i przeglądu
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/TargetController.java:129-140` — normalizacja i limit klucza z żądania
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFacts.java:52-63` — `PROJECT`: jedno polecenie SQL zapisuje fakty i cele
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:272-279` — `MATCHING_TARGETS`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:169-179` — gałąź z warunkiem celu i `ScopeCounts(matching, matching)`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:474-476` — `SEARCH_TARGET_ROWS` (#217)
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:549-550` — `TARGET_STANCES` czyta `t.quote`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/PostController.java:108-112` — parametr `q` i jego walidacja
- `szczur-radar-api/src/main/resources/db/migration/V17__post_facts.sql:24-37` — `post_targets`, `quote_lower`, brak indeksów
- `szczur-radar-api/src/main/resources/db/migration/V18__post_search_text.sql:4-9,20-22` — `search_fold` niezależny od lokalizacji
- `szczur-radar-web/src/components/TargetCardContent.vue:56-64,124` — odnośniki karty z `q`
- `szczur-radar-web/src/views/OverviewView.vue:255-260` — odnośniki `DayTargetCard` z `q`
- `szczur-radar-web/src/feedFilter.ts:153-168` — `FILTER_KEYS`, `activeFilterKeys`, `panelFilterKeys`
- `szczur-radar-web/src/components/FilterChips.vue:22-36` — znacznik „Cel: …”
- `szczur-radar-web/dev/mock-api.js:616-619,769-771` — „zawiera” w mocku i JS-owa kopia klucza
- `context/deployment/deploy-plan.md:3244` — runbook S-58 „at least”
- `context/changes/target-exact-feed-filter/evidence/key-rule-sql/` — pomiar reguły w SQL

## Architecture Insights

- **Fakty jako SQL:**
  - `post_targets` powstaje wyłącznie w SQL (`PostFacts.PROJECT`, backfill V17).
  - Kolumna generowana jest zgodna z tym wzorcem (`quote_lower` w V17, `search_text` w V18).
  - Kolumna pisana przez Javę byłaby pierwszym wyjątkiem.
- **Reguła wspólna dla stron:**
  - Repozytorium ma już regułę SQL, która jest „jedną regułą” z kopią po drugiej stronie pilnowaną testem (`search_fold` i `rules.json` `searchFold`).
  - Klucz celu w SQL to ten sam wzorzec. Strażnikiem staje się IT porównujące funkcję SQL z `AnchorText.normalize` na korpusie (z wyjątkiem sigmy końcowej zapisanym jawnie albo z korpusem bez niej).
- **Jeden tekst na trasę:**
  - Repozytorium unika jednego tekstu SQL z przełącznikiem.
  - `target` jako opcjonalny warunek w `MATCHING_TARGETS` jest tym samym rodzajem warunku co `kind` i `direction` (`CAST(:x AS text) IS NULL OR …`), więc nie tworzy nowego tekstu.
  - Gdyby pomiar pokazał, że pusty warunek kosztuje w planie ogólnym, wzorzec repozytorium to osobny tekst wybierany w Javie.

## Historical Context (from prior changes)

- `context/archive/2026-12-07-target-catalog/plan-brief.md:30`, `:79` i `plan.md:81`: w S-57 właściciel zaakceptował, że link `?q=<klucz>` może pokazać więcej postów niż katalog. **Wspierane** jako decyzja S-57; #214 ją odwołuje.
- `context/archive/2026-12-10-target-card-stance-shares/plan-brief.md:80`: lista „może mieć więcej … ale też mniej (forma różniąca się NFC albo białymi znakami)”. **Wspierane** (`quote_lower LIKE` porównuje surowy cytat bez NFC i bez normalizacji białych znaków, `PostRepository.java:272-273`). Ten brief jest dokładniejszy niż runbook.
- `context/archive/2026-12-10-target-card-stance-shares/reviews/impl-review.md` F2: Fix A zastosowano (runbook mówi „at least”, `deploy-plan.md:3244`), a Fix B to ta zmiana (`follow-ups/review-fixes.md:5`, wg podagenta). Twierdzenie runbooka „co najmniej” jest **częściowo prawdziwe**. Wyjątki: cytat różniący się NFC lub białymi znakami, a w bazie `C` polskie wielkie litery.
- `context/archive/2026-12-12-daily-overview/plan.md:421` i `plan-brief.md:32`: S-59 świadomie użył tych samych odnośników `q=<klucz>&from=to=dzień` (wg podagenta). Komentarz po S-59 w #214 to potwierdza.

## Related Research

- `context/archive/2026-12-07-target-catalog/research.md` — opcje linku katalogu do listy (wg podagenta: `:56`, `:239-241`)
- `context/archive/2026-12-10-post-content-search/evidence/read-cost-search.md` — trasy wyszukiwania i #217 w S-56
- `context/archive/2026-12-12-post-list-sorting/evidence/read-cost-order.md` — ostatnie pełne liczby tras z warunkiem celu

## Open Questions

1. **Priorytet (właściciel).** FR-037, FR-038, FR-039 i FR-011a są `must-have` (`context/foundation/prd.md:134`, `:294-298`, wg podagenta). FR-037 każe „przejść do wpisów wybranego celu” przy celach grupowanych po znormalizowanym `anchor`, a dokładny klucz to spełnia. PRD nie mówi, że lista musi równać się liczbie karty, więc o priorytecie decyduje właściciel.
2. **Źródło klucza dla karty i katalogu.** Kolumna SQL (rekomendacja: równość z budowy) czy dalej Java (zgodność pilnowana testem z wyjątkiem sigmy)? Druga droga zostawia `TargetTally` bez zmian.
3. **Normalizacja `target` z żądania.** W Javie (`AnchorText.normalize`, jak karta) czy w SQL (`<funkcja>(:target)`)?
4. **Znacznik i pole SPA:**
   - nazwa znacznika `target` (np. „Cel: orlen”) przy możliwym współistnieniu z `q`;
   - czy `target` liczy się do „Filtry: N”;
   - co pokazuje pole „Spółka lub temat”;
   - czy stary adres `?q=<klucz>` z zakładek ma działać jak dotąd („zawiera”). Tak będzie, bo `q` zostaje.
5. **Kolejność z #217.** Możliwe układy:
   - (a) najpierw #214: kolumna, `target` i bazowy przebieg sondy; #217 na nim;
   - (b) najpierw #217;
   - (c) obie w jednej zmianie.
   Rekomendacja: (a). Każda zmiana ma własny przebieg sondy, a #214 jest funkcją `must-have`; #217 to miara planowania NFR, „nie twardy wymóg” (`prd.md:330`, wg podagenta).
6. **Lokalizacja bazy produkcyjnej.** Nie ustalono jej z repozytorium. Nie wpływa na rekomendację, bo `pg_unicode_fast` daje ten sam wynik w każdej z czterech baz. Wpływa za to na dzisiejsze `quote_lower` / `q` (tylko w bazie `C`). Otwarte pytanie 1 w `roadmap.md:456` dotyczy tego samego.
7. **Wersja Unicode.** Rozjazd JDK i Postgresa po przyszłej aktualizacji któregoś z nich. Kolumna `STORED` nie przelicza się sama. Może wymagać zdania w runbooku aktualizacji Postgresa albo testu zgodności w CI (IT z korpusem).
