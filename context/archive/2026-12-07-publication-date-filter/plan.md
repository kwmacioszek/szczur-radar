# S-55: filtr listy postów po dacie publikacji — plan implementacji

## Overview

Lista postów `/posts` dostaje filtr po dniu publikacji posta w kalendarzu warszawskim (FR-035, must-have). Służą do tego pola „Od” i „Do” w panelu „Filtry”. Każde pole jest opcjonalne: samo „Od” znaczy „od tego dnia”, samo „Do” znaczy „do tego dnia włącznie”, a jeden dzień to Od = Do. Filtr działa razem z celem, rodzajem i stanowiskiem. Zawęża listę i obie liczby przełącznika zakresu, żyje w adresie i stoi nad listą jako jeden znacznik („11.10–12.10.2026”). Lista nadal nie ma ukrytego domyślnego okresu. Przegląd dnia (S-59) użyje tego filtra dla jednego dnia.

## Current State Analysis

- **API.** `GET /api/posts` przyjmuje `page`, `size`, `q`, `kind`, `direction`, `scope` (`PostController.java:92-98`). Każda zła wartość daje 400 `invalid_request` przez `ApiExceptionHandler.java:37-41`.
  - Warunki filtra (`PostFilter.java:18`: cytat, rodzaj, stanowisko) żyją w jednym fragmencie SQL `FEED` (`PostRepository.java:147-155`). Korzystają z niego zapytanie strony `FEED_PAGE` (`:173-174`) i zliczanie obu zakresów `FEED_COUNTS` (`:177`). Warunek opcjonalny ma postać `CAST(:x AS <typ>) IS NULL OR …`.
  - Dziś w kodzie nie ma `LocalDate` jako `@RequestParam` ani adnotacji `@DateTimeFormat`.
- **Dane.** `posts.published_at TIMESTAMPTZ NOT NULL` (`V3__create_pipeline_and_posts.sql:89`) to czas publikacji ze źródła:
  - Wykop: `WykopMapper.java:68-79`, czas warszawski zamieniony na instant;
  - Reddit: `RedditMapper.java:61-68`, `created_utc`.
  - Indeks `ix_posts_stage_published (stage, published_at DESC, id DESC)` (`V3…:125`) już istnieje.
- **Kalendarz warszawski.** `PipelineRunService.ZONE` (`PipelineRunService.java:96-97`) to jedyna strefa kalendarza zakresów. `posts/` nie importuje niczego z `pipeline/`: strefę podaje wywołujący (`AssessmentQuality.java:47`). `posts/api` już importuje `pipeline/` (`DeadPostController` → `pipeline/state/PostTransitions`).
- **SPA.** `PostFilter` w `src/api/posts.ts:177-181` ma pola `q`, `kind`, `direction`. `fetchPosts` (`:205-217`) wysyła tylko klucze, które mają wartość.
  - `src/feedFilter.ts` ma listę `FILTER_KEYS = ['q','kind','direction']` (`:81`). Na kluczach `q`/`kind`/`direction` na sztywno opierają się:
    - `compact` (`:43-49`), `filterFromQuery` (`:52-58`, łagodne czytanie: nieznana wartość jest pomijana);
    - `isFilterActive` (`:76-78`), `withoutFilterKey` (`:91-95`), `sameFilter` (`:97-99`).
  - `sameFilter` steruje przeładowaniem listy w `FeedView` (`:436-470`) i przejściem „Następny post” przez granicę strony (S-53, impl-review F4).
  - `FeedFilter.vue`: szkic pól aż do „Filtruj” (`:40-80`), siatka dwóch kolumn `.fields` (`:217-225`).
  - `FilterChips.vue`: tekst znacznika `${NAMES[key]}: ${value}` (`:20-35`). Znacznik daty z projektu nie ma prefiksu.
- **Atrapa.** `dev/mock-api.js` filtruje `/api/posts` w `:784-815`, a pomocnik `warsawStart(day)` jest w `:614-619`.
  - Posty mają `publishedAt` od 2026-10-12T20:00Z co 17 min wstecz (`:486`). Dni warszawskie (do sprawdzenia przy implementacji): 12.10 to 78 postów, 11.10 to 85, 10.10 to 2.
  - `FIXED_NOW` to 2026-10-20T10:00Z (`src/contract/mockModes.ts:33`).
- **Projekt UI.**
  - `ui-design.md:442` (Filtry): pola „Od”/„Do” w panelu, znacznik „14.10–20.10.2026”, „Filtry: 2” dla celu i zakresu, brak ukrytego okresu, filtr w adresie.
  - `:438` (Pola): natywne pole daty, błąd z `aria-invalid` i `aria-describedby`.
  - `:542`: zakres dni z półpauzą bez spacji.
  - `:578`: kontrakt E2E `posts-filters`.
  - Prototyp `ui-design/prototypes/screens/posts-filters.html:152-167`: Od i Do obok siebie w jednym wierszu siatki, pod polami rodzaju i stanowiska.
  - Projekt nie pokazuje zakresu jednostronnego, jednego dnia, zakresu przez przełom roku ani błędu odwróconego zakresu.

## Desired End State

- `GET /api/posts?from=2026-10-11&to=2026-10-12` zwraca posty opublikowane od 11.10 00:00 do 13.10 00:00 czasu warszawskiego, bez górnej granicy włącznie. `total` i `scopeCounts` liczą się po tym samym filtrze.
  - Każda z granic działa sama.
  - Zły format, rok spoza 0001–9999 albo `from > to` dają 400 `invalid_request`.
  - Kształt odpowiedzi (`posts-page.json`) się nie zmienia.
- Panel „Filtry” ma pod „Rodzajem celu” i „Stanowiskiem” wiersz z polami „Od” i „Do” (natywne `type="date"`).
  - „Filtruj” zapisuje `from`/`to` w adresie.
  - Odwrócony zakres nie trafia do adresu: pole „Do” pokazuje błąd „„Do” nie może być wcześniej niż „Od”.”.
- Nad listą stoi jeden znacznik zakresu, który zdejmuje obie daty naraz. „Filtry: N” liczy zakres jako jeden filtr. Teksty znacznika:
  - zakres: „11.10–12.10.2026”;
  - zakres przez przełom roku: „28.12.2026–3.01.2027”;
  - jeden dzień: „11.10.2026”;
  - jednostronne: „Od 11.10.2026” i „Do 12.10.2026”.
- Zakres zostaje przy stronicowaniu, przełączaniu zakresu postów, otwieraniu i zamykaniu posta oraz przy krokach „Poprzedni”/„Następny post”. „Wyczyść filtry” zdejmuje go razem z resztą filtra.
- Atrapa, testy jednostkowe, E2E i zrzuty F-06 obejmują filtr dat. `ui-design.md` opisuje nowe formaty i błąd i czeka na akceptację właściciela.

Weryfikacja: `./mvnw -B verify`, `npm test`, `npm run build`, `npm run e2e`, `npm run visual:docker`, CI na PR, kontrola agenta w PR env, akceptacja właściciela w galerii.

### Key Discoveries:

- **Parsowanie daty.** Bez `@DateTimeFormat` format `LocalDate` w `@RequestParam` zależy od konfiguracji Spring Boot (`spring.mvc.format.date`) i domyślnie może być lokalny, a nie ISO. `iso = ISO.DATE` nie wystarcza: Spring używa wtedy `DateTimeFormatter.ISO_DATE`, który przyjmuje opcjonalną strefę (`2026-10-11Z`, `2026-10-11+02:00`), a SPA i atrapa ich nie przyjmują. Format musi być jawny i dokładnie `yyyy-MM-dd`, a test przypina, że `2026-10-11` przechodzi, a `11.10.2026` i `2026-10-11Z` dają 400.
- **Zakres roku.** Parser przyjmuje lata ze znakiem („+10000-01-01”) aż do `LocalDate.MAX`. Bez ograniczenia roku skrajna data kończy się 500 zamiast 400: `LocalDate.MAX.plusDays(1)` rzuca `DateTimeException`, a rok powyżej 294276 odrzuca Postgres (górna granica `timestamptz`). Lata 10000–294276 baza by przyjęła, ale reguła 1–9999 jest prostsza i równa regule SPA.
- **Gdzie dopisać warunek.** `FEED` kończy się blokiem warunków celu. Warunek daty dopisany do `FEED` poza blokiem `EXISTS` trafia jednocześnie do strony i do zliczania (`PostRepository.java:147-177`).
- **Przeładowanie listy.** `sameFilter` i `compact` znają tylko trzy klucze. Bez nich `FeedView` nie przeładuje listy po zmianie dat, a krok przez granicę strony zgubi zakres (S-53 F4).
- **Atrapa i zegar.** Dane atrapy kończą się 12.10, a `FIXED_NOW` to 20.10. Zakres z prototypu (14–20.10) dałby w atrapie pustą listę, więc testy biorą dni 10–12.10.

## What We're NOT Doing

- Skróty okresu („Dziś”, „7 dni”), wybór dnia strzałkami, przycisk „Pokaż ostatni dzień z danymi”. To przegląd dnia (S-59) albo katalog celów (S-57), poza tym projektem.
- Limit długości zakresu i reguła „Do najpóźniej dziś”. Decyzja właściciela: bez limitu, a dzień w przyszłości daje pustą listę.
- Automatyczna zamiana odwróconej pary i cicha pusta lista przy odwróconym zakresie. Decyzja właściciela: błąd pola.
- Zakres godzin i filtr po dacie oceny albo zapisu (`created_at`). FR-035 mówi o dniu publikacji.
- Echo `from`/`to` w odpowiedzi API i zmiana `posts-page.json`. Parametry są tylko w żądaniu, jak `q`.
- Nowy kod błędu i nowy limit w `rules.json`. Zostaje `invalid_request`, a limitu nie ma.
- Pole „Kolejność” (S-54) i wyszukiwanie w treści (S-56), choć dzielą panel.
- Nowy indeks i projekcja z odłożonej pozycji roadmapy „Wydajność filtra feedu”. Filtr dat tylko zawęża zbiór.
- Wzorzec F-06 dla stanu błędu w panelu. Ten stan pokrywają test jednostkowy, E2E i zrzut w galerii.

## Implementation Approach

Ten sam układ co S-52, ale bez zmiany kształtu odpowiedzi:

1. API przyjmuje dni i zamienia je na instanty w kalendarzu warszawskim po stronie kontrolera. `posts/` dostaje gotowe granice `[od, przed)`, więc nie zna strefy.
2. SPA trzyma zakres jako dwa klucze adresu (`from`, `to`, `yyyy-MM-dd`), ale jako jeden klucz filtra `date` w `FILTER_KEYS`. Daje to jeden znacznik, jedną pozycję w „Filtry: N” i zdejmowanie obu dat naraz.
3. Reguła poprawnego dnia i pary (`isDay`, `from ≤ to`) to jedna funkcja w `feedFilter.ts`. Używają jej czytanie adresu (pomija złą parę) i panel (błąd pola). Ta sama reguła jest w API i atrapie.
4. Ekran, znacznik i zrzuty idą po modelu, a dokumentacja i akceptacja na końcu.

## Critical Implementation Details

- **Strefa w kontrolerze, nie w repozytorium.** `PostFilter` (w `posts/`) dostaje instanty `publishedFrom` (włącznie) i `publishedBefore` (wyłącznie). `PostController` liczy je z `PipelineRunService.ZONE`:
  - `from.atStartOfDay(ZONE)`;
  - `to.plusDays(1).atStartOfDay(ZONE)`.
  
  Doba zmiany czasu (23 albo 25 godzin) liczy się wtedy poprawnie, bez stałych 24 h ani 23:59:59.
- **Typ parametru w SQL.** Warunek ma postać `CAST(:publishedFrom AS timestamptz) IS NULL OR p.published_at >= CAST(:publishedFrom AS timestamptz)`. Rzutowanie jest potrzebne z tego samego powodu co przy `:pattern`: przy `null` Postgres nie zna typu parametru. Instant wiąże się jako `timestamptz` (`java.time.Instant` → `OffsetDateTime` UTC). Typ sprawdza `PostRepositoryIT`.
- **Klucz filtra a klucze adresu.** `FilterKey` `'date'` nie jest nazwą parametru adresu ani API.
  - `filterToQuery` zapisuje `from` i `to` osobno, tylko z wartością.
  - `withoutFilterKey(filter, 'date')` zdejmuje oba.
  - `fetchPosts` wysyła `from`/`to`.
  
  Żadne miejsce nie może zapisać `date=` w adresie.

## Faza 1: API

### Overview

`GET /api/posts` przyjmuje `from` i `to` i zawęża po nich stronę i obie liczby. Testy integracyjne i scenariusz PR env tego pilnują.

### Changes Required:

#### 1. Granice publikacji w filtrze

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFilter.java`

**Intent**: Filtr listy niesie granice czasu publikacji, żeby repozytorium mogło je dopisać do zapytania bez wiedzy o kalendarzu.

**Contract**:
- `PostFilter(@Nullable String quote, @Nullable TargetKind kind, @Nullable Direction direction, @Nullable Instant publishedFrom, @Nullable Instant publishedBefore)`.
  - `publishedFrom` jest włącznie, `publishedBefore` wyłącznie.
  - Javadoc rekordu i `isEmpty()` obejmują nowe pola.
- Wywołania konstruktora (`PostController.java:99`, `PostRepositoryIT.java:357`, ewentualnie sondy w `measurement/`) dostają nowe argumenty.

#### 2. Parametry trasy i ich reguły

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/PostController.java`

**Intent**: Trasa przyjmuje dni publikacji w kalendarzu warszawskim, odrzuca złe i odwrócone, a pozostałe zamienia na granice filtra.

**Contract**:
- Parametry: `@RequestParam(required = false) @Nullable LocalDate from` i tak samo `to`, z jawnym formatem dokładnie `yyyy-MM-dd`: `@DateTimeFormat(pattern = "uuuu-MM-dd")` (Spring parsuje wzorzec ściśle) albo `ISO.DATE` z dodatkową regułą `^\d{4}-\d{2}-\d{2}$`. Wybraną drogę przypina test `from=2026-10-11Z` → 400. Samo `iso = ISO.DATE` przyjmuje sufiks strefy (Key Discoveries).
- Zły format daje błąd typu, czyli 400 `invalid_request` istniejącą drogą.
- Rok spoza 1–9999 albo `from.isAfter(to)` (gdy obie są podane) dają 400 `invalid_request`.
  - `list()` zostaje przy typie `PostPage`.
  - Kontroler rzuca prywatny wyjątek, który jego `@ExceptionHandler` zamienia na `ApiError.response(ErrorCode.INVALID_REQUEST)`, tak jak `PostNotFoundException` → `post_not_found`.
- Rok pełni rolę ochrony przed 500 (`LocalDate.MAX.plusDays(1)`, granica `timestamptz`). Liczba 9999 jest stałą w kontrolerze z komentarzem.
- Granice: `from.atStartOfDay(PipelineRunService.ZONE).toInstant()` i `to.plusDays(1).atStartOfDay(PipelineRunService.ZONE).toInstant()`.
- Javadoc trasy (`:77-91`) opisuje `from`/`to`: dni warszawskie, każdy opcjonalny, oba włącznie, bez limitu, reguły 400.

#### 3. Warunek w zapytaniu listy

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java`

**Intent**: Strona i obie liczby zakresu liczą się po tym samym przedziale publikacji.

**Contract**:
- `FEED` dostaje na końcu, poza blokiem warunków celu:
  - ` AND (CAST(:publishedFrom AS timestamptz) IS NULL OR p.published_at >= CAST(:publishedFrom AS timestamptz))`
  - ` AND (CAST(:publishedBefore AS timestamptz) IS NULL OR p.published_at < CAST(:publishedBefore AS timestamptz))`
- `findFeedPage` i `countFeed` dostają `@Nullable Instant publishedFrom, @Nullable Instant publishedBefore`. `findAssessedPage` przekazuje je z filtra.
- Javadoc fragmentu (`:140-146`) wspomina granice.

#### 4. Testy API

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/posts/api/PostsApiIT.java`, `szczur-radar-api/src/test/java/pl/szczurradar/api/posts/PostRepositoryIT.java`

**Intent**: Testy przypinają granice dnia warszawskiego, działanie każdej granicy osobno, łączenie z innymi filtrami i zakresem oraz reguły 400.

**Contract**:
- `PostsApiIT`, nowe testy nazwane od ryzyka:
  - Granica dnia warszawskiego. Posty o 2026-10-10T21:59:59Z i 2026-10-10T22:00:00Z (CEST): `from=to=2026-10-11` bierze tylko drugi. Post o 2026-10-11T21:59:59Z jest w 11.10, a o 22:00:00Z już nie.
  - Doba zmiany czasu. `from=to=2026-10-25` (25 godzin) bierze post o 2026-10-25T22:59:59Z, a nie bierze posta o 23:00:00Z.
  - Samo `from` i samo `to`, każde z jednym postem po drugiej stronie granicy.
  - Data razem z `q`/`direction` i z `scope=investment`/`all`: `total` i `scopeCounts` po filtrze, strona od najnowszych.
  - Data w przyszłości daje pustą stronę z zerami.
  - Reguły 400 `invalid_request`: `from=2026-13-01`, `from=11.10.2026`, `from=+10000-01-01`, `to=0000-12-31`, `from=2026-10-11Z`, `from=2026-10-12&to=2026-10-11`. Do tego `from=to` jako przypadek poprawny i pusty `from=` jako brak granicy. Pusty ciąg obsługuje konwersja Springa dla `LocalDate` (pusty tekst daje `null`), a nie `ContractValueBinding`, który zna tylko trzy enumy. Wynik przypina test.
- `PostRepositoryIT`: granice przekazane do `findAssessedPage` zawężają stronę i obie liczby. Test sprawdza też wiązanie `Instant` jako `timestamptz`.

#### 5. Scenariusz PR env

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/scenario/PrEnvScenariosIT.java`

**Intent**: Krok weryfikacji „filtr dat na postach prawdziwego przebiegu” odgrywa CI na podróbkach, a nie człowiek w PR env.

**Contract**:
- Po przebiegu scenariusza, w miejscu, gdzie scenariusz czyta listę (`:286-295`):
  - `GET /api/posts?scope=all&size=100&from=2026-10-01&to=2026-10-01` zwraca tylko posty, których dzień warszawski `publishedAt` to 1.10 (Wykop);
  - `from=to=2026-10-27` zwraca tylko posty z 27.10 (Reddit);
  - suma `total` dni, na które padają posty, równa się `total` bez filtra.
- Do liczenia dnia posłuży istniejący pomocnik `:717`.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi w całości, w tym `PostsApiIT`, `PostRepositoryIT`, `PrEnvScenariosIT`, `ContractRoutesIT` i `SpaRulesTest`: `cd szczur-radar-api && ./mvnw -B verify`
- Testy mutacyjne rdzenia przechodzą bez nowych wpisów w `AcceptedMutants`: `cd szczur-radar-api && ./mvnw -B -Pmutation test`
- Test granicy dnia warszawskiego jest czerwony na swoim złamaniu, czyli granicy liczonej w UTC (`evidence/breaks.md`)

---

## Faza 2: Model filtra w SPA i atrapa

### Overview

SPA zna zakres dat jako jeden filtr z dwoma kluczami adresu, wysyła go do API i umie go opisać. Atrapa odpowiada jak API.

### Changes Required:

#### 1. Typ i żądanie

**File**: `szczur-radar-web/src/api/posts.ts`, `szczur-radar-web/src/contract/responseTypes.test.ts`

**Intent**: Filtr listy niesie dni publikacji i wysyła je do API.

**Contract**:
- `PostFilter` dostaje `from?: string` i `to?: string` (`yyyy-MM-dd`, dni warszawskie). To pola żądania, ale `responseTypes.test.ts` zna dozwolone pola opcjonalne po nazwie: `from` i `to` trzeba dopisać do `ALLOWED['posts.ts']` (`:16`, obok `q`, `kind`, `direction`), inaczej test jest czerwony.
- `fetchPosts` ustawia `from`/`to`, gdy mają wartość.

#### 2. Zakres w adresie i regule filtra

**File**: `szczur-radar-web/src/feedFilter.ts`

**Intent**: Zakres jest jednym filtrem: liczy się raz, ma jeden znacznik, zdejmuje się w całości i uczestniczy w porównaniu filtrów. Zła para z adresu jest pomijana.

**Contract**:
- `isDay(value)`: `^\d{4}-\d{2}-\d{2}$`, prawdziwa data kalendarza i rok od 0001 do 9999. Ta sama reguła co w API.
- `dateRangeError(from, to)`: `'reversed'`, gdy obie są dniami i `from > to`, w przeciwnym razie `null`. Porównanie napisów `yyyy-MM-dd` jest poprawne leksykograficznie.
- `filterFromQuery` czyta `from`/`to` przez `first()`:
  - dzień spoza `isDay` jest pomijany;
  - odwrócona para jest pomijana w całości, żeby nie zostało pół zakresu, którego nikt nie wpisał.
- `compact`, `filterToQuery`, `isFilterActive` i `sameFilter` obejmują `from` i `to`.
- `FILTER_KEYS = ['q', 'kind', 'direction', 'date']`. `activeFilterKeys` widzi `'date'`, gdy jest `from` albo `to`. `withoutFilterKey(f, 'date')` zdejmuje oba.
  - `'date'` nie jest kluczem `PostFilter`, więc `FILTER_KEYS` traci `satisfies readonly (keyof PostFilter)[]` (`:81`).
  - `activeFilterKeys` (dziś `filter[key]`, `:87`) i `withoutFilterKey` (dziś `delete rest[key]`, `:93`) dostają jawny przypadek `'date'` dla `from`/`to`.

#### 3. Tekst znacznika zakresu

**File**: `szczur-radar-web/src/labels.ts` (albo `feedFilter.ts`, tam gdzie implementujący trzyma inne teksty filtra)

**Intent**: Jeden formatter zakresu w stylu `formatDate` (`1.10.2026`: dzień bez zera, miesiąc z zerem), budowany z napisów `yyyy-MM-dd` bez przeliczania strefy.

**Contract**: `publicationRangeLabel(from?: string, to?: string): string`:
- „11.10–12.10.2026”, gdy rok ten sam;
- „28.12.2026–3.01.2027” przez przełom roku;
- „11.10.2026”, gdy `from === to`;
- „Od 11.10.2026” i „Do 12.10.2026” przy jednej granicy.

Między datami stoi półpauza U+2013 bez spacji.

#### 4. Atrapa i jej strażnik

**File**: `szczur-radar-web/dev/mock-api.js`, `szczur-radar-web/src/contract/mockApi.test.ts`

**Intent**: Atrapa filtruje i odrzuca jak API, więc E2E i zrzuty widzą prawdziwe zachowanie.

**Contract**:
- `/api/posts` czyta `from`/`to`. Odpowiada 400 `invalid_request` na zły dzień (ta sama reguła `isDay`) i na `from > to`.
- Filtruje `publishedAt` w przedziale `[warsawStart(from), warsawStart(to + 1 dzień))` przed liczeniem `total` i `scopeCounts`, istniejącym pomocnikiem `warsawStart`.
- Nagłówek atrapy (`:109-140`) opisuje parametry.
- `mockApi.test.ts`:
  - wiersze `ROWS`: `from=2026-10-11` (200), `from=2026-13-01` (400), `from=2026-10-12&to=2026-10-11` (400);
  - test zachowania: `from=to=2026-10-11` daje `total` i `scopeCounts` dnia 11.10, policzone z `publishedAt` atrapy i przypięte liczbą, a każdy wpis ma dzień warszawski 11.10;
  - samo `from` i samo `to` dzielą wszystkie posty bez reszty;
  - `MODE empty` daje zera.

#### 5. Testy jednostkowe modelu

**File**: `szczur-radar-web/src/feedFilter.test.ts`, `szczur-radar-web/src/labels.test.ts` (lub plik formatera), `szczur-radar-web/src/views/FeedView.test.ts`

**Intent**: Testy przypinają czytanie i zapis adresu, regułę pary, porównanie filtrów i teksty znacznika.

**Contract**:
- `feedFilter.test.ts`:
  - `from`/`to` czytane i zapisywane;
  - pominięte: zły format, 31.02, rok 0000, odwrócona para (obie znikają), powtórzony klucz (pierwszy);
  - `sameFilter` różni się przy innej dacie;
  - `activeFilterKeys` liczy zakres raz, a `withoutFilterKey('date')` zdejmuje oba klucze.
- Formatter: pięć przypadków z kontraktu.
- `FeedView.test.ts`: zmiana `from` w adresie przeładowuje listę z `from` w żądaniu, a zakres zostaje przy stronicowaniu i zmianie zakresu postów.

### Success Criteria:

#### Automated Verification:

- Testy jednostkowe SPA przechodzą, w tym `mockApi.test.ts`, `rules.test.ts`, `shapes.test.ts` i `responseTypes.test.ts`: `cd szczur-radar-web && npm test`
- Typy i build przechodzą: `cd szczur-radar-web && npm run build`
- Istniejące E2E przechodzą bez zmian: `cd szczur-radar-web && npm run e2e`

---

## Faza 3: Panel, znaczniki i ekran

### Overview

Użytkownik wpisuje „Od” i „Do” w panelu, widzi błąd odwróconego zakresu, a nad listą stoi znacznik zakresu. Katalog, E2E i wzorce F-06 to pokazują.

### Changes Required:

#### 1. Pola dat w panelu

**File**: `szczur-radar-web/src/components/FeedFilter.vue`, `szczur-radar-web/src/components/FeedFilter.test.ts`

**Intent**: Panel ma pola „Od” i „Do” jako część szkicu filtra. „Filtruj” stosuje je razem z resztą albo pokazuje błąd i nic nie stosuje.

**Contract**:
- Szkic dostaje `from` i `to`, które `resetDraft` i otwarcie panelu ustawiają z zastosowanego filtra.
- Dwa `FormField` z etykietami „Od” i „Do” i `input type="date"`. Stoją w jednym wierszu siatki `.fields`, po „Rodzaju celu” i „Stanowisku”, jak w prototypie. Poniżej 900 px każde pole zajmuje cały wiersz.
- `submit()` przy `dateRangeError === 'reversed'`:
  - nie emituje `apply` i nie zamyka panelu;
  - ustawia błąd na „Do”: „„Do” nie może być wcześniej niż „Od”.” (`aria-invalid` i `aria-describedby` przez `FormField`);
  - przenosi fokus na „Do”.
- Błąd znika przy zmianie którejkolwiek daty i przy zamknięciu panelu.
- Pusta wartość pola to brak granicy. Pole przeglądarki z niepełną datą daje `''`, więc też brak granicy.
- `FeedFilter.test.ts`:
  - „pięć opisanych pól” zamiast trzech;
  - daty idą w `apply`;
  - samo „Od”;
  - odwrócona para: brak `apply`, błąd z `aria-invalid`, fokus na „Do”, błąd znika po zmianie;
  - szkic dat wraca przy otwarciu.

#### 2. Znacznik zakresu

**File**: `szczur-radar-web/src/components/FilterChips.vue`, `szczur-radar-web/src/components/FilterChips.test.ts`

**Intent**: Klucz `'date'` ma znacznik bez prefiksu „Nazwa:”, z tekstem z formatera.

**Contract**:
- Tekst znacznika dla `'date'` to `publicationRangeLabel(filter.from, filter.to)`, a nazwa przycisku to „Usuń filtr: 11.10–12.10.2026”.
- Znacznik stoi w kolejności `FILTER_KEYS`, czyli po celu, rodzaju i stanowisku.
- `remove('date')` przez istniejące `removeFilterKey` w `FeedView` zdejmuje oba klucze adresu i przenosi fokus jak dziś.
- Test: kolejność z zakresem, tekst i nazwa, emisja `remove('date')`.

#### 3. Ekran listy

**File**: `szczur-radar-web/src/views/FeedView.vue`

**Intent**: Ekran nie potrzebuje nowej logiki poza modelem z fazy 2. Ta zmiana sprawdza, że zakres przechodzi przez każde miejsce budujące adres listy.

**Contract**: `listQuery`, `applyFilter`, znaczniki, pager, link wiersza, zamknięcie panelu posta i krok przez granicę strony (S-53) niosą `from`/`to` przez `filterToQuery`. Tekst „Pasujące do filtra: N” obejmuje zakres bez zmian. Gdy któreś miejsce buduje adres z pominięciem `filterToQuery`, poprawka idzie tutaj.

#### 4. Katalog

**File**: `szczur-radar-web/src/views/KitchenSinkView.vue`

**Intent**: Sekcja „Filtry” pokazuje pola dat i znacznik zakresu.

**Contract**:
- Próbka „Zamknięte, dwa filtry” zmienia się na cel i zakres („Cel: orlen”, „11.10–12.10.2026”), jak w prototypie.
- Próbka „Otwarte” ma ustawione daty.
- Wysokość `.filter-sample.open` rośnie tak, żeby panel się mieścił.

#### 5. Testy E2E

**File**: `szczur-radar-web/e2e/feed.spec.ts`, `context/changes/publication-date-filter/evidence/e2e-breaks.md` (nowy)

**Intent**: Przepływy z kontraktu `posts-filters` (S-55) są pokryte w przeglądarce. Każdy nowy test jest czerwony na udokumentowanym złamaniu.

**Contract**: nowe testy, lokatory według reguł repozytorium, na dniach atrapy 10–12.10:
- „zakres dat trafia do adresu, zawęża listę i stoi jako jeden znacznik”:
  - Od = Do = 11.10.2026, „Filtruj”;
  - adres ma `from=2026-10-11&to=2026-10-11`;
  - „Filtry: 1”, znacznik „Usuń filtr: 11.10.2026”;
  - wiersze stoją pod jednym nagłówkiem dnia 11 października;
  - liczba w przełączniku jest liczbą dnia z atrapy.
- „„Od” późniejsze niż „Do” pokazuje błąd pola i nie zmienia adresu”.
- „znacznik zakresu zdejmuje obie daty, a reszta filtra zostaje”: cel i zakres, zdjęcie zakresu, adres bez `from`/`to` z `q`.
- „samo „Do” zawęża listę do tego dnia”: tylko „Do” = 10.10.2026, adres z `to=2026-10-10` bez `from`, znacznik „Do 10.10.2026”, wiersze pod jednym nagłówkiem dnia 10 października, liczby przełącznika jak dzień 10.10 w atrapie (2 posty w „Wszystkie”). Nie `from=2026-10-12`: pierwsza strona bez filtra też ma same wiersze z 12.10, więc taki test nie rozróżnia filtra.

- „otwarty panel z datami przy 320 px nie przewija się w poziomie”, w istniejącym bloku 320 px (`feed.spec.ts:139-160`): `/posts?q=orlen&from=2026-10-11&to=2026-10-12`, otwarcie „Filtry: 2”, `document.documentElement.scrollWidth <= 320`. `design-check pages` sprawdza tylko prototypy, nie aplikację, więc nie zastępuje tego testu.

`evidence/e2e-breaks.md` zapisuje dla każdego testu złamanie i czerwony wynik, np. pominięte `from` w `fetchPosts` albo `sameFilter` bez dat.

#### 6. Wzorce F-06

**File**: `szczur-radar-web/visual/targets.ts`, `szczur-radar-web/visual/__screenshots__/**`

**Intent**: Wygląd panelu z datami i znacznika zakresu jest przypięty.

**Contract**:
- `view-posts-filters` dostaje adres w duchu prototypu: `/posts?q=orlen&from=2026-10-11&to=2026-10-12`, gotowość „Filtry: 2” i wartość „Od”.
- Stan `state-filtry-znacznik-focus` zostaje na znaczniku celu, chyba że próbka katalogu zmieni jego nazwę. Wtedy zmienia się `control`.
- Wzorce `view-posts-filters` i `kitchen-sink-filtry` (oraz stanów filtrów, jeśli się zmienią) są pisane przez `npm run visual:update`. Opis PR wymienia te grupy i powód zmiany.

### Success Criteria:

#### Automated Verification:

- Testy jednostkowe przechodzą, w tym `FeedFilter.test.ts`, `FilterChips.test.ts` i `styleContract.test.ts`: `cd szczur-radar-web && npm test`
- Typy i build przechodzą: `cd szczur-radar-web && npm run build`
- Testy E2E przechodzą, w tym nowe przepływy zakresu dat: `cd szczur-radar-web && npm run e2e`
- Każdy nowy test E2E jest czerwony na swoim złamaniu (`evidence/e2e-breaks.md`)
- Testy wizualne i axe przechodzą bez osieroconych i brakujących wzorców: `cd szczur-radar-web && npm run visual:docker`
- `design-check app` przechodzi: `node tools/design-check/design-check.mjs app`
- Przy 320 px `/posts?q=orlen&from=2026-10-11&to=2026-10-12` z otwartym panelem nie przewija się w poziomie (test E2E w bloku 320 px `e2e/feed.spec.ts`)

---

## Faza 4: Domknięcie i weryfikacja

### Overview

Dokumentacja opisuje filtr dat, `ui-design.md` dostaje brakujące formaty i błąd do akceptacji, agent sprawdza PR env, a właściciel ocenia zrzuty.

### Changes Required:

#### 1. Dokumentacja

**File**: `REPOSITORY_GUIDELINES.md`, `context/foundation/ui-design.md`, `context/deployment/deploy-plan.md`

**Intent**: Następny agent (S-59, S-54, S-56) znajdzie parametry `from`/`to`, klucz `'date'` i formatter, zamiast budować je od nowa. Projekt mówi o formatach, których prototyp nie pokazuje.

**Contract**:
- **`REPOSITORY_GUIDELINES.md`:**
  - opis `posts` dostaje `from`/`to` w `GET /api/posts`: dni warszawskie liczone w kontrolerze, granice `[od, przed)` w `PostFilter`, 400 dla złego dnia i odwróconej pary, bez limitu;
  - opis `/posts` (SPA) dostaje zakres jako filtr: klucze adresu `from`/`to`, jeden klucz `'date'` w „Filtry: N” i znacznikach, odwrócona para pomijana.
- **`ui-design.md`**, do akceptacji właściciela:
  - sekcja Filtry (`:442`): każde pole opcjonalne; teksty znacznika dla jednego dnia, granic jednostronnych i przełomu roku; błąd „„Do” nie może być wcześniej niż „Od”.” pod „Do”;
  - tabela „Daty, godziny i liczby” (`:542`): zakres przez przełom roku;
  - wiersz `posts-filters` kontraktu E2E (`:578`) i tabela S-55 (`:724`): przepływy z fazy 3;
  - tabela istniejących testów, które zmiana łamie: wiersz S-55.
- **`deploy-plan.md`**, nowa sekcja „S-55: filtr po dacie publikacji (publication-date-filter)”:
  - linia „**Status:** delivered by PR #N; production verification and closure in issue #187.”;
  - brak migracji i zmiennych;
  - kontrola po merge'u (agent przez `playwright-cli`, logowanie właściciela w oknie agenta): `/posts?from=<D-1>&to=<D-1>` daje wiersze jednego dnia, a liczby przełącznika są mniejsze niż bez filtra.
  - Kroki produkcji nie wchodzą do Progress.

#### 2. Kontrola w PR env i galeria

**File**: `context/changes/publication-date-filter/evidence/pr-env/README.md` (nowy), opis PR, galeria jako Artifact (poza repozytorium)

**Intent**: Filtr działa na prawdziwym API i prawdziwych postach. Właściciel ocenia wygląd obok prototypu `posts-filters`.

**Contract**:
- Galeria zestawia `view-posts-filters` i sekcję katalogu „Filtry” z `ui-design/screens/posts-filters-*`, w jasnym i ciemnym motywie, przy 375 i 1280 px. Do tego dochodzą zrzuty `playwright-cli` stanów spoza wzorców:
  - błąd odwróconego zakresu;
  - znaczniki jednostronne;
  - pusta lista po dniu bez postów.
- Opis PR:
  - wymienia zmienione grupy wzorców i edycję `ui-design.md` do akceptacji;
  - zawiera `Refs #187`.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi: `cd szczur-radar-api && ./mvnw -B verify`
- Testy jednostkowe, E2E i wizualne przechodzą: `cd szczur-radar-web && npm test && npm run e2e && npm run visual:docker`
- CI na PR jest zielone, w tym `web-e2e` (krok wizualny), `mutation` i `web-container-smoke`: `gh pr checks`
- W PR env filtr dat działa na prawdziwym API. Po wdrożeniu sprawdzanego commita agent wykonuje kontrolę w Chromium przez `playwright-cli`:
  1. Zakłada w PR env jednorazowe konto `--role admin`, aktywuje je i uzyskuje ciasteczko sesji według procedury z `lessons.md` („W PR env agent sam zakłada jednorazowe konto admina…”). Link, token, hasło i ciasteczko są tylko w zmiennych powłoki i w pliku w scratchpadzie, usuniętym po kontroli.
  2. Gdy `GET /api/posts?scope=all` daje `scopeCounts.all = 0`, uruchamia przebieg `POST /api/admin/pipeline-runs` (oba źródła, dni D-2…D-1) i czeka na jego koniec. Id przebiegu, status i liczby trafiają do wyniku. Do kontroli potrzebne są posty z co najmniej dwóch dni warszawskich, inaczej kontrola jest czerwona.
  3. W panelu „Filtry” ustawia Od = Do = jeden z tych dni. Adres ma `from`/`to`, znacznik ma tekst dnia, wszystkie wiersze stoją pod jednym nagłówkiem dnia, a liczby przełącznika są mniejsze niż bez filtra.
  4. Odwrócona para daje błąd pod „Do” i adres się nie zmienia. Zdjęcie znacznika przywraca liczby bez filtra.
  5. Przy 375 px panel z datami mieści się, a `scrollWidth <= 375`.

  Wyniki (bez sekretów) trafiają do `evidence/pr-env/README.md`.

#### Manual Verification:

- Właściciel akceptuje wygląd pól „Od”/„Do”, znacznika zakresu i błędu odwróconego zakresu w galerii zrzutów obok prototypu `posts-filters` (jasny i ciemny, 375 i 1280 px)
- Właściciel akceptuje edycję `ui-design.md` (pola opcjonalne, teksty znacznika jednostronnego, jednego dnia i przez przełom roku, błąd odwróconego zakresu, wiersze S-55)

---

## Testing Strategy

### Unit Tests:

- `feedFilter.test.ts`: `isDay`, `dateRangeError`, czytanie i zapis `from`/`to`, pomijanie złej i odwróconej pary, `sameFilter`, `activeFilterKeys`, `withoutFilterKey('date')`.
- Formatter zakresu: jeden dzień, ten sam rok, przełom roku, samo Od, samo Do.
- `FeedFilter.test.ts`: pięć pól, daty w `apply`, błąd odwróconego zakresu z fokusem i znikaniem, reset szkicu.
- `FilterChips.test.ts`: znacznik zakresu, kolejność, nazwa, emisja.
- `FeedView.test.ts`: przeładowanie po zmianie dat i zachowanie zakresu w adresach listy.
- `mockApi.test.ts`: wiersze 200 i 400 oraz liczby dnia.

### Integration Tests:

- `PostsApiIT`: granice dnia warszawskiego, doba 25-godzinna, granice jednostronne, łączenie z filtrem celu i zakresem postów, przyszły dzień, reguły 400.
- `PostRepositoryIT`: granice w repozytorium i typ parametru.
- `PrEnvScenariosIT`: dni źródeł scenariusza dzielą listę bez reszty.
- E2E i F-06 jak w fazie 3.

### Manual Testing Steps:

1. Właściciel ogląda galerię: panel z datami, znacznik zakresu, błąd, znaczniki jednostronne i pusty dzień.
2. Po merge'u agent wykonuje kontrolę produkcji z runbooka S-55 i wpisuje wynik w #187.

## Performance Considerations

Filtr dat dokłada do `FEED` dwa warunki, które tylko zawężają zbiór. Najgorszy przypadek, czyli brak filtra dat, kosztuje tyle co dziś (pomiar S-52: 149 ms przy 20 tys. postów). Zapytanie z datami może iść indeksem `ix_posts_stage_published` po zakresie `published_at`. W planie ogólnym pgjdbc warunek `CAST(:x AS timestamptz) IS NULL OR …` może tego nie uprościć (S-52 impl-review F1), ale wtedy koszt nie przekracza listy bez filtra. Bez nowego indeksu i bez pomiaru: odłożona pozycja roadmapy „Wydajność filtra feedu” zostaje bez zmian.

## Migration Notes

Brak migracji schematu i danych. Nowe parametry są opcjonalne, więc stare SPA bez `from`/`to` dostaje tę samą odpowiedź co dziś. Web i API wdrażają się z tego samego commita.

## References

- PRD: `context/foundation/prd.md:288-289` (FR-035), `:86` (dni warszawskie w FR-001), `:296-298` (FR-039).
- Roadmapa: `context/foundation/roadmap.md:349-361` (S-55), `:146` (wspólny panel z S-54 i S-56).
- Projekt UI: `context/foundation/ui-design.md:438`, `:442`, `:521`, `:537-545`, `:578`, `:724`. Prototypy: `ui-design/prototypes/screens/posts-filters.html:147-167`, `components.html:577-587`.
- Wzór planu: `context/archive/2026-12-02-investment-posts-by-default/plan.md` (S-52); `context/archive/2026-11-24-stream-and-inspector/plan.md:326-402` (panel filtrów S-51); `context/archive/2026-12-02-reader-quote-highlighting/reviews/impl-review.md` (F4, `sameFilter` przy kroku przez stronę).
- Kod:
  - `PostController.java:77-158`, `PostFilter.java`, `PostRepository.java:125-188`;
  - `PipelineRunService.java:96-97`, `PipelineRunController.java:99-101,183-190`, `ApiExceptionHandler.java:37-41`;
  - `PostsApiIT.java:408-723,931-937`, `PostSeeds.java:72-127`, `PrEnvScenariosIT.java:77-119,286-295,717`;
  - `src/api/posts.ts:177-217`, `src/feedFilter.ts`, `FeedFilter.vue`, `FilterChips.vue`, `FeedView.vue:61-510`;
  - `dev/mock-api.js:109-140,481-491,614-619,784-815`, `src/contract/mockApi.test.ts:640-773`;
  - `e2e/feed.spec.ts`, `visual/targets.ts:231-253,650-662`, `KitchenSinkView.vue:293-299,1231-1248,1517-1519`.
- Issue: #187.

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: API

#### Automated

- [x] 1.1 Backend przechodzi w całości, w tym `PostsApiIT`, `PostRepositoryIT`, `PrEnvScenariosIT`, `ContractRoutesIT` i `SpaRulesTest`: `cd szczur-radar-api && ./mvnw -B verify` — a72c720
- [x] 1.2 Testy mutacyjne rdzenia przechodzą bez nowych wpisów w `AcceptedMutants`: `cd szczur-radar-api && ./mvnw -B -Pmutation test` — a72c720
- [x] 1.3 Test granicy dnia warszawskiego jest czerwony na swoim złamaniu, czyli granicy liczonej w UTC (`evidence/breaks.md`) — a72c720

### Phase 2: Model filtra w SPA i atrapa

#### Automated

- [x] 2.1 Testy jednostkowe SPA przechodzą, w tym `mockApi.test.ts`, `rules.test.ts`, `shapes.test.ts` i `responseTypes.test.ts`: `cd szczur-radar-web && npm test` — 821d63c
- [x] 2.2 Typy i build przechodzą: `cd szczur-radar-web && npm run build` — 821d63c
- [x] 2.3 Istniejące E2E przechodzą bez zmian: `cd szczur-radar-web && npm run e2e` — 821d63c

### Phase 3: Panel, znaczniki i ekran

#### Automated

- [x] 3.1 Testy jednostkowe przechodzą, w tym `FeedFilter.test.ts`, `FilterChips.test.ts` i `styleContract.test.ts`: `cd szczur-radar-web && npm test` — d8588f1
- [x] 3.2 Typy i build przechodzą: `cd szczur-radar-web && npm run build` — d8588f1
- [x] 3.3 Testy E2E przechodzą, w tym nowe przepływy zakresu dat: `cd szczur-radar-web && npm run e2e` — d8588f1
- [x] 3.4 Każdy nowy test E2E jest czerwony na swoim złamaniu (`evidence/e2e-breaks.md`) — d8588f1
- [x] 3.5 Testy wizualne i axe przechodzą bez osieroconych i brakujących wzorców: `cd szczur-radar-web && npm run visual:docker` — d8588f1
- [x] 3.6 `design-check app` przechodzi: `node tools/design-check/design-check.mjs app` — d8588f1
- [x] 3.7 Przy 320 px `/posts?q=orlen&from=2026-10-11&to=2026-10-12` z otwartym panelem nie przewija się w poziomie (test E2E w bloku 320 px `e2e/feed.spec.ts`) — d8588f1

### Phase 4: Domknięcie i weryfikacja

#### Automated

- [x] 4.1 Backend przechodzi: `cd szczur-radar-api && ./mvnw -B verify` — 88bb788
- [x] 4.2 Testy jednostkowe, E2E i wizualne przechodzą: `cd szczur-radar-web && npm test && npm run e2e && npm run visual:docker` — 88bb788
- [x] 4.3 CI na PR jest zielone, w tym `web-e2e` (krok wizualny), `mutation` i `web-container-smoke`: `gh pr checks` — 88bb788
- [x] 4.4 W PR env filtr dat działa na prawdziwym API (kontrola agenta przez `playwright-cli`, `evidence/pr-env/README.md`) — 88bb788

#### Manual

- [x] 4.5 Właściciel akceptuje wygląd pól „Od”/„Do”, znacznika zakresu i błędu odwróconego zakresu w galerii zrzutów obok prototypu `posts-filters` — zaakceptowane przez właściciela 2026-12-08 (galeria: https://claude.ai/artifact/CAHu1i96byRd5MhLFAnqjH)
- [x] 4.6 Właściciel akceptuje edycję `ui-design.md` (pola opcjonalne, teksty znacznika jednostronnego, jednego dnia i przez przełom roku, błąd odwróconego zakresu, wiersze S-55) — zaakceptowane przez właściciela 2026-12-08, z błędem roku po 9999 z impl-review (F2); zdanie o dacie wpisanej w części („Wpisz pełną datę.”, impl-review fazy 4) zaakceptowane 2026-12-08
