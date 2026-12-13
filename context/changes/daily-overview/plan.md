# S-59: Przegląd dnia (daily-overview) — plan implementacji

## Overview

Użytkownik po zalogowaniu widzi przegląd wybranego dnia (FR-039 z doprecyzowaniem z 2026-11-21) jako ekran startowy pod `/`. Ekran ma:
- pięć klocków liczb: posty ze źródłami, cele ze stanowiskiem, udział stanowisk wzrostowych, spadkowych i pozostałych jako migawka dnia, bez trendu;
- trzy najczęściej omawiane cele z paskiem proporcji i najnowszymi postami;
- tabelę wszystkich celów dnia;
- wybór dnia (dni warszawskie, jak S-55) i przełącznik zakresu.

W nawigacji pojawia się „Przegląd”. Wszystkie wybory są jawnie liczbowe; „Warto przeczytać” i „Wątek dnia” nie wchodzą (`prd.md:311`, Non-Goals).

Dane pochodzą z faktów najnowszej oceny `ok`: `posts.investment` oraz `post_targets` z kopią `published_at`. Liczy je ten sam `TargetTally` co katalog i karta (S-57, S-58), bez drugiej kopii reguły. Prawdy o ekranie dostarczają:
- `context/foundation/ui-design.md`: ekran „Przegląd dnia”, komponenty „Klocek liczby” i „Karta celu dnia”, wiersz `overview` kontraktu E2E;
- prototyp `context/foundation/ui-design/prototypes/screens/overview.html`.

Issue: #191.

## Current State Analysis

**API.**
- `TargetCatalog.page(from, to, zone, …)` i `TargetCatalog.card(from, to, zone, …, key)` przyjmują już dowolny zakres dni warszawskich (`TargetCatalog.java:77-97`, `:112-140`). Na „okres kończący się wczoraj” zawęża dopiero `TargetController`: `to = wczoraj`, `from = period.from(to)` (`TargetController.java:93-94`, `:132-133`). Odpowiedzi `TargetPage` i `TargetCard` niosą `period`, `from`, `to` (`TargetController.java:184-186`, `:220-221`).
- `TargetTally` grupuje cele po kluczu `AnchorText` i liczy parę (post, klucz) raz: `posts = bullish + bearish + other` (`TargetTally.java:232-269`).
  - Sum dnia (liczba celów, liczba stanowisk, trzy kubełki) nie ma.
  - Najnowsze posty klucza daje tylko statyczna `card(key, stream, limit)` (`TargetTally.java:151-176`), która trzyma jeden klucz jednorazowego strumienia.
  - Jest pod PIT (`pom.xml:267`), bez wpisów w `AcceptedMutants`.
- `TARGET_STANCES` (`PostRepository.java:420-421`) czyta `post_targets` po `published_at`, a tabela ma tylko klucz `(post_id, ordinal)` (`V17:32`). Odczyt jest więc przejściem całej tabeli i rośnie z historią.
  - Koszty z sondy przy ~204 000 postów: katalog 30 dni 71–74 ms, karta częstego celu 30 dni 45,1 ms (`deploy-plan.md:2906-2917`, `:3234`); katalog 7 dni 25 ms przy ~302 000 wierszy celów.
  - Notatka `deploy-plan.md:2916` mówi: przy wzroście czasów pierwszym krokiem jest indeks `post_targets (published_at)`.
- `PERIOD_COUNTS` liczy oba zakresy po indeksie `ix_posts_stage_published (stage, published_at DESC, id DESC) INCLUDE (investment)` (`PostRepository.java:441`, `V17:67`). Liczby postów dnia per źródło nie daje żadne zapytanie.
- Dni w API: `PostController` ma wzorzec `DAY = uuuu-MM-dd`, `MAX_YEAR = 9999` i prywatne `outOfRange` (`PostController.java:80`, `:125-126`, `:181-183`).

**SPA.**
- `/` przekierowuje na `/posts` z zapytaniem (`src/router/index.ts:62`). Logowanie wraca na `safeRedirect(...)`, domyślnie `/` (`LoginView.vue:49`, `router/redirect.ts:14`). Nawigacja to `entries` w `AppShell.vue:33-44`: „Posty”, „Cele”, „Panel admina”. Znak aplikacji prowadzi do `posts` (`AppBar.vue:40`).
- Karta celu to `TargetPanel.vue` nad katalogiem. Ma zaszyte nazwy tras `target`/`targets` (`TargetPanel.vue:80,170,178,187`), a okres bierze z `targetsFromQuery` (`:82`). Okres wypisują `TargetPanelBar` (`PERIOD_NAME`) i pusty stan `TargetCardContent` (`PERIOD_SINCE`). Odnośniki wypowiedzi prowadzą do `/posts/<id>?q=<klucz>&from&to&scope` z `card.from/to` (`TargetCardContent.vue:57-65`).
- Kroki panelu są wspólne w `src/panelSteps.ts`: `useListSteps`, `usePanelSteps`, `usePanelClose`. Granice ekranu wyznacza `src/router/screens.ts` (`withinOneScreen`).
- Do użycia gotowe są `ScopeSwitch`, `OptionGroup`, `ProportionBar` (`md`/`lg`), `DataTable`, `PageHeader` (slot `tools`), `StanceText`, `PagerNav` i stany widoku. Komponentów „Klocek liczby” i „Karta celu dnia” nie ma. Mapa komponentów `ui-design.md` przypisuje je S-59; klocek ma dziś tylko lokalny odpowiednik w `RunDetailView.vue:291-301`.
- Atrapa (`dev/mock-api.js`) liczy katalog i kartę z 165 postów z dni 10–12.10.2026 (`:729-860`). `FIXED_NOW` to 20.10.2026 (`src/contract/mockModes.ts:33`), więc wczoraj to 19.10 i ten dzień jest w atrapie pusty.

## Desired End State

- `GET /api/overview?day=yyyy-MM-dd&scope=investment|all` zwraca dla dnia warszawskiego:
  - liczby obu zakresów i posty zakresu per źródło;
  - liczbę celów, stanowisk i trzech kubełków;
  - trzy pierwsze cele w kolejności katalogu, każdy z najwyżej 3 najnowszymi postami i stanowiskami autora;
  - dla dnia bez postów najbliższy wcześniejszy dzień z postami.
- `GET /api/targets` i `GET /api/targets/card` przyjmują `day` zamiast `period`; wtedy `period` jest `null`, a `from = to = day`.
- `/` to ekran „Przegląd dnia”:
  - domyślnie wczoraj (Warszawa), najpóźniej wczoraj; dzień, zakres i strona tabeli są w adresie;
  - karta celu otwiera się w panelu nad przeglądem pod `/day/<klucz>`, z krokami „N z M” po tabeli dnia;
  - post z karty celu dnia otwiera się nad listą postów tego celu z tego dnia.
- „Przegląd” jest pierwszą pozycją nawigacji, a logowanie prowadzi na przegląd.
- Wszystkie trasy dnia mieszczą się w bramce `ReadCostProbe` 450 ms. Indeks `post_targets (published_at)` powstaje tylko wtedy, gdy sonda jest czerwona.
- Testy E2E i wzorce F-06 pokrywają przegląd, a istniejące testy wejścia do aplikacji są przepięte.

Weryfikacja:
- `./mvnw -B verify`, `./mvnw -B -Pmutation test`, sonda kosztu;
- `npm test`, `npm run build`, `npm run e2e`, `npm run visual:docker`, `design-check`;
- CI na PR i agent w PR env;
- akceptacja właściciela na zrzutach obok prototypu.

### Key Discoveries:

- Zakres dni w `TargetCatalog` jest już parametrem, więc dzień to `from = to` (`TargetCatalog.java:80-81`) i nie wymaga nowej reguły.
- Para (post, klucz) jest jednostką stanowiska (`TargetTally.java:258`), więc „N stanowisk autorów” i udziały dnia to sumy wierszy tally, a nie liczba wierszy `post_targets`.
- `TargetTally.card` czyta jednorazowy strumień (`TargetTally.java:151`). Trzy karty bez trzech przejść po tabeli wymagają, żeby tally dnia trzymało posty kluczy. Przy ~480 postach dnia to mało; katalogu 30 dni to nie dotyczy.
- `PanelSteps` ukrywa „N z M” i wyłącza kroki, gdy `position` jest `null`. Karta otwarta z karty celu dnia, gdy tabela stoi na innej stronie, działa więc bez kroków.
- Bez `day` w adresie przegląd testów pokazuje 19.10 (pusty), więc testy z danymi podają dzień jawnie, np. `/?day=2026-10-12`.
- `TargetCardContent` buduje odnośniki postów z `card.from/to` (`TargetCardContent.vue:57-65`). Karta dnia prowadzi więc do listy tego celu z tego dnia bez zmian.

## What We're NOT Doing

- **Trendu, porównania z innymi dniami** i strzałek przy odsetkach (FR-024, FR-025, Non-Goals; `ui-design.md:748`).
- **„Warto przeczytać”, „Wątku dnia”, „Aktywnego wątku”** ani żadnego wyboru postów poza liczbą postów i czasem publikacji (`prd.md:311`).
- **Dnia dzisiejszego na przeglądzie**: najpóźniejszy dzień to wczoraj, jak okresy katalogu. API przyjmie każdy prawdziwy dzień, jak `from`/`to` listy, ale SPA go nie oferuje.
- **Okresu „jeden dzień” w grupie „Okres” katalogu.** `day` w `/api/targets` służy tabeli przeglądu; ekran `/targets` się nie zmienia.
- **Odnośnika „Wszystkie cele z tego dnia (N)” do katalogu z prototypu**: tabela pokazuje wszystkie cele dnia stronami.
- **Panelu posta nad przeglądem**: post otwiera się nad listą postów celu z dnia.
- **Przekierowania starych adresów listy `/?q=…&page=…` na `/posts`.** Lista ma adres `/posts` od S-51 (2026-11-24), a `/` to teraz przegląd z własnymi kluczami.
- **Zapamiętania dnia, zakresu i strony** poza adresem (`ui-design.md:774`, poza PRD).
- **Indeksu `post_targets (published_at)` bez czerwonej sondy.**
- **Scenariusza w `PrEnvScenariosIT`**: przegląd to odczyt; pokrywają go IT trasy i E2E.

## Implementation Approach

Najpierw API, potem SPA, a na końcu wzorce i dokumenty. Każda faza kończy się zieloną bramką.

**Dzień w katalogu i karcie (faza 1).** Dzień wchodzi do istniejących tras jako alternatywa okresu, więc tabela i karta przeglądu to ten sam katalog i ta sama karta: liczby, kolejność, stronicowanie i kroki przez krawędź strony już istnieją.

**Trasa przeglądu (faza 2).** Nowa trasa daje tylko to, czego katalog nie ma: liczby dnia, źródła, trzy karty z najnowszymi postami i wcześniejszy dzień. Liczy z jednego przejścia `TargetTally` po dniu. Trzy pierwsze karty to trzy pierwsze wiersze tabeli z tej samej reguły kolejności `POSTS`; niezmiennik pilnują IT i atrapa.

**SPA (fazy 3–4).** `TargetPanel` dostaje nazwy tras i sposób czytania zakresu z trasy rodzica. Ta sama karta działa nad katalogiem i nad przeglądem bez kopii logiki panelu, a przegląd używa `useListSteps` jak katalog.

## Critical Implementation Details

**Okres i dzień w jednym parametrze trasy.** `period` ma dziś `defaultValue = "7d"`, więc trasa nie odróżni „nie podano” od „podano 7d”. Parametr staje się opcjonalny (`@Nullable`), a domyślne `7d` wybiera kod. Podane oba to 400 `invalid_request`.

**Jedna reguła dnia w API.** Wzorzec `uuuu-MM-dd`, rok 1–9999 i 400 `invalid_request` obowiązują dziś tylko w `PostController`. Wychodzą do jednego miejsca, z którego korzystają lista, katalog, karta i przegląd. SPA ma odpowiednik w `isDay` / `DAY_MAX_YEAR` (`rules.json` `limits.dayMaxYear`).

**Spójność liczb.** Liczby przeglądu czyta jedna transakcja `REPEATABLE READ` tylko do odczytu, jak karta: przejście dnia, liczby zakresów, źródła, posty kart i ich oceny. Dzięki temu posty per źródło sumują się do liczby zakresu, a karty do sum. Tabela to osobne żądanie; nocny przebieg może zmienić dane między nimi, co katalog i karta już dziś akceptują.

**Fokus po zamknięciu karty nad przeglądem.** Karta otwiera się z dwóch miejsc: z nagłówka karty celu dnia albo z wiersza tabeli. Po zamknięciu fokus wraca na odnośnik, którym ją otwarto. Gdy tego odnośnika już nie ma (krok przeszedł do innego celu), fokus idzie na nazwę celu w wierszu tabeli, a gdy i jej nie ma, na nagłówek strony. Wiersz otwartej karty ma `aria-current="true"`, jak w katalogu.

Mechanizm: dzisiejszy powrót fokusu zna tylko klucz (`TargetPanel` emituje `closed(key)`, `TargetsView.onPanelClosed` szuka wiersza w mapie `rows` po kluczu, `TargetsView.vue:213-243`), a na przeglądzie jeden klucz stoi w dwóch miejscach. `OverviewView` zapamiętuje więc przy kliknięciu nadawcę `{ key, origin: 'top' | 'table' }` i trzyma dwie mapy elementów po kluczu: nagłówki kart celu dnia i nazwy w wierszach tabeli. Przy `closed(key)`: zapamiętany nadawca, gdy jego klucz to zamknięty klucz i element jest w dokumencie; inaczej wiersz tabeli tego klucza; inaczej nagłówek strony. Wejście na kartę z adresu albo przez „wstecz” nie ma nadawcy, więc fokus idzie na wiersz tabeli. Nadawca jest czyszczony po zamknięciu.

## Faza 1: Katalog i karta dla jednego dnia (API)

### Overview

`GET /api/targets` i `GET /api/targets/card` przyjmują `day` zamiast `period`. Kontrakt dostaje wariant z `period: null`, a sonda trasy dnia.

### Changes Required:

#### 1. Jedna reguła dnia

**Files**:
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/PostController.java`
- nowy `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/PublicationDay.java` (nazwa do decyzji implementującego)

**Intent**: Wzorzec dnia, `MAX_YEAR` i sprawdzenie roku przenoszą się w jedno miejsce. `PostController` z niego korzysta, a nowe trasy dnia biorą tę samą regułę zamiast kopii.

**Contract**:
- `DAY = "uuuu-MM-dd"` dla `@DateTimeFormat`;
- `MAX_YEAR = 9999` (`SpaRulesTest` porównuje go z `limits.dayMaxYear`; odwołanie przechodzi na nowe miejsce);
- `boolean outOfRange(LocalDate)` dla roku spoza 1–9999.

Zachowanie `GET /api/posts` się nie zmienia; pilnują go istniejące IT listy.

#### 2. Dzień w trasach katalogu i karty

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/TargetController.java`

**Intent**: Oba punkty wejścia przyjmują `day`. Dla dnia wołają ten sam `TargetCatalog.page` / `card` z `from = to = day`. Odpowiedź z dniem ma `period: null`.

**Contract**:
- `GET /api/targets` i `GET /api/targets/card` mają `@RequestParam(required = false) @Nullable TargetPeriod period` oraz `@RequestParam(required = false) @DateTimeFormat(pattern = DAY) @Nullable LocalDate day`.
- Bez obu parametrów obowiązuje `7d` (jak dziś); z `day` jest `from = to = day`.
- Odpowiedź 400 `invalid_request` dostają: oba parametry naraz, dzień w złym formacie i rok spoza 1–9999. Dzień przyszły daje zera, jak `from`/`to` listy.
- `TargetPage.period` i `TargetCard.period` są `@Nullable`; javadoc rekordów i tras opisuje `day`.
- Reguła tally, `scopeCounts` i `q` / `order` / `page` / `size` działają jak dla okresu.

#### 3. Kontrakt

**Files**:
- `szczur-radar-api/src/test/java/pl/szczurradar/api/posts/api/TargetsApiIT.java`
- `.../posts/api/TargetCardApiIT.java`
- `.../contract/ContractRegistry.java`
- nowe `szczur-radar-web/src/contract/targets-page-day.json`, `target-card-day.json`
- `szczur-radar-web/src/contract/samples.ts`
- `szczur-radar-web/src/api/targets.ts`

**Intent**: IT sprawdzają dzień: liczby jednego dnia, granice dnia w Warszawie (post o 23:30 i 00:30 czasu warszawskiego, także w dniu zmiany czasu) oraz 400 dla obu parametrów i złego dnia. Każdy IT porównuje odpowiedź ze swoim plikiem kontraktu dnia (`ContractFiles.assertMatches`); pierwszy plik powstaje z zamaskowanego ciała, które IT wypisuje przy niezgodności. `ContractRegistry.SHAPES` dostaje te pliki przy swoich trasach. `ContractVariantsTest` widzi wtedy `period` `null` w jednym pliku i nie-`null` w innym, bez wpisu w `KNOWN_GAPS`. Typy TS dostają `period: TargetPeriod | null`, a `samples.ts` dwie próbki.

**Contract**: nazwy plików `targets-page-day.json`, `target-card-day.json`. `shapes.test.ts` i `responseTypes.test.ts` są zielone. Widoki SPA, które czytają `period`, kompilują się z `null` (do fazy 3 wystarczy wąskie zawężenie typu w katalogu, który zawsze wysyła okres).

#### 4. Sonda kosztu: trasy dnia

**Files**:
- `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java`
- `.../measurement/README.md`

**Intent**: Dwie trasy dnia z tymi samymi stałymi SQL co produkcja: „katalog, jeden dzień” (dzień z największą liczbą postów sondy) i „karta celu, jeden dzień, częsty cel”. `BEFORE_MS` dostaje dla nich „—”.

**Contract**: trasy w liście tras sondy (`ReadCostProbe.java:405-436`); `card(db, …)` i `catalogue(db, …)` przyjmują zakres dni zamiast samego okresu.

### Success Criteria:

#### Automated Verification:

- Testy API i kontraktu: `TargetsApiIT`, `TargetCardApiIT`, `PostsApiIT`, `ContractRoutesIT`, `ContractVariantsTest`, `SpaRulesTest`, `AuthorizationCompletenessIT`
- Pełna bramka API: `cd szczur-radar-api && ./mvnw -B verify`
- Kształty SPA: `cd szczur-radar-web && npm test -- src/contract && npm run build`
- Celowe złamanie: `from = day.minusDays(1)` w trasie dnia czerwieni `TargetsApiIT`; cofnięte

---

## Faza 2: Trasa przeglądu dnia (API)

### Overview

`GET /api/overview` z liczbami dnia, źródłami, trzema kartami i wcześniejszym dniem z postami. Dochodzą pomiar kosztu i warunkowy indeks.

### Changes Required:

#### 1. Dzień w tally

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetTally.java`

**Intent**: Z jednego przejścia po celach dnia tally daje sumy dnia i trzy pierwsze cele z ich najnowszymi postami. Reguła „najnowszych” jest wspólna z `card` (wydzielona, nie skopiowana), a kolejność kart to kolejność `TargetOrder.POSTS` z `page`.

**Contract** (nazwy do decyzji implementującego):
- `static Day day(Stream<TargetStance> stances, int top, int newest)` zwraca `Day(Totals totals, List<Card> top)`.
- `Totals(long targets, long stances, long bullish, long bearish, long other)`, gdzie `targets` to liczba kluczy, a `stances = bullish + bearish + other` = suma `posts` wierszy.
- `top` to najwyżej `top` kart w kolejności katalogu: posty malejąco, potem nazwa po polsku, potem klucz. Każda karta ma wiersz klucza i najwyżej `newest` postów (najpierw `publishedAt` malejąco, potem id malejąco), jak `card`.
- Javadoc mówi, że `day` trzyma posty wszystkich kluczy, więc służy jednemu dniowi.
- `card(key, stream, limit)` zachowuje zachowanie; `TargetTallyTest` dalej przechodzi.

#### 2. Odczyty dnia

**Files**:
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java`
- `.../posts/TargetCatalog.java`
- nowy rekord wyniku, np. `.../posts/TargetCatalogDay.java`

**Intent**: Do repozytorium dochodzą dwa zapytania:
- `SOURCE_COUNTS`: posty dnia per źródło w obu zakresach;
- `LATEST_BEFORE`: najpóźniejszy `published_at` posta z faktami przed początkiem dnia.

Oba stoją na `WITH_FACTS` i zakresie indeksu `ix_posts_stage_published`. `LATEST_BEFORE` czyta sam indeks (`ORDER BY published_at DESC LIMIT 1`), a `SOURCE_COUNTS` dodatkowo wiersze tabeli dnia, bo `source` nie jest w `INCLUDE` (ok. 480 wierszy, tanio). `TargetCatalog.day(day, zone, scope)` w jednej transakcji `REPEATABLE READ` tylko do odczytu wykonuje kolejno:
1. przejście dnia (`TARGET_STANCES` → `TargetTally.day(..., TOP_TARGETS, TOP_STATEMENTS)`);
2. `PERIOD_COUNTS` i `SOURCE_COUNTS`;
3. jedno `CARD_POSTS` i jedno `findLatestOk` dla wszystkich (≤ 9) postów kart, bez trzykrotnego wywołania `card`; `hedged` liczy to samo `hedgedAt`, co karta;
4. `LATEST_BEFORE` tylko wtedy, gdy dzień nie ma postów w zakresie „Wszystkie”.

**Contract**:
- `TOP_TARGETS = 3`, `TOP_STATEMENTS = 3`.
- `SOURCE_COUNTS` zwraca `(source, investment, all)` dla źródeł z co najmniej jednym postem dnia, w kolejności `Source`.
- `LATEST_BEFORE` zamienia się w dzień warszawski w Javie (`PipelineRunService.ZONE`).
- Przegląd wysyła instrukcje w kolejności 1–4 powyżej, bez pętli po kartach (najwyżej 6: przejście, dwa liczniki, posty kart, ich oceny, ewentualnie `LATEST_BEFORE`). Repozytorium nie ma licznika instrukcji, więc tego nie pilnuje test; koszt całości mierzy sonda (kryterium 2.5).

#### 3. Trasa

**File**: nowy `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/OverviewController.java`

**Intent**: Trasa przeglądu dnia z sesją (deny-by-default, bez wpisu w `PUBLIC_ROUTES`). Dzień ma tę samą regułę co faza 1; domyślnie jest to wczoraj w Warszawie.

**Contract**: `GET /api/overview?day=yyyy-MM-dd&scope=investment|all` zwraca:

```
DayOverview(LocalDate day, PostScope scope, ScopeCounts scopeCounts,
            List<SourcePosts> sources,              // (Source source, long posts) zakresu z adresu, posty > 0, kolejność Source
            long targets, long stances, long bullish, long bearish, long other,
            List<DayTarget> top,                    // ≤ 3, kolejność katalogu
            @Nullable LocalDate earlierDay)         // tylko gdy scopeCounts.all == 0 i jest wcześniejszy dzień z postami
DayTarget(String key, String name, TargetKind kind, long posts, long bullish, long bearish, long other,
          List<TargetStatement> statements)         // ≤ 3, ten sam rekord co karta (S-58)
```

`TargetStatement` i `StatementStance` przechodzą z `TargetController` do wspólnego miejsca w pakiecie `posts/api`. Wartości 400 `invalid_request` są jak w fazie 1 (zły dzień, rok, nieznany `scope`).

#### 4. Kontrakt i IT

**Files**:
- nowy `szczur-radar-api/src/test/java/pl/szczurradar/api/posts/api/OverviewApiIT.java`
- `.../contract/ContractRegistry.java`
- nowe `szczur-radar-web/src/contract/overview.json` (dzień z danymi, `earlierDay: null`) i `overview-empty.json` (pusty dzień, `earlierDay` ustawiony)
- `szczur-radar-web/src/contract/samples.ts`
- nowy `szczur-radar-web/src/api/overview.ts` (typy i `fetchOverview`)

**Intent**: IT sprawdzają na danych z `PostSeeds`:
- posty zakresu per źródło sumują się do liczby zakresu;
- `stances = bullish + bearish + other` i jest równe sumie `posts` wierszy `/api/targets?day` tego dnia;
- `top` to trzy pierwsze wiersze `/api/targets?day&order=posts`, z remisem o miejsce 3 rozstrzygniętym nazwą;
- post z dwoma celami jednego klucza w różnych stanowiskach liczy się raz, jako `other`, i ma dwa stanowiska w `statements`;
- `hedged` pochodzi z najnowszej oceny `ok`;
- post nieinwestycyjny i wynik odsiewu zmieniają tylko liczby zakresu „Wszystkie” i źródła tego zakresu;
- granice dnia w Warszawie są dotrzymane;
- `earlierDay` jest `null`, gdy dzień ma posty, a dla pustego dnia wskazuje najbliższy wcześniejszy dzień z postami;
- odpowiedzi 400 są zgodne z regułą.

IT porównują odpowiedzi z plikami kontraktu (`ContractFiles.assertMatches`); pierwsze pliki powstają z zamaskowanego ciała, które IT wypisuje przy niezgodności. `SHAPES` dostaje `GET /api/overview` z oboma plikami.

**Contract**: `ContractVariantsTest` jest zielony bez `KNOWN_GAPS`: `earlierDay` ma `null` i nie-`null`, a listy `sources`, `top` i `statements` są niepuste w `overview.json`. `AuthorizationCompletenessIT` i `ContractRoutesIT` są zielone.

#### 5. Pomiar kosztu i warunkowy indeks

**Files**:
- `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java`, `README.md`
- `context/changes/daily-overview/evidence/read-cost-overview.md` (nowy)
- warunkowo `szczur-radar-api/src/main/resources/db/migration/V19__post_targets_published_at.sql`

**Intent**: Trasa „przegląd dnia” (dzień z największą liczbą postów sondy) wysyła te same stałe SQL co `TargetCatalog.day`. Raport z bramką 450 ms obejmuje trzy trasy dnia i porównanie tras katalogu i karty z `read-cost-card.md`. Gdy któraś trasa przekracza próg, dochodzi migracja indeksu btree `post_targets (published_at)` i nowy pomiar w tym samym raporcie.

**Contract**:
- polecenie: `./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450 -Dcost.out=../context/changes/daily-overview/evidence/read-cost-overview.md`;
- migracja tylko przy czerwieni sondy; tabela bez zmian, więc `tools/db-backup/tables.sh` się nie zmienia;
- z migracją: `JpaSchemaIT` i `MigrationsIT` zielone, a `deploy-plan.md` dostaje okno bez merge'a 00:30–01:30 UTC.

### Success Criteria:

#### Automated Verification:

- Testy API: `OverviewApiIT`, `TargetsApiIT`, `TargetCardApiIT`, `TargetTallyTest`, `ContractRoutesIT`, `ContractVariantsTest`, `AuthorizationCompletenessIT`
- Pełna bramka: `cd szczur-radar-api && ./mvnw -B verify`
- Mutacje: `cd szczur-radar-api && ./mvnw -B -Pmutation test` bez nowych ocalałych mutantów `TargetTally`
- Kształty SPA: `cd szczur-radar-web && npm test -- src/contract && npm run build`
- Koszt: `ReadCostProbe` z progiem 450 ms zielony dla trzech tras dnia, raport w `evidence/read-cost-overview.md` (z migracją indeksu i drugim pomiarem, jeśli pierwszy był czerwony)
- Celowe złamanie: kolejność kart po nazwie zamiast po postach czerwieni `TargetTallyTest` i `OverviewApiIT`; cofnięte

---

## Faza 3: Dane i komponenty przeglądu (SPA)

### Overview

Klient, klucze adresu, format dnia, atrapa z trybem `OVERVIEW`, dwa nowe komponenty i karta celu uogólniona na dzień.

### Changes Required:

#### 1. Klient i klucze adresu

**Files**:
- `szczur-radar-web/src/api/targets.ts`
- `szczur-radar-web/src/api/overview.ts`
- nowy `szczur-radar-web/src/overviewQuery.ts` (+ test)
- `szczur-radar-web/src/labels.ts` (+ test)

**Intent**: `fetchTargets` i `fetchTargetCard` przyjmują zakres: okres albo dzień (`{ period } | { day }`). `overviewQuery.ts` czyta i pisze klucze przeglądu, a `labels.ts` dostaje podtytuł dnia.

**Contract**:
- `overviewFromQuery(query, yesterday) → { day, scope, page }`:
  - `day` niepoprawny według `isDay` albo późniejszy niż wczoraj wypada na wczoraj;
  - `scope` czytają `scopeFromQuery` / `scopeToQuery`;
  - `page` to liczba od 0.
- `overviewToQuery` nie pisze wartości domyślnych (wczoraj, `investment`, strona 0).
- Pomocnicze funkcje dni (wczoraj w Warszawie dla `Date`, dzień ± 1) powstają w jednym miejscu, obok `postDays.ts`.
- Format podtytułu: „wtorek, 20 października 2026” (`ui-design.md:543`), z części Intl, których używa `postDays.ts`.

#### 2. Atrapa

**Files**:
- `szczur-radar-web/dev/mock-api.js`
- `szczur-radar-web/src/contract/mockModes.ts`
- `szczur-radar-web/src/contract/mockApi.test.ts`

**Intent**: Atrapa dostaje `day` w `/api/targets` i `/card` oraz `GET /api/overview`, liczone z tych samych postów i tego samego tally atrapy. Nowy tryb `OVERVIEW` ma wartości `data` (domyślna), `loading` i `error`: `loading` wstrzymuje odpowiedź przeglądu, a `error` zwraca 500. Pusty dzień to adres dnia bez danych, bez osobnego trybu.

**Contract**:
- `MODE_VALUES` atrapy i `MOCK_MODE_VALUES` mają wpis `OVERVIEW`, a nagłówek atrapy ma jego wiersz.
- `ROUTES` w `mockApi.test.ts` dostaje `GET /api/overview` (pliki `overview.json`, `overview-empty.json`) i warianty dnia katalogu i karty.
- Wiersze 400 obejmują `period` z `day` naraz i zły dzień.
- Niezmienniki atrapy:
  - `top` przeglądu to trzy pierwsze wiersze `/api/targets?day`;
  - suma kubełków to suma `posts` wierszy;
  - źródła sumują się do liczby zakresu;
  - `earlierDay` dla 19.10 to 12.10.

#### 3. Klocek liczby i karta celu dnia

**Files**:
- nowe `szczur-radar-web/src/components/FigureTile.vue`, `DayTargetCard.vue` (+ testy)
- `szczur-radar-web/src/views/KitchenSinkView.vue`
- `szczur-radar-web/src/styleContract.test.ts` (`CLEANED`)

**Intent**: Dwa komponenty z projektu (`ui-design.md`, „Klocek liczby”, „Karta celu dnia”) na tokenach, z wariantami na arkuszu komponentów w sekcjach „Klocek liczby” i „Karta celu dnia”.

**Contract**:
- `FigureTile` to jeden element listy opisowej: `div` z `dt` (podpis) i `dd` (liczba szeryfem i drobne wyjaśnienie). Rodzic daje `dl`.
  - Props: `label`, `value`, `sub`, `tone?: 'bullish' | 'bearish' | 'other'` (znak i kolor stanowiska) oraz `loading` (szkielet liczby).
  - Bez wartości pokazuje „–” i podpis z rodzica („brak stanowisk”).
- `DayTargetCard` to `article` z nagłówkiem 3 i nazwą celu jako odnośnikiem (`to` z props), liczbą postów z odmianą (`plural`) i `ProportionBar size="lg"`. Pod nim lista najnowszych postów: godzina (`time` z `datetime`), tytuł (`postTitle`), każde różne stanowisko przez `StanceText`, a cały wpis to odnośnik (`postTo(statement)` z props).
- Oba komponenty trafiają na listę `CLEANED`.

#### 4. Karta celu dla dnia

**Files**:
- `szczur-radar-web/src/views/TargetPanel.vue`, `src/components/TargetPanelBar.vue`, `src/components/TargetCardContent.vue` (+ testy)
- `szczur-radar-web/src/router/index.ts` (props trasy `target`)

**Intent**: Karta nie zna już nazw tras katalogu. Trasa, która ją rysuje, podaje swoją listę, swoją trasę karty i sposób czytania zakresu z adresu.

**Contract**:
- `TargetPanel` dostaje z `props` trasy `listRoute`, `cardRoute` i `rangeFromQuery(query) → { period } | { day }`. Wartości trasy `target` (`targets`, `target`, `targetsFromQuery`) zachowują dzisiejsze zachowanie, co pokazują testy `TargetPanel.test.ts` bez zmian asercji.
- `TargetPanelBar` dla dnia pokazuje dzień (`dd.mm.rrrr`) w miejscu okresu. `TargetCardContent` dla dnia ma pusty stan i „Pokazano N z M” w słowach dnia („z tego dnia”).
- Odnośniki wypowiedzi zostają z `card.from/to`.
- `TargetPanel` nadal emituje `closed(key)` (dziś `TargetPanel.vue:205`); powrót fokusu należy do widoku listy.

### Success Criteria:

#### Automated Verification:

- Testy SPA: `cd szczur-radar-web && npm test` (m.in. `mockApi.test.ts`, `shapes.test.ts`, `rules.test.ts`, `overviewQuery.test.ts`, `labels.test.ts`, `FigureTile.test.ts`, `DayTargetCard.test.ts`, `TargetPanel.test.ts`, `styleContract.test.ts`)
- Typy i build: `npm run build`
- Zgodność z projektem: `node tools/design-check/design-check.mjs app` zielony
- Celowe złamanie: atrapa z `top` posortowanym po nazwie czerwieni niezmiennik przeglądu w `mockApi.test.ts`; cofnięte

---

## Faza 4: Przegląd jako ekran startowy (SPA)

### Overview

Widok „Przegląd dnia” pod `/`, karta celu nad nim, pozycja „Przegląd” w nawigacji i przepięte testy wejścia do aplikacji.

### Changes Required:

#### 1. Trasy i granica ekranu

**Files**:
- `szczur-radar-web/src/router/index.ts`, `screens.ts`, `scroll.ts` (+ testy)
- `szczur-radar-web/src/components/AppShell.vue`, `AppBar.vue` (+ testy)

**Intent**: `/` przestaje przekierowywać i staje się przeglądem. Karta celu dnia to trasa potomna. Otwarcie i zamknięcie karty, kroki oraz zmiana dnia, zakresu i strony to jeden ekran: bez przewijania i bez ponownego czytania daty danych i powiadomień. „Przegląd” jest pierwszą pozycją nawigacji, a znak aplikacji prowadzi do przeglądu.

**Contract**:
- Trasa `overview`: `path: ''`, `meta: { section: 'overview', column: 'wide' }`.
- Dziecko `overview-target`: `path: 'day/:name'`, z `props` z fazy 3 (`listRoute: 'overview'`, `cardRoute: 'overview-target'`, zakres z `overviewFromQuery`); klucze `day`, `scope`, `page` zostają w zapytaniu.
- `AppSection` ma `'overview'`, a `isOverviewScreen` wchodzi do `withinOneScreen`.
- `AppShell.entries` zaczyna się od `{ label: 'Przegląd', name: 'overview', section: 'overview' }`, a znak w `AppBar` prowadzi do `{ name: 'overview' }`.
- Nagłówki komentarzy (`AppShell.vue:2-11`, `router/index.ts:60-61`) mówią o przeglądzie, nie o „S-59”.

#### 2. Widok

**File**: nowy `szczur-radar-web/src/views/OverviewView.vue` (+ `OverviewView.test.ts`)

**Intent**: Ekran według prototypu `overview` i kontraktu E2E.

**Contract**:
- **Nagłówek.** `PageHeader` „Przegląd dnia” z podtytułem dnia. W slocie `tools` stoją `ScopeSwitch` z liczbami `scopeCounts` oraz grupa „Wybór dnia”:
  - `AppButton` „Poprzedni dzień” i „Następny dzień” (tylko ikony; „Następny dzień” wyłączony na wczoraj);
  - pole daty „Dzień” z `max` = wczoraj, stosowane przy zmianie pełnym dniem nie późniejszym niż wczoraj;
  - błąd pod polem (`aria-invalid`, opis pola, region `aria-live`): „Wpisz pełną datę.” dla daty wpisanej w części (`validity.badInput`) i „Wybierz dzień nie późniejszy niż wczoraj.” dla dnia po wczoraj; błąd nic nie stosuje, a fokus zostaje na polu.
- **Klocki.** `dl` z pięcioma `FigureTile`:
  - „Posty”: liczba zakresu; wyjaśnienie to źródła („Wykop 96, Reddit 32” z `postOrigin`/nazw źródeł).
  - „Cele ze stanowiskiem”: `targets`; wyjaśnienie „N stanowisk autorów” z odmianą.
  - „Wzrostowe”, „Spadkowe”, „Pozostałe”: procent bez miejsc po przecinku z `stances`; wyjaśnienie „N stanowisk” z odmianą.
  - Zaokrąglenie: `Math.round` osobno w każdym klocku, więc suma trzech może dać 99 albo 101 (1/1/1 → 33/33/33). Udział większy od 0, który zaokrągliłby się do 0, pokazuje „<1%”. Reguła stoi w jednej funkcji w `labels.ts`.
  - Dzień bez stanowisk ma „–” i „brak stanowisk”.
- **Region „Najczęściej omawiane”.** Sekcja z nagłówkiem 2 i notą: „Trzy cele z największą liczbą postów; przy równej liczbie decyduje nazwa. Pod każdym najnowsze posty.” Pod nią `DayTargetCard` dla `top`:
  - nazwa celu prowadzi do `overview-target`;
  - post prowadzi do `/posts/<id>` z `q=<klucz>`, `from = to = dzień` i zakresem `scopeToQuery`.
- **Region „Wszystkie cele dnia”.** Sekcja z nagłówkiem 2, notą z prototypu i `DataTable`:
  - kolumny „Cel”, „Posty”, „Udział”, „Wzrostowe”, „Spadkowe”, „Pozostałe”;
  - nazwa celu w nagłówku wiersza jest odnośnikiem do karty, a wiersz otwartej karty ma `aria-current="true"`;
  - `PagerNav` „Poprzednie”/„Następne” z `TARGETS_PAGE_SIZE`; dane z `fetchTargets({ day }, scope, null, 'posts', page, size)`.
- **Karta.** `RouterView` z `items` strony tabeli i `useListSteps`: kroki przechodzą przez krawędź strony z `replace`, jak w katalogu, a fokus po zamknięciu wraca według „Critical Implementation Details” (nadawca `{ key, origin }`, dwie mapy elementów, potem wiersz, potem nagłówek).
- **Stany.**
  - Ładowanie: szkielet klocków i sekcji, `aria-busy` na regionach.
  - Błąd przeglądu: `ErrorState` „Nie udało się wczytać przeglądu dnia” z „Spróbuj ponownie”. Błąd tabeli: `ErrorState` „Nie udało się wczytać celów dnia” w jej regionie; reszta działa.
  - `scopeCounts.all == 0`: `EmptyState` „Brak postów z tego dnia” z przyciskiem „Pokaż ostatni dzień z danymi” (ustawia `earlierDay`), bez przycisku, gdy `earlierDay` jest `null`.
  - Zakres „Inwestycyjne” ma 0, a „Wszystkie” ma posty: `EmptyState` „Brak postów inwestycyjnych” z „Pokaż wszystkie”.
- **Fokus i dostępność.** Po wczytaniu nowego dnia fokus idzie na nagłówek strony (`PageHeader.focus()`), jak w innych widokach. Linia statusu dla czytnika (`role="status"`) mówi o dniu i liczbie postów, jak w katalogu.

#### 3. Przepięte testy jednostkowe

**Files**:
- `src/router/index.test.ts`: `/login?redirect=/` zamiast `/posts` (`:77`, `:82`, `:87`); test przekierowania `/` na listę zastąpiony testem trasy `overview`; zalogowany na `/login` trafia na `/`.
- `src/components/AppShell.test.ts` (`:137-168`, `:411`) i `src/components/AppBar.test.ts` (`:19-20`, `:50-60`): „Przegląd” na początku listy, wiersz `['/', 'Przegląd']`, znak prowadzi do przeglądu.
- `src/components/NotificationBell.test.ts` (`:404`, `:415`, `:508`, `:527`), `src/notificationsStore.test.ts:169` i `src/router/scroll.test.ts`: przypadki przeglądu i karty dnia jako jednego ekranu.
- `src/views/LoginView.test.ts:112`: obcy `redirect` prowadzi na `/` (przegląd), nie na `/posts`.
- `src/views/KitchenSinkView.vue:208-211`: pozycje nawigacji z „Przegląd” na początku (wzorzec `kitchen-sink-pasek-aplikacji` w fazie 5).
- Nagłówek `dev/mock-api.js:181-182`: lista pozycji nawigacji z „Przegląd”.

**Intent**: Testy mówią prawdę o nowym ekranie startowym, a nie o przekierowaniu.

**Contract**: każda zmieniona asercja opisuje zachowanie przeglądu; żadna nie jest usunięta bez następcy.

#### 4. E2E

**Files**:
- nowy `szczur-radar-web/e2e/overview.spec.ts`
- `e2e/auth.spec.ts` (`:59-60`, `:92`), `e2e/admin.spec.ts:377-378`, `e2e/shell.spec.ts` (`:19`, `:15-66`, `:75-96`), `e2e/theme.spec.ts` i `e2e/session-guard.spec.ts` (sprawdzone pod kątem ekranu po logowaniu)
- `e2e/feed.spec.ts:129-139` („stary adres listy z filtrem prowadzi na /posts”): zastąpiony następcą „stary adres listy `/?q=orlen&direction=bullish` prowadzi na przegląd wczoraj, a nieznane klucze ani go nie psują, ani nie zmieniają dnia” (świadomie, „What We're NOT Doing”)
- `e2e/targets.spec.ts:33-43` i `e2e/target.spec.ts:160,175`: sprawdzone pod kątem nowej pozycji nawigacji (asercje odnośnika „Posty” i `aria-current`)

**Intent**: Przepływy z wiersza `overview` kontraktu E2E, nazwane ryzykiem, które pilnują:
- logowanie prowadzi na przegląd, a „Przegląd” ma `aria-current="page"`;
- zmiana dnia przyciskami i polem zmienia liczby, cele i `day` w adresie;
- „Wszystkie” zwiększa „Posty” o posty nieinwestycyjne, a liczby celów zostają;
- klik nazwy celu w karcie i w tabeli otwiera dialog karty pod `/day/<klucz>` z kluczami przeglądu, a „Następny cel” idzie po tabeli;
- Esc zamyka kartę i przywraca fokus na odnośnik, którym ją otwarto: nagłówek karty celu dnia, gdy otwarto z karty, i nazwę w wierszu, gdy z tabeli;
- klik posta w karcie celu dnia otwiera panel posta nad listą ze znacznikami „Cel: <klucz>” i dnia;
- pusty dzień daje „Pokaż ostatni dzień z danymi”, który przechodzi do 12.10;
- dzień po wczoraj w polu daje błąd, a adres się nie zmienia;
- ładowanie i błąd z „Spróbuj ponownie” działają w trybie `OVERVIEW`;
- przy 320 px strona nie przewija się w poziomie.

Przepięte testy zmieniają ekran po logowaniu i po odmowie roli na przegląd, a listę pozycji nawigacji na `['Przegląd', 'Posty', 'Cele', 'Panel admina']`.

**Contract**: lokatory po roli, etykiecie i tekście w `banner` / `main` / nazwanych regionach; `test` i `expect` z `e2e/fixtures.ts`; bez CSS i `waitForTimeout`.

### Success Criteria:

#### Automated Verification:

- Testy SPA: `cd szczur-radar-web && npm test` (router, `screens`, `scroll`, `AppShell`, `AppBar`, `NotificationBell`, `notificationsStore`, `LoginView`, `OverviewView`, `TargetPanel`)
- Typy i build: `npm run build`
- E2E: `npm run e2e` (w tym `overview.spec.ts` i przepięte `auth`, `admin`, `shell`, `theme`, `session-guard`, `feed`, `targets`, `target`)
- Celowe złamanie: usunięcie `overview-target` z `withinOneScreen` czerwieni przypadki karty dnia w `NotificationBell.test.ts` i `AppShell.test.ts`; cofnięte

---

## Faza 5: Wzorce, dokumenty i weryfikacja

### Overview

Cele F-06 dla przeglądu i zaktualizowane wzorce po nowej pozycji nawigacji, projekt i dokumenty zgodne z kodem, CI, PR env i zrzuty obok prototypu.

### Changes Required:

#### 1. Wzorce F-06

**Files**:
- `szczur-radar-web/visual/targets.ts`
- `szczur-radar-web/visual/__screenshots__/**`

**Intent**: Nowe widoki w `VIEWS`:
- `view-overview` (`/?day=2026-10-12`);
- `view-overview-empty` (`/`, 19.10);
- `view-overview-loading`, `view-overview-error` (tryb `OVERVIEW`);
- `view-overview-target` (karta częstego celu 12.10 nad przeglądem).

Każdy ma moment gotowości po rolach i tekstach. Sekcje arkusza „Klocek liczby” i „Karta celu dnia” dostają wzorce same. Nowa pozycja nawigacji zmienia wzorce wszystkich 19 widoków po zalogowaniu w czterech projektach, `kitchen-sink-pasek-aplikacji` i `state-nawigacja-*`; zmiana jest świadoma, a opis PR podaje jej grupy i powód.

**Contract**: `npm run visual:update` (dwa przebiegi: pierwszy jest czerwony na nowych celach, jak opisuje `REPOSITORY_GUIDELINES.md`), potem zielone `npm run visual:docker`. Testy axe na nowych widokach przechodzą bez wyjątków.

#### 2. Projekt

**Files**:
- `context/foundation/ui-design/prototypes/screens/overview.html`
- `context/foundation/ui-design/screens/overview-*.png`
- `context/foundation/ui-design.md`

**Intent**: Prototyp zgodny z decyzjami planu:
- tabela ze stronicowaniem zamiast odnośnika „Wszystkie cele z tego dnia (41)”;
- nota o remisie w „Najczęściej omawiane”;
- „Następny dzień” wyłączony na wczoraj.

Zrzuty odświeża `design-check shots`. `ui-design.md` dostaje:
- wiersz `overview` kontraktu E2E (klucze `day`, `scope`, `page`; karta pod `/day/<klucz>` z krokami po tabeli; post z karty celu dnia nad listą celu z dnia; pusty dzień i „Pokaż ostatni dzień z danymi”; błędy pola „Dzień”; tryb `OVERVIEW`);
- „Nazwy” (nowe teksty);
- „Ekran startowy” (stan po S-59 wykonany);
- „Istniejące testy, które zmiana łamie” (wiersze S-59 jako wykonane, z listą z fazy 4);
- „Decyzję właściciela” (wiersz wpisany po akceptacji).

**Contract**: `design-check pages`, `shots`, `inventory`, `doc --stage 4` i `app` zielone.

#### 3. Dokumenty repozytorium

**Files**:
- `REPOSITORY_GUIDELINES.md`
- `context/deployment/deploy-plan.md`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetTally.java` (javadoc)
- `context/foundation/roadmap.md`

**Intent**:
- `REPOSITORY_GUIDELINES.md`:
  - `GET /api/overview` i `day` w `/api/targets` / `/card` w opisie `posts`;
  - trasa `overview` i dziecko `overview-target`, `overviewQuery.ts`, `FigureTile`, `DayTargetCard` i uogólniony `TargetPanel` w opisie SPA;
  - sekcje „Wspólne komponenty” i „Visual check” o nowym trybie `OVERVIEW`;
  - usunięte zdania „until S-59…”, „S-59 is to reuse…”, „the day's overview (S-59) is to reuse it for one day”.
- `deploy-plan.md`: nowa sekcja „S-59: przegląd dnia (daily-overview)” z linią Status prawdziwą po merge'u (`lessons.md`). Zawiera:
  - co się zmienia: trasy, ekran startowy, ewentualna migracja;
  - koszt z `evidence/read-cost-overview.md`;
  - okno deployu: nowe SPA na starym API do końca deployu API pokazuje błąd przeglądu (`/api/overview` daje 404), ale tabela i karta celu dostają 200 z danymi 7 dni pod nagłówkiem jednego dnia, bo stare API pomija nieznany `day` i bierze domyślne `period=7d`; okno trwa krótko (web zwykle kończy deploy przed API z pre-deployem `migrate`), a runbook każe ocenić przegląd dopiero po starcie nowego API; przy migracji bez merge'a 00:30–01:30 UTC;
  - runbook po merge'u: CI, start API, ekran przez `playwright-cli`, czas `GET /api/overview` dla wczoraj;
  - wycofanie: revert; indeks zostaje jako nieszkodliwy.
- Javadoc `TargetTally` mówi o `day` zamiast „is to take”.
- Roadmapa: statusy przesuwają `/10x-implement` i `/10x-archive`; obraz `docs/visuals/roadmap.svg` jest generowany z nimi (`tools/render_roadmap_svg.py`).

**Contract**: zdania o S-59 w czasie przyszłym nie zostają w `REPOSITORY_GUIDELINES.md` ani w javadocu (`grep -n "S-59" REPOSITORY_GUIDELINES.md` daje tylko opisy wykonanego).

#### 4. PR env

**Intent**: Po zielonym CI agent w PR env:
- zakłada jednorazowe konto admina (`lessons.md`: link i hasło tylko w zmiennych powłoki, ciasteczko w scratchpadzie usunięte po kontroli);
- gdy baza nie ma ocenionych postów, uruchamia z `/admin` przebieg zakresu D-2…D-1 i czeka na jego koniec;
- przechodzi w `playwright-cli` logowanie → przegląd → zmianę dnia → kartę celu → post z karty celu dnia;
- robi zrzuty przeglądu przy 1280 i 375 px w obu motywach i zestawia je w opisie PR z `ui-design/screens/overview-*.png`.

### Success Criteria:

#### Automated Verification:

- Wzorce: `cd szczur-radar-web && npm run visual:docker` zielone po `npm run visual:update` dla nowych `view-overview*`, sekcji „Klocek liczby” i „Karta celu dnia” oraz zmienionych wzorców nawigacji
- Projekt: `node tools/design-check/design-check.mjs pages context/foundation/ui-design/prototypes/screens/overview.html`, `inventory context/foundation/ui-design/screens.json`, `doc --stage 4` i `app` zielone
- Pełne bramki: `cd szczur-radar-api && ./mvnw -B verify`, `cd szczur-radar-web && npm test && npm run build && npm run e2e`
- Dokumenty: `grep -n "until S-59\|S-59 is to\|is to reuse it for one day" REPOSITORY_GUIDELINES.md` nic nie zwraca; `deploy-plan.md` ma sekcję S-59 z linią Status w formie „delivered by PR #N; …”
- CI na PR zielone: `gh pr checks <PR> --watch` bez czerwonego joba (w tym `mutation`, `web-e2e`, `railway-config`)
- PR env: start API bez ERROR (`railway logs` usługi `szczur-radar-api` w środowisku PR)
- PR env, agent z jednorazowym kontem admina (`create-user --role admin` przez `railway ssh`, aktywacja i logowanie `curl`, ciasteczko w scratchpadzie usunięte po kontroli): `playwright-cli` przechodzi logowanie → przegląd → zmianę dnia → kartę celu → post z karty celu dnia; zrzuty 1280/375 w obu motywach w opisie PR obok `overview-*.png`
- Opis PR wymienia zmienione grupy wzorców F-06 (wszystkie widoki po zalogowaniu przez pozycję „Przegląd”, pasek aplikacji, stany nawigacji, nowe widoki przeglądu i sekcje arkusza) i powód, a także wynik pomiaru kosztu i to, czy weszła migracja

#### Manual Verification:

- Właściciel akceptuje przegląd na zrzutach obok prototypu (opis PR) i zmieniony prototyp `overview.html`; po akceptacji wiersz w „Decyzji właściciela” w `ui-design.md`

---

## Testing Strategy

### Unit Tests:

- `TargetTallyTest`:
  - `day` liczy sumy i spełnia `stances = bullish + bearish + other` = Σ `posts`;
  - przy remisie o miejsce 3 decyduje nazwa po polsku, potem klucz;
  - `newest` ucina i sortuje jak `card`;
  - dzień bez celów daje zera i pustą listę;
  - klucz pusty po normalizacji nie liczy się nigdzie;
  - `card` zachowuje zachowanie.
- `overviewQuery.test.ts`: dzień niepoprawny i późniejszy niż wczoraj, wartości domyślne bez kluczy, zakres, strona.
- `labels.test.ts`: podtytuł dnia, także w dniu zmiany czasu; udział procentowy (`Math.round`, 1/1/1 → 33%, 1 z 1000 → „<1%”, 0 → „0%”).
- `FigureTile`, `DayTargetCard`: role, nazwy i odmiana liczb; „–” i „brak stanowisk”; odnośniki.
- `OverviewView.test.ts`: stany (ładowanie, błąd przeglądu, błąd tabeli, pusty dzień z `earlierDay` i bez, brak inwestycyjnych), błędy pola „Dzień”, „Następny dzień” wyłączony na wczoraj, adres po zmianie dnia, zakresu i strony; powrót fokusu po zamknięciu karty: otwarta z karty celu dnia → jej nagłówek, z tabeli → wiersz, po kroku na inny cel → wiersz tego celu albo nagłówek strony, wejście z adresu → wiersz.
- `TargetPanel.test.ts`: karta nad przeglądem (dzień w pasku, zamknięcie do `overview`), karta nad katalogiem bez zmian.

### Integration Tests:

- `OverviewApiIT` (lista w fazie 2, punkt 4) oraz `TargetsApiIT` i `TargetCardApiIT` dla `day`.
- `mockApi.test.ts`: kształty i niezmienniki atrapy dla przeglądu i dnia.
- E2E `overview.spec.ts` i przepięte specyfikacje.

### Manual Testing Steps:

1. Właściciel ogląda zrzuty przeglądu w opisie PR obok `overview-*.png` (obie szerokości i motywy) i zmieniony prototyp.

## Performance Considerations

Przegląd czyta dzień jednym przejściem po `post_targets` (dziś przez całą tabelę). Trzy karty nie robią osobnych przejść, a `CARD_POSTS` i `findLatestOk` obejmują razem ≤ 9 postów. Dochodzą dwa zapytania po indeksie `ix_posts_stage_published`. Tabela to jedno żądanie katalogu dla dnia, a karta to jedno żądanie karty dla dnia. Miarą jest doprecyzowanie PRD pod NFR o czasie odpowiedzi (ok. 1 s czasu serwera przy ok. 200 tys. postów), w sondzie bramka 450 ms (`measurement/README.md`). Indeks `post_targets (published_at)` wchodzi tylko przy czerwonej sondzie.

## Migration Notes

Bez migracji, chyba że sonda w fazie 2 przekroczy 450 ms. Wtedy `V19__post_targets_published_at.sql` tworzy indeks btree. Migracja trzyma blokadę tabeli na czas budowy indeksu (sekundy przy obecnym rozmiarze) i obowiązuje dla niej zakaz merge'a 00:30–01:30 UTC i w trakcie przebiegu `RUNNING`. Flyway jest fix-forward; wycofanie kodu zostawia indeks.

Wdrożenie zmienia też ekran startowy. Zakładki na `/?q=…` prowadzą odtąd na przegląd zamiast na listę (świadomie, „What We're NOT Doing”).

## References

- Wymaganie: `context/foundation/prd.md:296-298` (FR-039 z doprecyzowaniem), `:116-117` (FR-007), `:375` (Non-Goals)
- Projekt: `context/foundation/ui-design.md:101`, `:127-139`, `:163`, `:463-494`, `:513`, `:543`, `:579`, `:602-617`; prototyp `context/foundation/ui-design/prototypes/screens/overview.html`
- Roadmapa: `context/foundation/roadmap.md:403-414`
- Poprzednie wycinki: `context/archive/2026-12-07-target-catalog/`, `context/archive/2026-12-10-target-card-stance-shares/`, `context/archive/2026-12-07-publication-date-filter/`, `context/archive/2026-12-09-target-projection/`
- Koszt: `context/deployment/deploy-plan.md:2878-2917` (target-projection), `:3223-3240` (S-58)
- Kod: `TargetTally.java:151-176`, `:232-269`; `TargetCatalog.java:77-140`; `TargetController.java:86-140`; `PostRepository.java:207-216`, `:413-466`; `PostController.java:80`, `:125-133`, `:171-199`; `src/router/index.ts:57-134`; `src/views/TargetPanel.vue:80-187`; `src/views/TargetsView.vue:168-170`, `:419-543`; `src/panelSteps.ts`; `dev/mock-api.js:729-860`, `:1045-1047`

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: Katalog i karta dla jednego dnia (API)

#### Automated

- [x] 1.1 Testy API i kontraktu: `TargetsApiIT`, `TargetCardApiIT`, `PostsApiIT`, `ContractRoutesIT`, `ContractVariantsTest`, `SpaRulesTest`, `AuthorizationCompletenessIT` — eb41638e
- [x] 1.2 Pełna bramka API: `cd szczur-radar-api && ./mvnw -B verify` — eb41638e
- [x] 1.3 Kształty SPA: `cd szczur-radar-web && npm test -- src/contract && npm run build` — eb41638e
- [x] 1.4 Celowe złamanie: `from = day.minusDays(1)` w trasie dnia czerwieni `TargetsApiIT`; cofnięte — eb41638e

### Phase 2: Trasa przeglądu dnia (API)

#### Automated

- [x] 2.1 Testy API: `OverviewApiIT`, `TargetsApiIT`, `TargetCardApiIT`, `TargetTallyTest`, `ContractRoutesIT`, `ContractVariantsTest`, `AuthorizationCompletenessIT` — 4184907f
- [x] 2.2 Pełna bramka: `cd szczur-radar-api && ./mvnw -B verify` — 4184907f
- [x] 2.3 Mutacje: `cd szczur-radar-api && ./mvnw -B -Pmutation test` bez nowych ocalałych mutantów `TargetTally` — 4184907f
- [x] 2.4 Kształty SPA: `cd szczur-radar-web && npm test -- src/contract && npm run build` — 4184907f
- [x] 2.5 Koszt: `ReadCostProbe` z progiem 450 ms zielony dla trzech tras dnia, raport w `evidence/read-cost-overview.md` (z migracją indeksu i drugim pomiarem, jeśli pierwszy był czerwony) — 4184907f
- [x] 2.6 Celowe złamanie: kolejność kart po nazwie zamiast po postach czerwieni `TargetTallyTest` i `OverviewApiIT`; cofnięte — 4184907f

### Phase 3: Dane i komponenty przeglądu (SPA)

#### Automated

- [x] 3.1 Testy SPA: `cd szczur-radar-web && npm test` (m.in. `mockApi.test.ts`, `shapes.test.ts`, `rules.test.ts`, `overviewQuery.test.ts`, `labels.test.ts`, `FigureTile.test.ts`, `DayTargetCard.test.ts`, `TargetPanel.test.ts`, `styleContract.test.ts`) — 66bda553
- [x] 3.2 Typy i build: `npm run build` — 66bda553
- [x] 3.3 Zgodność z projektem: `node tools/design-check/design-check.mjs app` zielony — 66bda553
- [x] 3.4 Celowe złamanie: atrapa z `top` posortowanym po nazwie czerwieni niezmiennik przeglądu w `mockApi.test.ts`; cofnięte — 66bda553

### Phase 4: Przegląd jako ekran startowy (SPA)

#### Automated

- [x] 4.1 Testy SPA: `cd szczur-radar-web && npm test` (router, `screens`, `scroll`, `AppShell`, `AppBar`, `NotificationBell`, `notificationsStore`, `LoginView`, `OverviewView`, `TargetPanel`) — fc2443ee
- [x] 4.2 Typy i build: `npm run build` — fc2443ee
- [x] 4.3 E2E: `npm run e2e` (w tym `overview.spec.ts` i przepięte `auth`, `admin`, `shell`, `theme`, `session-guard`, `feed`, `targets`, `target`) — fc2443ee
- [x] 4.4 Celowe złamanie: usunięcie `overview-target` z `withinOneScreen` czerwieni przypadki karty dnia w `NotificationBell.test.ts` i `AppShell.test.ts`; cofnięte — fc2443ee

### Phase 5: Wzorce, dokumenty i weryfikacja

#### Automated

- [x] 5.1 Wzorce: `cd szczur-radar-web && npm run visual:docker` zielone po `npm run visual:update` dla nowych `view-overview*`, sekcji „Klocek liczby” i „Karta celu dnia” oraz zmienionych wzorców nawigacji — 35045790
- [x] 5.2 Projekt: `node tools/design-check/design-check.mjs pages context/foundation/ui-design/prototypes/screens/overview.html`, `inventory context/foundation/ui-design/screens.json`, `doc --stage 4` i `app` zielone — 35045790
- [x] 5.3 Pełne bramki: `cd szczur-radar-api && ./mvnw -B verify`, `cd szczur-radar-web && npm test && npm run build && npm run e2e` — 35045790
- [x] 5.4 Dokumenty: `grep -n "until S-59\|S-59 is to\|is to reuse it for one day" REPOSITORY_GUIDELINES.md` nic nie zwraca; `deploy-plan.md` ma sekcję S-59 z linią Status w formie „delivered by PR #N; …” — 35045790
- [x] 5.5 CI na PR zielone: `gh pr checks <PR> --watch` bez czerwonego joba (w tym `mutation`, `web-e2e`, `railway-config`) — 40f7c45d
- [x] 5.6 PR env: start API bez ERROR (`railway logs` usługi `szczur-radar-api` w środowisku PR) — 40f7c45d
- [x] 5.7 PR env, agent z jednorazowym kontem admina: `playwright-cli` przechodzi logowanie → przegląd → zmianę dnia → kartę celu → post z karty celu dnia; zrzuty 1280/375 w obu motywach w opisie PR obok `overview-*.png` — 40f7c45d
- [x] 5.8 Opis PR wymienia zmienione grupy wzorców F-06 i powód, wynik pomiaru kosztu i to, czy weszła migracja — 40f7c45d

#### Manual

- [ ] 5.9 Właściciel akceptuje przegląd na zrzutach obok prototypu i zmieniony prototyp `overview.html`; po akceptacji wiersz w „Decyzji właściciela”
