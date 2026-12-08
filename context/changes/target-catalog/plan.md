# Katalog celów (S-57) — plan implementacji

## Overview

Nowa trasa `GET /api/targets` liczy katalog celów z postów wybranego okresu i zakresu. Cele są grupowane po znormalizowanym tekście `anchor` (`text/AnchorText.normalize`), a dla każdego klucza trasa zwraca liczbę postów i trzy koszyki stanowisk: wzrostowe, spadkowe i pozostałe. Ekran „Cele” (`/targets`) pokazuje wynik w tabeli z paskiem proporcji. Ma też przełącznik zakresu, okres „Wczoraj / 7 dni / 30 dni”, pole „Szukaj celu”, kolejność, strony i przejście do postów celu. Agregację w API wezmą bez zmian S-58 (karta celu) i S-59 (przegląd dnia).

Źródła prawdy:
- `context/foundation/prd.md:140` (FR-011a v4: grupowanie bez wielkości liter i wiodącego `#`, odmiany osobno), `:292-294` (FR-037, FR-038), `:116` (FR-007 v4: przełącznik zakresu także w katalogu).
- `context/foundation/ui-design.md`:
  - mapa ekranów i nawigacja (:103, :117, :125, :136);
  - Stronicowanie (:444) i Pasek proporcji (:456);
  - nazwy (:514, :519, :522) i format udziału (:545);
  - kontrakt E2E `targets` (:580), tabela testów (:598-610), zmiany komponentów (:684, :705) i różnice wobec roadmapy (:726).
- Prototyp `context/foundation/ui-design/prototypes/screens/targets.html` (:136-183) i arkusz `components.html#c-pasek-proporcji`.
- Badanie `context/changes/target-catalog/research.md`. Roadmapa S-57 (`context/foundation/roadmap.md:376-389`), issue #189.

## Current State Analysis

- **Najnowsza ocena `ok`.** Wybiera ją fragment `FEED` (`szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:147-155`): `CROSS JOIN LATERAL` po `assessments` z `ORDER BY assessed_at DESC, id DESC LIMIT 1`.
  - Reguła zakresu to stała `INVESTMENT` (:166-167). Jej javadoc (:157-165) każe katalogowi jej używać, nie kopiować.
  - `FEED_COUNTS` (:177) liczy oba zakresy w jednym przejściu.
  - Feed nie ma dziś warunku okresu.
- **Strumień celów** jest już w `AssessmentRepository.findTargetsWith` (`posts/AssessmentRepository.java:116-152`): natywny `Stream<Object[]>`, fetch size 500, strażnik `CASE jsonb_typeof(...) = 'array'`, mapowanie w metodzie `default`. Wywołujący czyta go w `@Transactional(readOnly = true)` z try-with-resources (`posts/AssessmentQuality.java:183-187`). `PostRepository` nie ma jeszcze żadnego strumienia.
- **Normalizacja.** `text/AnchorText.normalize` (`text/AnchorText.java:36-40`) to jedna definicja dla S-60 i S-57 (javadoc :8-12). SQL nie ma jej odpowiednika.
- **Parametry-enumy** przechodzą przez `config/ContractValueBinding` (:31-33), gdzie każdy enum ma edytor wartości z kontraktu. Zła wartość, przekroczony limit strony albo za długie `q` dają 400 `{"detail":"invalid_request"}` przez `config/ApiExceptionHandler`. Limity: `config/PageLimits` (`MAX_SIZE = 100`) i `PostFilter.MAX_QUERY_LENGTH = 100`.
- **Dzień warszawski:** `LocalDate.ofInstant(clock.instant(), PipelineRunService.ZONE)` w kontrolerze (`posts/api/AssessmentQualityController`). `posts/` nie importuje `pipeline/`. Przedział dnia to `AssessmentQuality.startOf` (:335-337).
- **Przebieg nocny** zbiera posty z D-2…D-1 (`pipeline/api/InternalPipelineRunController.java:86`). Post z „dziś” pojawia się tylko po ręcznym przebiegu.
- **D15:** `not_investment_related ⇒ targets = []` (`context/foundation/llm-assessment/contract-v2.md:359`), a wynik odsiewu ma puste cele (`agents/assessor/Prefilter.java:42`). Cele mają więc tylko posty z zakresu `investment`.
- **Kontrakt:**
  - wzorzec trasy z plikiem kontraktu to S-35 (`f2ee5fa`);
  - `ContractRegistry.SHAPES` (`contract/ContractRegistry.java:63-97`);
  - `SpaRulesTest.values()` (:93-123): enum osiągalny z odpowiedzi musi mieć wpis w `rules.json` i odwrotnie;
  - `ContractVariantsTest`;
  - w SPA: `samples.ts` `SAMPLES` (:1075) i `mockApi.test.ts` `ROUTES` (:172), wiersze limitów strony (:586-602) i niezmienniki danych (:1015);
  - `dev/mock-api.js` (trasy :693-815, `MODE_VALUES` :162).
- **SPA:**
  - Ekran listy to wzorzec `src/views/FeedView.vue`:
    - stan w adresie (:61-65);
    - odrzucanie spóźnionych odpowiedzi (`latestLoad`, :304-310);
    - `shown` (:42) i stany (:488-562);
    - fokus nagłówka (:317-332), `router.push` przez `listQuery()` (:376-378);
    - jeden `watch` (:436-472).
  - Gotowe komponenty: `ScopeSwitch`, `PagerNav` z `labels="order"`, `DataTable`, `PageHeader`, `LoadingState`, `EmptyState` i `ErrorState`. Do liczebników jest `plural()` (`src/labels.ts:162-174`).
  - Brakuje paska proporcji i ogólnej grupy przycisków. Prototyp rysuje „Kolejność: …” jako przycisk menu (`aria-expanded`, `targets.html:155`); przy dwóch porządkach plan robi z niego zwykły przełącznik (Faza 3 §3).
  - `AppSection` zna `posts` i `admin` (`src/router/index.ts:30`). Nawigację buduje `src/components/AppShell.vue:32-42`.
- **Mock.** Posty feedu są z 11–12.10.2026 (`dev/mock-api.js:486`), a zegar testów stoi na `FIXED_NOW = 2026-10-20T10:00:00Z` (`src/contract/mockModes.ts:33`). Przy uczciwym liczeniu okresu tylko „30 dni” ma w mocku dane.

## Desired End State

- `GET /api/targets` przyjmuje `period` (`yesterday|7d|30d`, domyślnie `7d`), `scope` (`investment|all`, domyślnie `investment`), `q`, `order` (`posts|name`, domyślnie `posts`), `page` i `size`. Zwraca stronę wierszy celów z liczbami, a do tego okres z datami `from`/`to`, kolejność, zakres i `scopeCounts`. Zły parametr daje 400 `invalid_request`, brak sesji 401.
- Okresy to dni kalendarza warszawskiego zakończone na wczoraj, włącznie:
  - `yesterday` = D-1;
  - `7d` = D-7…D-1;
  - `30d` = D-30…D-1;
  
  liczone po `posts.published_at` w `[początek from, początek to+1)`.
- Jednostką jest para (post, klucz). Post liczy się raz w „Posty” i raz w jednym koszyku:
  - `bullish` → wzrostowe, `bearish` → spadkowe, reszta (`neutral`, `mixed`, `unclear`, `not_expressed`) → pozostałe; `hedged` nie zmienia koszyka;
  - cele jednego posta o tym samym kluczu z różnymi koszykami → pozostałe.
  
  W każdym wierszu Posty = Wzrostowe + Spadkowe + Pozostałe.
- Ekran `/targets` z pozycją „Cele” w nawigacji (Posty, Cele, Panel admina) spełnia kontrakt E2E `targets` z `ui-design.md:580`, z dwiema zmianami z decyzji tego planu: „Wczoraj” zamiast „Dziś” oraz kolejności „liczba postów” i „nazwa”. Nazwa celu prowadzi do `/posts?q=<klucz>`, z zachowanym zakresem.
- `ui-design.md`, roadmapa, `REPOSITORY_GUIDELINES.md` i `deploy-plan.md` mówią to samo co kod.

Weryfikacja: zielone `./mvnw -B verify`, `./mvnw -B -Pmutation test`, `npm test`, `npm run build`, `npm run e2e`, `npm run visual:docker`, CI na PR, kontrola w PR env przez `playwright-cli` i akceptacja galerii przez właściciela.

### Key Discoveries:

- `PostRepository.INVESTMENT` wymaga aliasu `latest` i parametrów `:prefilter`/`:irrelevant` (`PostRepository.java:157-167`). Nowe zapytania muszą dzielić z `FEED` ten sam LATERAL, nie jego kopię.
- `ContractValueBinding` celowo używa edytora, nie `Converter`, bo `Converter` przy błędzie wraca do `Enum.valueOf`. Wartości `7d` i `30d` nie są nazwami stałych Javy, więc nowe enumy potrzebują `value()` z `@JsonValue` i linii edytora. Żaden test rejestru tego nie złapie, łapie to tylko IT.
- Klasy `*.api.*` są wyłączone z PIT (`szczur-radar-api/pom.xml:275`). Liczenie musi więc siedzieć poza kontrolerem, żeby objęły je testy mutacyjne.
- `SpaRulesTest` wymaga wpisu w `values` dla enumów, które zwraca odpowiedź. `rules.test.ts` (:129-142) wymaga etykiet w `labels` dla każdego zbioru `values`.
- `index.test.ts` (:248-261) wymaga `meta.column` dla każdego dziecka powłoki oprócz `posts`.
- Listę nawigacji przypinają na sztywno: `AppShell.test.ts:137,142`, `AppBar.test.ts:50` i `e2e/shell.spec.ts` (`SCREENS` :58-65 i pętla ~:78).

## What We're NOT Doing

- Karty celu `/targets/:name` i panelu z wypowiedziami (S-58). W S-57 nazwa celu prowadzi do listy postów.
- Przeglądu dnia i zmiany ekranu startowego (S-59).
- Scalania odmian i nazw jednej spółki („Orlen”/„Orlenu”/„PKN”), tickerów i trendu (Non-Goals `prd.md:374`).
- Dokładnego filtra listy po kluczu: `/posts?q=<klucz>` dopasowuje „zawiera” i może pokazać więcej postów niż katalog (decyzja właściciela).
- Normalizacji `anchor` w SQL, indeksu GIN czy wyrażenia, projekcji `post_targets` i migracji (`research.md`, sekcja 1).
- Progu minimalnej liczby postów: cel z jednym postem jest w katalogu.
- Kolejności po udziałach stanowisk.
- Zmiany dat postów feedu w mocku (dane w mocku są tylko w „30 dni”).
- Sortowania i filtra dat listy postów (S-54, S-55).

## Implementation Approach

Najpierw API z kontraktem po obu stronach. Strażnicy (`SpaRulesTest`, `rules.test.ts`, `shapes.test.ts`, `mockApi.test.ts`) wiążą Javę z SPA, więc kontrakt, typy i mock zmieniają się w tej samej fazie, jak w S-52. Potem nowe komponenty na kitchen sinku, a na końcu ekran składający je z gotowymi częściami.

W API:
- SQL tylko rozwija cele najnowszej oceny `ok` w okresie i zakresie, jako strumień `(post, quote, kind, direction)`.
- Czysta klasa `posts/TargetTally` grupuje po `AnchorText.normalize`, liczy pary (post, klucz) i wybiera nazwę i rodzaj. Testują ją testy `*Test` i PIT.
- `posts/TargetCatalog` (w transakcji tylko do odczytu) łączy strumień, tally i liczby zakresu. Filtr po nazwie, sortowanie i strony liczy czysta metoda `TargetTally`.
- Kontroler `posts/api/TargetController` zamienia okres na daty.

S-58 i S-59 dostaną od `TargetCatalog` to samo tally dla innego okna albo klucza.

## Critical Implementation Details

- **Wydzielenie fragmentu LATERAL.** `FEED` dzieli się na wspólny fragment „posty z najnowszą oceną `ok`” (`FROM posts p CROSS JOIN LATERAL (...) latest`) i resztę. Wynikowy tekst `FEED`, `FEED_PAGE` i `FEED_COUNTS` musi zostać bajt w bajt ten sam: najlepiej przypiąć to testem równości stałych przed refaktorem i po nim. Nowe zapytania katalogu składają się z tego fragmentu i `INVESTMENT`, nigdy z kopii.
- **Liczby zakresu.** `scopeCounts` to liczba postów bieżącego wyniku w obu zakresach (`ui-design.md:125`). Bez `q` to posty okresu, także bez celów, liczone jednym zliczaniem `count(*) FILTER (WHERE INVESTMENT), count(*)` z warunkiem okresu. Z `q` to posty, które mają cel o pasującym kluczu, policzone z tally. Przez D15 obie liczby są wtedy równe. Tabela jest w obu zakresach taka sama, a zmieniają się tylko liczby w przełączniku (decyzja właściciela).

## Faza 1: API, kontrakt i koszt

### Overview

Trasa `GET /api/targets` liczy katalog według decyzji z Desired End State. Kontrakt, `rules.json`, typy TS, próbka i mock zmieniają się razem z API. Scenariusz PR env i pomiar kosztu potwierdzają zachowanie na prawdziwym przebiegu i na 20 tys./100 tys. postów.

### Changes Required:

#### 1. Okres i kolejność

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetPeriod.java`, `posts/TargetOrder.java` (nowe), `config/ContractValueBinding.java`

**Intent**: Zamknięte zbiory parametrów jako enumy z wartościami kontraktu. Okres sam wie, ile dni obejmuje, a binding przyjmuje tylko wartości kontraktu.

**Contract**:
- `TargetPeriod` = `YESTERDAY("yesterday", 1)`, `LAST_7_DAYS("7d", 7)`, `LAST_30_DAYS("30d", 30)`, z `@JsonValue value()` i metodą dającą `from` dla danego `to` (`to.minusDays(days - 1)`).
- `TargetOrder` = `POSTS("posts")`, `NAME("name")`, z `@JsonValue value()`.
- Dwie linie `registerCustomEditor` w `ContractValueBinding`.

#### 2. Wspólny LATERAL i zapytania katalogu

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java`, `posts/TargetStance.java` (nowy rekord), `agents/assessor/contract/TargetKind.java`, `agents/assessor/contract/Direction.java`

**Intent**: Katalog czyta cele najnowszej oceny `ok` postów okresu jako strumień oraz obie liczby postów okresu jednym zliczaniem. Reguła „najnowsza ocena `ok`” i reguła zakresu mają dalej po jednej kopii.

**Contract**:
- Stała fragmentu „posty z najnowszą oceną `ok`”. `FEED` buduje się z niej, z niezmienionym tekstem wynikowym (Critical Implementation Details).
- Stała `TARGET_STANCES` i metoda `@Query(nativeQuery = true)` zwracająca `Stream<Object[]>`:
  - podpowiedź `HibernateHints.HINT_FETCH_SIZE` 500;
  - kolumny: `p.id`, `t -> 'anchor' ->> 'quote'`, `t ->> 'kind'`, `t -> 'stance' ->> 'direction'`;
  - warunki: `p.stage = :stage`, `p.published_at >= :from AND p.published_at < :until`, `(NOT :investmentOnly OR INVESTMENT)`;
  - cele przez `jsonb_array_elements(CASE jsonb_typeof(latest.output -> 'targets') = 'array' … ELSE '[]')`, tylko wiersze z `quote` typu `string`, jak `AssessmentRepository.findTargetsWith:143-152`, a do tego `jsonb_typeof(t -> 'kind') = 'string'` i `jsonb_typeof(t -> 'stance' -> 'direction') = 'string'`.
- Metoda `default` `findTargetStances(Instant from, Instant until, boolean investmentOnly)` → `Stream<TargetStance>`. `TargetStance(UUID postId, String quote, TargetKind kind, Direction direction)`. Strumień wymaga otwartej transakcji i zamknięcia.
- `TargetKind.fromValue(String)` i `Direction.fromValue(String)` wzorem `Source.fromValue` (`sources/Source.java:93-98`): wartość kontraktu → stała, a nieznana wartość → `IllegalArgumentException`. Wiersze pochodzą tylko z ocen `ok`, które przeszły walidator, więc nieznana wartość to błąd danych (500 i log), a nie wiersz do cichego pominięcia. Obie klasy są pod PIT (`agents/assessor`), więc każda metoda dostaje test `*Test` (każda wartość i nieznana).
- Stała i metoda zliczania postów okresu w obu zakresach: `count(*) FILTER (WHERE INVESTMENT), count(*)` na tym samym fragmencie z warunkiem okresu, bez warunku celów. Zwraca `ScopeCounts`.

#### 3. Liczenie celów

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetTally.java` (nowy), `posts/TargetRow.java` (nowy rekord)

**Intent**: Jedno miejsce reguł katalogu, w czystej Javie, bez Springa i bazy. Z niego S-58 weźmie wiersz jednego klucza, a S-59 wiersze jednego dnia.

**Contract**:
- Przyjmuje `TargetStance` po jednym. Klucz to `AnchorText.normalize(quote)`. Pusty klucz (np. `quote` z samych `#`) jest pomijany.
- Dla każdego klucza trzyma posty z koszykiem, od pierwszego celu posta. Kolejny cel tego posta o tym samym kluczu i innym koszyku zmienia koszyk na „pozostałe”.
- Koszyki: `BULLISH` → wzrostowe, `BEARISH` → spadkowe, pozostałe kierunki → pozostałe.
- Wynik to lista `TargetRow(String key, String name, TargetKind kind, long posts, long bullish, long bearish, long other)`:
  - `name` = najczęstsza oryginalna forma `quote` po `Whitespace.strip`, przy remisie pierwsza według `String.compareTo`;
  - `kind` = najczęstszy rodzaj, przy remisie pierwszy w kolejności deklaracji `TargetKind`;
  - formy i rodzaje liczy się z celów (nie z par), bo opisują tekst, a nie stanowisko.
- Udostępnia też zbiór postów pasujących do podanego predykatu klucza, dla liczb zakresu przy `q`.
- Strona wyniku to też czysta metoda tej klasy, np. `page(@Nullable String q, TargetOrder order, int page, int size)` → `TargetTally.Page(List<TargetRow> items, long total)`, żeby filtr, porządek i cięcie były pod `*Test` i PIT:
  - **Nazwa:** `q` po `Whitespace.strip`; puste = brak warunku. Pasuje klucz, który zawiera `AnchorText.normalize(q)`.
  - **Kolejność** (porządek całkowity, bo stronicuje):
    - `POSTS`: liczba postów malejąco, potem nazwa rosnąco według `Collator` dla `pl`, potem klucz;
    - `NAME`: nazwa rosnąco według `Collator` dla `pl`, potem klucz.
  - **Strona:** `page × size`, za końcem pusta lista przy niezmienionym `total`. `total` to liczba celów po filtrze nazwy.

#### 4. Usługa katalogu

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetCatalog.java` (nowy), `posts/TargetCatalogPage.java` (nowy rekord)

**Intent**: Katalog dla `[from, to]` (dni warszawskie podane przez wywołującego), zakresu, nazwy, kolejności i strony, w jednej transakcji tylko do odczytu.

**Contract**:
- Metoda `page(LocalDate from, LocalDate to, ZoneId zone, PostScope scope, @Nullable String q, TargetOrder order, int page, int size)`, z `@Transactional(readOnly = true)`.
- Strumień z try-with-resources do `TargetTally`. Przedział to `AssessmentQuality.startOf`-owy `[start(from), start(to + 1))`.
- Nazwa, kolejność i strona przez `TargetTally.page` (§3); `TargetCatalog` nie sortuje ani nie filtruje sam.
- **`scopeCounts`** według Critical Implementation Details.
- Wynik: `TargetCatalogPage(List<TargetRow> items, long total, ScopeCounts counts)`.

#### 5. Kontroler

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/TargetController.java` (nowy)

**Intent**: Trasa sesji użytkownika (bez `/api/admin/`) zamienia okres na dni warszawskie i oddaje stronę.

**Contract**:
- `@GetMapping("/api/targets")`, parametry:

  | Parametr | Domyślnie | Walidacja |
  |---|---|---|
  | `period` | `7d` | wartość kontraktu |
  | `scope` | `investment` | wartość kontraktu |
  | `q` | brak | `@Size(max = PostFilter.MAX_QUERY_LENGTH)`, `@Pattern("[^\\x00]*")` |
  | `order` | `posts` | wartość kontraktu |
  | `page` | 0 | `@Min(0) @Max(PageLimits.MAX_PAGE)` |
  | `size` | 50 | `@Min(1) @Max(PageLimits.MAX_SIZE)` |

- `to = today − 1`, gdzie `today = LocalDate.ofInstant(clock.instant(), PipelineRunService.ZONE)`, a `from = period.from(to)`.
- Odpowiedź: rekord `TargetPage(List<TargetItem> items, int page, int size, long total, TargetPeriod period, LocalDate from, LocalDate to, TargetOrder order, PostScope scope, ScopeCounts scopeCounts)`, a `TargetItem` ma pola `TargetRow` w tej kolejności. Bez komponentów `@Nullable`.
- Javadoc opisuje okresy, koszyki, regułę pary (post, klucz), `scopeCounts` i dopasowanie nazwy.

#### 6. Testy API

**File**:
- `szczur-radar-api/src/test/java/pl/szczurradar/api/posts/TargetTallyTest.java` (nowy)
- `posts/TargetPeriodTest.java` (nowy)
- `posts/TargetCatalogIT.java` albo `posts/api/TargetsApiIT.java` (nowy), z `PostSeeds`, `ContractFixtures.target(...)`, stałym zegarem jak `AssessmentQualityControllerIT.FixedClock`
- `config` lub istniejący test stałych `PostRepository` (równość tekstu `FEED*`)
- `szczur-radar-api/pom.xml`

**Intent**: Każda reguła ma test, który jest na niej czerwony, a nowa klasa rdzenia jest pod PIT.

**Contract**:
- **`TargetTallyTest`:**
  - normalizacja łączy `#orlen`, `Orlen` i `ORLEN`, a `Orlenu` zostaje osobno;
  - każdy z 6 kierunków w swoim koszyku, `hedged` bez wpływu;
  - dwa cele posta o tym samym kluczu: zgodne → ten koszyk, różne → pozostałe, w obu kolejnościach celów; Posty = suma koszyków;
  - nazwa i rodzaj z najczęstszych, z remisami;
  - pusty klucz pominięty;
  - posty pasujące do predykatu;
  - strona: filtr `q` z `#` i wielkimi literami, oba porządki z remisem liczby postów i polską literą (`łódź` po `lotos`), remis nazwy rozstrzygany kluczem, strona za końcem z niezmienionym `total`.
- **`TargetPeriodTest`:** `from` dla trzech okresów, wartości kontraktu.
- **IT trasy:**
  - okno okresu na granicach dni warszawskich: post o 23:59 D-1 w środku, o 00:00 dnia D poza, 00:00 D-7 w środku dla `7d`;
  - tylko najnowsza ocena `ok`: nowsza nieudana próba nie przesłania `ok`, a starsza `ok` nie liczy się obok nowszej;
  - zakres: posty `not_investment_related` i odsiane nie dają wierszy, a `scopeCounts` liczy je w `all`;
  - `q` z `#` i wielkimi literami dopasowuje klucz, a `scopeCounts` przy `q` jest równe;
  - obie kolejności z remisem i polską literą (`łódź` po `lotos` przy `name`);
  - strona za końcem, `size`;
  - 400 `invalid_request` dla `period=today`, `order=BULLISH`, `scope=zzz`, `size=101`, `q` z NUL i ponad 100 znaków;
  - 401 bez sesji (przez `AuthorizationCompletenessIT`, bez wpisu);
  - plik kontraktu przez `ContractFiles.assertMatches`.
- **Stałe `FEED*`:** tekst `FEED`, `FEED_PAGE` i `FEED_COUNTS` bez zmian po wydzieleniu fragmentu.
- **`pom.xml`:** profil `mutation`, `targetClasses` dostaje `pl.szczurradar.api.posts.TargetTally*` (obok `AssessmentQuality*`, :265). Ocalałe mutanty są zabite testem albo wpisane do `AcceptedMutants` z powodem `równoważny:`/`obronny:`/`tekst:`.

#### 7. Kontrakt i rejestr reguł

**File**:
- `szczur-radar-web/src/contract/targets-page.json` (nowy)
- `szczur-radar-api/src/test/java/pl/szczurradar/api/contract/ContractRegistry.java`, `contract/SpaRulesTest.java`
- `szczur-radar-web/src/contract/rules.json`, `src/contract/samples.ts`, `src/contract/rules.test.ts`
- `src/api/targets.ts` (nowy), `src/labels.ts`

**Intent**: Odpowiedź, którą czyta SPA, ma plik, próbkę i typ. Nowe enumy mają etykiety po obu stronach.

**Contract**:
- `SHAPES`: `"GET /api/targets"` → `targets-page.json`, typ `pl.szczurradar.api.posts.api.TargetController$TargetPage`.
- Plik `targets-page.json` z IT:
  - kilka wierszy z różnymi rodzajami i zerami w koszykach;
  - `period = 7d`, `order = posts`, `scope = investment`, `scopeCounts` z różnymi liczbami;
  - lista `items` niepusta, co wystarcza `ContractVariantsTest`, bo nie ma `@Nullable`.
- `SpaRulesTest.values()` i `rules.json` `values`: `targetPeriod` (`yesterday`, `7d`, `30d`) i `targetOrder` (`posts`, `name`), w kolejności enumów.
- `labels.ts`:
  - `targetPeriod: { yesterday: 'Wczoraj', '7d': '7 dni', '30d': '30 dni' }`;
  - `targetOrder: { posts: 'liczba postów', name: 'nazwa' }`.
- `rules.test.ts`: krotki `Exhaustive` dla obu unii.
- `src/api/targets.ts`:
  - typy `TargetPeriod`, `TargetOrder`, `TargetItem`, `TargetPage` (bez `?:`, `responseTypes.test.ts`);
  - `TARGETS_PAGE_SIZE = 50` (dopisany do kontroli limitów w `rules.test.ts`);
  - `fetchTargets(period, scope, q, order, page, size)` na wzór `fetchPosts` (`src/api/posts.ts:205-217`), wysyłające zawsze `period`, `scope` i `order`.
- `samples.ts`: `sampleTargetsPage: TargetPage` i wpis w `SAMPLES`.

#### 8. Mock i jego strażnik

**File**: `szczur-radar-web/dev/mock-api.js`, `szczur-radar-web/src/contract/mockApi.test.ts`

**Intent**: Mock odpowiada na `/api/targets` jak API, licząc z tych samych postów feedu, więc link `/posts?q=<klucz>` w testach prowadzi do postów celu.

**Contract**:
- **Obsługa `GET /api/targets`:**
  - okres liczony od `modes.now` w dniach warszawskich, jak w API; posty feedu (11–12.10) wpadają tylko w `30d`;
  - zakres z regułą jak `/api/posts`;
  - grupowanie po kluczu z regułą `AnchorText` (NFC, białe znaki, małe litery, wiodące `#`) i regułą pary (post, klucz);
  - `q`, `order`, `page` i `size` z limitami oraz 400 na złe wartości;
  - tryby `MODE` `loading`/`error`/`empty` jak `/api/posts`, bez nowego trybu; pod `empty` puste `items`, `total` 0 i `scopeCounts` 0/0.
- Nagłówek mocka opisuje trasę i to, że dane są tylko w `30d`.
- **`mockApi.test.ts`:**
  - wiersz `ROUTES` z `targets-page.json`, zbiorami `targetPeriod`, `targetOrder`, `postScope` i `targetKind`, pobierający strony `30d` w obu zakresach;
  - trasa dopisana do wierszy limitów strony (:586-602);
  - wiersze `ROWS` dla złych wartości;
  - przypadek `MODE: empty` dla `/api/targets` (puste `items`, `scopeCounts` 0/0), obok przypadków `empty` innych tras (:756-790), i trasa w ręcznej liście `loading` (:952-974);
  - niezmiennik danych: w każdym wierszu Posty = suma koszyków, a w `30d` liczba postów każdego klucza równa liczbie postów `/api/posts?q=<klucz>&scope=…`, których cel ma ten klucz.

#### 9. Scenariusz PR env

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/scenario/PrEnvScenariosIT.java`, `context/deployment/deploy-plan.md` (mapa kroków S-31, w fazie 4)

**Intent**: Krok kontroli „katalog liczy cele prawdziwego przebiegu” jest powtarzalny w CI na nagranych dniach, zamiast klikania w PR env.

**Contract**: Po zakończonym przebiegu scenariusza (`MutableClock` na `NOW = 2026-10-29T10:00:00Z`, `:116`; posty Reddita z 2026-10-27 = D-2, posty Wykopu z 2026-10-01 = D-28, `WykopMapper:30,68`):
- `GET /api/targets?period=30d&scope=all` obejmuje oba źródła i daje:
  - niepustą listę;
  - w każdym wierszu Posty = suma koszyków;
  - sumę `posts` po wierszach ≥ liczba postów z celami;
  - `scopeCounts.all` = liczba postów z najnowszą oceną `ok` i `published_at` w oknie 30 dni (posty obu źródeł).
- `GET /api/targets?period=7d&scope=all` to granica okresu na prawdziwych danych: `scopeCounts.all` = liczba postów Reddita, a żaden wiersz nie pochodzi wyłącznie z postów Wykopu.

#### 10. Pomiar kosztu

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/FeedScopeCostProbe.java`, `context/changes/target-catalog/evidence/targets-cost.md` (nowy)

**Intent**: Liczby kosztu katalogu przed merge'em, na zapytaniach z repozytorium, wzorem S-52.

**Contract**:
- Probe dostaje zapytanie `TARGET_STANCES` i zliczanie okresu dla okna 30 dni przy 20 tys. i 100 tys. postów. Jego `literal()` (:335-343) cytuje tylko `String`, a resztę wstawia przez `toString()`, więc granice okna idą jako tekst z `CAST(... AS timestamptz)` albo `literal()` dostaje obsługę `Instant`. `published_at` jest rozłożone na tyle dni, żeby okno 30 dni objęło znaną część wierszy (np. ~270 postów dziennie).
- Wyniki `EXPLAIN (ANALYZE, BUFFERS)` (czas, rodzaj skanu, użyty indeks), czas przejścia strumienia i grupowania w Javie, wersja Postgresa i SHA trafiają do `evidence/targets-cost.md`.
- Próg decyzji jak w S-52: 300 ms dla całego żądania przy 20 tys. postów. Czas całego żądania (zapytanie, strumień, grupowanie, liczby zakresu) dla okna 30 dni przy 20 tys. postów stoi w pliku jako linia `request_ms_20k_30d: <liczba>`, którą czyta kryterium 1.7.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi w całości, w tym nowe testy, `ContractRoutesIT`, `ContractVariantsTest`, `SpaRulesTest`, `AuthorizationCompletenessIT` i `PrEnvScenariosIT`: `cd szczur-radar-api && ./mvnw -B verify`
- Testy mutacyjne przechodzą z `TargetTally` w `targetClasses`: `cd szczur-radar-api && ./mvnw -B -Pmutation test`
- Testy jednostkowe SPA przechodzą, w tym `shapes.test.ts`, `rules.test.ts`, `mockApi.test.ts` i `responseTypes.test.ts`: `cd szczur-radar-web && npm test`
- Typy i build SPA przechodzą: `cd szczur-radar-web && npm run build`
- Pomiar kosztu jest zapisany z liczbami dla 20 tys. i 100 tys. postów: `( cd szczur-radar-api && ./mvnw -Pmeasurement test -Dtest=FeedScopeCostProbe ) && test -s context/changes/target-catalog/evidence/targets-cost.md`
- Test reguły różnych koszyków w `TargetTallyTest` jest czerwony na swoim złamaniu (koszyk drugiego celu nadpisuje pierwszy). Złamanie i czerwony wynik są w `evidence/breaks.md`.
- Koszt całego żądania dla okna 30 dni przy 20 tys. postów mieści się w progu 300 ms. Pomiar zapisuje go w `evidence/targets-cost.md` jedną linią `request_ms_20k_30d: <liczba>`: `grep -E '^request_ms_20k_30d: [0-9]+(\.[0-9]+)?$' context/changes/target-catalog/evidence/targets-cost.md | awk -F': ' '{ok = ($2 <= 300)} END {exit !(NR == 1 && ok)}'`

**Implementation Note**: Gdy kryterium progu kosztu jest czerwone, zatrzymaj się przed fazą 2. Właściciel decyduje na podstawie `evidence/targets-cost.md`, czy S-57 zostaje bez projekcji. Przy zielonym kryterium faza 2 zaczyna się bez zatrzymania.

---

## Faza 2: Komponenty: pasek proporcji i grupa opcji

### Overview

Dwa nowe wspólne komponenty z projektu, każdy na kitchen sinku ze wzorcami F-06, zanim użyje ich ekran.

### Changes Required:

#### 1. Pasek proporcji

**File**: `szczur-radar-web/src/components/ProportionBar.vue`, `ProportionBar.test.ts` (nowe)

**Intent**: Udział stanowisk wobec celu jako pasek z opisem liczbami, wspólny dla katalogu, karty celu (S-58) i przeglądu (S-59). Wygląd i dostępność według `ui-design.md:456` i `components.html#c-pasek-proporcji`.

**Contract**:
- Props: `bullish`, `bearish`, `other` (liczby), `target` (nazwa do opisu).
- `role="img"` z `aria-label` „Stanowiska wobec {target}: N wzrostowe/wzrostowych, …” przez `plural()`, w tej samej odmianie co tekst obok.
- Segmenty proporcjonalne. Kolory z ról projektu dla wzrostowych, spadkowych i pozostałych, takich jak w arkuszu komponentów. Nowa rola koloru wymaga pary w `src/contrastPairs.json` i w projekcie.
- Przy wszystkich zerach: pusty pasek i napis „Brak stanowisk”.
- Bez literałów kolorów i wartości spoza skali: plik trafia na listę `CLEANED` w `src/styleContract.test.ts`.

#### 2. Grupa opcji

**File**: `szczur-radar-web/src/components/OptionGroup.vue`, `OptionGroup.test.ts` (nowe)

**Intent**: Grupa przycisków przełączających jedną z kilku wartości („Okres”), w tym samym wyglądzie co `ScopeSwitch`, ale z opcjami z propsów.

**Contract**:
- `v-model` z wartością typu ogólnego, `options: { value, label }[]`, `label` (nazwa grupy), `disabled`.
- `role="group"` z `aria-label`, przyciski z `aria-pressed`.
- Emituje tylko przy wyborze innej opcji.
- Style przez te same tokeny co `ScopeSwitch`. `ScopeSwitch` zostaje bez zmian, bez refaktoru, żeby nie ruszać jego wzorców.
- Plik trafia na `CLEANED`.

#### 3. Kitchen sink i wzorce

**File**: `szczur-radar-web/src/views/KitchenSinkView.vue`, `szczur-radar-web/visual/targets.ts` (`STATES`), `visual/__screenshots__/**`

**Intent**: Każdy wariant nowych komponentów jest widoczny i pilnowany wzorcem.

**Contract**:
- Sekcja „Pasek proporcji”: przewaga wzrostowych, przewaga spadkowych, same pozostałe, jeden post, wszystkie zera (pusty pasek z „Brak stanowisk”).
- Sekcja „Grupa opcji”: „Okres” z wybranym „7 dni” i wyłączona grupa.
- `STATES`: hover i focus opcji grupy, jak `state-*` przełącznika zakresu.
- Wzorce przez `npm run visual:update`. Pierwszy przebieg z nowym celem jest raz czerwony, co jest znaną cechą strażnika.

### Success Criteria:

#### Automated Verification:

- Testy jednostkowe SPA przechodzą, w tym `ProportionBar.test.ts`, `OptionGroup.test.ts` i `styleContract.test.ts`: `cd szczur-radar-web && npm test`
- Typy i build przechodzą: `cd szczur-radar-web && npm run build`
- Testy wizualne i axe przechodzą, z nowymi wzorcami sekcji „Pasek proporcji” i „Grupa opcji” i bez osieroconych: `cd szczur-radar-web && npm run visual:docker`
- Kontrast nowych par przechodzi, gdy doszła rola koloru: `node tools/design-check/design-check.mjs app`

---

## Faza 3: Ekran „Cele”

### Overview

Ekran `/targets` składa API i komponenty według kontraktu E2E `targets` (z decyzjami planu). Nawigacja dostaje „Cele”.

### Changes Required:

#### 1. Route i nawigacja

**File**: `szczur-radar-web/src/router/index.ts`, `index.test.ts`, `src/components/AppShell.vue`, `AppShell.test.ts`, `AppBar.test.ts`, `src/views/KitchenSinkView.vue` (demo `AppBar`, :200-235), `visual/targets.ts` (stan `navigationLink`, :497-502), `dev/mock-api.js` (nagłówek, ~:143)

**Intent**: Ekran ma własny adres i pozycję nawigacji między „Posty” a „Panel admina” (`ui-design.md:117,136`).

**Contract**:
- `AppSection` = `'posts' | 'targets' | 'admin'`.
- Dziecko powłoki `{ path: 'targets', name: 'targets', component: TargetsView, meta: { section: 'targets', column: 'wide' } }`.
- `AppShell` dodaje `{ label: 'Cele', name: 'targets', section: 'targets' }` po „Posty”.
- Testy z listą nawigacji dostają „Cele”, a `index.test.ts` nowe wiersze ścieżki i kolumny.
- Demo `AppBar` na kitchen sinku (`postsItem`, `adminItem`, warianty `bars`) dostaje pozycję „Cele”, więc zmieniają się wzorce sekcji „Pasek aplikacji”. Stan `navigationLink` (hover i fokus nieaktualnej pozycji paska) zostaje na „Panel admina”, chyba że zmiana demo przesunie tę pozycję; wtedy jego wzorce też się zmieniają.
- Nagłówek mocka opisuje pozycję „Cele” i trasę `/api/targets`.

#### 2. Stan w adresie

**File**: `szczur-radar-web/src/targetsQuery.ts`, `targetsQuery.test.ts` (nowe)

**Intent**: Okres, zakres, nazwa, kolejność i strona żyją w adresie. Domyślne wartości nie zostawiają klucza.

**Contract**:
- Funkcje czytające i zapisujące `period`, `order`, `q` (przez `normalizeQuery` z `src/feedFilter.ts`), `scope` (przez `scopeFromQuery`/`scopeToQuery`) i `page` (przez `pageFromQuery`).
- Nieznana wartość daje domyślną. Domyślne `7d`, `posts` i `investment` nie piszą klucza.
- Zmiana okresu, zakresu, nazwy albo kolejności zeruje stronę.

#### 3. Widok

**File**: `szczur-radar-web/src/views/TargetsView.vue`, `TargetsView.test.ts` (nowe)

**Intent**: Ekran według prototypu `targets.html` i kontraktu E2E `targets`, na wzorcu `FeedView`: odrzucanie spóźnionych odpowiedzi, `shown`, stany i fokus.

**Contract**:
- **Nagłówek:** `PageHeader` „Cele” z podtytułem „{N} {cel/cele/celów} w postach z {okres}” (`plural`). Okres to „wczoraj”, „ostatnich 7 dni” albo „ostatnich 30 dni”, a daty `from`–`to` stoją w `title`/opisie.
  - *Odchylenie przyjęte w przeglądzie implementacji (2026-12-08, `reviews/impl-review.md` F3):* daty `from`–`to` są tylko w ukrytym podpisie tabeli („…, ostatnie 7 dni (01.12–07.12.2026)”), jak w prototypie `targets.html:138`, który dat nie pokazuje. Atrybutu `title` nie ma, bo nie jest dostępny z klawiatury ani dla czytnika. Widoczne daty to ewentualna decyzja właściciela przy galerii (4.5).
- **Narzędzia (`#tools`):** `ScopeSwitch` (liczby z `scopeCounts`, `null` przy ładowaniu) i `OptionGroup` „Okres” z etykietami `targetPeriod`.
- **Pasek nad tabelą:**
  - `input type="search"` z `aria-label` „Szukaj celu” i placeholderem „Szukaj celu po nazwie”. Wpisywanie zmienia adres przez `router.replace` po 300 ms bez zmian, żeby nie zaśmiecać historii; pozostałe zmiany idą przez `router.push`.
  - `AppButton` z ikoną `i-arrow-down-up` i tekstem „Kolejność: {etykieta}”, który przełącza `posts` ↔ `name`; bez `aria-expanded`, bo nie otwiera menu.
- **Tabela:**
  - `DataTable` z ukrytym podpisem „Cele z liczbą postów i udziałem stanowisk, {okres}”;
  - kolumny „Cel”, „Posty”, „Wzrostowe”, „Spadkowe”, „Pozostałe”, „Udział”;
  - `th scope="row"` z odnośnikiem `RouterLink` o nazwie celu do `{ name: 'posts', query: { q: key, ...scopeToQuery(scope) } }` i etykietą rodzaju obok;
  - liczby w `td.num`, zera z klasą `zero`;
  - „Udział” to `ProportionBar`.
- **Pod tabelą:** zdanie „Pozostałe to stanowiska neutralne, mieszane, niejasne i posty bez stanowiska wobec celu.” (`targets.html:183`).
- **Strony:** `PagerNav` z `labels="order"`.
- **Stany:**
  - `LoadingState shape="rows"`;
  - `ErrorState` z ponowieniem;
  - `EmptyState`: brak celów w okresie („Brak celów w tym okresie”, z przyciskiem zmiany na „30 dni”, gdy okres jest krótszy) oraz brak dopasowania nazwy (z przyciskiem wyczyszczenia);
  - strona za końcem jak w `FeedView`.
- Ukryta linia `role="status"` z liczbą celów.
- **Fokus:** zmiana strony, okresu, zakresu i kolejności przenosi fokus na nagłówek (`after='heading'`), a wpisywanie nazwy go nie rusza.
- Plik trafia na `CLEANED`.

#### 4. Testy E2E

**File**: `szczur-radar-web/e2e/targets.spec.ts` (nowy), `e2e/shell.spec.ts`

**Intent**: Przepływy z kontraktu E2E `targets`, każdy test nazwany po ryzyku (NFR `prd.md:328`).

**Contract**:
- Wejście przez nawigację „Cele”: `aria-current="page"`, nagłówek 1 „Cele”, grupy „Zakres postów” i „Okres”.
- Domyślne „7 dni” daje pusty stan. „30 dni” daje tabelę, a w adresie jest `period=30d`.
- Wpisanie nazwy zostawia pasujące cele.
- „Kolejność” zmienia porządek wierszy i adres.
- Strony „Poprzednie”/„Następne”.
  - *Odchylenie przyjęte w przeglądzie implementacji (2026-12-08, `reviews/impl-review.md` F5):* 11 celów atrapy mieści się na jednej stronie 50, więc pasek stron się nie pokazuje. E2E sprawdza stronę za końcem (`targets.spec.ts:125-138`). Kroki „Poprzednie”/„Następne” sprawdza `TargetsView.test.ts`. Bez nowego trybu atrapy.
- Klik nazwy celu prowadzi do `/posts?q=<klucz>` ze znacznikiem „Cel: <klucz>”.
- „Wszystkie” zmienia liczby w przełączniku, a tabela zostaje.
- Stany ładowania i błędu przez tryby `MODE`.
- `shell.spec.ts`: `SCREENS` i pętla nawigacji z „Cele”.

#### 5. Wzorce widoków

**File**: `szczur-radar-web/visual/targets.ts` (`VIEWS`), `visual/__screenshots__/**`

**Intent**: Wygląd ekranu w czterech projektach pilnują wzorce F-06 i axe.

**Contract**: Nowe wpisy `VIEWS`:
- `view-targets`: `/targets?period=30d`, gotowość po wierszach i liczbach przełącznika oraz `freshnessLoaded`;
- `view-targets-empty`: `/targets`;
- `view-targets-loading`;
- `view-targets-error`.

Istniejące wzorce widoków zmieniają się przez nową pozycję „Cele” w pasku: wszystkie 14 widoków po zalogowaniu × 4 projekty = 56 plików (`view-admin*`, `view-post`, `view-posts*`, `view-run`), do tego sekcja „Pasek aplikacji” kitchen sinka. Opis PR wymienia te grupy zmian.

### Success Criteria:

#### Automated Verification:

- Testy jednostkowe SPA przechodzą, w tym `targetsQuery.test.ts`, `TargetsView.test.ts`, `index.test.ts`, `AppShell.test.ts` i `styleContract.test.ts`: `cd szczur-radar-web && npm test`
- Typy i build przechodzą: `cd szczur-radar-web && npm run build`
- Testy E2E przechodzą, w tym `targets.spec.ts` i `shell.spec.ts`: `cd szczur-radar-web && npm run e2e`
- Testy wizualne i axe przechodzą z nowymi wzorcami `view-targets*` i zaktualizowanym paskiem, bez osieroconych i brakujących: `cd szczur-radar-web && npm run visual:docker`
- Test E2E przejścia do postów celu jest czerwony na swoim złamaniu (odnośnik bez `q`). Złamanie i czerwony wynik są w `evidence/breaks.md`.

---

## Faza 4: Domknięcie i weryfikacja

### Overview

Dokumenty mówią to samo co kod. Agent sprawdza ekran na prawdziwym API w PR env, a właściciel ocenia zrzuty obok prototypu.

### Changes Required:

#### 1. Dokumentacja

**File**: `context/foundation/ui-design.md`, `context/foundation/roadmap.md`, `tools/render_roadmap_svg.py` i `docs/visuals/roadmap.svg`, `REPOSITORY_GUIDELINES.md`, `context/deployment/deploy-plan.md`

**Intent**: Następny agent (S-58, S-59) znajdzie `TargetTally`, `TargetCatalog`, `ProportionBar` i `OptionGroup`, a projekt i roadmapa nie przeczą decyzjom tego planu.

**Contract**:
- **`ui-design.md`** (edycje do akceptacji właściciela w opisie PR):
  - okres „Wczoraj”, „7 dni”, „30 dni” zakończony na wczoraj, domyślnie 7 dni, bez progu (:519, :580, :726);
  - kolejności „liczba postów” i „nazwa” (:580); przycisk „Kolejność: …” przełącza między nimi, bez menu i bez `aria-expanded`;
  - przejście z nazwy celu do `/posts?q=<klucz>` do czasu S-58 (:580);
  - kolumna trybów atrapy wiersza `targets` (:580): „`MODE` (`data`, `loading`, `error`, `empty`); dane tylko w `30d`” zamiast „nowy tryb dla katalogu”;
  - nowy komponent „Grupa opcji” w listach komponentów (:389, :684);
  - wiersz S-57 w tabeli testów (:598-610) jako wykonany.
- **`roadmap.md`:**
  - linia Risk S-57 (:387): „#orlen” łączy się z „Orlen” według `prd.md:140`;
  - Open Question 1 (:456): lokalizacja produkcji sprawdzona 2026-10-18 (`deploy-plan.md:707`);
  - Unknowns S-57 rozstrzygnięte decyzjami tego planu.
  
  Każda zmiana `roadmap.md` (także status S-57: dziś `planning` w roadmapie, a `proposed` w `render_roadmap_svg.py:246`) trafia do danych `tools/render_roadmap_svg.py`, po czym `python3 tools/render_roadmap_svg.py` generuje `docs/visuals/roadmap.svg` na nowo.
- **`REPOSITORY_GUIDELINES.md`:**
  - opis `posts` w strukturze projektu: katalog celów (`TargetTally`, `TargetCatalog`, `GET /api/targets`, okresy, reguła pary, `scopeCounts`);
  - lista komponentów: `ProportionBar`, `OptionGroup`;
  - route `targets` w opisie SPA.
- **`deploy-plan.md`:**
  - sekcja „S-57: katalog celów (target-catalog)” z linią „**Status:** delivered by PR #N; production verification and closure in issue #189.”;
  - po merge'u: `EXPLAIN (ANALYZE, BUFFERS)` zapytań z `evidence/targets-cost.md` na produkcji, tylko do odczytu, z progiem 300 ms; wynik jako komentarz w #189;
  - wiersz w mapie kroków S-31 (scenariusz z fazy 1).

#### 2. Kontrola w PR env i galeria

**File**: opis PR, galeria jako Artifact, `context/changes/target-catalog/evidence/pr-env/README.md` (nowy)

**Intent**: Katalog działa na prawdziwym API i prawdziwych postach, a właściciel ocenia wygląd obok prototypu (pamięć `ui-decisions-by-pictures`).

**Contract**:
- Galeria zestawia `view-targets*`, sekcje „Pasek proporcji” i „Grupa opcji” oraz pasek z „Cele” z `ui-design/screens/targets-*`, w obu motywach, przy 375 i 1280 px.
- Opis PR wymienia zmienione grupy wzorców i edycje `ui-design.md` do akceptacji, z `Refs #189`.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi: `cd szczur-radar-api && ./mvnw -B verify`
- Testy jednostkowe, E2E i wizualne przechodzą: `cd szczur-radar-web && npm test && npm run e2e && npm run visual:docker`
- CI na PR jest zielone, w tym `web-e2e` (krok wizualny), `mutation` i `web-container-smoke`: `gh pr checks`
- W PR env katalog działa na prawdziwym API. Po wdrożeniu sprawdzanego commita agent wykonuje kontrolę w Chromium przez `playwright-cli`:
  1. Zakłada jednorazowe konto admina i uzyskuje sesję według `lessons.md` („W PR env agent sam zakłada jednorazowe konto admina…”). Sekrety są tylko w zmiennych powłoki i w pliku w scratchpadzie, usuniętym po kontroli.
  2. Gdy `GET /api/targets?period=30d&scope=all` daje `scopeCounts.all = 0`, uruchamia jednodniowy przebieg `POST /api/admin/pipeline-runs` dla D-1 i czeka na jego koniec. Id, status i liczby trafiają do wyniku.
  3. Otwiera „Cele” z nawigacji. Tabela ma wiersze, a w każdym wierszu Posty = suma koszyków.
  4. Dla jednego wiersza porównuje liczbę „Posty” z postami `/api/posts?q=<klucz>&scope=all&size=100` (wszystkie strony), które mają `publishedAt` w dniach warszawskich `[from, to]` z odpowiedzi katalogu i cel normalizujący się do tego klucza. Muszą być równe. Różnica jest dopuszczalna tylko z przyczyn znanych z `research.md:235` (forma kotwicy, której `ILIKE` nie znajdzie: podwójny biały znak, NFD); wtedy wynik nazywa konkretny cel i przyczynę, a kontrolę powtarza dla innego wiersza.
  5. Przełącza okres i kolejność. Adres i liczby się zmieniają.
  6. Klika nazwę celu i trafia na `/posts?q=<klucz>` ze znacznikiem.
  7. Przy 375 px `scrollWidth <= 375` poza ramką tabeli.
  
  Wyniki bez sekretów trafiają do `evidence/pr-env/README.md`.

#### Manual Verification:

- Właściciel akceptuje wygląd katalogu, paska proporcji i grupy opcji w galerii obok prototypu `targets` (jasny i ciemny, 375 i 1280 px)
- Właściciel akceptuje edycje `ui-design.md` (Wczoraj zamiast Dziś, kolejności, przejście do postów, „Grupa opcji”)

---

## Testing Strategy

### Unit Tests:

- `TargetTallyTest`: normalizacja i odmiany, koszyki 6 kierunków, `hedged`, reguła pary (post, klucz) z różnymi koszykami w obu kolejnościach, nazwa i rodzaj z remisami, pusty klucz, posty pasujące do predykatu, filtr nazwy, oba porządki z remisami i strona za końcem.
- `TargetPeriodTest`: daty trzech okresów.
- `ProportionBar.test.ts`: opis liczbami z odmianą, zera i „Brak stanowisk”.
- `OptionGroup.test.ts`: `aria-pressed`, emisja tylko przy zmianie, wyłączenie, nazwa grupy.
- `targetsQuery.test.ts`: odczyt i zapis, wartości nieznane i domyślne, zerowanie strony.
- `TargetsView.test.ts`: żądanie z parametrów adresu, stany, fokus, opóźnione wpisywanie, link do postów z zakresem, podtytuł z odmianą.
- Strażnicy: `shapes.test.ts`, `rules.test.ts`, `mockApi.test.ts` (trasa, limity, niezmienniki), `responseTypes.test.ts`, `styleContract.test.ts`.

### Integration Tests:

- IT trasy: granice dni warszawskich, najnowsza ocena `ok`, zakres i `scopeCounts`, `q` z normalizacją, obie kolejności z polskimi literami, strona za końcem, odmowy 400, plik kontraktu.
- `PrEnvScenariosIT`: katalog na postach prawdziwego przebiegu.
- `ContractRoutesIT`, `ContractVariantsTest`, `SpaRulesTest`, `AuthorizationCompletenessIT` bez wpisów poza `SHAPES` i dwoma enumami.
- E2E `targets.spec.ts` i `shell.spec.ts`, wzorce F-06 i axe.

### Manual Testing Steps:

1. Właściciel ogląda galerię: tabela 30 dni, pusty katalog, ładowanie, błąd, pasek proporcji we wszystkich wariantach, grupa „Okres”.
2. Po merge'u właściciel wykonuje `EXPLAIN` z runbooka S-57 na produkcji i wpisuje wynik w #189.

## Performance Considerations

- Okno ogranicza indeks `ix_posts_stage_published (stage, published_at DESC, id DESC)`. Na każdy post okna przypada jeden odczyt `ix_assessments_post_latest`.
- Szacunek z badania przy ~270 postach dziennie: 7 dni to ~1,9 tys. postów i ~2,5 tys. wierszy celów, 30 dni to ~8,1 tys. postów i ~11 tys. wierszy, czyli dziesiątki ms. Wartość sprzed Reddita, więc dziś postów jest więcej.
- Grupowanie w Javie trzyma w pamięci jedną mapę kluczy z postami okna (dziesiątki tysięcy wpisów przy 30 dniach). Strumień nie trzyma wierszy.
- Faza 1 mierzy koszt na 20 tys. i 100 tys. postów z progiem 300 ms, a po merge'u produkcję mierzy właściciel.
- Przy przekroczeniu lekarstwem jest projekcja z odłożonej pozycji roadmapy (`roadmap.md:483`), jako osobna zmiana.

## Migration Notes

Brak migracji schematu i danych. Nowa trasa niczego nie zmienia w istniejących odpowiedziach, a tekst zapytań feedu zostaje ten sam.

## References

- Badanie: `context/changes/target-catalog/research.md`.
- PRD: `context/foundation/prd.md:116,140,292-294,374`.
- Projekt UI: `context/foundation/ui-design.md:103,117,125,136,389,444,456,519,522,545,580,598-610,684,705,726`; prototyp `ui-design/prototypes/screens/targets.html:136-183`; `components.html#c-pasek-proporcji`.
- Roadmapa: `context/foundation/roadmap.md:376-389,456,483`.
- Kontrakt V2: `context/foundation/llm-assessment/contract-v2.md:119-120,164,225,345,359`.
- Wzory planów: `context/archive/2026-12-02-investment-posts-by-default/plan.md` (S-52), `context/archive/2026-12-02-channel-as-target-quality/plan.md` (S-60).
- Kod:
  - `PostRepository.java:147-177`, `AssessmentRepository.java:116-152`, `AssessmentQuality.java:183-187,335-337`;
  - `AnchorText.java:36-40`, `ContractValueBinding.java:31-33`, `PostController.java:82-90,154`, `InternalPipelineRunController.java:85-86`;
  - `AssessmentQualityControllerIT.java:55,274-282`, `PostsApiIT.java:169,712`, `PostSeeds.java`, `PrEnvScenariosIT.java:116`;
  - `ContractRegistry.java:63-97`, `SpaRulesTest.java:93-123`, `pom.xml:256-278`;
  - `FeedView.vue:42-562`, `feedFilter.ts`, `api/posts.ts:187-217`, `ScopeSwitch.vue`, `PagerNav.vue`, `DataTable.vue`, `labels.ts:162-174`;
  - `router/index.ts:30-90`, `AppShell.vue:32-42`, `dev/mock-api.js:162,486,693-815`, `mockApi.test.ts:63,172,586-602,1015`, `visual/targets.ts:88-185,478`.
- Issue: #189.

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: API, kontrakt i koszt

#### Automated

- [x] 1.1 Backend przechodzi w całości, w tym nowe testy, `ContractRoutesIT`, `ContractVariantsTest`, `SpaRulesTest`, `AuthorizationCompletenessIT` i `PrEnvScenariosIT` — e53de7a
- [x] 1.2 Testy mutacyjne przechodzą z `TargetTally` w `targetClasses` — e53de7a
- [x] 1.3 Testy jednostkowe SPA przechodzą, w tym `shapes.test.ts`, `rules.test.ts`, `mockApi.test.ts` i `responseTypes.test.ts` — e53de7a
- [x] 1.4 Typy i build SPA przechodzą — e53de7a
- [x] 1.5 Pomiar kosztu jest zapisany z liczbami dla 20 tys. i 100 tys. postów — e53de7a
- [x] 1.6 Test reguły różnych koszyków w `TargetTallyTest` jest czerwony na swoim złamaniu — e53de7a
- [x] 1.7 Koszt całego żądania dla okna 30 dni przy 20 tys. postów mieści się w progu 300 ms — e53de7a

### Phase 2: Komponenty: pasek proporcji i grupa opcji

#### Automated

- [x] 2.1 Testy jednostkowe SPA przechodzą, w tym `ProportionBar.test.ts`, `OptionGroup.test.ts` i `styleContract.test.ts` — 28ca680
- [x] 2.2 Typy i build przechodzą — 28ca680
- [x] 2.3 Testy wizualne i axe przechodzą z nowymi wzorcami sekcji „Pasek proporcji” i „Grupa opcji” — 28ca680
- [x] 2.4 Kontrast nowych par przechodzi, gdy doszła rola koloru — 28ca680

### Phase 3: Ekran „Cele”

#### Automated

- [x] 3.1 Testy jednostkowe SPA przechodzą, w tym `targetsQuery.test.ts`, `TargetsView.test.ts`, `index.test.ts`, `AppShell.test.ts` i `styleContract.test.ts` — d17178d
- [x] 3.2 Typy i build przechodzą — d17178d
- [x] 3.3 Testy E2E przechodzą, w tym `targets.spec.ts` i `shell.spec.ts` — d17178d
- [x] 3.4 Testy wizualne i axe przechodzą z nowymi wzorcami `view-targets*` i zaktualizowanym paskiem — d17178d
- [x] 3.5 Test E2E przejścia do postów celu jest czerwony na swoim złamaniu — d17178d

### Phase 4: Domknięcie i weryfikacja

#### Automated

- [x] 4.1 Backend przechodzi — d766a77
- [x] 4.2 Testy jednostkowe, E2E i wizualne przechodzą — d766a77
- [x] 4.3 CI na PR jest zielone, w tym `web-e2e` (krok wizualny), `mutation` i `web-container-smoke` — d766a77
- [x] 4.4 W PR env katalog działa na prawdziwym API (kontrola agenta przez `playwright-cli`) — d766a77

#### Manual

- [x] 4.5 Właściciel akceptuje wygląd katalogu, paska proporcji i grupy opcji w galerii obok prototypu `targets` — zaakceptowane przez właściciela 2026-12-08
- [x] 4.6 Właściciel akceptuje edycje `ui-design.md` — zaakceptowane przez właściciela 2026-12-08
