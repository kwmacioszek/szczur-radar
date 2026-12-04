# Domyślnie tylko posty inwestycyjne z przełącznikiem zakresu (S-52) — plan implementacji

## Overview

Lista postów domyślnie pokazuje tylko posty inwestycyjne. Odpadają posty, których najnowsza ocena `ok` ma trafność `not_investment_related`, i posty odsiane przed modelem (`result_source = prefilter`). Przełącznik dwóch stanów „Inwestycyjne N | Wszystkie M” w nagłówku ekranu `/posts` przełącza cały widok. Obie liczby liczy dla bieżących filtrów jedno zapytanie natywne, a zakres żyje w adresie (`?scope=all`). Przełącznik jest komponentem wielokrotnego użytku, bo S-57, S-58 i S-59 postawią go na katalogu celów, karcie celu i przeglądzie dnia.

Źródła prawdy:
- `context/foundation/prd.md:111-116`: FR-007 z doprecyzowaniem v4 (Q-15).
- `context/foundation/ui-design.md`:
  - „Zakres postów” (:123-125) i „Przełącznik zakresu” (:440);
  - stany (:401), nazwy (:518);
  - kontrakt E2E dla `posts`, `posts-all`, `posts-filters` i `state-loading` (:576-589);
  - tabela „Istniejące testy, które zmiana łamie” (:598-610).
- Prototypy `ui-design/prototypes/screens/posts.html` i `posts-all.html` oraz arkusz `components.html#c-przelacznik`.
- Roadmapa S-52 (`context/foundation/roadmap.md:308-319`) i issue #184.

## Current State Analysis

- **API.**
  - `PostController.list` (`szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/PostController.java:87-99`) wywołuje `PostRepository.findAssessedPage` i zwraca `PostPage(items, page, size, total)` (:133).
  - Javadoc (:75-86) mówi „Without a condition the feed is every assessed post”. To jedyne miejsce tego zdania. Żaden test go nie przypina.
- **Repozytorium** (`posts/PostRepository.java:115-149`) ma dwie ścieżki:
  - Bez filtra: JPA `findPage` → `findByStageIn` (:93-98), czyli każdy post `assessed`, bez złączenia z ocenami. Tanie, bo idzie po indeksie `ix_posts_stage_published` (V3:125).
  - Z filtrem: natywne `findMatching` (:145-149). Fragment `MATCHING` (:137-143) robi `CROSS JOIN LATERAL` po najnowszej ocenie `ok` (`assessed_at DESC, id DESC`) i `EXISTS` po `jsonb_array_elements(latest.output -> 'targets')`. `countQuery` to ten sam fragment.
  - `findPage` służy tylko feedowi i `PostRepositoryIT:345-353`.
- **Gdzie siedzą oba warunki.** Trafność jest tylko w JSONB `assessments.output ->> 'relevance'` (enum `agents/assessor/contract/Relevance`), bez kolumny. Odsiew to kolumna `assessments.result_source` z `CHECK` `model`/`prefilter` (V3:142, :169).
  - Wynik odsiewu ma trafność `unclear` i puste cele (`agents/assessor/Prefilter.java:41-44`), więc ukrycie wymaga obu warunków.
  - Reguła `IrrelevantHasNoContentRule` wymaga od `not_investment_related` pustych celów. Dzisiejszy filtr (zawsze po celu) wyklucza więc oba rodzaje i przy filtrze obie liczby wyjdą równe. Różnica pojawi się przy szukaniu w treści (S-56).
- **Koszt.** Pomiar z przeglądu S-04 (`context/archive/2026-10-12-filter-by-assessment/reviews/impl-review.md`, F6), przy 100 tys. postów: strona z filtrem 44 ms, zliczanie 0,6–0,95 s. Dominuje LATERAL i JSONB dla każdego wiersza.
  - Roadmapa ma odłożoną pozycję „Wydajność filtra feedu…” (`roadmap.md:483`): zmierzyć po ok. 20 tys. postów, a gdy zwalnia, dodać projekcję `latest_ok_assessment_id` albo `post_targets`.
  - Odczytu produkcyjnej bazy w tej sesji nie było (odmowa dostępu), więc wolumen produkcji jest nieznany.
- **Kontrakt.**
  - `szczur-radar-web/src/contract/posts-page.json` pilnuje `PostsApiIT.aFeedPageMatchesTheSharedContract` (:273-290). Ma 3 posty: dwa inwestycyjne i jeden odsiany, bez `not_investment_related`. To samo ma `samplePostsPage` (`src/contract/samples.ts:333`).
  - `ContractRegistry.java:94` wiąże `GET /api/posts` z `posts-page.json` i `PostController$PostPage`.
  - `rules.json` ma `values.relevance` i `values.resultSource`, ale nie ma zbioru zakresu.
  - `SpaRulesTest` wymaga, żeby `values` równało się zbiorowi enumów osiągalnych z typów odpowiedzi, w obie strony. Enum samego parametru żądania nie może mieć wpisu w `values`.
  - `rules.test.ts` wymaga dla każdego zbioru `values` etykiety w `labels` albo wpisu w `NO_LABEL` oraz krotki w `UNION_TUPLES`.
- **Test scenariuszy PR env.** `PrEnvScenariosIT:272-274` czyta `/api/posts?size=100` i sprawdza `total = PREFILTERED + MODEL_OK`.
- **SPA.**
  - `FeedView.vue` czyta filtr i stronę z adresu (:57-59) i woła `fetchPosts(page, FEED_PAGE_SIZE, filter)` (`src/api/posts.ts:184-190`, typ `Page<PostItem>`, :114-119).
  - Pokazuje linię `role="status"` z tekstem „Ocenione posty: N”, „Pasujące do filtra: N” albo „Żaden post nie pasuje do filtra.” (:111-116, :281). Prototyp tej linii nie ma: zastępują ją liczby w przełączniku (`ui-design.md:602`).
  - `PageHeader` ma slot `tools` (`src/components/PageHeader.vue:16`), którego `FeedView` nie używa.
  - `applyFilter` buduje adres z samego filtra (`filterToQuery`, :203-210), więc gubiłby każdy inny klucz.
  - `PostRow` już pokazuje „nie inwestycyjny”, „bez celów” i „za mało treści” (:47-51, :74-76).
- **Atrapa.** `dev/mock-api.js:385-478` ma `FEED_TOTAL = 120` i 6 wariantów. Co szósty post (`n % 6 === 4`) to odsiew, czyli 20 postów. Postu `not_investment_related` nie ma.
  - Po zmianie bez nowych danych „Inwestycyjne” dałoby 100 postów, czyli 2 strony. Kontrakt E2E chce „Strona 1 z 3” dla `posts` i „Strona 1 z 4” dla `posts-all`, a prototyp pokazuje 128 i 165.
- **Testy, które dziś czytają liczby.**
  - E2E `e2e/feed.spec.ts`: „Ocenione posty: 120” (:29, :155, :168), „Pasujące do filtra: 20” (:48, :98), „Strona 2 z 3” (:112).
  - Wzorce F-06 `visual/targets.ts` (`view-posts`, :160-172), z pięcioma widokami `view-posts*` w czterech projektach.
  - Test jednostkowy `src/views/FeedView.test.ts` (teksty stanu w :269, :673-865).

## Desired End State

- **API.** `GET /api/posts?scope=investment|all` (domyślnie `investment`, nieznana wartość daje 400 `invalid_request`) zwraca `PostPage(items, page, size, total, scope, scopeCounts)`:
  - `scope` to zakres, który zastosowano.
  - `scopeCounts` ma postać `{investment, all}` i liczy oba zakresy dla tych samych filtrów.
  - `total` równa się liczbie z `scopeCounts` dla zastosowanego zakresu.
  - Post jest inwestycyjny, gdy jego najnowsza ocena `ok` nie pochodzi z odsiewu i nie ma trafności `not_investment_related`. `unclear` z modelu zostaje w zakresie „Inwestycyjne”, bo FR-007 ukrywa tylko te dwa rodzaje.
  - Strona i obie liczby to dwa zapytania natywne: strona z `LIMIT`/`OFFSET` oraz jedno zliczanie z `count(*)` i `count(*) FILTER (…)`.
  - Szczegół posta (`/api/posts/{id}`) i surowe dane bez zmian: post ukryty domyślnie otwiera się z linku.
- **Ekran `/posts`.**
  - W nagłówku stoi grupa „Zakres postów” z przyciskami „Inwestycyjne N” i „Wszystkie M” (`aria-pressed`).
  - „Wszystkie” daje `?scope=all` w adresie. Lista obejmuje wtedy posty nieinwestycyjne i odsiane, a liczby zostają.
  - Przeładowanie i otwarcie lub zamknięcie posta zachowują zakres. Zmiana zakresu wraca na stronę 1 i zostawia filtry.
  - Zakres nie jest filtrem: nie liczy się do „Filtry: N”, nie ma znacznika, a „Wyczyść filtry” go nie zmienia.
- **Stany przełącznika.**
  - W trakcie wczytywania wyniku nowego filtra (i przy pierwszym wczytaniu) przełącznik jest wyłączony i bez liczb.
  - Przy zmianie samego zakresu liczby zostają, bo nie zależą od zakresu.
  - Gdy brak filtra, „Inwestycyjne” ma 0, a „Wszystkie” ma posty, lista mówi „Brak postów inwestycyjnych” i daje przycisk „Pokaż wszystkie”.
- **Komponent i atrapa.** `ScopeSwitch` stoi w katalogu z wszystkimi stanami. Atrapa odpowiada jak API, na danych 128 / 165.
- **Koszt.** Jest zmierzony na danych syntetycznych (20 tys. i 100 tys. postów), z wynikiem w `evidence/feed-scope-cost.md`. Runbook w `deploy-plan.md` (sekcja S-52) mówi właścicielowi, jak powtórzyć `EXPLAIN` na produkcji po merge'u.

Weryfikacja: kryteria faz niżej. CI (`verify`, `web-e2e` z krokiem wizualnym, `mutation`) jest zielone, agent sprawdza PR env przez `playwright-cli`, a właściciel akceptuje zrzuty obok prototypów.

### Key Discoveries:

- Pusta ścieżka feedu jest dziś tania tylko dlatego, że omija LATERAL (`PostRepository.java:123-126`). Zakres „Inwestycyjne” jako domyślny wymaga oceny przy każdym żądaniu, więc dzisiejszy podział na dwie ścieżki traci sens: jedna ścieżka natywna dla obu przypadków.
- `EXISTS` po celach w `MATCHING` (:139) odrzuca posty bez celów. Przy braku filtra warunek celu nie może więc obowiązywać, bo zakres „Wszystkie” bez filtra musi zawierać posty odsiane.
- `SpaRulesTest` wyprowadza `values` z typów odpowiedzi. Zakres wraca w odpowiedzi (`PostPage.scope`), żeby `postScope` był osiągalny, a odpowiedź mówiła, czego dotyczy `total`.
- `config/ContractValueBinding.java` wiąże enumy z wartościami kontraktu jako parametry żądań, a nieznana wartość daje 400. `PostScope` korzysta z niego jak `TargetKind` i `Direction`.
- Pomiar wymaga Dockera. Profil `measurement` jest opisany jako „no Spring, no Docker” (`pom.xml:219-226`). Klasa pomiaru może sama uruchomić Testcontainers Postgres 18 i Flyway bez Springa, ale opis profilu i `measurement/README.md` trzeba poprawić.

## What We're NOT Doing

- Bez migracji, kolumny trafności, projekcji `latest_ok_assessment_id` i indeksu (decyzja właściciela). Projekcja zostaje odłożoną pozycją roadmapy, a liczby z pomiaru idą do jej uzasadnienia.
- Bez przełącznika na katalogu celów, karcie celu i przeglądzie dnia (S-57, S-58, S-59). Tu powstaje tylko komponent i jego użycie na `/posts`.
- Bez zapamiętywania zakresu poza adresem („Propozycje poza PRD”, `ui-design.md:766`).
- Bez szukania w treści (S-56), dat (S-55), sortowania (S-54) i poprzedniego/następnego posta (S-53).
- Bez zmiany szczegółu posta, `/raw`, listy nieudanych postów i liczników panelu admina.
- Bez przycisku „Pokaż wszystkie” w pustym stanie filtra („Brak postów dla tych filtrów”). Filtr dziś zawsze wymaga celu, więc zakres nie zmienia jego wyniku.
- Bez zmiany oceny i pipeline'u: ukryte posty zostają w bazie i w RAW (FR-007).

## Implementation Approach

1. Najpierw API z kontraktem, atrapą i pomiarem w jednej fazie, bo plik kontraktu, `samples.ts`, typ TS i atrapa muszą zmienić się razem, inaczej `shapes.test.ts` i `mockApi.test.ts` są czerwone. Ta faza poprawia też liczby w istniejących testach SPA. Domyślny zakres zmienia wynik listy, zanim ekran dostanie przełącznik.
2. Potem sam komponent w katalogu, ze stanami F-06.
3. Na końcu ekran z adresem, pustym stanem, E2E i wzorcami.

Pomiar idzie w fazie 1, żeby zły kształt zapytania wyszedł przed budową UI.

## Critical Implementation Details

- **Kolejność warunków zapytania.** Warunek celu obowiązuje tylko przy niepustym filtrze, a warunek zakresu tylko przy `scope = investment`. Zliczanie liczy oba zakresy z jednego zbioru wierszy: `count(*)` dla „Wszystkie” i `count(*) FILTER (WHERE <warunek inwestycyjny>)` dla „Inwestycyjne”. Warunek inwestycyjny to jedna stała SQL w `PostRepository`, użyta w `WHERE` strony i w `FILTER` zliczania, żeby reguła nie miała dwóch kopii. Trafność porównuj przez `IS DISTINCT FROM`, a nie `<>`, bo `output` może być `NULL`.
- **Zakres w adresie.** Każde miejsce, które buduje adres listy, musi zachować `scope`:
  - `applyFilter`, czyszczenie filtra, znaczniki, stronicowanie;
  - odnośnik wiersza do posta, zamknięcie panelu posta, przekierowanie `/` → `/posts`.
  Dziś `applyFilter` składa adres z samego `filterToQuery` (`FeedView.vue:203-210`), więc zgubiłby zakres.
- **Liczby w przełączniku.** Liczby pochodzą z ostatniego pokazanego wyniku dla tego samego filtra. Zmiana zakresu ich nie chowa (kontrakt E2E `posts-all`: „liczby w przełączniku zostają”), a zmiana filtra i pierwsze wczytanie chowają je i wyłączają przełącznik (`state-loading`).

## Faza 1: API, kontrakt i koszt zapytania

### Overview

`GET /api/posts` przyjmuje zakres i zwraca obie liczby z jednego zapytania zliczającego. Kontrakt, typy SPA, rejestr reguł i atrapa zmieniają się razem. Istniejące testy SPA dostają nowe liczby. Koszt zapytań jest zmierzony.

### Changes Required:

#### 1. Zakres i liczby w modelu odpowiedzi

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostScope.java` (nowy), `posts/ScopeCounts.java` (nowy), `posts/api/PostController.java`

**Intent**: Zamknięty zbiór zakresów i para liczb, których użyją też katalog, karta celu i przegląd dnia (S-57–S-59). Lista przyjmuje zakres i zwraca go razem z liczbami.

**Contract**:
- `enum PostScope { INVESTMENT, ALL }` z wartościami kontraktu `investment` i `all`, wiązany przez `ContractValueBinding` jak `TargetKind`.
- `record ScopeCounts(long investment, long all)`.
- `PostController.list` dostaje `@RequestParam(defaultValue = "investment") PostScope scope`. Nieznana wartość daje 400 `invalid_request`.
- `record PostPage(List<PostItem> items, int page, int size, long total, PostScope scope, ScopeCounts scopeCounts)`. `total` równa się `scopeCounts` dla `scope`.
- Javadoc listy opisuje zakres: domyślnie bez `not_investment_related` i odsiewu, `total` dla zastosowanego zakresu, `scopeCounts` dla obu. Zdanie „Without a condition the feed is every assessed post” znika.

#### 2. Jedno zapytanie strony i jedno zliczanie

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java`

**Intent**: Lista i obie liczby przechodzą przez LATERAL po najnowszej ocenie `ok` także bez filtra. Obie liczby liczy jedno zapytanie, więc koszt to jeden przebieg zliczania, a nie dwa.

**Contract**:
- `findAssessedPage(PostFilter filter, PostScope scope, int page, int size)` zwraca stronę postów i `ScopeCounts`. Kształt wyniku (np. rekord `FeedPage(List<Post> posts, ScopeCounts counts)`) dobiera implementujący.
- Strona to zapytanie natywne `SELECT p.* … ORDER BY p.published_at DESC, p.id DESC LIMIT :size OFFSET :offset`, zwracające `List<Post>` bez własnego zliczania Springa.
- Zliczanie to jedno zapytanie natywne `SELECT count(*), count(*) FILTER (WHERE <inwestycyjny>)` po tym samym `FROM … WHERE`, bez warunku zakresu.
- Wspólny fragment: LATERAL wybiera `a.output` i `a.result_source` najnowszej oceny `ok` (reguła jak dziś, `assessed_at DESC, id DESC`). `WHERE p.stage = 'assessed'`, a warunek celu `EXISTS (…)` obowiązuje tylko przy niepustym filtrze. Wzorzec rzutowania parametrów `NULL` (`CAST(:x AS text) IS NULL`) jak dziś.
- Warunek inwestycyjny jest jedną stałą: `latest.result_source <> 'prefilter' AND (latest.output ->> 'relevance') IS DISTINCT FROM 'not_investment_related'`. Wartości biorą się z `Provenance.Source.PREFILTER` i `Relevance.NOT_INVESTMENT_RELATED`, a nie z literałów, jeśli stała składa się w Javie.
- `findPage(Collection<PostStage>, …)` i `findByStageIn` znikają, jeśli nic poza feedem ich nie używa (dziś tylko `PostRepositoryIT:352`). `findMatching` zastępują nowe zapytania. Javadoc `findAssessedPage` opisuje zakres i to, że post bez oceny `ok` nie trafia do listy w żadnym zakresie, jak dziś przy filtrze.
- Stałe SQL strony i zliczania są widoczne dla pakietu `measurement`, który mierzy dokładnie te zapytania, a nie kopie.

#### 3. Testy API

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/posts/PostSeeds.java`, `posts/api/PostsApiIT.java`, `posts/PostRepositoryIT.java`, `scenario/PrEnvScenariosIT.java`

**Intent**: Testy przypinają nowe domyślne zachowanie, oba zakresy i liczby, a scenariusz PR env czyta oba zakresy na prawdziwej ścieżce przebiegu.

**Contract**:
- `PostSeeds` (przegląd planu, F1):
  - Dziś `ok` zapisuje `ContractFixtures.validOutput()`, czyli wynik inwestycyjny z celami, z `Provenance.prefilter(…)`. W produkcji takie połączenie nie występuje, a przy domyślnym zakresie te posty znikałyby z testów listy i filtrów (`PostsApiIT` woła `seeds.ok` 30 razy).
  - `ok` przechodzi na pochodzenie od modelu (jak `okByModel`). Nowe `prefiltered(postId, assessedAt)` zapisuje `Prefilter.noContentOutput()` z `Provenance.prefilter(…)`.
  - Testy, które dotyczą odsiewu, używają `prefiltered`: asercja `resultSource == "prefilter"` (`PostsApiIT:129`), post bez treści w `assertFeed` (:578) i link w teście pliku kontraktu (:273-293).
  - Implementujący przegląda pozostałych użytkowników `PostSeeds` (`OrphanedRunIT`, `RunRecorderIT`, `PipelineRunControllerIT`) pod kątem `result_source`.
  - Oczekiwane liczby istniejących testów listy i filtrów zostają, bo ich posty są teraz inwestycyjne. Testy nie przechodzą na `scope=all`, żeby dalej sprawdzać ścieżkę domyślną.
- `PostsApiIT`:
  - **Bez parametru zakresu.** Post z oceną `model` i `not_investment_related` oraz post odsiany nie są na liście, a `scope = "investment"`. `total` i `scopeCounts.investment` liczą resztę, a `scopeCounts.all` liczy wszystkie.
  - **`scope=all`.** Lista zawiera oba rodzaje w porządku od najnowszych, a `total` równa się `scopeCounts.all`.
  - **`unclear` z modelu.** Jest w zakresie „Inwestycyjne”.
  - **Nowsza ocena, która nie jest `ok`.** Post, którego najnowsza ocena `ok` jest inwestycyjna, a późniejsza próba ma inny status, ocenia się po najnowszej ocenie `ok`.
  - **Filtry.** `q`, `kind` i `direction` dają obie liczby po filtrze. Z dzisiejszymi filtrami są równe, a test to przypina z komentarzem o S-56.
  - **Strona za końcem.** Daje `items: []` i prawdziwe liczby.
  - **Zła wartość.** `scope=zzz` daje 400 `invalid_request`.
  - **Istniejące testy.** Te z `total` (:110-160, :544-580, `assertFeed` :807) dostają oczekiwania po nowym domyślnym zakresie. Zmieniają się tylko tam, gdzie test zasila post odsiany przez `prefiltered`, bo pozostałe ziarna `ok` są już inwestycyjne.
  - **Plik kontraktu.** `aFeedPageMatchesTheSharedContract` (:273) zasila dodatkowo post `not_investment_related` i czyta `scope=all`, więc `posts-page.json` pokazuje wszystkie trzy rodzaje trafności i oba źródła wyniku.
- `PostRepositoryIT`: test stronicowania i zliczania (:345) przechodzi na `findAssessedPage` z obiema liczbami.
- `PrEnvScenariosIT`:
  - Odczyt `/api/posts?size=100` (:272-274) sprawdza `scope = investment`, `total` bez postów odsianych i nieinwestycyjnych ze stałych scenariusza oraz `scopeCounts.all = PREFILTERED + MODEL_OK`.
  - Drugi odczyt z `scope=all` zawiera post odsiany.
  - Liczbę postów `not_investment_related` w nagraniach scenariusza wylicza implementujący z plików nagrań i trzyma w stałej z komentarzem, jak `PREFILTERED`. Przegląd planu (F3) znalazł 7: `wykop-entry-5`, `wykop-entry-16` i 5 postów z Reddita. Implementujący potwierdza tę liczbę z nagrań.
  - Szukanie posta z r/inwestowanie (:276-280) czyta `scope=all` albo wybiera post inwestycyjny, żeby nie zależało od tego, czy post jest ukryty.
  - Drugi scenariusz (Reddit `failed`, :359-360) sprawdza `scopeCounts.all = WYKOP_FETCHED`, a `total` bez odsianych i nieinwestycyjnych postów Wykopu (wpisy 1, 4 i 8 to odsiew).

#### 4. Kontrakt, typy i rejestr reguł

**File**: `szczur-radar-web/src/contract/posts-page.json`, `src/contract/samples.ts`, `src/api/posts.ts`, `src/contract/rules.json`, `src/labels.ts`, `src/contract/rules.test.ts`, `szczur-radar-api/src/test/java/pl/szczurradar/api/contract/SpaRulesTest.java`

**Intent**: Nowe pola odpowiedzi i nowy zbiór wartości przechodzą przez każdy strażnik kontraktu w tym samym commicie (zasady `REPOSITORY_GUIDELINES.md`, „Coding Style & Testing”).

**Contract**:
- `posts-page.json` to plik zapisany z IT, z `scope` i `scopeCounts`. `samplePostsPage` jest jego typowanym odpowiednikiem.
- TS:
  - `type PostScope = 'investment' | 'all'` z krotką `POST_SCOPES` (`Exhaustive`);
  - `interface ScopeCounts { investment: number; all: number }`;
  - `interface PostPage extends Page<PostItem> { scope: PostScope; scopeCounts: ScopeCounts }`, bez pól opcjonalnych (`responseTypes.test.ts`).
- `fetchPosts(page, size, filter, scope)` wysyła zawsze jawne `scope` i zwraca `PostPage`.
- `rules.json`: `values.postScope = ["investment", "all"]` w kolejności enuma. `SpaRulesTest` mapuje `postScope` na `PostScope`.
- `labels.ts`: `postScope: { investment: 'Inwestycyjne', all: 'Wszystkie' }`, czyli etykiety przełącznika (`ui-design.md:518`). W `rules.test.ts` dochodzi wpis krotki do `UNION_TUPLES`.
- `ContractRegistry` się nie zmienia, bo trasa i plik zostają, a nowe składniki rekordu sięgają `PostScope` i `ScopeCounts` same. `ContractVariantsTest` też nie, bo nowe składniki nie są `@Nullable` ani listami. Implementujący potwierdza obie rzeczy zielonym `verify`.

#### 5. Atrapa i jej strażnik

**File**: `szczur-radar-web/dev/mock-api.js`, `src/contract/mockApi.test.ts`

**Intent**: Atrapa odpowiada jak API na danych, które dają liczby prototypu, więc E2E i zrzuty pokazują ekran jak `posts` i `posts-all`.

**Contract**:
- **Dane.**
  - `FEED_TOTAL = 165`, w tym 128 inwestycyjnych i 37 ukrytych. To 27 odsianych (`n % 6 === 4`) i 10 postów `not_investment_related`, z nowym tekstem typu „Dzień dobry, kawa i wykresy na dziś…” jak w prototypie, bez celów i twierdzeń.
  - Propozycja reguły: `n % 16 === 7`, która w 0–164 daje dokładnie 10 postów i nie trafia w `n % 6 === 4`.
  - Pierwsza strona zakresu „Wszystkie” zawiera post odsiany i nieinwestycyjny.
- **Zachowanie.**
  - `scope` jak w API: brak oznacza `investment`, nieznana wartość daje 400 `invalid_request`.
  - Odpowiedź ma `scope` i `scopeCounts`; `total` liczy zakres. Liczby są po filtrze, a w trybie `empty` oba zera.
- **Szczegół posta** działa dla `n` od 0 do 164.
- **Nagłówek atrapy** opisuje zakres i nowe liczby (165 postów, 128 inwestycyjnych, reguła ukrytych).
- **`mockApi.test.ts`.**
  - Klucze odpowiedzi zgadzają się z plikiem kontraktu (już przez `ROUTES`).
  - Tabela zachowań dostaje wiersze: domyślny zakres, `scope=all`, `scope=zzz` → 400, liczby obu zakresów bez filtra (128 / 165) i z filtrem.

#### 6. Liczby w istniejących testach SPA

**File**: `szczur-radar-web/src/views/FeedView.test.ts`, `szczur-radar-web/e2e/feed.spec.ts`, `e2e/shell.spec.ts`, `e2e/post.spec.ts`, `szczur-radar-web/visual/targets.ts`, wzorce `visual/__screenshots__/*/view-posts*.png`

**Intent**: Faza zostaje zielona po zmianie domyślnego zakresu i danych atrapy. Ekran zmienia się dopiero w fazie 3.

**Contract**:
- Oczekiwane liczby przechodzą na nowe dane:
  - „Ocenione posty: 120” → 128;
  - „Pasujące do filtra: 20” → liczba postów Orlen wzrostowo w zakresie „Inwestycyjne” nowych danych;
  - stronicowanie „Strona 2 z 3” zostaje (128 postów = 3 strony).
- Miejsca znalezione przez przegląd planu (F4) na podstawie symulacji atrapy w zakresie „Inwestycyjne”. Implementujący potwierdza liczby na atrapie.
  - `ORLEN_BULLISH_POSTS` 20 → 24 (`e2e/feed.spec.ts:10`, `visual/targets.ts:41`).
  - „Ocenione posty: 120” także w `e2e/shell.spec.ts:125`.
  - Podział stron na dni w `feed.spec.ts:105-121`: 28/22 → 10/40. Godziny 00:11 i 23:54 zostają.
  - `e2e/post.spec.ts`:
    - pierwszy wiersz pierwszej strony wzrostowych to post 104, a nie 101 (komentarz :14, adres :59);
    - test 375 px na `/posts?page=1` oczekuje „uzytkownik50”, a dostaje post 65.
  - `view-posts` (`clipToRow: 6`) zakłada, że w pierwszych 6 wierszach jest każdy wariant. Wariant odsiewu wypada z zakresu „Inwestycyjne”, więc to założenie przechodzi na `view-posts-all` (faza 3), a komentarz `view-posts` mówi o wariantach inwestycyjnych.
- `FeedView.test.ts` dostaje odpowiedzi z `scope` i `scopeCounts`, a jego odpowiedź fikcyjna `fetchPosts` przyjmuje nowy argument.
- Wzorce `view-posts`, `view-posts-filters` i `view-posts-empty` są generowane na nowo tylko wtedy, gdy różnią się pikselami, czyli inną liczbą w tekście albo innymi wierszami (`npm run visual:update`).

#### 7. Pomiar kosztu

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/FeedScopeCostProbe.java` (nowy), `measurement/README.md`, opis profilu `measurement` w `szczur-radar-api/pom.xml`, `context/changes/investment-posts-by-default/evidence/feed-scope-cost.md` (nowy)

**Intent**: Liczby kosztu dwóch liczb przed merge'em, na zapytaniach z repozytorium, a nie na kopiach (decyzja właściciela: pomiar syntetyczny plus jego `EXPLAIN` na produkcji).

**Contract**:
- **Uruchomienie.**
  - Klasa z tagiem `measurement`, bez Springa. Sama uruchamia Testcontainers Postgres 18 i migracje Flyway.
  - Wiersze syntetyczne (np. `generate_series`) w proporcjach zbliżonych do produkcji: około 10 % odsianych, około 10 % `not_investment_related`, reszta z 1–5 celami. Proporcje implementujący zapisuje w wyniku. Do tego część postów z wcześniejszą oceną nie-`ok`, żeby LATERAL miał co omijać.
  - Po `ANALYZE` wykonuje `EXPLAIN (ANALYZE, BUFFERS)` przy 20 tys. i 100 tys. postów.
- **Mierzone zapytania.**
  - Dzisiejsza ścieżka domyślna: strona i zliczanie `stage = 'assessed'`, dla porównania.
  - Nowa strona i nowe zliczanie bez filtra, w obu zakresach.
  - Strona i zliczanie z rzadkim filtrem (`q`) i z filtrem bez trafień.
- **Wynik.** Plik `evidence/feed-scope-cost.md` z czasem wykonania, planem w skrócie (rodzaj skanu, pętle LATERAL), proporcjami, wersją Postgresa i SHA commita.
- **Opis profilu.** `pom.xml` i `measurement/README.md` mówią, że profil `measurement` może potrzebować Dockera dla tej klasy.
- Polecenie: `( cd szczur-radar-api && ./mvnw -Pmeasurement test -Dtest=FeedScopeCostProbe )`.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi w całości, w tym `PostsApiIT`, `PostRepositoryIT`, `PrEnvScenariosIT`, `SpaRulesTest`, `ContractRoutesIT` i `ContractVariantsTest`: `cd szczur-radar-api && ./mvnw -B verify`
- Testy mutacyjne rdzenia przechodzą bez nowych wpisów w `AcceptedMutants`: `cd szczur-radar-api && ./mvnw -B -Pmutation test`
- Testy jednostkowe SPA przechodzą, w tym `shapes.test.ts`, `rules.test.ts`, `mockApi.test.ts` i `responseTypes.test.ts`: `cd szczur-radar-web && npm test`
- Typy i build przechodzą: `cd szczur-radar-web && npm run build`
- Testy E2E przechodzą na nowych danych atrapy: `cd szczur-radar-web && npm run e2e`
- Testy wizualne i axe przechodzą bez osieroconych i brakujących wzorców: `cd szczur-radar-web && npm run visual:docker`
- Pomiar kosztu jest zapisany w `evidence/feed-scope-cost.md` z liczbami dla 20 tys. i 100 tys. postów: `( cd szczur-radar-api && ./mvnw -Pmeasurement test -Dtest=FeedScopeCostProbe ) && test -s context/changes/investment-posts-by-default/evidence/feed-scope-cost.md`
- Nowy test domyślnego zakresu jest czerwony na swoim złamaniu, czyli przy usuniętym warunku inwestycyjnym ze stałej. Złamanie i jego czerwony wynik są w `evidence/breaks.md`.

#### Manual Verification:

- Gdy pomiar pokaże, że domyślne żądanie (strona i zliczanie) przy 20 tys. postów trwa ponad 300 ms, właściciel decyduje na podstawie `evidence/feed-scope-cost.md`, czy S-52 zostaje bez projekcji. Poniżej progu ten wiersz agent oznacza jako niewymagający decyzji, z liczbą z pomiaru.

**Implementation Note**: Po zielonych kryteriach automatycznych zatrzymaj się na wierszu progu kosztu, zanim zaczniesz fazę 2.

---

## Faza 2: Komponent przełącznika zakresu

### Overview

`ScopeSwitch` to wspólny komponent: grupa dwóch przycisków ze stanem i liczbami, bez wiedzy o ekranie. Stoi w katalogu we wszystkich stanach z arkusza.

### Changes Required:

#### 1. Komponent

**File**: `szczur-radar-web/src/components/ScopeSwitch.vue` (nowy), `src/components/ScopeSwitch.test.ts` (nowy)

**Intent**: Jedna kontrolka zakresu dla `/posts` teraz i dla katalogu, karty celu i przeglądu w S-57–S-59 (`ui-design.md:440`, arkusz `components.html#c-przelacznik`).

**Contract**:
- **Propsy.**
  - `modelValue: PostScope`.
  - `counts: ScopeCounts | null`: `null` znaczy brak liczb.
  - `label: string`: nazwa grupy, domyślnie „Zakres postów”; karta celu poda „Zakres postów o celu”.
  - `disabled?: boolean`.
- **Zdarzenie.** `update:modelValue` tylko przy wyborze innej opcji.
- **Znaczniki.**
  - `role="group"` z `aria-label`, opcje to `button type="button"` z `aria-pressed`.
  - Nazwa opcji to etykieta z `labels.postScope` i liczba, np. „Inwestycyjne 128”.
  - Liczba w osobnym elemencie, z cyframi tabelarycznymi jak `.scope-n` w prototypie.
  - Bez liczb (`counts === null`) nazwa to sama etykieta.
- **Stany według `ui-design.md:401`:**
  - domyślny, wskazany, fokus;
  - wyłączony (oba przyciski `disabled`, bez liczb);
  - pusty (liczby 0, przycisk działa);
  - ładowanie, czyli wyłączony bez liczb.
  - Wybrana opcja ma tło `--selected`, obwódkę akcentu i grubszy tekst. Wymiary `--control-height-sm` i `--radius-full`, odstępy ze skali (`--space-0` we wnętrzu).
- **Plik na liście `CLEANED`** w `src/styleContract.test.ts`: bez literałów kolorów i wartości poza skalą.
- **Testy jednostkowe:**
  - nazwy i `aria-pressed` obu opcji;
  - klik drugiej opcji emituje zakres, a klik wybranej nic nie emituje;
  - `counts: null` i `disabled` dają przyciski wyłączone bez liczb;
  - liczby 0 są pokazane;
  - `label` nazywa grupę.

#### 2. Katalog i stany F-06

**File**: `szczur-radar-web/src/views/KitchenSinkView.vue`, `szczur-radar-web/visual/targets.ts`, wzorce `visual/__screenshots__/*/kitchen-sink-przelacznik-zakresu.png` i `state-przelacznik-*.png`

**Intent**: Każdy stan komponentu jest widoczny i strzeżony zrzutem. Nowa sekcja katalogu dostaje wzorzec sama, a stany hover i fokus dostają wpisy `STATES`.

**Contract**:
- Sekcja `<h2>` „Przełącznik zakresu” z wariantami arkusza:
  - domyślny „Inwestycyjne”;
  - wybrane „Wszystkie”;
  - ładowanie (wyłączony, bez liczb);
  - liczby 0;
  - inna nazwa grupy („Zakres postów o celu”).
  Każdy wariant ma własną nazwę grupy, żeby lokatory były jednoznaczne (wzór z arkusza).
- `STATES`:
  - `state-przelacznik-hover`: hover niewybranej opcji;
  - `state-przelacznik-focus`: fokus niewybranej opcji;
  oba w regionie „Przełącznik zakresu”, z nazwą `risk` jak w istniejących wpisach.
- Sekcje katalogu za nową przesuwają się. Implementujący odświeża zmienione wzorce `kitchen-sink-*` przez `npm run visual:update` i wymienia je w opisie PR.

### Success Criteria:

#### Automated Verification:

- Testy jednostkowe przechodzą, w tym `ScopeSwitch.test.ts` i `styleContract.test.ts` z `ScopeSwitch.vue` na liście `CLEANED`: `cd szczur-radar-web && npm test`
- Typy i build przechodzą: `cd szczur-radar-web && npm run build`
- Testy wizualne i axe przechodzą z nową sekcją katalogu i dwoma stanami: `cd szczur-radar-web && npm run visual:docker`
- `design-check app` przechodzi: `node tools/design-check/design-check.mjs app`

---

## Faza 3: Zakres na ekranie postów

### Overview

`/posts` dostaje przełącznik w nagłówku. Zakres żyje w adresie, lista i liczby się przełączają, a pusty zakres „Inwestycyjne” ma swój stan. E2E i wzorce F-06 obejmują `posts` i `posts-all`.

### Changes Required:

#### 1. Zakres w adresie

**File**: `szczur-radar-web/src/feedFilter.ts`, `src/feedFilter.test.ts`

**Intent**: Zakres czyta się i zapisuje jak filtr, ale nim nie jest: nie należy do `PostFilter`, `FILTER_KEYS`, `isFilterActive` ani znaczników (decyzja właściciela).

**Contract**:
- `scopeFromQuery(query): PostScope`: `all` tylko dla `scope=all`; brak, `investment` i nieznana wartość dają `investment`.
- `scopeToQuery(scope): Record<string, string>`: `{ scope: 'all' }` albo `{}`, czyli adres bez klucza dla wartości domyślnej, jak filtr bez pustych kluczy.
- Testy: odczyt, zapis, zapis i odczyt w obie strony, nieznana wartość. Istniejące testy filtra bez zmian, bo zakres nie wchodzi do `isFilterActive` ani `activeFilterKeys`.

#### 2. Ekran postów

**File**: `szczur-radar-web/src/views/FeedView.vue`, `src/views/FeedView.test.ts`

**Intent**: Przełącznik zmienia cały widok, zgodnie z prototypami `posts` i `posts-all` oraz kontraktem E2E.

**Contract**:
- `ScopeSwitch` w slocie `tools` nagłówka (`PageHeader`).
  - `modelValue` to zakres z adresu.
  - `counts` to `scopeCounts` ostatniego pokazanego wyniku dla bieżącego filtra, albo `null` przy pierwszym wczytaniu, wczytywaniu nowego filtra i błędzie bez wyniku.
  - `disabled`, gdy `counts === null`.
- **Zmiana zakresu** wstawia do historii adres z tym samym filtrem, bez `page`, z nowym `scope`. Wczytanie to rodzaj „fresh”, a stare odpowiedzi odpadają jak dziś (`latestLoad`). Po wczytaniu fokus idzie na nagłówek („Po zmianie widoku fokus przechodzi na tytuł”, `ui-design.md:480`).
- **Watcher adresu** (przegląd planu, F2). `watch([page, filter])` (`FeedView.vue:244-252`) kończy się `return`, gdy zmienił się inny klucz adresu, więc sam `?scope=all` nie wywołałby wczytania. Zakres wchodzi do źródeł watchera jako trzeci przypadek obok strony i filtra. Zmiana samego zakresu to wczytanie od nowa, liczby zostają, a fokus idzie na nagłówek. Wstecz i dalej w historii przełączają zakres tak samo.
- **Adresy listy zachowują `scope`** (patrz „Critical Implementation Details”): `applyFilter`, `clearFilter`, `removeFilterKey`, `clearFromChips`, `clearFromEmptyResult`, `goTo`, odnośnik wiersza i powrót z panelu posta. Implementujący sprawdza też `PostPanel.vue` i `src/router/`: przekierowanie `/` i zamknięcie panelu przenoszą całe zapytanie.
- **Linia `role="status"`** zostaje dla czytnika, ale wizualnie ukryta, bo jej rolę na ekranie przejmują liczby przełącznika (WCAG 4.1.3). Tekst:
  - „Posty inwestycyjne: N” albo „Wszystkie posty: N” bez filtra;
  - „Pasujące do filtra: N” z filtrem;
  - „Żaden post nie pasuje do filtra.” przy zerze z filtrem.
- **Pusty zakres.** Gdy brak filtra, `scope = investment`, `scopeCounts.investment = 0` i `scopeCounts.all > 0`, widok pokazuje `EmptyState`:
  - nagłówek 2 „Brak postów inwestycyjnych”;
  - zdanie „Pozostałe posty są w zakresie „Wszystkie”.”;
  - przycisk „Pokaż wszystkie”, który ustawia zakres `all`.
  Gdy oba zera, zostaje „Brak ocenionych postów”.
- **Pusty stan filtra** („Brak postów dla tych filtrów”) i błąd bez zmian, a filtry i zakres zostają przy „Spróbuj ponownie”.
- **`FeedView.test.ts`:**
  - zakres z adresu trafia do `fetchPosts`;
  - klik opcji zmienia adres, zeruje stronę i zostawia filtr;
  - zmiana samego `scope` w adresie (także wstecz w historii) wczytuje listę ponownie;
  - liczby zostają przy zmianie zakresu, a znikają przy zmianie filtra;
  - przełącznik wyłączony w trakcie pierwszego wczytania;
  - filtr, znacznik i stronicowanie zachowują `scope`;
  - pusty zakres z „Pokaż wszystkie”;
  - teksty linii statusu.

#### 3. Testy E2E

**File**: `szczur-radar-web/e2e/feed.spec.ts` (albo nowy `e2e/scope.spec.ts`), `e2e/post.spec.ts`

**Intent**: Każdy przepływ zakresu z kontraktu E2E (`ui-design.md:576-589`) ma test nazwany od ryzyka, z lokatorami po roli i nazwie w `main`.

**Contract**:
- **Nowe testy:**
  - wejście na `/posts`: grupa „Zakres postów”, „Inwestycyjne 128” z `aria-pressed="true"`, „Wszystkie 165”, „Strona 1 z 3”, brak wierszy z „nie inwestycyjny” i „za mało treści”;
  - klik „Wszystkie”: adres ma `scope=all`, „Strona 1 z 4”, wiersze z „nie inwestycyjny” i „za mało treści” są widoczne, liczby zostają;
  - wejście z `?scope=all` i przeładowanie: zakres zostaje (`posts-all`);
  - klik „Inwestycyjne” z `posts-all`: oba rodzaje wierszy znikają, zakres w adresie się zmienia, liczby zostają;
  - filtr przy „Wszystkie”: filtr w adresie razem z `scope=all`, liczby w przełączniku zawężone; „Wyczyść filtry” zostawia `scope=all`, a „Filtry” nie pokazuje licznika zakresu;
  - „Starsze” przy „Wszystkie”: `page=1` i `scope=all` w adresie;
  - ładowanie (`MODE: loading`): przełącznik wyłączony, bez liczb (`state-loading`).
- **Zmienione testy:**
  - asercje na „Ocenione posty: N” i „Pasujące do filtra: N” przechodzą na nazwy przycisków przełącznika (`ui-design.md:602`; linia statusu zostaje tylko dla czytnika);
  - w `post.spec.ts` otwarcie i zamknięcie posta przy `scope=all` wraca na listę z tym samym zakresem i stroną.
- **Pusty zakres „Inwestycyjne”** ma test jednostkowy, nie E2E, bo atrapa nie ma danych, w których zakres „Inwestycyjne” jest pusty, a „Wszystkie” nie. Nowy tryb atrapy tylko dla tego stanu byłby mechanizmem bez potrzeby.
- Każdy nowy test E2E jest czerwony na swoim złamaniu, zapisanym w `evidence/e2e-breaks.md` (wzór S-51).

#### 4. Wzorce F-06

**File**: `szczur-radar-web/visual/targets.ts`, `visual/__screenshots__/*/view-posts*.png`, `view-posts-all.png` (nowy)

**Intent**: Wygląd ekranu w obu zakresach jest strzeżony, a gotowość widoków nie opiera się na tekście, którego nie widać.

**Contract**:
- `VIEWS`:
  - `view-posts`: gotowość to grupa „Zakres postów” z „Inwestycyjne 128” (`aria-pressed="true"`), zamiast „Ocenione posty: 120”.
  - Nowy `view-posts-all`, ścieżka `/posts?scope=all`: gotowość „Wszystkie 165” wybrane, wiersz „nie inwestycyjny” i wiersz „za mało treści” na pierwszej stronie. `clipToRow` jak `view-posts`, tak żeby oba rodzaje wierszy były w kadrze, a jeśli nie są w pierwszych wierszach, to `viewportOnly`.
  - `view-posts-filters` i `view-posts-empty`: gotowość po przełączniku z liczbami filtra.
  - `view-posts-loading`: przełącznik wyłączony.
- Zmienione grupy wzorców wymienia opis PR: `view-posts`, `view-posts-loading`, `view-posts-filters`, `view-posts-empty`, `view-posts-error` (przełącznik w nagłówku) i nowy `view-posts-all`, w czterech projektach.

### Success Criteria:

#### Automated Verification:

- Testy jednostkowe przechodzą: `cd szczur-radar-web && npm test`
- Typy i build przechodzą: `cd szczur-radar-web && npm run build`
- Testy E2E przechodzą, w tym nowe przepływy zakresu: `cd szczur-radar-web && npm run e2e`
- Testy wizualne i axe przechodzą z nowym `view-posts-all`, bez osieroconych i brakujących wzorców: `cd szczur-radar-web && npm run visual:docker`
- `design-check app` przechodzi: `node tools/design-check/design-check.mjs app`
- Przy 320 px `/posts?scope=all` nie przewija się w poziomie (test E2E w opisie 320 px z `feed.spec.ts`)
- Każdy nowy test E2E jest czerwony na swoim złamaniu (`evidence/e2e-breaks.md`)

---

## Faza 4: Domknięcie i weryfikacja

### Overview

Dokumentacja mówi o zakresie i nowym komponencie, runbook pozwala właścicielowi zmierzyć koszt na produkcji, agent sprawdza PR env, a właściciel ocenia zrzuty obok prototypów.

### Changes Required:

#### 1. Dokumentacja

**File**: `REPOSITORY_GUIDELINES.md`, `szczur-radar-web/dev/mock-api.js` (nagłówek), `context/foundation/ui-design.md`, `context/deployment/deploy-plan.md`

**Intent**: Następny agent (S-57–S-59) znajdzie `ScopeSwitch`, `ScopeCounts` i regułę zakresu, zamiast budować je drugi raz. Operator ma krok pomiaru na produkcji.

**Contract**:
- **`REPOSITORY_GUIDELINES.md`:**
  - lista komponentów (sekcja UI) dostaje `ScopeSwitch` (grupa ze stanem, liczby z `ScopeCounts`, `label`, stany; sekcja katalogu „Przełącznik zakresu”);
  - opis `posts` w strukturze projektu dostaje zakres: domyślnie bez `not_investment_related` i odsiewu, `scope` w API i adresie, `ScopeCounts` do ponownego użycia.
- **`ui-design.md`**, tabela „Istniejące testy, które zmiana łamie”: wiersz `feed.spec.ts` (filtr po celu) dostaje S-52 jako wykonane. Zmiana tekstu stanu na linię tylko dla czytnika jest edycją do akceptacji właściciela w opisie PR (zasada „Design source”).
- **`ui-design.md`, pusty zakres** (przegląd planu, F6). Wiersz `state-empty` kontraktu E2E (i opis stanów przełącznika) dostaje nowy stan: brak filtra, 0 inwestycyjnych i są inne posty. Stan ma nagłówek „Brak postów inwestycyjnych”, zdanie „Pozostałe posty są w zakresie „Wszystkie”.” i przycisk „Pokaż wszystkie”. Tekst „Brak ocenionych postów…” zostaje dla dwóch zer. To też edycja do akceptacji właściciela (4.6). Innych zmian `ui-design.md` brak, chyba że implementacja świadomie odchodzi od nazwy z kontraktu E2E.
- **`deploy-plan.md`**, nowa sekcja „S-52: domyślnie tylko posty inwestycyjne (investment-posts-by-default)”:
  - Linia statusu prawdziwa po merge'u: „**Status:** delivered by PR #N; production verification and closure in issue #184.”
  - Kroki po merge'u dla właściciela: `EXPLAIN (ANALYZE, BUFFERS)` zapytań strony i zliczania z `evidence/feed-scope-cost.md` na produkcyjnej bazie, tylko do odczytu, oraz `SELECT count(*) FROM posts WHERE stage = 'assessed'`.
  - Próg z fazy 1 (300 ms) i gdzie wpisać wynik (komentarz w #184).
  - Co dalej przy przekroczeniu: projekcja z odłożonej pozycji roadmapy jako osobna zmiana.
  - Kroki dla produkcji nie wchodzą do Progress (`lessons.md`, „Implementacja, przegląd i archiwizacja na jednej gałęzi”).

#### 2. Kontrola w PR env i galeria

**File**: opis PR, galeria jako Artifact (poza repozytorium), `context/changes/investment-posts-by-default/evidence/pr-env/README.md` (nowy)

**Intent**: Zakres działa na prawdziwym API i prawdziwych postach. Właściciel ocenia wygląd obok prototypów (pamięć `ui-decisions-by-pictures`).

**Contract**:
- Galeria zestawia `view-posts`, `view-posts-all`, `view-posts-loading` i sekcję katalogu „Przełącznik zakresu” z `ui-design/screens/posts-*` i `posts-all-*`, w jasnym i ciemnym motywie, przy 375 i 1280 px. Zrzut obok prototypu jest też w opisie PR.
- Opis PR:
  - wymienia zmienione grupy wzorców (fazy 1–3) i edycję `ui-design.md` do akceptacji;
  - zawiera `Refs #184`.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi: `cd szczur-radar-api && ./mvnw -B verify`
- Testy jednostkowe, E2E i wizualne przechodzą: `cd szczur-radar-web && npm test && npm run e2e && npm run visual:docker`
- CI na PR jest zielone, w tym `web-e2e` (krok wizualny), `mutation` i `web-container-smoke`: `gh pr checks`
- W PR env zakres działa na prawdziwym API. Po wdrożeniu sprawdzanego commita agent wykonuje kontrolę w Chromium przez `playwright-cli`:
  1. Zakłada w PR env jednorazowe konto `--role admin`, aktywuje je i uzyskuje ciasteczko sesji według procedury z `lessons.md` („W PR env agent sam zakłada jednorazowe konto admina…”). Link, token, hasło i ciasteczko są tylko w zmiennych powłoki i w pliku w scratchpadzie, usuniętym po kontroli.
  2. Sprawdza dane (przegląd planu, F5). Świeże PR env ma pustą bazę, jak w S-51. Gdy `GET /api/posts?scope=all` daje `scopeCounts.all = 0`, agent uruchamia jednodniowy przebieg `POST /api/admin/pipeline-runs` (oba źródła, dzień D-1 albo D-2; jak w S-51 to około 1000 wywołań LLM) i czeka, aż przebieg się skończy. Id przebiegu, status i liczby trafiają do wyniku.
  3. Otwiera `/posts`. Grupa „Zakres postów” ma wybrane „Inwestycyjne N” i „Wszystkie M” z M > N, a `GET /api/posts` daje `scope = investment` i `total = scopeCounts.investment`. Przy M = N kontrola jest czerwona, bo zakres nie zostałby sprawdzony.
  4. Klika „Wszystkie”. Adres ma `scope=all`, liczby się nie zmieniają, a na liście jest wiersz z „nie inwestycyjny” albo „za mało treści” (agent szuka go także na następnych stronach).
  5. Otwiera post i zamyka go Esc. Adres wraca z `scope=all`.
  6. Przy 375 px przełącznik mieści się w nagłówku, a `scrollWidth <= 375` na `/posts?scope=all`.

  Wyniki (bez sekretów) trafiają do `evidence/pr-env/README.md`.

#### Manual Verification:

- Właściciel akceptuje wygląd przełącznika i listy w obu zakresach w galerii zrzutów obok prototypów `posts` i `posts-all` (jasny i ciemny, 375 i 1280 px)
- Właściciel akceptuje edycję `ui-design.md` (linia statusu tylko dla czytnika, pusty zakres „Brak postów inwestycyjnych”, wiersz S-52 w tabeli testów)

---

## Testing Strategy

### Unit Tests:

- `ScopeSwitch.test.ts`: nazwy, `aria-pressed`, emisja tylko przy zmianie, liczby `null` i 0, wyłączenie, nazwa grupy.
- `feedFilter.test.ts`: `scopeFromQuery` i `scopeToQuery`, w tym wartości nieznane i domyślne.
- `FeedView.test.ts`: zakres w adresie i żądaniu, zachowanie liczb, zachowanie `scope` przy filtrze, znacznikach i stronicowaniu, pusty zakres z „Pokaż wszystkie”, teksty linii statusu.
- Strażnicy kontraktu: `shapes.test.ts`, `rules.test.ts` (etykiety, krotka `POST_SCOPES`), `mockApi.test.ts` (zakres i liczby atrapy), `responseTypes.test.ts`.

### Integration Tests:

- `PostsApiIT`: domyślny zakres, `scope=all`, `unclear` w „Inwestycyjne”, nowsza nieudana próba, obie liczby z filtrami, strona za końcem, `scope=zzz` → 400, plik kontraktu z trzema rodzajami trafności.
- `PostRepositoryIT`: strona i obie liczby z repozytorium.
- `PrEnvScenariosIT`: oba zakresy na postach prawdziwego przebiegu ze scenariusza.
- `SpaRulesTest`, `ContractRoutesIT` i `ContractVariantsTest` bez nowych wpisów poza `postScope`.
- E2E i F-06 jak w fazie 3.

### Manual Testing Steps:

1. Właściciel ogląda galerię: przełącznik w obu zakresach i w ładowaniu, lista z wierszami „nie inwestycyjny” i „za mało treści”.
2. Po merge'u właściciel wykonuje `EXPLAIN` z runbooka S-52 na produkcji i wpisuje wynik w #184.

## Performance Considerations

- Domyślne żądanie listy przestaje być tanie: strona i zliczanie robią LATERAL po najnowszej ocenie `ok` dla wierszy `assessed`.
  - Strona może przerwać skan po `LIMIT`, idąc indeksem `ix_posts_stage_published` w porządku listy, choć filtr zakresu wymaga oceny każdego odwiedzonego wiersza.
  - Zliczanie zawsze przechodzi cały zbiór.
  - Obie liczby w jednym zliczaniu (`count(*) FILTER`) kosztują tyle co jedno dzisiejsze zliczanie z filtrem. Dwa osobne zliczania kosztowałyby dwa razy tyle, a okno `count(*) OVER ()` w zapytaniu strony zabrałoby wczesne zakończenie po `LIMIT`.
- Szacunek z S-04: przy 100 tys. postów zliczanie 0,6–0,95 s. Przy produkcyjnym wolumenie, szacowanym na kilkanaście–kilkadziesiąt tysięcy postów, to około 100–400 ms. Faza 1 mierzy to na danych syntetycznych, z progiem decyzji 300 ms przy 20 tys. postów. Produkcję mierzy właściciel po merge'u (runbook S-52).
- Bez migracji. Gdy pomiar albo produkcja przekroczy próg, projekcja z odłożonej pozycji roadmapy („Wydajność filtra feedu…”) staje się osobną zmianą.

## Migration Notes

Brak migracji schematu i danych. Zmienia się domyślna odpowiedź `GET /api/posts`: stare SPA bez parametru `scope` dostałoby zakres „Inwestycyjne”. Web i API wdrażają się z tego samego commita, więc okno rozjazdu to tylko czas między deployami obu usług.

## References

- PRD: `context/foundation/prd.md:111-116` (FR-007, doprecyzowanie v4).
- Projekt UI: `context/foundation/ui-design.md:123-125`, `:401`, `:440`, `:480`, `:518`, `:576-589`, `:598-610`; prototypy `ui-design/prototypes/screens/posts.html`, `posts-all.html`, `components.html#c-przelacznik`.
- Roadmapa: `context/foundation/roadmap.md:308-319` (S-52), `:483` (odłożona wydajność filtra).
- Pomiar S-04: `context/archive/2026-10-12-filter-by-assessment/reviews/impl-review.md` (F6).
- Wzór planu ekranu: `context/archive/*stream-and-inspector/plan.md` (S-51).
- Kod:
  - `PostController.java:75-133`, `PostRepository.java:93-149`, `AssessmentRepository.java:28-43`;
  - `Prefilter.java:41-44`, `V3__create_pipeline_and_posts.sql:125,142,169,178`;
  - `PostsApiIT.java:110-290,544-580,807`, `PrEnvScenariosIT.java:272-289`;
  - `FeedView.vue:57-351`, `feedFilter.ts`, `api/posts.ts:92-190`, `dev/mock-api.js:385-478,766-786`, `visual/targets.ts:160-260,495`.
- Issue: #184.

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: API, kontrakt i koszt zapytania

#### Automated

- [x] 1.1 Backend przechodzi w całości, w tym `PostsApiIT`, `PostRepositoryIT`, `PrEnvScenariosIT`, `SpaRulesTest`, `ContractRoutesIT` i `ContractVariantsTest`: `cd szczur-radar-api && ./mvnw -B verify` — 59193ca
- [x] 1.2 Testy mutacyjne rdzenia przechodzą bez nowych wpisów w `AcceptedMutants`: `cd szczur-radar-api && ./mvnw -B -Pmutation test` — 59193ca
- [x] 1.3 Testy jednostkowe SPA przechodzą, w tym `shapes.test.ts`, `rules.test.ts`, `mockApi.test.ts` i `responseTypes.test.ts`: `cd szczur-radar-web && npm test` — 59193ca
- [x] 1.4 Typy i build przechodzą: `cd szczur-radar-web && npm run build` — 59193ca
- [x] 1.5 Testy E2E przechodzą na nowych danych atrapy: `cd szczur-radar-web && npm run e2e` — 59193ca
- [x] 1.6 Testy wizualne i axe przechodzą bez osieroconych i brakujących wzorców: `cd szczur-radar-web && npm run visual:docker` — 59193ca
- [x] 1.7 Pomiar kosztu jest zapisany w `evidence/feed-scope-cost.md` z liczbami dla 20 tys. i 100 tys. postów — 59193ca
- [x] 1.8 Nowy test domyślnego zakresu jest czerwony na swoim złamaniu (`evidence/breaks.md`) — 59193ca

#### Manual

- [x] 1.9 Decyzja właściciela przy koszcie domyślnego żądania ponad 300 ms przy 20 tys. postów (poniżej progu: nie dotyczy, z liczbą z pomiaru) — nie dotyczy: 149,3 ms przy 20 tys. postów (`evidence/feed-scope-cost.md`)

### Phase 2: Komponent przełącznika zakresu

#### Automated

- [x] 2.1 Testy jednostkowe przechodzą, w tym `ScopeSwitch.test.ts` i `styleContract.test.ts` z `ScopeSwitch.vue` na liście `CLEANED`: `cd szczur-radar-web && npm test` — 5bee288
- [x] 2.2 Typy i build przechodzą: `cd szczur-radar-web && npm run build` — 5bee288
- [x] 2.3 Testy wizualne i axe przechodzą z nową sekcją katalogu i dwoma stanami: `cd szczur-radar-web && npm run visual:docker` — 5bee288
- [x] 2.4 `design-check app` przechodzi: `node tools/design-check/design-check.mjs app` — 5bee288

### Phase 3: Zakres na ekranie postów

#### Automated

- [x] 3.1 Testy jednostkowe przechodzą: `cd szczur-radar-web && npm test` — 1201ed9
- [x] 3.2 Typy i build przechodzą: `cd szczur-radar-web && npm run build` — 1201ed9
- [x] 3.3 Testy E2E przechodzą, w tym nowe przepływy zakresu: `cd szczur-radar-web && npm run e2e` — 1201ed9
- [x] 3.4 Testy wizualne i axe przechodzą z nowym `view-posts-all`, bez osieroconych i brakujących wzorców: `cd szczur-radar-web && npm run visual:docker` — 1201ed9
- [x] 3.5 `design-check app` przechodzi: `node tools/design-check/design-check.mjs app` — 1201ed9
- [x] 3.6 Przy 320 px `/posts?scope=all` nie przewija się w poziomie (test E2E) — 1201ed9
- [x] 3.7 Każdy nowy test E2E jest czerwony na swoim złamaniu (`evidence/e2e-breaks.md`) — 1201ed9

### Phase 4: Domknięcie i weryfikacja

#### Automated

- [x] 4.1 Backend przechodzi: `cd szczur-radar-api && ./mvnw -B verify` — b38dbc2
- [x] 4.2 Testy jednostkowe, E2E i wizualne przechodzą: `cd szczur-radar-web && npm test && npm run e2e && npm run visual:docker` — b38dbc2
- [x] 4.3 CI na PR jest zielone, w tym `web-e2e` (krok wizualny), `mutation` i `web-container-smoke`: `gh pr checks` — b38dbc2
- [x] 4.4 W PR env zakres działa na prawdziwym API (kontrola agenta przez `playwright-cli`, `evidence/pr-env/README.md`) — b38dbc2

#### Manual

- [x] 4.5 Właściciel akceptuje wygląd przełącznika i listy w obu zakresach w galerii zrzutów obok prototypów `posts` i `posts-all` — zaakceptowane 2026-12-04 (galeria: https://claude.ai/artifact/SovzfcuasS8Taki6NiQZds)
- [x] 4.6 Właściciel akceptuje edycję `ui-design.md` (linia statusu tylko dla czytnika, pusty zakres „Brak postów inwestycyjnych”, wiersz S-52 w tabeli testów) — zaakceptowane 2026-12-04
