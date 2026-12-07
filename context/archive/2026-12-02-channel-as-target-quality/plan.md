# S-60: miara „kanał jako cel” — plan implementacji

## Overview

Dodajemy trzecią miarę jakości ocen per źródło (FR-033, doprecyzowanie v4).

- **Co liczy:** udział celów z udanych prób z wywołaniem modelu, których znormalizowany `anchor.quote` równa się kanałowi posta (`posts.channel`).
- **Okno i minimum:** 7 dni warszawskich, minimum 500 celów.
- **Progi:** Wykop 1 %, Reddit 2 %.
- **Gdzie ją widać:** linia `channel 7d` w podsumowaniu nocy i trzecia miara na karcie części „Jakość ocen” panelu admina.
- **Sygnał:** przejście progu dołącza do tego samego jednego `ASSESSMENT_QUALITY` na noc.
- **Wzór:** miara języka z S-36.
- **Po co:** reguła kontraktu §6.4 („tagi kanału nigdy nie są celem”) ma dziś tylko straż promptu. Miara pilnuje widoków agregujących po celu (FR-037–FR-039) przy zmianie modelu.

## Current State Analysis

- **Dwie miary w jednym wzorze** (`szczur-radar-api/src/main/java/pl/szczurradar/api/posts/AssessmentQuality.java`):
  - nieudane próby (S-35): `window`, `crossed`;
  - tezy w innym języku (S-36): `languageWindow`, `languageCrossed`, liczone w Javie nad strumieniem z `AssessmentRepository.findModelStatements` (`AssessmentRepository.java:96-117`, `STATEMENTS_FETCH_SIZE = 500`);
  - wspólna reguła progu `status(whole, part, threshold, minimum)` (`:166-171`, ściśle ponad);
  - wspólne przejście bez stanu `crossed(...)` (`:237-253`) z oknem dnia poprzedniego `[D−7, min(start of D, now − 24 h))` (`:256-260`).
- **Progi** to pola enumu `Source` (`sources/Source.java:18,25`): `WYKOP(5, Language.PL, 2)`, `REDDIT(25, Language.EN, 30)`.
- **Podsumowanie nocy** (`pipeline/NightSummary.java`):
  - każda miara ma własną transakcję tylko do odczytu `measureRead` i przy błędzie jedną linię `<miara> 7d (…): unavailable (<klasa>)` (`:195-232`);
  - `Night` ma pola obu miar z inwariantem „unavailable ⇒ brak źródeł i przejść” (`:323-334`);
  - `text()` wypisuje linie jakości, potem języka (`:353-395`);
  - `qualityAlert()` łączy przejścia obu miar (`:408-420`).
- **Alarm:** `InternalPipelineRunController.nightlySummary` (`pipeline/api/InternalPipelineRunController.java:112-130`) wysyła `NIGHT_SUMMARY` i co najwyżej jeden `ASSESSMENT_QUALITY`. Opis eventu w `alerts/AlertEvent.java:30-32` wymienia dwie miary.
- **Panel:**
  - `GET /api/admin/assessment-quality` (`posts/api/AssessmentQualityController.java`): `QualityView` z `minAttempts`, `minTheses`; `SourceQualityView` z nullable `language` czytanym w `try/catch`;
  - SPA: `szczur-radar-web/src/api/quality.ts`, `src/views/admin/AdminQualityView.vue` (miary z listy `[failedMeasure, languageMeasure]`);
  - atrapa: `dev/mock-api.js:524-545`, tryb `QUALITY` z wartościami `data`, `few`, `nolang`, `none`, `error`.
- **Cele** leżą w `assessments.output -> 'targets'[] -> 'anchor' ->> 'quote'`. Anchor to obiekt `(document, field, quote)` (`agents/assessor/contract/Anchor.java`).
  - `posts.channel`: Wykop zawsze `gielda` (`sources/wykop/WykopPosts.java:24`); Reddit to nazwa subredditu bez `r/` w pisowni payloadu (`sources/reddit/RedditPosts.java:50-52`).
  - Normalizacji anchora nie ma w kodzie. FR-011a opisuje ją tylko w PRD (`context/foundation/prd.md:140`).
- **Produkcja** (odczyt 2026-12-03, `evidence/README.md`):
  - Wykop: okna 7 dni od 1395 do 5056 celów, udział 0,00–0,25 %;
  - Reddit: okna od 1677 do 2859 celów, udział 0,23–0,58 %;
  - forma `r/` nie wystąpiła;
  - na całej historii progi 1 % i 2 % nie przeszłyby ani razu.
- **PIT:** `pl.szczurradar.api.posts.AssessmentQuality*` jest w profilu `mutation` (`szczur-radar-api/pom.xml:264`), bez wpisów w `AcceptedMutants`. `text/` i `NightSummary` są poza profilem.

## Desired End State

- **Linia nocy.** Każde źródło z celem w oknie ma linię po wszystkich liniach języka:
  - `<source> channel 7d (<from>…<to>): channel as target X.X% of N targets; threshold T%`, z `; ABOVE THRESHOLD` ponad progiem;
  - poniżej 500 celów: `N targets, fewer than 500, threshold not checked`;
  - błąd odczytu celów daje jedną linię `channel 7d (<from>…<to>): unavailable (<klasa>)`, a linie jakości i języka zostają bez zmian.
- **Alarm.** Źródło, które przeszło próg dziś, a nie było ponad nim w oknie dnia poprzedniego, trafia do tego samego jednego `ASSESSMENT_QUALITY`. Jego część stoi po przejściach obu dotychczasowych miar:
  `<source>: channel as target X.X% of N targets in 7 days (<from>…<to>), above its threshold T% (the day before: Y.Y% of M targets | M targets, fewer than 500)`.
- **Trasa admina.** `GET /api/admin/assessment-quality` ma `minTargets: 500` i przy każdym źródle `channel: {targets, channelTargets, thresholdPercent, status}` albo `null`, gdy celów nie udało się odczytać.
- **Karta źródła** w „Jakość ocen (7 dni)” ma trzecią miarę „Kanał jako cel” we wzorze dwóch pozostałych, a stan karty uwzględnia trzecią miarę.
- **Jak to sprawdzić:** `./mvnw -B verify`, `./mvnw -B -Pmutation test`, `npm test`, `npm run build`, `npm run e2e`, `npm run visual:docker` zielone; w PR env linie `channel 7d` w logu crona i w temacie ntfy oraz trzecia miara na zrzucie części.

### Key Discoveries:

- Wzór do skopiowania 1:1 to miara języka: `AssessmentQuality.java:111-141,203-221`, `NightSummary.java:219-236`, `AssessmentQualityController.java:59-71`.
- Jeden alarm na noc to wymóg, nie wygoda. `OperatorAlertQueue` zrzuca ten sam event dla tego samego przebiegu w ciągu 10 min (`alerts/OperatorAlertQueue.java:56`), więc trzecia miara rozszerza `qualityAlert()`, a nie wysyła własnego eventu.
- Nowy `@Nullable` komponent rekordu odpowiedzi wymaga pliku kontraktu, w którym jest `null`, i takiego, w którym nie jest (`ContractVariantsTest`). Plik `assessment-quality-language-unavailable.json` to wzór dla nowego `assessment-quality-channel-unavailable.json`.
- `InternalPipelineRunIT` przypina `tools/pipeline-trigger/fixtures/api/nightly-summary.json`, a `tools/pipeline-trigger/test.sh:371-380` wymaga w logu crona linii `wykop quality 7d (` i `wykop language 7d (`.
- Scenariusz H `PrEnvScenariosIT` (`:483-510`) nie sprawdza linii miar. Scenariusze mają 96 celów, więc linia kanału da `fewer than 500`.

## What We're NOT Doing

- **Brak migracji, tabeli i zapisanego stanu.** Miara jest odczytem jak S-35 i S-36; nie trzeba też klasyfikacji w `tools/db-backup/tables.sh`.
- **Brak walidatora D16.** Nie odrzucamy oceny z celem równym kanałowi; miara tylko mierzy.
- **Brak grupowania katalogu celów (S-57).** S-60 daje wspólną funkcję FR-011a w `text/`, z której S-57 skorzysta. Samo grupowanie i jego SQL to S-57.
- **Brak osobnego eventu i `AttentionReason`.** Miara dołącza do istniejącego `ASSESSMENT_QUALITY`.
- **Brak składania diakrytyków i zdejmowania interpunkcji.** `giełda` nie jest kanałem `gielda`, a `#gielda.` nie jest naruszeniem.
- **Brak rozstrzygania kanału będącego nazwą aktywa** (np. przyszły r/Bitcoin: §6.4 kontra §6.3 kontraktu). Zostaje jako ryzyko w runbooku.
- **Brak dopisywania `text/` do profilu PIT.** `LanguageEvidence` też jest poza nim; funkcję pilnuje test z tabelą przypadków.
- **Brak zmian w `ui-design.md` i prototypie.** Projekt przewiduje tę miarę w części „Jakość ocen” w tym samym wzorze (`context/foundation/ui-design.md:146,729`).
- **Brak ponownego nagrania scenariuszy.** Miara nie zmienia kontraktu, źródła ani mapera.

## Implementation Approach

Kopiujemy kształt miary języka na każdej warstwie, w kolejności zależności:

1. obliczenie w `posts/` (z funkcją w `text/` i progiem w `Source`);
2. podsumowanie nocy i alarm;
3. trasa admina, kontrakt i SPA;
4. weryfikacja w PR env.

Każda faza kończy się zielonymi bramkami i jednym commitem.

Normalizacja to jedna czysta funkcja w `text/`, stosowana do obu stron porównania:

1. `Whitespace.normalize` (zbiór §10 kontraktu);
2. `toLowerCase(Locale.ROOT)`;
3. zdjęcie wiodących `#`;
4. ponowne `Whitespace.normalize`.

To jest normalizacja FR-011a. Porównanie z kanałem dokłada jeden krok: zdjęcie jednego wiodącego `r/` albo `/r/` (decyzja właściciela 2026-12-03, tylko w tej mierze). Potem porównuje się całe napisy.

## Critical Implementation Details

- **Kolejność i izolacja odczytów.** `NightSummary.of` czyta kolejno jakość, język, kanał, każdy w `measureRead`, i dopiero potem migawkę `REPEATABLE READ`. Błąd zapytania celów unieważnia całą transakcję Postgresa, więc odczyt celów nie może dzielić transakcji z językiem. Tak samo w trasie admina: odczyt celów jest osobnym wywołaniem z własnym `try/catch` (`open-in-view` jest wyłączone).
- **Strumień celów trzeba zamknąć,** tak jak strumień tez (`AssessmentQuality.java:137-141`), i czytać w otwartej transakcji: `@Transactional(readOnly = true)` na metodach okna i przejścia.
- **Rozmiar wiadomości ntfy.** `NightSummaryTest` pilnuje, że najdłuższy tekst nocy mieści się w `MAX_BYTES`, a trzecia linia na źródło go wydłuża. Test „every source failing with the longest error…” musi objąć także linie kanału ponad progiem.

## Phase 1: Miara w API

### Overview

Funkcja normalizacji, próg per źródło, zapytanie celów i obliczenie okna oraz przejścia, z testami zachowania, które zabijają mutanty PIT.

### Changes Required:

#### 1. Normalizacja anchora

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/text/AnchorText.java` (nowy), `src/test/java/pl/szczurradar/api/text/AnchorTextTest.java` (nowy)

**Intent**: Jedna definicja tekstu anchora FR-011a, wspólna dla S-60 i przyszłego S-57, oraz predykat „anchor nazywa kanał posta” z krokiem `r/`.

**Contract**: klasa narzędziowa `final` z dwiema metodami statycznymi.

- `normalize(String)`: kroki 1–4 z Implementation Approach.
- `namesChannel(String quote, String channel)`: `normalize` obu stron; po stronie anchora zdjęcie jednego `^/?r/` i ponowne przycięcie; `equals` całych napisów.

Javadoc cytuje `contract-v2.md` §6.4, `prd.md:140` i `prd.md:282`. Test z tabelą przypadków (`@ParameterizedTest`):

| anchor | kanał | wynik |
|---|---|---|
| `#gielda`, `gielda`, `Gielda`, `##gielda`, `# gielda`, ` gielda ` z NBSP | `gielda` | true |
| `r/stocks`, `/r/stocks`, `R/Stocks`, `Stocks` | `stocks` | true |
| `r/valueinvesting` | `ValueInvesting` | true |
| `giełda`, `giełdzie`, `#gielda.`, `gieldowe` | `gielda` | false |
| `value investing` | `ValueInvesting` | false |
| `stocks` | `investing` | false |
| `rr/stocks` | `stocks` | false |

Do tego `normalize` bez `r/`: `normalize("r/stocks")` = `r/stocks`. Tabela ma też przypadek `I` / `i` pod `Locale.ROOT`.

#### 2. Próg per źródło

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/sources/Source.java`, `src/test/java/pl/szczurradar/api/sources/SourceTest.java`

**Intent**: Trzecia stała źródła, wzorem `otherLanguageThresholdPercent`.

**Contract**: czwarty parametr konstruktora i akcesor `channelTargetThresholdPercent()`: `WYKOP(5, Language.PL, 2, 1)`, `REDDIT(25, Language.EN, 30, 2)`. Javadoc podaje dane z `context/changes/channel-as-target-quality/evidence/README.md`: okna Wykopa 0,00–0,25 %, Reddita 0,23–0,58 %, tańsze modele na nagraniach Wykopa 1,6–2,7 %. Próg to stała, więc zmiana oznacza PR. Javadoc enumu wymienia czwartą stałą wśród tych, bez których nowe źródło się nie kompiluje. `SourceTest` (dziś przypina progi przy `:16-26`) dostaje asercję `channelTargetThresholdPercent()`: Wykop 1, Reddit 2.

#### 3. Zapytanie celów

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/AssessmentRepository.java`, `posts/PostTarget.java` (nowy)

**Intent**: Strumień celów udanych prób modelu w oknie, z kanałem i źródłem posta, wzorem `findModelStatements`.

**Contract**:

- `default Stream<PostTarget> findModelTargets(Instant from, Instant until)` nad natywnym `findTargetsWith(status, resultSource, from, until)`;
- wiersze `(p.source, p.channel, t -> 'anchor' ->> 'quote')` z `CROSS JOIN LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(a.output -> 'targets') = 'array' THEN a.output -> 'targets' ELSE CAST('[]' AS jsonb) END) t`;
- warunki `a.status = :status`, `a.result_source = :resultSource`, okno `assessed_at`, `jsonb_typeof(t -> 'anchor' -> 'quote') = 'string'`;
- fetch size 500 (stała `TARGETS_FETCH_SIZE` albo wspólna z tezami);
- `record PostTarget(Source source, String channel, String quote)`.

Nie łączyć po `assessments.channel` — to trasa dostawcy LLM.

#### 4. Okno i przejście miary

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/AssessmentQuality.java`, nowe rekordy `posts/SourceChannel.java`, `posts/ChannelWindow.java`, `posts/ChannelCrossing.java`

**Intent**: Trzecia miara na tej samej regule progu i przejścia, z minimum 500 celów.

**Contract**:

- `public static final int MIN_TARGETS = 500`;
- `@Transactional(readOnly = true) ChannelWindow channelWindow(LocalDate to, ZoneId zone)` i `List<ChannelCrossing> channelCrossed(ChannelWindow tonight, Instant now, ZoneId zone)`, z tym samym oknem dnia poprzedniego co `languageCrossed`;
- `static List<SourceChannel> channels(Stream<PostTarget>)` liczy per źródło w kolejności `Source`; cel jest naruszeniem, gdy `AnchorText.namesChannel(quote, channel)`;
- status: `status(targets, channelTargets, source.channelTargetThresholdPercent(), MIN_TARGETS)`;
- przejście przez istniejące generyczne `crossed(...)`;
- rekordy:
  - `SourceChannel(Source source, long targets, long channelTargets, int thresholdPercent, QualityStatus status)`;
  - `ChannelWindow(LocalDate from, LocalDate to, List<SourceChannel> sources)`;
  - `ChannelCrossing(SourceChannel tonight, @Nullable SourceChannel before)`.

Javadoc klasy mówi o trzech miarach.

#### 5. Testy

**File**: `src/test/java/pl/szczurradar/api/posts/AssessmentQualityTest.java`, `posts/AssessmentQualityIT.java`

**Intent**: Zachowanie nowej miary przypięte tak, żeby PIT nie zostawił żywego mutanta w `AssessmentQuality*`.

**Contract**:

- **Test jednostkowy:**
  - 499 celów → `not_enough_data`;
  - 500 celów → próg sprawdzany;
  - równość progu (5 z 500 przy 1 %) to `ok`, 6 z 500 to `above_threshold`;
  - per źródło w kolejności `Source`, z progiem źródła (Reddit 2 %);
  - naruszenie tylko przez `namesChannel`;
  - przejście: ponad dziś i nie ponad wczoraj, poniżej minimum wczoraj, ponad dwie noce z rzędu bez przejścia;
  - okno i okno dnia poprzedniego;
  - strumień zamknięty.
- **IT:** okno po dniach warszawskich z zasianymi ocenami z celami:
  - `#gielda` na Wykopie, `r/stocks` na `stocks`;
  - cel spoza okna;
  - próba `failed` i próba prefiltra pominięte;
  - `targets` niebędące tablicą i `quote` niebędący tekstem pominięte.

### Success Criteria:

#### Automated Verification:

- Testy jednostkowe i ITs zielone: `cd szczur-radar-api && ./mvnw -B verify`
- PIT bez nowych żywych mutantów i bez nowych wpisów w `AcceptedMutants`: `cd szczur-radar-api && ./mvnw -B -Pmutation test`
- `AnchorTextTest` przechodzi z tabelą przypadków (w tym `r/stocks` → true, `giełda` → false): `./mvnw -B -Dtest=AnchorTextTest test`

---

## Phase 2: Noc i alarm

### Overview

Linie `channel 7d` w podsumowaniu nocy, ich przejścia w `ASSESSMENT_QUALITY`, fixture i asercje crona, scenariusz H oraz dokumentacja.

### Changes Required:

#### 1. Trzeci odczyt i linie nocy

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/NightSummary.java`

**Intent**: Miara kanału czytana po języku, we własnej transakcji `measureRead`, z własną linią `unavailable`. Jej linie stoją po wszystkich liniach języka.

**Contract**:

- `channel(LocalDate, Instant)` → prywatny rekord `NightChannel(ChannelWindow window, List<ChannelCrossing> crossed, @Nullable String unavailable)`; przy `RuntimeException` log `ERROR` i puste okno tych samych dni;
- `Night` dostaje `ChannelWindow channel, List<ChannelCrossing> channelCrossed, @Nullable String channelUnavailable` z tym samym inwariantem w kompaktowym konstruktorze;
- `channelLine(SourceChannel, ChannelWindow)` z formatem z Desired End State;
- `qualityAlert()` dodaje części kanału (`channelCrossingText`) po częściach języka;
- javadoc klasy z przykładem linii.

#### 2. Opis eventu

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/alerts/AlertEvent.java`

**Intent**: Opis `ASSESSMENT_QUALITY` wymienia trzecią miarę i mówi, co sprawdzić.

**Contract**: opis rozszerzony o „or of targets equal to their post's channel” i o wskazówkę: cele postów na ich stronach, prompt i model. Priorytet bez zmian (4).

#### 3. Testy nocy i trasy

**File**: `src/test/java/pl/szczurradar/api/pipeline/NightSummaryTest.java`, `pipeline/NightSummaryIT.java`, `pipeline/api/InternalPipelineRunIT.java`

**Intent**: Format i zachowanie trzeciej miary przypięte tak jak dwóch pozostałych.

**Contract**:

- **`NightSummaryTest`:**
  - linia kanału w każdym stanie (`ok`, `ABOVE THRESHOLD`, `fewer than 500`);
  - kolejność: jakość, język, kanał;
  - `channel 7d … unavailable` obok linii dwóch pozostałych miar;
  - `qualityAlert()` z samym kanałem i z trzema miarami naraz;
  - najdłuższy tekst nocy z liniami kanału ponad progiem nadal w `MAX_BYTES`.
- **`NightSummaryIT`:** linie kanału z zasianych celów, jedno źródło przechodzi, drugie jest ponad dwie noce z rzędu.
- **`InternalPipelineRunIT`:**
  - zwrócony tekst z linią kanału;
  - `ASSESSMENT_QUALITY` raz dla przejścia samego kanału;
  - noc z odczytem celów rzucającym wyjątek (szpieg `AssessmentRepository.findModelTargets`) ma linię `channel 7d … unavailable`, linie jakości i języka oraz alarm innej miary.

#### 4. Plik crona i jego test

**File**: `tools/pipeline-trigger/fixtures/api/nightly-summary.json`, `tools/pipeline-trigger/test.sh`, `tools/pipeline-trigger/README.md`

**Intent**: Odpowiedź API przypięta w `InternalPipelineRunIT` ma linię kanału, a test crona wymaga jej w logu.

**Contract**:

- fixture zmienia się razem z danymi zasianymi w IT, np. `wykop channel 7d (2026-10-20…2026-10-26): channel as target 0.2% of 600 targets; threshold 1%`;
- w `log_has_the_summary` dochodzi `log_says "$1" "trigger: summary: wykop channel 7d ("` i aktualizacja komentarza nad nią;
- przykład w README crona.

#### 5. Scenariusz H

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/scenario/PrEnvScenariosIT.java`

**Intent**: Krok weryfikacji „noc ma linie miar” odtworzony na atrapach (reguła S-31) zamiast klikania w PR env.

**Contract**: w `theCronsNightEndsWithItsSummaryInTheTopic` tekst ma linie `wykop quality 7d (`, `wykop language 7d (`, `wykop channel 7d (` i to samo dla `reddit`, w tej kolejności. Linia kanału jest w stanie `fewer than 500` (96 celów w scenariuszach). `ASSESSMENT_QUALITY` nadal nie jest tu sprawdzany (javadoc `:86-89`).

#### 6. Dokumentacja

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/CLAUDE.md`, `szczur-radar-api/src/main/java/pl/szczurradar/api/sources/CLAUDE.md`, `REPOSITORY_GUIDELINES.md`, `context/deployment/deploy-plan.md`, `context/foundation/prd.md`

**Intent**: Opisy podsumowania nocy, `AssessmentQuality`, `ASSESSMENT_QUALITY` i trasy admina mówią o trzech miarach; operator ma runbook; PRD zapisuje decyzję o `r/`.

**Contract**:

- `pipeline/CLAUDE.md`: akapit „The night's summary (S-34)” i wiersz `NightSummary`.
- `REPOSITORY_GUIDELINES.md`: opisy pakietów `pipeline`, `posts`, `alerts` i akapit „Daily run” — „since S-60 a `channel 7d` line per source…”; Hard Rule o rejestracji źródła („Registering the source — its `sources/Source` constant with its threshold…”) dostaje czwartą stałą: próg celów równych kanałowi (`channelTargetThresholdPercent`, S-60).
- `sources/CLAUDE.md`: krok 1 „Adding a source” (`:34-41`) wymienia `channelTargetThresholdPercent()` (S-60: udział celów równych kanałowi posta w tym samym oknie 7 dni, linia `channel 7d`, alarm i `/admin`; Wykop 1, Reddit 2 z `evidence/README.md`; zmiana to PR; kanał nazwany jak aktywo zmienia sens miary).
- `deploy-plan.md`: nowa sekcja „S-60: jakość ocen per źródło — kanał jako cel (channel-as-target-quality)” po sekcji S-36:
  - Status prawdziwy także po merge'u (lekcja: „delivered by PR #N; production verification and closure in issue #192”);
  - co mierzy i jaki ma próg;
  - co zrobić po alarmie: sprawdzić model i prompt, formy anchorów z zapytania z `evidence/`;
  - jak zmienić próg;
  - ryzyko kanału będącego nazwą aktywa;
  - pierwsza noc po wdrożeniu.
- `prd.md:282`: dopisek doprecyzowania, że porównanie z kanałem zdejmuje dodatkowo wiodące `r/` (decyzja 2026-12-03), a FR-011a (`:140`) zostaje bez zmian.

### Success Criteria:

#### Automated Verification:

- Testy API zielone: `cd szczur-radar-api && ./mvnw -B verify`
- PIT zielony: `cd szczur-radar-api && ./mvnw -B -Pmutation test`
- Test crona zielony, z linią `wykop channel 7d (` w logu: `tools/pipeline-trigger/test.sh`
- `grep -n "channel 7d" szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/CLAUDE.md REPOSITORY_GUIDELINES.md context/deployment/deploy-plan.md` znajduje opis w każdym z trzech plików, a `grep -n "channelTargetThresholdPercent" REPOSITORY_GUIDELINES.md szczur-radar-api/src/main/java/pl/szczurradar/api/sources/CLAUDE.md` znajduje próg w obu plikach

---

## Phase 3: Część „Jakość ocen”

### Overview

Trasa admina zwraca trzecią miarę, kontrakt i atrapa ją znają, a karta źródła ją rysuje.

### Changes Required:

#### 1. Trasa admina

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/AssessmentQualityController.java`, `src/test/java/pl/szczurradar/api/posts/api/AssessmentQualityControllerIT.java`

**Intent**: Miara kanału czytana osobno po języku, z `null` przy błędzie, jak `language`.

**Contract**:

- `QualityView` dostaje `int minTargets` (po `minTheses`);
- `SourceQualityView` dostaje `@Nullable ChannelView channel` (po `language`);
- `record ChannelView(long targets, long channelTargets, int thresholdPercent, QualityStatus status)`: źródło bez celu dostaje `0, 0, próg, not_enough_data`;
- IT: odpowiedź z kanałem dla obu źródeł i nowy plik kontraktu przy odczycie celów rzucającym wyjątek (szpieg repozytorium), w którym `channel: null`, a `language` nie.

#### 2. Kontrakt odpowiedzi

**File**: `szczur-radar-web/src/contract/assessment-quality.json`, `assessment-quality-few-attempts.json`, `assessment-quality-language-unavailable.json`, nowy `assessment-quality-channel-unavailable.json`, `src/contract/samples.ts`, `szczur-radar-api/src/test/java/pl/szczurradar/api/contract/ContractRegistry.java`

**Intent**: Każdy plik ma `minTargets` i `channel`. Nowy plik daje wariant `channel: null` wymagany przez `ContractVariantsTest`.

**Contract**:

- trzy istniejące pliki: `channel` nie-`null`;
- nowy plik: `channel: null`;
- próbka `sampleAssessmentQualityChannelUnavailable` w `SAMPLES`;
- wpis `SHAPES` dla `GET /api/admin/assessment-quality` z czwartym plikiem.

#### 3. Typy i atrapa

**File**: `szczur-radar-web/src/api/quality.ts`, `dev/mock-api.js`, `src/contract/mockModes.ts`, `src/contract/mockApi.test.ts`

**Intent**: SPA zna kształt, a atrapa odpowiada jak API, także przy błędzie odczytu celów.

**Contract**:

- **TS:** `interface ChannelShare { targets; channelTargets; thresholdPercent; status }`, `SourceQuality.channel: ChannelShare | null`, `QualityWindow.minTargets` — bez pól opcjonalnych `?:`.
- **Atrapa:**
  - `channel` przy `WYKOP_QUALITY` (np. 4 z 4100, `ok`) i `REDDIT_QUALITY` (np. 11 z 2400, `ok`);
  - w trybie `few` Reddit z 230 celami, `not_enough_data`;
  - nowa wartość `QUALITY: 'nochannel'` (jak `data`, `channel: null`);
  - `minTargets: 500`;
  - linia w nagłówku atrapy.
- **`MOCK_MODE_VALUES`** dostaje `nochannel`, w tej samej kolejności co `MODE_VALUES`.
- **`mockApi.test.ts`:** przypadek trybu `nochannel` i pliku `assessment-quality-channel-unavailable.json`.

#### 4. Karta źródła

**File**: `szczur-radar-web/src/views/admin/AdminQualityView.vue`, `src/views/admin/AdminQualityView.test.ts`

**Intent**: Trzecia miara na karcie w tym samym wzorze; stan karty i stopka uwzględniają kanał.

**Contract**:

- stała `CHANNEL_MEASURE = 'Kanał jako cel'`;
- `channelMeasure(channel)` przez istniejące `measure(...)` z liczbą mnogą `['cel', 'celów']` i opisem „N z M celów · próg P%”;
- `row.channel` `null` → „Kanał jako cel: nie udało się policzyć”;
- stan karty `above_threshold`, gdy którakolwiek z trzech miar jest ponad progiem;
- stopka (dziś szablon „Próg jest sprawdzany od {minAttempts} prób i od {minTheses} tez.”, `AdminQualityView.vue:232-234`) dostaje „i od {minTargets} celów” z `QualityView.minTargets`, nie literał 500.

Formy liczby mnogiej przez istniejący `plural`. Vitest: wartości i stany trzeciej miary w trybach `data`, `few`, `nochannel`.

#### 5. Testy w przeglądarce i zrzuty

**File**: `szczur-radar-web/e2e/admin.spec.ts`, `szczur-radar-web/visual/targets.ts`, `szczur-radar-web/visual/__screenshots__/**/view-admin-quality*.png`

**Intent**: Przepływ panelu sprawdza trzecią miarę, a bazowe zrzuty pokazują nową kartę.

**Contract**:

- `QUALITY_CASES` dostaje trzecią miarę w trybach `data` i `few` oraz nowy przypadek `nochannel`;
- wpis `view-admin-quality` w `visual/targets.ts` (`:326-335`, dziś czeka na dwa obrazki „Tezy w innym języku…”) czeka też na trzecią miarę „Kanał jako cel” obu źródeł, żeby zrzut nie powstał przed jej narysowaniem;
- zrzuty bazowe `view-admin-quality` w czterech projektach odświeżone przez `npm run visual:update`;
- opis PR mówi, które grupy zrzutów się zmieniły i dlaczego.

### Success Criteria:

#### Automated Verification:

- Testy API zielone (kontrakt, warianty, trasy): `cd szczur-radar-api && ./mvnw -B verify`
- Vitest zielony (`shapes.test.ts`, `mockApi.test.ts`, `rules.test.ts`, `AdminQualityView.test.ts`): `cd szczur-radar-web && npm test`
- Typecheck i build: `cd szczur-radar-web && npm run build`
- E2E zielone: `cd szczur-radar-web && npm run e2e`
- Zrzuty i axe zielone po aktualizacji bazowych: `cd szczur-radar-web && npm run visual:docker`

---

## Phase 4: Weryfikacja w PR env

### Overview

Agent sprawdza CI, trasę, noc i część „Jakość ocen” w Railway PR env. Właściciel akceptuje słowa i wygląd.

### Changes Required:

#### 1. Kontrola w PR env (agent)

**File**: brak zmian kodu; wyniki w komentarzu issue #192 i zrzut w `context/changes/channel-as-target-quality/evidence/pr-env/`

**Intent**: Pokazać na żywym środowisku, że trasa, część panelu i cron niosą trzecią miarę.

**Contract**: procedura S-36:

- jednorazowe konto admina w PR env (lekcja „W PR env agent sam zakłada jednorazowe konto admina…”);
- `curl` trasy z nagłówkiem `Origin`;
- `playwright-cli` części z ciasteczkiem;
- noc w PR env procedurą S-34: losowy testowy temat ntfy jako `NTFY_URL`, `TRIGGER_IN_ANY_ENVIRONMENT=true`, tymczasowy harmonogram crona;
- na koniec usunięcie tych zmiennych.

`ASSESSMENT_QUALITY` w PR env się nie pojawi (jedna noc, brak przejścia); dowodzą go testy z fazy 2.

### Success Criteria:

#### Automated Verification:

- CI PR-a zielone: `gh pr checks <PR> --watch` kończy się bez czerwonego joba
- `GET /api/admin/assessment-quality` w PR env zwraca 200 z `minTargets == 500` i `channel` przy każdym źródle (`curl … | jq -e '.minTargets == 500 and (.sources | all(.channel != null))'`), a bez sesji 401
- Log crona w PR env (`railway logs -s pipeline-trigger -e szczur-radar-pr-<N>`) ma linie `summary: … channel 7d …` po liniach `language 7d`, a testowy temat ntfy ma wiadomość `Szczur Radar NIGHT_SUMMARY` z tymi liniami
- Zrzut części „Jakość ocen (7 dni)” w PR env przez `playwright-cli` z ciasteczkiem jednorazowego admina zapisany w `evidence/pr-env/`; zmienne testowe (`NTFY_URL`, `TRIGGER_IN_ANY_ENVIRONMENT`, harmonogram) usunięte z PR env

#### Manual Verification:

- Właściciel akceptuje format linii `channel 7d` i części kanału w `ASSESSMENT_QUALITY` (wiadomość z PR env i przykład z `NightSummaryTest`)
- Właściciel akceptuje wygląd i słowa trzeciej miary „Kanał jako cel” na karcie źródła (zrzut z PR env i bazowe zrzuty F-06)

---

## Testing Strategy

### Unit Tests:

- **`AnchorTextTest`:** tabela przypadków normalizacji i porównania z kanałem (`#`, wielkość liter, `r/` i `/r/`, białe znaki §10, diakrytyki i odmiany jako nienaruszenia, `Locale.ROOT`).
- **`AssessmentQualityTest`:**
  - minimum 500;
  - równość progu;
  - progi per źródło;
  - przejście (ponad dziś, nie ponad wczoraj, poniżej minimum wczoraj, dwie noce z rzędu);
  - okno dnia poprzedniego;
  - zamknięty strumień.
- **`NightSummaryTest`:** linie kanału w każdym stanie, kolejność miar, `unavailable`, alarm z kanałem samym i z trzema miarami, limit bajtów.
- **Vitest:** `AdminQualityView.test.ts`, `mockApi.test.ts`, `shapes.test.ts`.

### Integration Tests:

- `AssessmentQualityIT`: zasiane cele po dniach warszawskich i filtry zapytania.
- `NightSummaryIT`: linie i przejście na Postgresie.
- `InternalPipelineRunIT`: tekst z linią kanału, alarm dla samego kanału, `unavailable` przy błędzie odczytu celów.
- `AssessmentQualityControllerIT`: pola `channel` i `minTargets`, plik `channel-unavailable`.
- `PrEnvScenariosIT` H: linie trzech miar w nocy crona.
- `tools/pipeline-trigger/test.sh`: linia kanału w logu crona.
- E2E `admin.spec.ts` i zrzuty `view-admin-quality`.

### Manual Testing Steps:

1. Przeczytać wiadomość `NIGHT_SUMMARY` z PR env i przykład `ASSESSMENT_QUALITY` z testu; ocenić słowa linii kanału.
2. Obejrzeć zrzut karty z trzema miarami (jasny i ciemny motyw, 375 i 1280 px z F-06).

## Performance Considerations

- **Koszt odczytu:** trzeci odczyt czyta strumieniem wszystkie cele z 7 dni, około 4–7 tys. wierszy na noc według `evidence/`, przez indeks `ix_assessments_assessed_at`. To ten sam rząd co odczyt tez z S-36.
- **Liczba odczytów:** dwa okna (dziś i dzień poprzedni) na noc i jedno na każde otwarcie części „Jakość ocen”.

## Migration Notes

- **Bez migracji.** Miara działa wstecz na całej historii od pierwszej nocy po wdrożeniu.
- **Pierwsze przejście niemożliwe od razu:** pierwsza noc liczy też okno dnia poprzedniego z danych, więc nie zgłosi przejścia, jeśli źródło było już ponad progiem wcześniej. Na produkcji żadne okno nie jest ponad progiem (`evidence/README.md`).
- **Wycofanie** to revert PR-a. Stanu do sprzątania nie ma.

## References

- Research: `context/changes/channel-as-target-quality/research.md`
- Dane z produkcji: `context/changes/channel-as-target-quality/evidence/README.md`
- Wzór S-36: `context/archive/2026-11-12-statement-language-quality/plan.md`
- Wzór S-35: `context/archive/2026-11-11-per-source-failure-quality/plan.md`
- Kontrakt: `context/foundation/llm-assessment/contract-v2.md:221` (§6.4)
- PRD: `context/foundation/prd.md:140,278-282`
- Roadmapa: `context/foundation/roadmap.md:416-427`; issue #192

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: Miara w API

#### Automated

- [x] 1.1 Testy jednostkowe i ITs zielone: `cd szczur-radar-api && ./mvnw -B verify` — 343e5b3
- [x] 1.2 PIT bez nowych żywych mutantów i bez nowych wpisów w `AcceptedMutants`: `cd szczur-radar-api && ./mvnw -B -Pmutation test` — 343e5b3
- [x] 1.3 `AnchorTextTest` przechodzi z tabelą przypadków (w tym `r/stocks` → true, `giełda` → false): `./mvnw -B -Dtest=AnchorTextTest test` — 343e5b3

### Phase 2: Noc i alarm

#### Automated

- [x] 2.1 Testy API zielone: `cd szczur-radar-api && ./mvnw -B verify` — 2f58a26
- [x] 2.2 PIT zielony: `cd szczur-radar-api && ./mvnw -B -Pmutation test` — 2f58a26
- [x] 2.3 Test crona zielony, z linią `wykop channel 7d (` w logu: `tools/pipeline-trigger/test.sh` — 2f58a26
- [x] 2.4 `grep -n "channel 7d" szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/CLAUDE.md REPOSITORY_GUIDELINES.md context/deployment/deploy-plan.md` znajduje opis w każdym z trzech plików, a `grep -n "channelTargetThresholdPercent" REPOSITORY_GUIDELINES.md szczur-radar-api/src/main/java/pl/szczurradar/api/sources/CLAUDE.md` znajduje próg w obu plikach — 2f58a26

### Phase 3: Część „Jakość ocen”

#### Automated

- [x] 3.1 Testy API zielone (kontrakt, warianty, trasy): `cd szczur-radar-api && ./mvnw -B verify` — 7d1f7d2
- [x] 3.2 Vitest zielony (`shapes.test.ts`, `mockApi.test.ts`, `rules.test.ts`, `AdminQualityView.test.ts`): `cd szczur-radar-web && npm test` — 7d1f7d2
- [x] 3.3 Typecheck i build: `cd szczur-radar-web && npm run build` — 7d1f7d2
- [x] 3.4 E2E zielone: `cd szczur-radar-web && npm run e2e` — 7d1f7d2
- [x] 3.5 Zrzuty i axe zielone po aktualizacji bazowych: `cd szczur-radar-web && npm run visual:docker` — 7d1f7d2

### Phase 4: Weryfikacja w PR env

#### Automated

- [x] 4.1 CI PR-a zielone: `gh pr checks <PR> --watch` kończy się bez czerwonego joba — d4ae6ad
- [x] 4.2 `GET /api/admin/assessment-quality` w PR env zwraca 200 z `minTargets == 500` i `channel` przy każdym źródle (`curl … | jq -e '.minTargets == 500 and (.sources | all(.channel != null))'`), a bez sesji 401 — d4ae6ad
- [x] 4.3 Log crona w PR env (`railway logs -s pipeline-trigger -e szczur-radar-pr-<N>`) ma linie `summary: … channel 7d …` po liniach `language 7d`, a testowy temat ntfy ma wiadomość `Szczur Radar NIGHT_SUMMARY` z tymi liniami — d4ae6ad
- [x] 4.4 Zrzut części „Jakość ocen (7 dni)” w PR env przez `playwright-cli` z ciasteczkiem jednorazowego admina zapisany w `evidence/pr-env/`; zmienne testowe (`NTFY_URL`, `TRIGGER_IN_ANY_ENVIRONMENT`, harmonogram) usunięte z PR env — d4ae6ad

#### Manual

- [x] 4.5 Właściciel akceptuje format linii `channel 7d` i części kanału w `ASSESSMENT_QUALITY` (wiadomość z PR env i przykład z `NightSummaryTest`) — zaakceptowane przez właściciela 2026-12-04
- [x] 4.6 Właściciel akceptuje wygląd i słowa trzeciej miary „Kanał jako cel” na karcie źródła (zrzut z PR env i bazowe zrzuty F-06) — zaakceptowane przez właściciela 2026-12-04
