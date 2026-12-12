# Karta celu z proporcjami stanowisk (S-58) — plan implementacji

## Overview

Nazwa celu w katalogu `/targets` otwiera kartę celu w panelu z prawej, pod adresem `/targets/:name`, w tym samym wzorcu co panel posta nad listą. Karta pokazuje:
- proporcje stanowisk autorów wobec tego celu (wzrostowe, spadkowe, pozostałe) z postów wybranego okresu, jako migawkę bez trendu;
- przełącznik zakresu postów;
- do 20 najnowszych wypowiedzi o celu (źródło i kanał, czas, stanowisko, tytuł posta prowadzący do posta);
- odnośnik „Wszystkie posty o …”.

Przyciski „Poprzedni cel” i „Następny cel” idą po kolejności katalogu, także przez krawędź jego strony.

Proporcje, liczby i lista wypowiedzi pochodzą z faktów oceny z `target-projection` (`post_targets` z kopią `published_at`, `posts.investment`). Proporcje liczy `TargetTally` z S-57; drugiej kopii reguły stanowisk ani klucza celu nie ma. Jedyny odczyt JSON ocen to „(ostrożnie)” (`stance.assertiveness`) dla co najwyżej 20 pokazanych postów: ich najnowsze oceny `ok` przez `AssessmentRepository.findLatestOk`, jak lista postów dla swojej strony (przegląd planu, F4). Fakty nie dostają nowej kolumny ani migracji.

Źródła prawdy:
- PRD: `context/foundation/prd.md`:
  - `:294` (FR-038);
  - `:140` (FR-011a v4: grupowanie po kluczu, odmiany osobno);
  - `:116` (FR-007 v4: przełącznik zakresu także na karcie celu);
  - `:375` (Non-Goals: bez rozpoznawania spółek, trendu i automatycznego wyboru);
  - `:328` (miara ok. 1 s czasu serwera na trasę ekranu).
- Projekt: `context/foundation/ui-design.md`:
  - mapa ekranów (adres `/targets/:name`) i „Zakres postów” (przełącznik pod paskiem proporcji);
  - komponenty „Panel boczny”, „Pasek proporcji” i „Stanowisko”;
  - kontrakt E2E, wiersz `target` (`ui-design.md:584`), i tabela „Istniejące testy, które zmiana łamie” (`:601-614`).
- Prototyp: `context/foundation/ui-design/prototypes/screens/target.html`, style `bar-lg`, `shares-legend`, `said*` w `prototypes/prototype.css:604, :628, :2076-2110`, arkusz `components.html:400-405`.
- Roadmapa: S-58 (`context/foundation/roadmap.md:390-401`), issue #190.

## Current State Analysis

**Backend**
- **Katalog (S-57).** `GET /api/targets` (`szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/TargetController.java:73-85`) woła `TargetCatalog.page` (`posts/TargetCatalog.java:49-69`), które w jednej transakcji tylko do odczytu:
  - strumieniuje `PostRepository.findTargetStances` (`TARGET_STANCES`, `posts/PostRepository.java:262-276`: `post_id, quote, kind, direction` z `post_targets` po `published_at`) do `TargetTally`;
  - liczy oba zakresy przez `countPublishedIn` (`PERIOD_COUNTS`, `:288-297`).
- **`TargetTally`** (`posts/TargetTally.java`):
  - klucz to `AnchorText.normalize(quote)` (`:54`);
  - para (post, klucz) ma jeden prywatny `Stance` (`:149-163`): `bullish` → BULLISH, `bearish` → BEARISH, reszta → OTHER, a różne stanowiska jednego posta → OTHER;
  - `rows()` (`:63`) daje `TargetRow(key, name, kind, posts, bullish, bearish, other)`, gdzie `name` i `kind` to najczęstsza forma i rodzaj;
  - `nameCondition(q)` (`:83`) to „zawiera”, więc nie wybiera jednego klucza;
  - per-post stanowisk nie wystawia;
  - jest na liście PIT (`szczur-radar-api/pom.xml:267`) i nie ma wpisów w `AcceptedMutants`.
- **Fakty** (`db/migration/V17__post_facts.sql`): `post_targets(post_id, ordinal, published_at, quote, quote_lower, kind, direction)`.
  - Kolumny dla `assertiveness` (hedged) ani dla twierdzeń nie ma; są tylko w JSON oceny (`agents/assessor/contract`, `Stance.assertiveness`).
  - Pisze je jedna instrukcja `PostFacts.PROJECT` (`posts/PostFacts.java:52-66`).
  - Po starcie API `PostFacts.projectMissing` (`:105-125`, wołane z `pipeline/PipelineStartupRecovery.java:95,139`) dopisuje fakty postów ocenionych przez starszą instancję.
  - `persistence/V17BackfillIT` porównuje wypełnienie V17 z `PostFacts`.
- **Reguła klucza w SQL nie istnieje.** `quote_lower` to tylko `lower(quote)`. Lista postów filtruje `q` przez `quote_lower LIKE '%…%'` (`MATCHING_TARGETS`, `PostRepository.java:219`), czyli „zawiera”, bez reguły klucza.
- **Pomiar.** `measurement/ReadCostProbe` mierzy trasy jako zapytania repozytorium na ~204 000 postach i odtwarza instrukcje wypełnienia z plików migracji (`ReadCostProbe.java:1033-1044`).
  - Nowa trasa to wpis w `routes()` (`:276-298`) i w `BEFORE_MS` (`:207-234`), którego klucze muszą równać się nazwom tras.
  - Katalog 30 dni zajął 71,0 ms (`context/archive/2026-12-09-target-projection/evidence/read-cost-after.md`).

**SPA**
- **Trasy.** `targets` (`szczur-radar-web/src/router/index.ts:73`) nie ma dzieci, a `posts` ma dziecko `post` (`:65-71`).
- **Granice ekranu.**
  - `src/router/screens.ts:9-30` traktuje `posts` i `post` jako jeden ekran, a `targets` → `targets` jako zmianę samych kluczy adresu;
  - `src/router/scroll.ts:10-13` nie przewija tylko w obrębie ekranu postów.
- **`TargetsView.vue`:**
  - nazwa celu prowadzi do `/posts?q=<klucz>` (`:169-172`, `:427`);
  - nie ma `RouterView` ani rejestru wierszy;
  - jego `watch` adresu wychodzi przy `route.name !== 'targets'` (`:297`), więc wejście wprost na kartę nie wczytałoby katalogu.
- **Wzorzec panelu:**
  - `FeedView.vue`: `RouterView` z `items`, `position`, `stepping` i `stepError` (`:565-572`), pozycja (`:116-127`), kroki z `replace` i przejście przez krawędź strony (`:134-245`), `panelOpen()` wstrzymujący fokus i przewijanie (`:108-110`), powrót fokusu na wiersz (`:254-259`, `:350-357`);
  - `PostPanel.vue`: otwarcie z `items` bez zapytania, stany z identyfikatorami nagłówków, zamknięcie `router.back()`/`replace`, region stanu (`:53-121`, `:207-251`);
  - `SidePanel.vue` jest ogólny;
  - `PostPanelBar.vue` ma etykiety posta na sztywno, ale eksportuje typy `StepDirection` i `PostPosition`.
- **Komponenty:**
  - `ProportionBar` (`bullish`, `bearish`, `other`, `target`) nie ma dużego wariantu ani legendy;
  - `ScopeSwitch` przyjmuje `label`, `counts` i `disabled`;
  - `StanceText` bierze cały `Stance` z `claim_ids`, choć czyta tylko kierunek i `assertiveness`;
  - frazy okresu („ostatnie 7 dni”) są prywatne w `TargetsView.vue:44-55`.
- **Zaległość F7.** `OptionGroup.vue:44-78` i `ScopeSwitch.vue:50-83` mają dwie kopie stylu pigułki; poprawka czeka na S-58 (`context/archive/2026-12-07-target-catalog/follow-ups/review-fixes.md`).
- **Atrapa i testy:**
  - `dev/mock-api.js`: katalog `catalogue()` (`:671-760`), trasa (`:935-942`), dane tylko w `30d` przy `FIXED_NOW` 2026-10-20;
  - `src/contract/mockApi.test.ts`: wiersze katalogu `:284-304`, `:618`, `:681-695`, `:759`, `:823-880`, `:1231-1240`;
  - `e2e/targets.spec.ts`: 11 testów, w tym dwa „klik nazwy celu…”;
  - `src/views/TargetsView.test.ts:169-177` sprawdza odnośnik `/posts?q=orlen`;
  - `visual/targets.ts`: `view-targets*` (`:306-347`), `view-post` (`:288`).

## Desired End State

- Klik nazwy celu w tabeli katalogu otwiera `dialog` nazwany nazwą celu. Adres to `/targets/<klucz>` z kluczami katalogu (`period`, `scope`, `q`, `order`, `page`), fokus jest w dialogu, a wiersz celu ma `aria-current="true"`. Katalog pod spodem się nie przewija, a dzwonek i data danych nie czytają się ponownie.
- Pasek panelu: „Cel · <rodzaj> · <okres>”, pozycja „N z M” w kolejności katalogu, „Poprzedni cel”, „Następny cel” (przez krawędź strony katalogu, z `replace`) i „Zamknij cel” (fokus wraca na odnośnik wiersza; to samo przy Esc i kliknięciu tła).
- Treść karty:
  - nagłówek z nazwą celu;
  - duży pasek proporcji `role="img"` „Stanowiska wobec <nazwa>: …” z legendą liczb tekstem;
  - grupa „Zakres postów o celu” z liczbami;
  - nagłówek „Wypowiedzi” z dopiskiem „od najnowszych”;
  - lista do 20 wypowiedzi: źródło i kanał (`postOrigin`), dzień z godziną, każde różne stanowisko autora wobec celu z „(ostrożnie)”, gdy jest, i tytuł posta jako odnośnik do `/posts/<id>?q=<klucz>&from=<od>&to=<do>` (z zakresem);
  - stopka „Pokazano N z M” i odnośnik „Wszystkie posty o <nazwa>” do `/posts?q=<klucz>&from=<od>&to=<do>` (z zakresem).
- Cel bez postów w okresie (np. stary adres) ma pusty pasek „Brak stanowisk” i pusty stan wypowiedzi; wczytywanie i błąd karty pokazują `LoadingState` i `ErrorState` w panelu.
- `GET /api/targets/card?key&period&scope` zwraca kartę z faktów (i „(ostrożnie)” z najnowszych ocen `ok` pokazanych postów) w czasie mieszczącym się w progu sondy (450 ms najgorszej mediany).
- Zielone: `./mvnw -B verify`, `./mvnw -B -Pmutation test`, `npm test`, `npm run build`, `npm run e2e`, `npm run visual:docker`. Projekt (`target.html`, jego zrzuty, `ui-design.md`) opisuje kartę tak, jak ją zbudowano.

### Key Discoveries:

- `TargetTally` ma już regułę koszyka i scalania stanowisk jednego posta (`TargetTally.java:149-163`). Karta bierze z niej swój wiersz zamiast liczyć drugi raz.
- Odczyt jednego klucza bez kopii reguły: ten sam strumień okresu co katalog, filtr `AnchorText.normalize(quote).equals(key)` w Javie wewnątrz `TargetTally.card`, zanim tally zapamięta wiersz. Koszt jest taki jak katalogu (`read-cost-after.md`: 71 ms dla 30 dni). Prefiltr `quote_lower LIKE` nie gwarantuje nadzbioru (NFC, spacje), więc nie wchodzi.
- Według D15 cele mają tylko posty inwestycyjne, więc przełącznik zakresu na karcie zawsze pokaże dwie równe liczby (jak katalog z `q`, `TargetCatalog.java:62-66`). Przełącznik zostaje, bo wymaga go FR-007 v4.
- Klucz celu może zawierać `/` (`usd/pln`), a Spring domyślnie odrzuca `%2F` w ścieżce, dlatego klucz idzie w parametrze zapytania API. Adres SPA `/targets/:name` koduje go vue-router.
- Długość klucza ograniczają limity kontraktu: `anchor.quote` ma 1..100 znaków (`contract-v2.md:278`), co odpowiada `PostFilter.MAX_QUERY_LENGTH = 100`.
- „(ostrożnie)” jest tylko w JSON oceny (`targets[].stance.assertiveness`: `hedged`/`unhedged`/`null`, `contract-v2.md:120`, §7.2). Fakty mają `ordinal` (pozycja celu w tablicy, od 1, `V17__post_facts.sql:61`), więc dla celu z faktów wartość to `targets[ordinal - 1].stance.assertiveness` najnowszej oceny `ok` posta. Fakty pochodzą zawsze z tej oceny: post z faktami jest `assessed` i nie dostaje nowej oceny (`PostTransitions.record` tylko z `assessing`, `claim` tylko `stored`/`failed`, `PostFacts.PROJECT` tylko przy `investment IS NULL`). `TargetCatalog.card` działa mimo to w transakcji `REPEATABLE READ` (jedna migawka faktów i ocen, jak `NightSummary`) jako tania asekuracja (przegląd planu 2, F4).

## What We're NOT Doing

- Bez tezy ani cytatu z twierdzeń przy wypowiedzi: „teza z wypowiedzi” z prototypu nie jest wybierana automatycznie (Non-Goals, `prd.md:375`), a fakty nie niosą twierdzeń. Prototyp i `ui-design.md` dostają tę zmianę (faza 5).
- Bez trendu, porównania okresów i łączenia odmian celu („Orlen”/„Orlenu”/„PKN”), czyli bez propozycji „zobacz też” z `ui-design.md` „Propozycje poza PRD”.
- Bez stronicowania wypowiedzi w karcie: pełna lista jest na `/posts` przez „Wszystkie posty o …”.
- Bez zmiany katalogu poza odnośnikiem nazwy, `RouterView`, rejestrem wierszy i krokami. Jego zapytania, odpowiedź `targets-page.json` i liczby zostają.
- Bez nowej kolumny ani migracji w faktach: „(ostrożnie)” czyta karta dla swoich ≤20 postów (przegląd planu, F4).
- Bez indeksu na `post_targets (published_at)`. Dochodzi dopiero, gdy sonda pokaże przekroczenie progu (wtedy jako krok tej zmiany, z dowodem).
- Bez nowego kodu błędu: nieznany klucz to 200 z zerami, a nie 404.
- Bez zmiany przeglądu dnia (S-59) i ekranu startowego.

## Implementation Approach

Od dołu do góry, każda faza zielona i osobno commitowana:
1. **Refaktor pigułki (F7)**, bez zmiany wyglądu, zanim karta doda kolejną grupę przycisków.
2. **Trasa API:** jeden klucz z `TargetTally`, szczegóły co najwyżej 20 postów jednym zapytaniem, „(ostrożnie)” z ich najnowszych ocen `ok`, kontrakt i pomiar.
3. **Dane karty po stronie SPA i atrapy.**
4. **Panel w SPA:** przeniesiona choreografia `FeedView`/`PostPanel` dla celu.
5. **E2E, wzorce F-06, aktualizacja projektu i dokumentów, weryfikacja w PR env.**

## Critical Implementation Details

- **„(ostrożnie)” z jednej migawki.** `TargetCatalog.card` czyta fakty okresu i najnowsze oceny `ok` pokazanych postów (`AssessmentRepository.findLatestOk`, jedna reguła „najnowszej”) w jednej transakcji tylko do odczytu z izolacją `REPEATABLE READ`. `hedged` = `targets[ordinal - 1].stance.assertiveness == HEDGED`; `null` (`mixed`, `unclear`, `not_expressed`, §7.2) to `false`, więc odpowiedź nie ma pola nullable. Brak oceny albo brak elementu `ordinal - 1` (niemożliwe: fakty pisze ta sama transakcja co ocenę, a post z faktami nie dostaje nowej oceny) to także `false`, bez wyjątku.
- **Wejście wprost na kartę.** `TargetsView` musi wczytać katalog także przy `route.name === 'target'`. Przewijanie do góry i fokus na nagłówku po wczytaniu nie mogą działać pod otwartym panelem (jak `FeedView.panelOpen()`). Zmiana `scope` z przełącznika karty zmienia adres, więc wczytuje ponownie i katalog (te same wiersze, inne liczby zakresu), i kartę.
- **Nazwa dialogu.** Dialog bierze nazwę z nagłówka karty. Przy wczytywaniu i błędzie nagłówkiem jest nazwa z wiersza katalogu, jeśli wiersz jest na stronie, a w przeciwnym razie klucz z adresu, więc dialog zawsze ma nazwę celu.

## Phase 1: Jeden wygląd pigułki (F7)

### Overview

`ScopeSwitch` składa się z `OptionGroup` (pigułka, opcja, `aria-pressed`) z liczbami w opcjach. Własne style pigułki usuwa się z `ScopeSwitch`. Wygląd i zachowanie zostają bajt w bajt.

### Changes Required:

#### 1. Grupa opcji z liczbą

**File**: `szczur-radar-web/src/components/OptionGroup.vue`

**Intent**: Opcja może nieść liczbę (albo treść ze slotu), żeby `ScopeSwitch` mógł zbudować „Inwestycyjne 128” na tej samej pigułce. Dziś obie grupy kopiują jej style.

**Contract**: Opcja ma opcjonalne pole liczby albo nazwany slot treści. `v-model`, `label`, `disabled`, emisja tylko przy zmianie i `role="group"` bez zmian. Styl liczby przenosi się z `ScopeSwitch` (`.scope-count`: `--text-muted`, `tabular-nums`, `--accent` przy `aria-pressed="true"`) do `OptionGroup` jako część opcji z liczbą, więc `ScopeSwitch` nie ma żadnej reguły z `aria-pressed`. Odstęp liczby daje globalny `button` (`gap: var(--space-2)`, `style.css:274-278`), więc `gap` w opcji nie wraca.

#### 2. Przełącznik zakresu na grupie opcji

**File**: `szczur-radar-web/src/components/ScopeSwitch.vue`

**Intent**: Przełącznik deleguje rysowanie do `OptionGroup`. Zostaje jego API: `v-model` typu `PostScope`, `counts: ScopeCounts | null`, `label`, `disabled`. Przy `counts === null` albo `disabled` obie opcje są wyłączone i bez liczb.

**Contract**: Brak własnych reguł pigułki i liczby w `<style>` przełącznika. Wyłączenie obu opcji przy `counts === null` zostaje w `ScopeSwitch`: podaje `OptionGroup` `disabled = disabled || counts === null` i opcje bez liczb. Testy `ScopeSwitch.test.ts` i `OptionGroup.test.ts` zostają w treści; `ScopeSwitch.test.ts:22,53` (lokator `.scope-count`) dostaje lokator po roli lub tekście, a `OptionGroup.test.ts` przypadek opcji z liczbą.

#### 3. Zamknięcie zaległości

**File**: `context/archive/2026-12-07-target-catalog/follow-ups/review-fixes.md` — **nie edytujemy** (archiwum jest niezmienne). Zamknięcie F7 odnotowuje opis PR i Progress tego planu.

### Success Criteria:

#### Automated Verification:

- Testy jednostkowe SPA przechodzą: `cd szczur-radar-web && npm test`
- Typy i build: `cd szczur-radar-web && npm run build`
- `ScopeSwitch.vue` nie ma reguł pigułki (`grep -c "aria-pressed\|\.option" szczur-radar-web/src/components/ScopeSwitch.vue` w `<style>` = 0), a skan literałów w `src/styleContract.test.ts` jest zielony
- Wzorce F-06 bez zmian: `cd szczur-radar-web && npm run visual:docker` zielone bez aktualizacji (sekcje „Przełącznik zakresu”, „Grupa opcji”, widoki `view-feed*`, `view-targets*`)
- E2E bez zmian: `cd szczur-radar-web && npm run e2e`

---

## Phase 2: Trasa karty w API

### Overview

`GET /api/targets/card?key&period&scope` zwraca kartę jednego klucza z faktów okresu: wiersz z `TargetTally`, liczby zakresów i do 20 najnowszych wypowiedzi. Trasa wchodzi do kontraktu i do sondy kosztu.

### Changes Required:

#### 1. Jeden klucz w tally

**Files**:
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetTally.java`
- `.../posts/TargetStance.java`
- `.../posts/PostRepository.java`

**Intent**:
- `TARGET_STANCES` czyta dodatkowo `ordinal` i `published_at`; `TargetStance` dostaje te pola;
- katalog ich nie używa, a jego odpowiedź, liczby i klasa `Targets` (`TargetTally.java:161-173`, tylko scalony koszyk per post) zostają bez zmian;
- `TargetTally` dostaje drugie wejście, tylko dla karty: statyczne `TargetTally.card(key, Stream<TargetStance>, limit)` bierze ze strumienia wyłącznie wiersze, dla których `AnchorText.normalize(quote).equals(key)`, i tylko dla nich trzyma daty i cele per post (katalog nie płaci za dane karty ~21 tys. celów i ~7 tys. kluczy okresu 30 dni); daje wiersz tego klucza (te same prywatne `Stance.of`/`merge`, `name`, `kind`) i jego posty od najnowszych (`published_at DESC, post_id DESC`), każdy z celami klucza (`ordinal`, kierunek) w kolejności `ordinal`, ograniczoną do `limit`;
- zamianę celów posta na listę różnych stanowisk (kierunek, `hedged`) w kolejności `ordinal`, z `hedged` podanym przez wywołującego po `ordinal`, robi czysta metoda `TargetTally` (pod PIT), nie `TargetCatalog`;
- reguła koszyka zostaje jedna i prywatna.

**Contract**:
- np. `static Optional<TargetTally.Card> card(String key, Stream<TargetStance> stances, int limit)` z `TargetRow row`, `List<PostTargets> newest`, gdzie `PostTargets(UUID postId, Instant publishedAt, List<KeyTarget> targets)`, `KeyTarget(int ordinal, Direction direction)`, i `static List<StanceFact> stances(List<KeyTarget>, IntPredicate hedgedAt)` z `StanceFact(Direction direction, boolean hedged)`;
- klucz już znormalizowany (`AnchorText.normalize`) i równy kluczowi z `add`;
- dwa cele posta z tym samym kierunkiem i `hedged` to jedno stanowisko, a różne to dwa;
- rekordy karty zagnieżdżone w `TargetTally` (`TargetTally$Card` itd.), więc obejmuje je glob PIT `posts.TargetTally*` (`pom.xml:267`) bez nowego `<param>`; nowe metody i rekordy zabite przez `TargetTallyTest`.

#### 2. Karta w katalogu

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetCatalog.java`

**Intent**: `card(from, to, zone, scope, key)` w jednej transakcji tylko do odczytu:
- strumień `findTargetStances(start, until)` do `TargetTally.card(key, stream, CARD_STATEMENTS)` z `CARD_STATEMENTS = 20`;
- szczegóły pokazanych postów jednym zapytaniem po identyfikatorach (`source`, `channel`, `item_type`, `published_at`, `title`, `author`);
- ich najnowsze oceny `ok` jednym `AssessmentRepository.findLatestOk(ids)` i `hedged` celu z `targets[ordinal - 1].stance.assertiveness` (model kontraktu `Stance`, `Assertiveness.HEDGED`, nie literał), podane do `TargetTally.stances`;
- transakcja `@Transactional(readOnly = true, isolation = REPEATABLE_READ)` (fakty i oceny z jednej migawki, „Critical Implementation Details”).
- liczby zakresów: posty klucza w obu zakresach (jak katalog z `q`, D15).

Brak klucza w okresie daje kartę z zerami, `name` = klucz, `kind` = `null` i bez wypowiedzi.

**Contract**:
- nowe zapytanie repozytorium po liście identyfikatorów jako stała SQL `PostRepository.CARD_POSTS` (native, tylko `id`, `source`, `channel`, `item_type`, `published_at`, `title`, `author`; nie `findAllById` encji `Post`, który ładuje `body`);
- SQL `findLatestWithStatusOf` przechodzi z adnotacji do stałej `AssessmentRepository.LATEST_WITH_STATUS`, której używa `@Query` (zapytanie bez zmian), żeby sonda wysłała tę samą instrukcję (przegląd planu 2, F3);
- `ScopeCounts` jak w katalogu.

#### 3. Trasa

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/TargetController.java`

**Intent**: `GET /api/targets/card` dla każdego zalogowanego. Parametry:
- `key` (wymagany; po `AnchorText.normalize` niepusty i co najwyżej `PostFilter.MAX_QUERY_LENGTH` znaków);
- `period` (domyślnie `7d`, ten sam dzień „wczoraj” co katalog);
- `scope` (domyślnie `investment`).

Zły parametr to 400 `invalid_request` przez istniejący handler. Trasa nie jest publiczna i nie leży pod `/api/admin/`, więc `AuthorizationCompletenessIT` i `AdminRoleIT` bez list.

**Contract**:
- `TargetCard(String key, String name, @Nullable TargetKind kind, TargetPeriod period, LocalDate from, LocalDate to, PostScope scope, ScopeCounts scopeCounts, long posts, long bullish, long bearish, long other, List<TargetStatement> statements)`;
- `TargetStatement(UUID postId, Source source, String channel, ItemType itemType, Instant publishedAt, @Nullable String title, @Nullable String author, List<StatementStance> stances)`;
- `StatementStance(Direction direction, boolean hedged)`;
- `posts = bullish + bearish + other` i `statements.size() ≤ min(20, posts)`;
- `author` `@Nullable` jak w `PostController.PostItem` (`posts.author` jest `NULL`-owalne, `V3`); `channel` nie (`NOT NULL`, `V13`).

#### 4. Kontrakt

**Files**:
- `szczur-radar-api/src/test/java/pl/szczurradar/api/contract/ContractRegistry.java`
- `.../posts/api/TargetCardApiIT.java` (nowy)
- `szczur-radar-web/src/contract/target-card.json`, `target-card-empty.json` (nowe)
- `szczur-radar-web/src/contract/samples.ts`
- `szczur-radar-web/src/api/targets.ts` (typy)

**Intent**: Wpis `SHAPES` „GET /api/targets/card” z dwoma plikami i typem `TargetController$TargetCard`. `TargetCardApiIT` sieje posty przez `PostSeeds.ok` i sprawdza:
- równość z wierszem katalogu tego klucza (te same liczby);
- `#orlen` i `Orlen` w jednej karcie, a `Orlenu` w innej;
- post z dwoma stanowiskami;
- „(ostrożnie)” z najnowszej oceny `ok` (starsza ocena z innym `assertiveness` nic nie zmienia) i `assertiveness = null` jako `false`;
- limit 20 i kolejność;
- okres i zakres;
- klucz z `/` i spacją;
- 400 dla pustego, za długiego i złego parametru;
- pliki kontraktu przez `ContractFiles.assertMatches`.

Warianty dla `ContractVariantsTest`:
- `kind` `null` (pusta karta) i nie `null`;
- `title` `null` (wpis Wykopu bez tytułu) i nie `null`;
- `author` `null` (post bez autora w seedzie `TargetCardApiIT`) i nie `null`;
- `statements` niepuste;
- `stances` niepuste.

Typy TS bez pól `?:`; próbki w `SAMPLES`. Oba pliki trafiają do `NOT_COVERED` w `src/contract/mockApi.test.ts` z powodem „trasa atrapy w fazie 3” (`:475` wymaga trasy dla każdego pliku kontraktu; przegląd planu 2, F1).

**Contract**: `SpaRulesTest` bez nowych enumów (`targetKind`, `direction`, `source`, `itemType`, `postScope` i `targetPeriod` są już w `rules.json`).

#### 5. Pomiar kosztu

**Files**:
- `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java`
- `.../measurement/README.md`
- `context/changes/target-card-stance-shares/evidence/read-cost-card.md` (nowy)

**Intent**: Dwie trasy karty, „karta celu, 30 dni, częsty cel” i „karta celu, 7 dni, rzadki cel” (ranga `RARE_RANK`). Każda wysyła te same stałe SQL co `TargetCatalog.card` (`TARGET_STANCES`, `CARD_POSTS`, `LATEST_WITH_STATUS`), bez kopii reguły tally w SQL. Mapowanie wiersza `TARGET_STANCES` w sondzie (`stance()`, `ReadCostProbe.java:396`) dostaje `ordinal` i `published_at`; trasy katalogu czytają przez to dwie kolumny więcej, więc raport porównuje też ich mediany z `read-cost-after.md` (71,0 ms dla 30 dni). `BEFORE_MS` dostaje wartości `OptionalDouble` (dziś `Map.ofEntries` liczb, `ReadCostProbe.java:207-215`): trasy karty mają `OptionalDouble.empty()`, które raport pisze jako „—”, a odczyt w `:1174` nie rozpakowuje już `null` (dziś NPE). Asercja równości kluczy z nazwami tras (`:233-234`) zostaje. Raport z progiem 450 ms trafia do `evidence/`.

**Contract**: polecenie `./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450 -Dcost.out=../context/changes/target-card-stance-shares/evidence/read-cost-card.md`. Przekroczenie progu to czerwień i krok indeksu `post_targets (published_at)` w tej fazie, z nowym pomiarem.

### Success Criteria:

#### Automated Verification:

- Testy API i kontraktu: `cd szczur-radar-api && ./mvnw -B verify -Dit.test='TargetCardApiIT,TargetsApiIT,ContractRoutesIT,AuthorizationCompletenessIT,AdminRoleIT' -Dtest='TargetTallyTest,ContractVariantsTest,SpaRulesTest'`
- Pełna bramka: `cd szczur-radar-api && ./mvnw -B verify`
- Mutacje rdzenia: `cd szczur-radar-api && ./mvnw -B -Pmutation test` (bez nowych ocalałych mutantów `TargetTally`)
- Kształty SPA: `cd szczur-radar-web && npm test -- src/contract`
- Koszt: `./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450 -Dcost.out=…/evidence/read-cost-card.md` zielony; raport ma obie trasy karty i wszystkie poprzednie
- Celowe złamanie: zmiana `Stance.merge` (różne → pierwsze) czerwieni `TargetTallyTest` i `TargetCardApiIT`; cofnięte

---

## Phase 3: Dane karty w SPA i atrapie

### Overview

SPA umie pobrać kartę, atrapa ją podaje z tych samych postów co katalog, a wspólne frazy okresu są w jednym miejscu.

### Changes Required:

#### 1. Klient

**File**: `szczur-radar-web/src/api/targets.ts`

**Intent**: `fetchTargetCard(key, period, scope)` przez `apiFetch` na `/api/targets/card` z zakodowanymi parametrami.

**Contract**: typy `TargetCard`, `TargetStatement`, `StatementStance` z fazy 2; test w `src/api/targets.test.ts` (adres z kluczem zawierającym `/`, `#` i spację).

#### 2. Etykiety okresu

**Files**:
- `szczur-radar-web/src/labels.ts`
- `szczur-radar-web/src/views/TargetsView.vue`

**Intent**: Frazy „ostatnie 7 dni” i podtytułowe (`PERIOD_NAME`, `PERIOD_SINCE`) przechodzą z `TargetsView` do `labels.ts`, bo pasek karty mówi to samo. Teksty katalogu zostają.

**Contract**: eksportowane funkcje albo mapy po `TargetPeriod`; `rules.test.ts` zielony.

#### 3. Atrapa

**Files**:
- `szczur-radar-web/dev/mock-api.js`
- `szczur-radar-web/src/contract/mockApi.test.ts`

**Intent**: Trasa `/api/targets/card` liczy kartę z tych samych postów i reguł co `catalogue()`:
- klucz `targetKey`, koszyk `stanceOf`;
- `hedged` z `assessment.output.targets[].stance.assertiveness`;
- 20 najnowszych.

Tryby jak katalog: `MODE` `loading`, `error` i `empty`, a zły parametr to 400. Nagłówek atrapy opisuje trasę. W `mockApi.test.ts`:
- wiersz w `ROUTES` z plikami `target-card*.json` i usunięcie ich wpisów z `NOT_COVERED` (dodanych w fazie 2);
- wiersze 400 i limitów;
- niezmiennik „karta = wiersz katalogu tego klucza” (liczby) i „wypowiedzi od najnowszych, co najwyżej 20”.

**Contract**: bez nowego trybu (więc `MOCK_MODE_VALUES` bez zmian); dane tylko w `30d` przy `FIXED_NOW`.

### Success Criteria:

#### Automated Verification:

- Testy SPA: `cd szczur-radar-web && npm test` (m.in. `mockApi.test.ts`, `shapes.test.ts`, `responseTypes.test.ts`, `rules.test.ts`, `targets.test.ts`)
- Typy i build: `cd szczur-radar-web && npm run build`
- Celowe złamanie: atrapa licząca post z dwoma stanowiskami jako `bullish` czerwieni niezmiennik karty i katalogu w `mockApi.test.ts`; cofnięte

---

## Phase 4: Panel karty w SPA

### Overview

Trasa potomna `target` nad katalogiem, panel karty z paskiem i krokami po kolejności katalogu, duży pasek proporcji z legendą i arkusz komponentów.

### Changes Required:

#### 1. Trasy i granica ekranu

**Files**:
- `szczur-radar-web/src/router/index.ts`
- `src/router/screens.ts`
- `src/router/scroll.ts`
- ich testy

**Intent**: `targets` dostaje dziecko `{ path: ':name', name: 'target', component: TargetPanel, meta: { section: 'targets' } }` (kolumna `wide` z rodzica). `targets` i `target` to jeden ekran: otwarcie, zamknięcie i krok karty ani zmiana kluczy adresu nie są zmianą strony (`withinOneScreen`) ani powodem przewijania (`scroll.ts`). Komentarze w `AppShell`/`NotificationBell` dostają nowe słowa.

**Contract**:
- `index.test.ts` dostaje wiersz `/targets/x` (`target`, sekcja `targets`, głębokość 3);
- `scroll.test.ts` ma przypadki katalog ↔ karta i krok karty (bez przewijania);
- `screens.ts` nie ma własnego testu, `withinOneScreen` sprawdzają pośrednio `NotificationBell.test.ts` (`:435`, `:461`) i `AppShell.test.ts` (`:241`, `:252`): oba dostają przypadki otwarcia, zamknięcia i kroku karty oraz zmiany kluczy adresu pod kartą, bez ponownego odczytu powiadomień i daty danych.

#### 2. Katalog pod kartą

**File**: `szczur-radar-web/src/views/TargetsView.vue` (+ `TargetsView.test.ts`)

**Intent**:
- odnośnik nazwy prowadzi do `{ name: 'target', params: { name: key }, query: route.query }`;
- widok rysuje `RouterView` z `items`, `position`, `stepping` i `stepError` oraz trzyma rejestr odnośników wierszy po kluczu (powrót fokusu, `aria-current="true"` otwartego);
- `watch` adresu działa dla `targets` i `target`, a przewijanie i fokus po wczytaniu nie działają pod otwartym panelem;
- kroki z przejściem przez krawędź strony przenoszą wzorzec `FeedView` (`crossing`, `stepping`, `stepError`, `replace`, `completeCrossing`/`failCrossing`);
- komentarz nagłówka („until S-58”) aktualny.

**Contract**:
- pozycja = `page * TARGETS_PAGE_SIZE + index + 1` z `result.total`;
- krok na krawędzi wczytuje sąsiednią stronę katalogu pod panelem, a jej błąd zostawia kartę i mówi o nim w pasku;
- test `:169-177` sprawdza odnośnik do karty z zachowanymi kluczami.

#### 3. Panel karty

**Files**:
- `szczur-radar-web/src/views/TargetPanel.vue` (nowy, + test)
- `src/components/TargetPanelBar.vue` (nowy, + test)

**Intent**: `TargetPanel` w `SidePanel`:
- wczytuje kartę `fetchTargetCard(klucz, okres, zakres)` z adresu (odrzuca spóźnione odpowiedzi jak `FeedView.latestLoad`);
- pokazuje stany `LoadingState`/`ErrorState` z ponowieniem;
- treść: nagłówek z nazwą (dialog nazwany nim), `ProportionBar` duży z legendą, `ScopeSwitch label="Zakres postów o celu"` piszący `scope` w adresie, nagłówek „Wypowiedzi” i „od najnowszych”;
- lista wypowiedzi: `postOrigin`, `time` z `formatDateTime`, `StanceText` dla każdego stanowiska, tytuł `postTitle` jako `RouterLink` do `post` z `q`/`from`/`to`/zakresem;
- pusta lista: `EmptyState` „Brak wypowiedzi o tym celu w tym okresie”;
- stopka: „Pokazano N z M” i „Wszystkie posty o <nazwa>”;
- zamknięcie jak `PostPanel` (`router.back()`, gdy wstecz to ten sam katalog, inaczej `replace`) i emisja `closed(key)`;
- region stanu „Cel N z M: <nazwa>” po kroku.

`TargetPanelBar`:
- meta „Cel · <rodzaj> · <fraza okresu>” (bez rodzaju dla pustej karty);
- pozycja „N z M”;
- „Poprzedni cel”, „Następny cel”, „Zamknij cel”;
- błąd kroku;
- `focusStep` jak `PostPanelBar` (typy `StepDirection` i `PostPosition` współdzielone, bez kopii).

**Contract**: nazwy dokładnie jak w kontrakcie E2E `target`; panel nie ma własnego `<main>` ani nagłówka 1. `TargetPanel.test.ts` ma przypadek klucza z `/`: router na `/targets/usd%2Fpln` daje parametr `usd/pln`, a panel woła `fetchTargetCard('usd/pln', …)` (zakodowanie w zapytaniu sprawdza `targets.test.ts`).

#### 4. Komponenty

**Files**:
- `szczur-radar-web/src/components/ProportionBar.vue`
- `src/components/StanceText.vue`
- ich testy

**Intent**:
- `ProportionBar` dostaje wariant duży (`bar-lg`) i legendę liczb tekstem (`shares-legend`: „33 wzrostowe”, „17 spadkowych”, „11 pozostałych”, odmiana tymi samymi formami co etykieta obrazu) według `prototype.css:604, :628` i `components.html:400-405`; tokeny, bez literałów;
- `StanceText` przyjmuje stanowisko bez `claim_ids` (typ zawężony do tego, co czyta: kierunek i `assertiveness`/`hedged`), żeby karta nie wymyślała pól.

**Contract**: domyślny wariant `ProportionBar` bez zmian w katalogu (wzorce `view-targets*` bez zmian); `styleContract.test.ts` zielony dla nowych plików (dopisane do `CLEANED`).

#### 5. Arkusz komponentów

**File**: `szczur-radar-web/src/views/KitchenSinkView.vue`

**Intent**:
- sekcja „Panel boczny” dostaje próbkę karty celu (`SidePanel inline`, `TargetPanelBar` i treść karty: z wypowiedziami, z wypowiedzią o dwóch stanowiskach, pusta);
- sekcja „Pasek proporcji” dostaje wariant duży z legendą;
- `TargetPanel` czyta kartę z API, więc treść karty jest wydzielona tak, żeby arkusz rysował ją z próbki (np. komponent `TargetCardContent` z props, który `TargetPanel` wypełnia).

**Contract**: każdy nowy komponent na arkuszu (`REPOSITORY_GUIDELINES.md`, „Shared components”).

### Success Criteria:

#### Automated Verification:

- Testy SPA: `cd szczur-radar-web && npm test` (router, `scroll`, `TargetsView`, `TargetPanel`, `TargetPanelBar`, `ProportionBar`, `StanceText`, `styleContract`)
- Typy i build: `cd szczur-radar-web && npm run build`
- Zgodność z projektem: `node tools/design-check/design-check.mjs app` zielony
- Celowe złamanie: usunięcie `target` z `withinOneScreen` czerwieni nowe przypadki karty w `NotificationBell.test.ts` i `AppShell.test.ts` (ponowny odczyt przy otwarciu karty); cofnięte

---

## Phase 5: E2E, wzorce i projekt

### Overview

Przepływy karty w E2E, wzorce F-06 nowego widoku i zmienionych sekcji, projekt i dokumenty zgodne z kartą, weryfikacja w PR env i zrzut obok prototypu w opisie PR.

### Changes Required:

#### 1. E2E

**Files**:
- `szczur-radar-web/e2e/target.spec.ts` (nowy)
- `e2e/targets.spec.ts`

**Intent**: Nowe testy, nazwane po ryzyku, przez `e2e/fixtures.ts`, z lokatorami po roli w `main`/dialogu:
- klik nazwy „Orlen” (`/targets?period=30d`; nazwa to najczęstsza forma kotwicy): dialog nazwany „Orlen”, adres `/targets/orlen?period=30d`, fokus w dialogu, wiersz `aria-current`, obraz „Stanowiska wobec Orlen: …” z liczbami równymi wierszowi, „7 z 11” (domyślna kolejność po liczbie postów, `BY_POSTS` w `targets.spec.ts`);
- „Zamknij cel” i Esc: dialog znika, fokus na odnośniku wiersza, adres `/targets?period=30d`;
- „Następny cel” z karty Orlen: „PGE”, adres `/targets/pge?period=30d`, „8 z 11”; na pierwszym celu (banki, „1 z 11”) „Poprzedni cel” wyłączony;
- klik tytułu wypowiedzi: ekran postów z otwartym dialogiem posta i znacznikiem „Cel: orlen” na liście pod nim;
- „Wszystkie posty o Orlen”: `/posts?q=orlen&from=…&to=…` ze znacznikami „Cel: orlen” i zakresu dni;
- „Wszystkie” w grupie „Zakres postów o celu”: `scope=all` w adresie, liczby równe;
- wejście wprost na adres karty: katalog pod spodem i dialog;
- wejście bez sesji: logowanie i powrót na kartę;
- wczytywanie i błąd karty (`MODE` `loading`/`error`);
- przy 375 i 320 px panel na cały ekran, bez przewijania w poziomie, a „wstecz” zamyka kartę.

W `targets.spec.ts` dwa testy „klik nazwy celu prowadzi do jego postów ze znacznikiem „Cel”” i „klik nazwy celu w zakresie „Wszystkie” zostawia zakres” przechodzą na otwarcie karty z zakresem (ich przepływ „do postów” przejmuje test „Wszystkie posty o …”). Komentarz nagłówka jest aktualny.

**Contract**: bez selektorów CSS, XPath i `waitForTimeout`.

#### 2. Wzorce F-06

**Files**:
- `szczur-radar-web/visual/targets.ts`
- `visual/__screenshots__/*`

**Intent**:
- nowy cel `view-target` (`/targets/orlen?period=30d`, `viewportOnly` jak `view-post`, gotowy na dialog „Orlen”, obraz proporcji i „7 z 11”) we wszystkich czterech projektach;
- zmienione wzorce sekcji arkusza „Panel boczny” i „Pasek proporcji” (375 px, oba motywy), zaktualizowane `npm run visual:update`;
- inne wzorce bez zmian; opis PR wymienia grupy i powód.

**Contract**: `visual/baselines.spec.ts` zielony (pliki ↔ cele); axe bez wyjątków.

#### 3. Projekt

**Files**:
- `context/foundation/ui-design/prototypes/screens/target.html`
- `context/foundation/ui-design/screens/target-*.png`
- `context/foundation/ui-design.md`

**Intent**: Prototyp karty bez tezy i cytatu przy wypowiedzi (`.statement`, `blockquote`). Ma za to:
- wypowiedź z dwoma stanowiskami;
- „Pokazano 20 z 61”;
- przełącznik zakresu z równymi liczbami;
- „Wszystkie posty o Orlen” prowadzące do listy z okresem.

Zrzuty odświeżone przez `design-check shots`. `ui-design.md`:
- wiersz `target` kontraktu E2E (adres z kluczami katalogu, tytuł wypowiedzi z filtrem celu i dni, „Wszystkie posty o …” z dniami);
- zdanie przy „Panel boczny” o wypowiedziach (bez tezy, każde stanowisko);
- „Daty, godziny i liczby” („Pokazano N z M”);
- tabela „Istniejące testy, które zmiana łamie” (dwa testy `targets.spec.ts`, `TargetsView.test.ts`, `view-target`, sekcje arkusza; wycinek S-58);
- „Decyzja właściciela”: wiersz z datą akceptacji karty na zrzutach (wpisany po akceptacji).

**Contract**: `design-check pages`, `shots`, `inventory`, `doc --stage 4` zielone.

#### 4. Dokumenty repozytorium

**Files**:
- `REPOSITORY_GUIDELINES.md`
- `context/deployment/deploy-plan.md`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetTally.java` (javadoc)
- `context/foundation/roadmap.md`

**Intent**:
- `REPOSITORY_GUIDELINES.md`:
  - trasa `GET /api/targets/card` w opisie `posts`;
  - trasa potomna `target` i jeden ekran katalogu z kartą w opisie SPA;
  - `TargetPanel`/`TargetPanelBar`, wariant `ProportionBar`;
  - `ScopeSwitch` na `OptionGroup`;
  - „until S-58” usunięte;
- nowa sekcja „S-58: karta celu (target-card-stance-shares)” w `deploy-plan.md`, z linią Status prawdziwą po merge'u (`lessons.md`): co się zmienia (trasa, karta; bez migracji), koszt z `evidence/read-cost-card.md`, okno deployu (nowe SPA na starym API: karta mówi „Nie udało się wczytać celu”), runbook po merge'u (CI, start, ekran przez `playwright-cli`, czas `GET /api/targets/card?period=30d` dla częstego celu) i wycofanie (zwykły revert, nic w bazie);
- `roadmap.md`, ryzyko S-58: zdanie „karta czyta je tak samo, nie JSON ocen” doprecyzowane — proporcje, liczby i wypowiedzi z faktów, a „(ostrożnie)” z najnowszych ocen `ok` co najwyżej 20 pokazanych postów (`findLatestOk`, przegląd planu F4).

Status roadmapy przesuwa `/10x-implement`/`/10x-archive`.

#### 5. PR env

**Intent**: Po zielonym CI agent w PR env:
- zakłada jednorazowe konto admina (`lessons.md`: link i hasło tylko w zmiennych powłoki, ciasteczko w scratchpadzie);
- sprawdza przez `playwright-cli` katalog → kartę → wypowiedź → post i „Wszystkie posty o …”;
- robi zrzuty karty przy 1280 i 375 px w obu motywach i zestawia je z `ui-design/screens/target-*.png` w opisie PR.

### Success Criteria:

#### Automated Verification:

- E2E: `cd szczur-radar-web && npm run e2e` (w tym `target.spec.ts` i zmieniony `targets.spec.ts`)
- Wzorce: `cd szczur-radar-web && npm run visual:docker` zielone po `npm run visual:update` tylko dla `view-target` i sekcji „Panel boczny” i „Pasek proporcji”
- Projekt: `node tools/design-check/design-check.mjs pages context/foundation/ui-design/prototypes/screens/target.html`, `inventory context/foundation/ui-design/screens.json`, `doc --stage 4` i `app` zielone
- Pełne bramki: `cd szczur-radar-api && ./mvnw -B verify`, `cd szczur-radar-web && npm test && npm run build`
- CI na PR zielone: `gh pr checks <PR> --watch` kończy się bez czerwonego joba (w tym `mutation`, `web-e2e`, `railway-config`)
- PR env: start API bez ERROR (`railway logs` usługi `szczur-radar-api` w środowisku PR)
- PR env, agent z jednorazowym kontem admina (`create-user --role admin` przez `railway ssh`, aktywacja i logowanie `curl`, ciasteczko w scratchpadzie usunięte po kontroli): `playwright-cli` przechodzi katalog → kartę → tytuł wypowiedzi → panel posta i „Wszystkie posty o …”; zrzuty karty 1280/375 w obu motywach wgrane do opisu PR obok `target-*.png`
- Opis PR wymienia zmienione grupy wzorców F-06 i powód oraz zamknięcie F7

#### Manual Verification:

- Właściciel akceptuje kartę na zrzutach obok prototypu (opis PR) i zmieniony prototyp `target.html` bez tezy przy wypowiedzi; po akceptacji wiersz w „Decyzji właściciela” w `ui-design.md`

---

## Testing Strategy

### Unit Tests:

- `TargetTallyTest`:
  - jeden klucz równy wierszowi katalogu;
  - formy `#orlen`/`Orlen` w jednym kluczu, `Orlenu` w osobnym, `pkn orlen` nie w `orlen`;
  - post z dwoma kierunkami (dwa stanowiska, koszyk „pozostałe”), dwa cele z tym samym stanowiskiem (jedno);
  - `stances`: `hedged` po `ordinal`, ten sam kierunek z `hedged` i bez to dwa stanowiska;
  - kolejność od najnowszych z remisem po `post_id`;
  - limit;
  - brak klucza.
- SPA:
  - `TargetPanel`: klucz z `/` z adresu, stany, nazwa dialogu przy wczytywaniu/błędzie/pustej karcie, zakres pisany w adresie, odnośniki wypowiedzi i „Wszystkie posty o …” z dniami i zakresem, zamknięcie, region stanu;
  - `TargetPanelBar`: etykiety, wyłączone kroki, błąd kroku;
  - `TargetsView`: odnośnik, `RouterView`, wejście wprost na kartę wczytuje katalog, kroki przez krawędź;
  - router i `scroll`;
  - `ProportionBar` (lg, legenda, odmiana), `StanceText`;
  - `mockApi.test.ts`.

### Integration Tests:

- `TargetCardApiIT` (liczby równe katalogowi, „(ostrożnie)” z najnowszej oceny `ok`, okres, zakres, 400, pliki kontraktu), `ContractRoutesIT`, `AuthorizationCompletenessIT`

### Manual Testing Steps:

1. Właściciel ogląda w opisie PR zrzuty karty (1280 i 375 px, jasny i ciemny) obok `ui-design/screens/target-*.png` i zmieniony prototyp.
2. Akceptuje albo zgłasza poprawki; po akceptacji agent wpisuje decyzję w `ui-design.md`.

## Performance Considerations

Trasa karty czyta ten sam strumień okresu co katalog (`post_targets` po `published_at`) oraz dwa zapytania po co najwyżej 20 identyfikatorach (szczegóły postów i ich najnowsze oceny `ok` z JSON), więc jej koszt idzie za kosztem katalogu (sonda: 71 ms dla 30 dni przy ~204 000 postach). Miarą jest PRD (`prd.md:328`) przez próg sondy 450 ms. Indeks `post_targets (published_at)` dochodzi dopiero wtedy, gdy sonda pokaże przekroczenie (roadmapa, ryzyko S-58).

## Migration Notes

- Bez migracji: zmiana nie dotyka schematu (przegląd planu, F4). Wycofanie to zwykły revert kodu.

## References

- Roadmapa S-58: `context/foundation/roadmap.md:390-401`; issue #190
- S-57: `context/archive/2026-12-07-target-catalog/plan.md`, `research.md:237-290`, `follow-ups/review-fixes.md` (F7)
- target-projection: `context/archive/2026-12-09-target-projection/plan.md`, `evidence/read-cost-after.md`; `context/deployment/deploy-plan.md` (sekcja target-projection)
- Wzorzec panelu: `szczur-radar-web/src/views/FeedView.vue:99-357, :565-572`, `src/views/PostPanel.vue`, `src/components/PostPanelBar.vue`, `src/components/SidePanel.vue`
- Tally i fakty: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetTally.java`, `TargetCatalog.java`, `PostFacts.java`, `db/migration/V17__post_facts.sql`
- Kontrakt oceny: `context/foundation/llm-assessment/contract-v2.md:120, :165, :278`

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: Jeden wygląd pigułki (F7)

#### Automated

- [x] 1.1 Testy jednostkowe SPA przechodzą: `cd szczur-radar-web && npm test` — 51315d8
- [x] 1.2 Typy i build: `cd szczur-radar-web && npm run build` — 51315d8
- [x] 1.3 `ScopeSwitch.vue` nie ma reguł pigułki, a skan literałów w `src/styleContract.test.ts` jest zielony — 51315d8
- [x] 1.4 Wzorce F-06 bez zmian: `npm run visual:docker` zielone bez aktualizacji — 51315d8
- [x] 1.5 E2E bez zmian: `npm run e2e` — 51315d8

### Phase 2: Trasa karty w API

#### Automated

- [x] 2.1 Testy API i kontraktu: `TargetCardApiIT`, `TargetsApiIT`, `ContractRoutesIT`, `AuthorizationCompletenessIT`, `AdminRoleIT`, `TargetTallyTest`, `ContractVariantsTest`, `SpaRulesTest` — 6414d43a
- [x] 2.2 Pełna bramka: `./mvnw -B verify` — 6414d43a
- [x] 2.3 Mutacje rdzenia: `./mvnw -B -Pmutation test` bez nowych ocalałych mutantów `TargetTally` — 6414d43a
- [x] 2.4 Kształty SPA: `npm test -- src/contract` — 6414d43a
- [x] 2.5 Koszt: `ReadCostProbe` z progiem 450 ms zielony; raport z trasami karty w `evidence/read-cost-card.md` — 6414d43a
- [x] 2.6 Celowe złamanie: zmiana `Stance.merge` czerwieni `TargetTallyTest` i `TargetCardApiIT`; cofnięte — 6414d43a

### Phase 3: Dane karty w SPA i atrapie

#### Automated

- [x] 3.1 Testy SPA: `npm test` (m.in. `mockApi.test.ts`, `shapes.test.ts`, `responseTypes.test.ts`, `rules.test.ts`, `targets.test.ts`) — b882e03f
- [x] 3.2 Typy i build: `npm run build` — b882e03f
- [x] 3.3 Celowe złamanie: atrapa licząca post z dwoma stanowiskami jako `bullish` czerwieni niezmiennik karty i katalogu; cofnięte — b882e03f

### Phase 4: Panel karty w SPA

#### Automated

- [x] 4.1 Testy SPA: `npm test` (router, `scroll`, `TargetsView`, `TargetPanel`, `TargetPanelBar`, `ProportionBar`, `StanceText`, `styleContract`) — 240dd946
- [x] 4.2 Typy i build: `npm run build` — 240dd946
- [x] 4.3 Zgodność z projektem: `design-check.mjs app` zielony — 240dd946
- [x] 4.4 Celowe złamanie: usunięcie `target` z `withinOneScreen` czerwieni przypadki karty w `NotificationBell.test.ts` i `AppShell.test.ts`; cofnięte — 240dd946

### Phase 5: E2E, wzorce i projekt

#### Automated

- [x] 5.1 E2E: `npm run e2e` (w tym `target.spec.ts` i zmieniony `targets.spec.ts`) — d4eb93b8
- [x] 5.2 Wzorce: `npm run visual:docker` zielone po aktualizacji tylko `view-target`, „Panel boczny” i „Pasek proporcji” — d4eb93b8 (odstępstwo: także 20 wzorców arkusza 375 px pod „Panelem bocznym”, przesuniętych bez zmiany wyglądu — opis PR #212, grupa 2; akceptacja razem z 5.9)
- [x] 5.3 Projekt: `design-check pages`, `inventory`, `doc --stage 4` i `app` zielone — d4eb93b8
- [x] 5.4 Pełne bramki: `./mvnw -B verify`, `npm test && npm run build` — d4eb93b8
- [x] 5.5 CI na PR zielone: `gh pr checks <PR> --watch` — 324e36b9
- [x] 5.6 PR env: start API bez ERROR — 324e36b9
- [x] 5.7 PR env: agent z jednorazowym kontem admina przechodzi kartę w `playwright-cli`; zrzuty obok `target-*.png` w opisie PR — 324e36b9
- [x] 5.8 Opis PR wymienia zmienione grupy wzorców F-06 i powód oraz zamknięcie F7 — 324e36b9

#### Manual

- [x] 5.9 Właściciel akceptuje kartę na zrzutach obok prototypu i zmieniony prototyp `target.html`; po akceptacji wiersz w „Decyzji właściciela” — zaakceptowane 2026-12-12 (z 26 przesuniętymi wzorcami arkusza 375 px) — dedc47c0
