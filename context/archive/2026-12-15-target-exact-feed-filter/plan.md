# Lista postów celu po dokładnym kluczu — plan implementacji

## Overview

Karta celu (S-58 nad katalogiem, S-59 nad przeglądem dnia) i karty „Najczęściej omawiane” (`DayTargetCard`) liczą posty po kluczu celu: `text/AnchorText.normalize(quote)` równe kluczowi. Ich odnośniki prowadzą jednak do listy z filtrem `q` („zawiera” na `post_targets.quote_lower`). Lista pokazuje więc inny zbiór niż karta: więcej (`pkn orlen` pod `orlen`) albo mniej (cytat różniący się NFC lub białymi znakami, a w bazie `C` polskie wielkie litery).

Ta zmiana (issue #214):
- przenosi regułę klucza do bazy jako kolumnę generowaną `post_targets.target_key`;
- każe karcie, katalogowi i przeglądowi czytać klucz z tej kolumny;
- dodaje do `GET /api/posts` filtr `target=<klucz>` z równością na tej kolumnie;
- przepina odnośniki z kart na `target`.

Lista pokazuje wtedy dokładnie posty, które liczy karta. `q` zostaje filtrem „zawiera”, wpisywanym w polu „Spółka lub temat”.

## Current State Analysis

Research: `context/changes/target-exact-feed-filter/research.md`, pomiar reguły w SQL: `evidence/key-rule-sql/README.md`.

**Reguła klucza**
- Istnieje tylko w Javie (`szczur-radar-api/src/main/java/pl/szczurradar/api/text/AnchorText.java:36-40`). Kroki: NFC, białe znaki §10, `toLowerCase(Locale.ROOT)`, zdjęcie wiodących `[#<białe znaki>]+`, ponownie białe znaki.
- Katalog, karta i przegląd liczą ją w `TargetTally` z surowego `t.quote`:
  - `posts/TargetTally.java:77`: grupowanie;
  - `:174`: filtr karty;
  - `posts/PostRepository.java:549-550`: `TARGET_STANCES`.
- Kopia w JS jest w mocku (`szczur-radar-web/dev/mock-api.js:769-771`).

**Lista**
- `MATCHING_TARGETS` (`posts/PostRepository.java:272-279`) to jedna stała dla wszystkich tekstów z warunkiem celu: `TARGET_FEED_*`, `TARGET_FEED_COUNT` i `SEARCH_TARGET_*` (`:474-476`).
- `q` porównuje `quote_lower LIKE` z wzorcem zmienionym na małe litery przez `lower()` w collation bazy (`V17__post_facts.sql:29`).

**`post_targets`**
- Ma tylko klucz główny `(post_id, ordinal)`. Nie ma indeksu na `quote_lower`, `kind`, `direction` ani `published_at` (`V17__post_facts.sql:24-37`).
- Wiersze zapisuje jedno polecenie SQL `PostFacts.PROJECT` (`posts/PostFacts.java:52-63`) z JSON-a oceny. Lista kolumn w `INSERT` jest jawna.

**SPA**
- Odnośniki z kluczem celu budują dwa miejsca:
  - `szczur-radar-web/src/components/TargetCardContent.vue:56-64` (`listQuery`, `postOf`, „Wszystkie posty o …” w `:124`);
  - `szczur-radar-web/src/views/OverviewView.vue:255-260` (`postOf` dla `DayTargetCard`).
- Znacznik `q` to „Cel: …” (`src/components/FilterChips.vue:22-36`), a pole panelu „Spółka lub temat” (`src/components/FeedFilter.vue:278`).

**Pomiar reguły w SQL**
- Funkcja z `lower(… COLLATE pg_unicode_fast)` różni się od Javy dla 105 z 1 606 649 wejść, w każdej z czterech baz (`en_US.utf8`, `C.UTF-8` libc i builtin, `C`).
- Wszystkie 105 mają `Σ`: Java daje `σ`, Postgres `ς`.
- Wariant z samym `lower()` zależy od lokalizacji: w bazie `C` daje 226 313 różnic, w tym polskie wielkie litery.

**#217**
- Trasa `search=jest&kind=company&direction=bullish` (`SEARCH_TARGET_ROWS`) ma 405–604 ms w planie niestandardowym przy progu 450 ms.
- Ta zmiana jej nie dotyczy poza jednym pustym warunkiem w `MATCHING_TARGETS`. #217 to osobna zmiana po tej (decyzja właściciela).

## Desired End State

**API**
- `post_targets.target_key` to `GENERATED ALWAYS AS (target_key(quote)) STORED` z indeksem btree.
- Funkcja SQL `target_key(text)` jest kopią `AnchorText.normalize`. Test zgodności pilnuje jej na korpusie, także w bazie `C`.
- Katalog, karta i przegląd grupują po `target_key` z bazy.
- `GET /api/posts?target=<klucz>` zostawia posty, których cel ma dokładnie ten klucz. `target` normalizuje się regułą klucza z żądania: limit 400 jednostek UTF-16, `AnchorText.normalize`, a wartość pusta po normalizacji daje 400 `invalid_request`. Filtr łączy się przez AND z `q`, `kind` i `direction` na tym samym celu, z dniami, wyszukiwaniem, zakresem i kolejnością.
- Liczba postów na karcie (`posts`) równa się `total` listy z `target`, tymi samymi dniami i zakresem. Pilnuje tego scenariusz CI.

**SPA**
- „Wszystkie posty o …” i tytuły wypowiedzi na karcie (nad katalogiem i nad przeglądem) oraz posty w `DayTargetCard` prowadzą do `/posts…?target=<klucz>&from&to[&scope]`.
- Lista pokazuje znacznik „Cel: <klucz>”. „Usuń filtr: Cel: <klucz>” i „Wyczyść filtry” go zdejmują. Nie liczy się w „Filtry: N”.
- Wpisane `q` ma znacznik „Spółka lub temat: <tekst>”.

**Dokumenty**
- Runbook S-58 mówi „równe”, a nie „co najmniej”.
- Projekt UI ma nową nazwę znacznika `q`. Właściciel akceptuje ją na zrzutach.

**Weryfikacja:**
- `./mvnw -B verify` i `-Pmutation test` zielone.
- `npm test`, `npm run build`, `npm run e2e` i `npm run visual:docker` zielone.
- `ReadCostProbe` z raportem w `evidence/read-cost-target.md`.
- W PR env agent widzi na prawdziwych danych, że „Pokazano N z M” karty i „Inwestycyjne M” listy po „Wszystkie posty o …” mają to samo M.

### Key Discoveries:

- `PostFacts.PROJECT` wstawia cele w SQL z jawną listą kolumn (`posts/PostFacts.java:57`). Kolumna generowana wypełni się sama, bez zmiany ścieżki zapisu faktów, `PostSeeds`, backfillu ani `V17BackfillIT`. `V17BackfillIT` używa jawnych list kolumn (`:179`, `:188`), a jego kontrola `attgenerated = 's'` (`:166-167`) to wzór dla V19.
- `pg_unicode_fast` daje wynik niezależny od lokalizacji bazy (pomiar), a `lower()` bez `COLLATE` nie (V18 omija to mapą, `V18__post_search_text.sql:4-9`).
- Regułę klucza z żądania ma dziś tylko `TargetController.card` (`posts/api/TargetController.java:132-137`) z prywatnym `InvalidKeyException` (`:183`, handler `:169`). Wzór reguły wspólnej dla tras to `posts/api/PublicationDay` (+ `InvalidDayException` i jej wspólny handler).
- Zmiana `TARGET_STANCES` zmienia mapowanie wiersza na `TargetStance` (`PostRepository.java:535-539`) i jedyne inne miejsca konstrukcji: `TargetTallyTest.java:296`, `:540` i `ReadCostProbe.java:715`.
- `PostRepositoryQueriesTest` trzyma dosłowną kopię `MATCHING_TARGETS` (`:32-39`).
- `MigrationsIT` wylicza wersje 1–18 (`:38-39`).
- `TargetTally` i `PostFilter` są pod PIT (`pom.xml:267-268`), a `AcceptedMutants` nie ma dla nich wpisów.
- SPA:
  - `FeedFilter.submit()` przy otwartym panelu buduje filtr od nowa z pól (`FeedFilter.vue:178-190`) i zgubiłby `target`. Przy zamkniętym panelu `withoutFilterKey(props.filter, 'search')` go zachowuje (`:161-162`).
  - `FeedView` jest ogólny (`filterFromQuery`, `listQuery`, `withoutFilterKey`, `sameFilter`), więc kroki panelu (S-53) pójdą za `target` same.
  - Stała `TARGET_KEY_MAX_LENGTH` (400) już jest w `src/api/targets.ts:22` i jest związana z `rules.json` `limits.targetKeyMaxLength` (`rules.test.ts:44`, `:109`).
- W danych mocka żaden klucz celu nie zawiera się w innym (cytaty: `Orlen`, `PKN`, `PKO`, `PGE`, `XTB`, `CDR`, `Allegro`, `Lotos`, `banki`, `rynek`, `ropa`). Różnicę „dokładnie / zawiera” pokazuje się więc w `mockApi.test.ts` (`target=pk` daje 0, `q=pk` daje więcej), bez nowych danych.
- Projekt UI zapisuje znacznik „Cel: Orlen” jako przykład znaczników listy:
  - `context/foundation/ui-design.md:443`;
  - wiersz `posts-filters` kontraktu E2E (`:584`);
  - prototypy `context/foundation/ui-design/prototypes/components.html`, `screens/posts-filters.html`, `screens/state-empty.html`.

## What We're NOT Doing

- **#217.** Nie przebudowujemy `SEARCH_TARGET_ROWS` ani nie dodajemy indeksu `(kind, direction, published_at)`. Ta zmiana tylko mierzy trasę #217 jako bazę dla tamtej (decyzja właściciela: osobno, po #214).
- **Filtr karty w SQL.** Odczyt karty dalej przechodzi `TARGET_STANCES` okresu i filtruje w `TargetTally.card`. Zawężenie `WHERE target_key = :key` to optymalizacja bez wymagania.
- **`q`.** Bez zmian znaczenia („zawiera”), limitu i `quote_lower`. Stare adresy `?q=<klucz>` z zakładek działają jak dotąd.
- **Miara S-60.** „Cel równy kanałowi” (`AnchorText.namesChannel`, `AssessmentQuality`) zostaje w Javie.
- **Dane mocka.** Bez nowych celów, np. „PKN Orlen”, które zmieniłyby liczby wielu testów i wzorców.
- **Lokalizacja bazy produkcyjnej.** Nie ustalamy jej i nie zmieniamy. Kolumna klucza od niej nie zależy.
- **Odpowiedź API.** Bez echa `target` w `PostPage`; kształt odpowiedzi bez zmian.

## Implementation Approach

Kolejność: baza → katalog i karta → lista → SPA → projekt i dokumenty. Każda faza ma własną zieloną bramkę i commit.
1. Faza 1 dodaje kolumnę i przełącza na nią źródło klucza katalogu i karty. Zachowanie widoczne dla użytkownika się nie zmienia, bo funkcja SQL równa się regule Javy dla danych, które mają testy.
2. Faza 2 dodaje filtr listy i mierzy koszt.
3. Faza 3 przepina SPA.
4. Faza 4 zmienia projekt, wzorce i dokumenty oraz weryfikuje w PR env.

Gałąź `feature/target-exact-feed-filter` już istnieje. Issue to #214. PR powstaje w fazie 1, przed pierwszym commitem kodu, z `Refs #214`, a folder zmiany idzie w pierwszym commicie.

## Critical Implementation Details

- **Kolejność kroków w funkcji SQL.**
  - Funkcja powtarza kolejność Javy: NFC, potem `lower(… COLLATE pg_catalog.pg_unicode_fast)`, potem zdjęcie `^[#<§10>]+`, potem zwinięcie białych znaków §10 do jednej spacji i obcięcie spacji z obu końców (`evidence/key-rule-sql/rule.sql`, `key_fast`).
  - Ma być `LANGUAGE sql IMMUTABLE PARALLEL SAFE` z jednym `RETURN` na funkcjach `pg_catalog`, jak `search_fold`. Kolumna generowana i indeks wymagają `IMMUTABLE`.
  - W ciele w stylu SQL-standard `normalize` trzeba wołać jako `pg_catalog.normalize(value, 'NFC')`. Forma `normalize(value, NFC)` z kwalifikacją schematu daje błąd „column "nfc" does not exist” (pomiar).
- **Znany wyjątek zgodności.** Test zgodności przypina go jawnie: `Σ` po literze spoza BMP daje `ς` w SQL i `σ` w Javie. Wyjątek nie może się rozrosnąć do „wszystkich znaków greckich”. Skoro karta i lista czytają klucz z kolumny, wyjątek dotyczy tylko klucza wpisanego ręcznie w adres karty (Java) i miary S-60.
- **`ALTER TABLE post_targets ADD COLUMN … STORED`** przepisuje tabelę pod blokadą `ACCESS EXCLUSIVE` do commitu. Na produkcji to dziesiątki tysięcy wierszy (szacunek z researchu), więc spodziewane są sekundy. Zapisać to w komentarzu migracji, jak V18.
- **Sonda jest dziś czerwona na trasie #217.** Bramka tej zmiany to tabela raportu: trasy z warunkiem celu, stare i nowe, mają gorszą medianę ≤ 450 ms. Trasa #217 jest raportowana i porównana z zakresem 405–604 ms z issue #217, a kod wyjścia sondy nie jest bramką.

## Faza 1: Klucz celu w bazie (API)

### Overview

Migracja V19 dodaje funkcję `target_key`, kolumnę generowaną i indeks. Test zgodności wiąże funkcję z `AnchorText.normalize`. Katalog, karta i przegląd biorą klucz z kolumny.

### Changes Required:

#### 1. Migracja V19

**File**: `szczur-radar-api/src/main/resources/db/migration/V19__post_target_key.sql`

**Intent**: Jedna reguła klucza celu w bazie, kopia `AnchorText.normalize`, niezależna od lokalizacji bazy. Do tego kolumna z kluczem każdego celu i indeks pod filtr listy. Komentarz migracji, w stylu V17/V18, opisuje:
- regułę;
- powód `pg_unicode_fast` (`lower()` w collation bazy zależy od lokalizacji, w `C` zostawia polskie wielkie litery);
- znany wyjątek sigmy;
- blokadę przy `ALTER` i fix-forward.

**Contract**:
- `CREATE FUNCTION target_key(value text) RETURNS text LANGUAGE sql IMMUTABLE PARALLEL SAFE RETURN …` (kroki jak w „Critical Implementation Details”, zestaw białych znaków §10 jak `Whitespace.regexClass()` w zapisie `\uXXXX`).
- `ALTER TABLE post_targets ADD COLUMN target_key TEXT NOT NULL GENERATED ALWAYS AS (target_key(quote)) STORED`.
- `CREATE INDEX ix_post_targets_target_key ON post_targets (target_key)`.

#### 2. Test zgodności reguły

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/text/TargetKeyRuleIT.java` (nowy; Testcontainers jak inne `*IT`)

**Intent**: Dowód, że `target_key()` w bazie równa się `AnchorText.normalize`, w domyślnej bazie i w bazie `LOCALE 'C'`. Wzór bazy `C` jest w `PostRepositoryIT` (wg researchu `:584-610`).

**Contract**:
- Korpus deterministyczny:
  - przypadki ręczne: `ŁÓDŹ`, `ŻABKA`, `#Giełda`, `# #gielda`, każdy znak zestawu §10 wokół i wewnątrz tekstu, rozłożone `S` + U+0301, `İstanbul`, `ẞ`, `Ǆ`, `ΟΔΟΣ`, `r/stocks`, `#gielda.`, `PKN ORLEN`;
  - każdy punkt kodowy BMP pojedynczo, bez U+0000 (Postgres nie przyjmuje NUL w `text`) i bez U+D800–DFFF (samotne surogaty JDBC wysyła jako „?”), jak `ok()` w `evidence/key-rule-sql/Gen.java`;
  - 20 000 losowych napisów ze stałego ziarna z zakresów pomiaru, z tymi samymi wykluczeniami.
- Korpus idzie do bazy partiami jako tablica (`SELECT target_key(x) FROM unnest(?::text[]) WITH ORDINALITY …`), a porównanie odbywa się w Javie. Nie wysyłamy jednego zapytania na wejście. Cały IT mieści się w kilkudziesięciu sekundach, bo `verify` w CI ma `timeout-minutes: 15`.
- Dla wejść bez `Σ` wynik równy.
- Dla każdego wejścia, także przypadku sigmy, klucz z bazy jest punktem stałym reguły Javy: `AnchorText.normalize(sqlKey)` równa się `sqlKey`. SPA odsyła klucz z `/api/targets` przez `TargetKey.parse`, więc od tego zależy równość karty i listy.
- Osobny przypadek przypina znaną różnicę (np. `𐐆Σ〒`: SQL `ς`, Java `σ`), żeby aktualizacja Postgresa albo JDK, która ją zmieni, była widoczna.
- Ten sam korpus w bazie `C`.

#### 3. Klucz z kolumny w katalogu, karcie i przeglądzie

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetStance.java`, `posts/PostRepository.java`, `posts/TargetTally.java`, `posts/TargetRow.java`, `text/AnchorText.java`

**Intent**: Katalog, karta i przegląd grupują po kluczu z bazy, więc karta i lista z `target` porównują te same bajty.

**Contract**:
- `TargetStance` dostaje komponent `key` (`post_targets.target_key`).
- `TARGET_STANCES` dopisuje `t.target_key` jako ostatnią kolumnę, a mapowanie w `findTargetStances` ją czyta.
- `TargetTally.add` (`:77`) i `TargetTally.card` (`:174`) używają `target.key()`.
- Bez zmian zostają: `:110` (normalizacja tekstu `q` katalogu w Javie) i `:354` (formy nazwy z `quote`).
- Javadoc do poprawy:
  - `TargetTally:37-39`, `TargetRow:10`: klucz to `post_targets.target_key`, liczony regułą `AnchorText` w bazie;
  - `AnchorText:11-12`: Java jest definicją, a `target_key()` w V19 jej kopią w bazie dla katalogu, karty i listy, pilnowaną przez `TargetKeyRuleIT`; miara S-60 liczy w Javie.

#### 4. Testy dotknięte zmianą

**File**: `TargetTallyTest.java`, `PostFactsIT.java`, `MigrationsIT.java`, `ReadCostProbe.java`

**Intent**: Testy budują `TargetStance` z kluczem i dowodzą, że tally używa `key()`, a nie cytatu. Fakty zapisane przez `PostFacts` mają klucz. Lista migracji zna 19.

**Contract**:
- Helper `TargetTallyTest` domyślnie liczy klucz przez `AnchorText.normalize(quote)`. Nowy przypadek ma klucz różny od `normalize(quote)` i oczekuje grupowania po kluczu, co zabija mutanty `:77` i `:174`.
- `PostFactsIT` sprawdza `target_key` wierszy zapisanych przez `project`, np. `#Orlen` → `orlen`.
- `MigrationsIT` wylicza wersje do 19.
- `ReadCostProbe.stance()` (`:714-718`) czyta nową kolumnę.

### Success Criteria:

#### Automated Verification:

- Testy fazy: `cd szczur-radar-api && ./mvnw -B verify -Dit.test='TargetKeyRuleIT,PostFactsIT,MigrationsIT,V17BackfillIT,TargetsApiIT,TargetCardApiIT,OverviewApiIT,JpaSchemaIT' -Dtest='TargetTallyTest'` zielone
- Pełna bramka API: `cd szczur-radar-api && ./mvnw -B verify`
- Mutacje: `cd szczur-radar-api && ./mvnw -B -Pmutation test` bez nowych ocalałych mutantów `TargetTally`
- Celowe złamanie: `lower(...)` bez `COLLATE pg_unicode_fast` w V19 czerwieni przypadki bazy `C` w `TargetKeyRuleIT`, a `AnchorText.normalize(target.quote())` zamiast `target.key()` w `TargetTally.add` czerwieni nowy przypadek `TargetTallyTest`; oba cofnięte

**Implementation Note**: Po zielonej bramce automatycznej zatrzymaj się na potwierdzenie przed fazą 2.

---

## Faza 2: Filtr `target` na liście i pomiar (API)

### Overview

`GET /api/posts` dostaje filtr `target`, a reguła klucza z żądania staje się wspólna dla karty i listy. Scenariusz CI pilnuje, że karta równa się liście. Sonda mierzy nowe i stare trasy z warunkiem celu.

### Changes Required:

#### 1. Wspólna reguła klucza z żądania

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/TargetKey.java`, `posts/api/InvalidTargetKeyException.java`, `posts/api/InvalidTargetKeyExceptionHandler.java` (nowe), `posts/api/TargetController.java`

**Intent**: Jedna reguła dla `key` karty i `target` listy, na wzór `PublicationDay`, zamiast prywatnego `InvalidKeyException` w `TargetController`.

**Contract**:
- `TargetKey.parse(String raw)`: dłuższy niż `TargetCatalog.MAX_KEY_LENGTH` daje wyjątek. Następnie `AnchorText.normalize`, a wynik pusty daje wyjątek.
- Wyjątek pakietowy `InvalidTargetKeyException` ma wspólny handler 400 `invalid_request` (`InvalidTargetKeyExceptionHandler`), jak `InvalidDayException` i `InvalidDayExceptionHandler`. Prywatny `InvalidKeyException` i jego handler w `TargetController` znikają.
- `TargetKey.parse` nie odrzuca NUL, więc karta zachowuje się jak dotąd: nie wysyła klucza do bazy. NUL odrzuca parametr listy (§2).
- `TargetController.card` przechodzi na `TargetKey.parse`; zachowanie karty bez zmian (`TargetCardApiIT` zielony).

#### 2. Filtr w modelu i trasie

**File**: `posts/PostFilter.java`, `posts/api/PostController.java`

**Intent**: Lista przyjmuje `target` i traktuje go jako warunek celu.

**Contract**:
- `PostFilter` dostaje siódmy komponent `@Nullable String target` (już znormalizowany; konstruktor go nie obcina).
- `hasTargetCondition()` to `quote != null || kind != null || direction != null || target != null`.
- `PostController.list` przyjmuje `@RequestParam(required = false) @Pattern(regexp = "[^\\x00]*") @Nullable String target`, z tym samym strażnikiem NUL co `q` i `search` (`PostController.java:111`, `:118`). Bez niego NUL dotarłby do SQL, a Postgres odrzuca `\0` w `text`, co dałoby 500. Obecny parametr przechodzi przez `TargetKey.parse`: `target=` pusty, sam `#` albo za długi daje 400.
- Javadoc `list` opisuje `target` obok `q`.
- Wszystkie miejsca `new PostFilter(` dostają argument (lista w researchu i raporcie podagenta: `PostController.java:125`, `PostFilterTest`, `PostRepositoryIT`, `ReadCostProbe`).

#### 3. Warunek w SQL

**File**: `posts/PostRepository.java`

**Intent**: Warunek celu ma równość na `target_key`, na tym samym celu co `q`, `kind` i `direction`.

**Contract**:
- `MATCHING_TARGETS` dopisuje `AND (CAST(:target AS text) IS NULL OR t.target_key = CAST(:target AS text))`.
- Parametr `target` dostają `findTargetFeedPage(_Oldest)`, `countTargetFeed`, `findSearchTargetFeed(_Oldest)` i ich wywołania w `findAssessedPage` (`:169-178`) i `findSearchedPage` (gałąź celu).
- Javadoc `MATCHING_TARGETS` wymienia `:target`.
- Teksty bez warunku celu (`FEED_*`, `SEARCH_FEED_*`) się nie zmieniają.

#### 4. Testy API

**File**: `PostRepositoryQueriesTest.java`, `PostFilterTest.java`, `posts/api/PostsApiIT.java`, `scenario/PrEnvScenariosIT.java`

**Intent**: Przypięty tekst, zachowanie filtra, walidacja i równość karty z listą.

**Contract**:
- `PostRepositoryQueriesTest`: kopia `MATCHING_TARGETS` z nowym warunkiem.
- `PostFilterTest`: `hasTargetCondition` i `isEmpty` dla samego `target`.
- `PostsApiIT` (po testach `q`, `:421-523`):
  - `target=orlen` nie zwraca posta z celem `PKN Orlen` ani `Orlenu`, a `q=orlen` zwraca;
  - `#Orlen`, `ORLEN` i `orlen` w cytatach dają jeden zbiór;
  - cytat z dwiema spacjami i rozłożonym znakiem trafia pod swój klucz;
  - AND z `kind`, `direction`, `q`, `search`, `from`/`to`, `scope=all`, `order=oldest`;
  - `scopeCounts` są równe;
  - 400 dla `target=`, `target=%23`, klucza ponad 400 jednostek i NUL.
- `PrEnvScenariosIT` (nowy test po `:661`, na danych nagranych dni): dla kluczy z `/api/targets?period=30d&scope=all` karta `/api/targets/card?key&period=30d&scope=all` ma `posts` równe `total` z `/api/posts?target&from&to&scope=all`, gdzie dni to te z okresu 30 dni. Klucze bierze z odpowiedzi, nie wpisuje ich na sztywno.

#### 5. Sonda kosztu

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java`, `measurement/README.md`, `context/changes/target-exact-feed-filter/evidence/read-cost-target.md` (nowy)

**Intent**: Koszt nowej trasy i wpływ nowego warunku na stare trasy z warunkiem celu, w tym świeża liczba trasy #217 jako baza dla tamtej zmiany.

**Contract**:
- `feed(...)` i `search(...)` wiążą `target`.
- Nowe trasy:
  - `target` częsty (`AnchorText.normalize(frequentName())`);
  - `target` rzadki (`rareName()`);
  - `target` rzadki z tygodniem dni;
  - `target` częsty z wyszukiwaniem częstego słowa;
  - daleka strona `target` częstego;
  - `target` częsty od najstarszych.
- README dopisuje zmianę i trasy do sekcji „Read cost” (`:198`).
- Raport w `evidence/read-cost-target.md`: polecenie, liczby wszystkich tras, porównanie tras z warunkiem celu z `context/archive/2026-12-12-post-list-sorting/evidence/read-cost-order.md`, trasa #217 osobno.
- Jeśli trasa `target` przekroczy 450 ms, drugi pomiar z indeksem `(target_key, published_at)` zamiast `(target_key)` (zmiana V19 przed merge'em; V19 nie jest jeszcze wdrożona) i wybór lepszego, z oboma pomiarami w raporcie.

### Success Criteria:

#### Automated Verification:

- Testy fazy: `cd szczur-radar-api && ./mvnw -B verify -Dit.test='PostsApiIT,TargetCardApiIT,PrEnvScenariosIT,PostRepositoryIT,ContractRoutesIT,AuthorizationCompletenessIT' -Dtest='PostFilterTest,PostRepositoryQueriesTest'` zielone
- Pełna bramka API: `cd szczur-radar-api && ./mvnw -B verify`
- Mutacje: `cd szczur-radar-api && ./mvnw -B -Pmutation test` bez nowych ocalałych mutantów `PostFilter`
- Koszt: `./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450` uruchomione; w `evidence/read-cost-target.md` każda trasa z warunkiem celu (stara i nowa) poza trasą #217 ma gorszą medianę ≤ 450 ms, a trasa #217 jest podana z liczbami obu planów
- Celowe złamanie: `t.quote_lower LIKE` zamiast równości na `target_key` czerwieni przypadek „dokładnie, nie zawiera” w `PostsApiIT` i scenariusz karta = lista w `PrEnvScenariosIT`; cofnięte

**Implementation Note**: Po zielonej bramce automatycznej zatrzymaj się na potwierdzenie przed fazą 3.

---

## Faza 3: Filtr `target` w SPA

### Overview

Lista czyta `target` z adresu, wysyła go do API i pokazuje jego znacznik. Odnośniki z kart prowadzą do `target`. Mock i jego strażnik znają nowy parametr.

### Changes Required:

#### 1. Filtr w adresie i kliencie

**File**: `szczur-radar-web/src/api/posts.ts`, `src/feedFilter.ts`

**Intent**: `target` jest kluczem filtra listy: czytany z adresu, zapisywany, porównywany i wysyłany.

**Contract**:
- `PostFilter.target?: string` z opisem: klucz celu, jak zwraca go `/api/targets`, dopasowany dokładnie.
- `fetchPosts` wysyła `target` (po `search`, przed `q`).
- `filterFromQuery` czyta `target` łagodnie: pusty po obcięciu białych znaków §10, z NUL albo dłuższy niż `TARGET_KEY_MAX_LENGTH` (import z `./api/targets`) jest odrzucany, tak jak API odpowiedziałoby 400. Bez normalizacji klucza w SPA.
- `compact`, `isFilterActive` i `sameFilter` znają `target`.
- `FILTER_KEYS` = `['search', 'target', 'q', 'kind', 'direction', 'date', 'order']`. Znacznik celu idzie po słowach, przed resztą.
- `panelFilterKeys` wyłącza `target`, tak jak `search`.
- Komentarze nagłówka i `FILTER_KEYS` opisują `target`.

#### 2. Znaczniki i panel

**File**: `src/components/FilterChips.vue`, `src/components/FeedFilter.vue`, `src/views/FeedView.vue`, `src/views/KitchenSinkView.vue`

**Intent**: „Cel: <klucz>” dla `target` i „Spółka lub temat: <tekst>” dla `q`, jak etykieta pola panelu (decyzja właściciela). `target` przeżywa „Filtruj” przy otwartym panelu.

**Contract**:
- `NAMES`: `target: 'Cel'`, `q: 'Spółka lub temat'`; nowy `case 'target'` w `text()`. Nagłówek komponentu ma przykład.
- `FeedFilter.submit()` przy otwartym panelu przenosi `props.filter.target` do nowego filtra. Pole „Spółka lub temat” pokazuje tylko `q`.
- `FeedView`: tylko komentarz adresu (`:71`).
- Kitchen sink, sekcja „Filtry” (`twoKeyFilter`, `:322`): próbka ze znacznikiem `target` i znacznikiem `q`, żeby katalog pokazywał obie nazwy. `dayPostTo` (`:1139`) przechodzi na `target`.

#### 3. Odnośniki z kart

**File**: `src/components/TargetCardContent.vue`, `src/views/OverviewView.vue`

**Intent**: Karta nad katalogiem, karta nad przeglądem i `DayTargetCard` prowadzą do listy dokładnie tego celu.

**Contract**:
- `listQuery` = `filterToQuery({ target: key, from, to })` + zakres.
- `postOf` w `OverviewView` = `filterToQuery({ target: key, from: day, to: day })` + zakres.
- Komentarze `TargetCardContent:5-10` i `:55` mówią „ten sam zbiór co karta”. Akapit o „zawiera” i `pkn orlen` znika.

#### 4. Mock i jego strażnik

**File**: `dev/mock-api.js`, `src/contract/mockApi.test.ts`

**Intent**: Mock odpowiada na `target` jak API.

**Contract**:
- `/api/posts` czyta `target`:
  - 400 dla klucza dłuższego niż 400, z NUL albo pustego po `targetKey()`;
  - warunek `targetKey(t.anchor.quote) === targetKey(raw)` w tym samym `some()` co `q`, `kind` i `direction` (`matches`, `:616-619`);
  - `targeted` (`:1117`) uwzględnia `target`.
- Nagłówek mocka wymienia parametr.
- Wiersze `mockApi.test.ts`:
  - `target=orlen` 200;
  - za długi, NUL, `target=`, `target=%23` → 400;
  - zachowanie: `total` dla `target=orlen` równa się `posts` karty `orlen` w tym samym zakresie i dniach;
  - `target=%23ORLEN` = `target=orlen`;
  - `target=pk` daje 0, a `q=pk` > 0;
  - AND z `q` i `direction`.

#### 5. Testy jednostkowe i E2E

**File**: testy wymienione niżej

**Intent**: Przepiąć asercje odnośników z kart na `target`, zmienić nazwę znacznika `q` i dodać przypadki `target`.

**Contract**:
- **Nowe przypadki:**
  - `feedFilter.test.ts`: czytanie i zapis, odrzucenie za długiego, NUL i pustego, kolejność kluczy, `panelFilterKeys`, `sameFilter`, `withoutFilterKey`;
  - `api/pipeline.test.ts`: adres zapytania z `target`;
  - `FilterChips.test.ts`: znacznik `target` i nowa nazwa `q`;
  - `FeedFilter.test.ts`: `target` przeżywa „Filtruj” przy otwartym i zamkniętym panelu i nie liczy się w „Filtry: N”;
  - `FeedView.test.ts`: lista z `target` w adresie, zapytanie, znacznik, zdjęcie, „Wyczyść filtry” zachowuje zakres, a odnośniki wierszy i stron niosą `target`.
- **Przepięte asercje odnośników z kart na `target`:**
  - `DayTargetCard.test.ts:50`, `:116`;
  - `OverviewView.test.ts:375`;
  - `TargetPanel.test.ts:302`, `:305`, `:617`, `:618`;
  - `e2e/target.spec.ts:153`, `:159`, `:172`, `:177`, `:202` (bez komentarza `:178-180` o „zawiera”);
  - `e2e/overview.spec.ts:191`, `:196`.
- **Nowa nazwa znacznika wpisanego `q`:**
  - `FilterChips.test.ts:24`, `:30`, `:43`, `:57`, `:78`;
  - `FeedView.test.ts:929`, `:1050`, `:1076`, `:1094`;
  - `e2e/feed.spec.ts` (wiersze z „Cel: …” z wpisanego `q`), `e2e/scope.spec.ts:117`, `e2e/states.spec.ts:87`.
- Test E2E „Wszystkie posty o …” w `e2e/target.spec.ts` dalej porównuje liczbę listy z liczbą karty (`ORLEN_POSTS`). Bez zastrzeżenia, bo teraz to ten sam zbiór.

### Success Criteria:

#### Automated Verification:

- Testy SPA: `cd szczur-radar-web && npm test` (m.in. `feedFilter`, `FilterChips`, `FeedFilter`, `FeedView`, `TargetPanel`, `DayTargetCard`, `OverviewView`, `api/pipeline`, `mockApi`, `rules`, `shapes`)
- Typy i build: `cd szczur-radar-web && npm run build`
- E2E: `cd szczur-radar-web && npm run e2e`
- Celowe złamanie: `FeedFilter.submit()` przy otwartym panelu bez przeniesienia `target` czerwieni nowy przypadek `FeedFilter.test.ts`; `q: key` zamiast `target: key` w `TargetCardContent` czerwieni `TargetPanel.test.ts` i `e2e/target.spec.ts`; oba cofnięte

**Implementation Note**: Po zielonej bramce automatycznej zatrzymaj się na potwierdzenie przed fazą 4.

---

## Faza 4: Projekt, wzorce, dokumenty i weryfikacja

### Overview

Projekt UI i jego prototypy dostają nazwę znacznika `q` i znacznik `target`. Wzorce F-06 są odświeżone. Dokumenty repozytorium i runbook mówią „ten sam zbiór”. Na koniec CI, PR env i akceptacja właściciela.

### Changes Required:

#### 1. Projekt UI

**File**: `context/foundation/ui-design.md`, `context/foundation/ui-design/prototypes/components.html`, `prototypes/screens/posts-filters.html`, `prototypes/screens/state-empty.html` (oraz ich zrzuty w `context/foundation/ui-design/screens/`, jeśli `inventory` ich wymaga)

**Intent**: Projekt mówi to, co aplikacja:
- znacznik wpisanego filtra celu to „Spółka lub temat: …”;
- znacznik celu z karty to „Cel: …”;
- „Cel: …” nie liczy się w „Filtry: N”.

**Contract**:
- `ui-design.md:443` (opis „Filtrów” i przykład znaczników), wiersz `posts-filters` kontraktu E2E (`:584`: „przeładowanie adresu z celem … znaczniki „Cel: …”” dla wpisanego `q`), wiersze `target` (`:587`) i `overview` (`:581`) bez zmian (już mówią „Cel: <klucz>”).
- Wiersz w tabeli zmian testów (jak `:619`) dla tej zmiany.
- Prototypy z nowymi tekstami znaczników.
- Wiersz w sekcji „Decyzja właściciela” po akceptacji (kryterium Manual).

#### 2. Wzorce F-06

**File**: `szczur-radar-web/visual/targets.ts`, `visual/__screenshots__/**`

**Intent**: Wzorce pokazują nowe teksty znaczników.

**Contract**:
- `view-posts-empty` (`:349-355`: gotowość „Usuń filtr: Spółka lub temat: zzz”).
- `view-posts-filters` (`:362-375`: znaczniki ze zmienioną nazwą `q`).
- `state-filtry-znacznik-focus` (`:916`, znacznik z próbki katalogu).
- Wzorzec `kitchen-sink-filtry`.
- `npm run visual:update`, potem `npm run visual:docker` zielone.
- Opis PR wymienia zmienione grupy wzorców i powód.

#### 3. Dokumenty repozytorium i runbook

**File**: `REPOSITORY_GUIDELINES.md`, `context/deployment/deploy-plan.md`, `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/TargetController.java`, `szczur-radar-web/e2e/targets.spec.ts`

**Intent**: Żaden dokument nie obiecuje „co najmniej” ani `q=<key>` z karty.

**Contract**:
- `REPOSITORY_GUIDELINES.md`:
  - `posts`: `post_targets.target_key` i `target_key()` (V19) jako reguła klucza w bazie z `TargetKeyRuleIT`;
  - `GET /api/posts` z `target` (`TargetKey`, 400);
  - `TargetTally` grupuje po `target_key`;
  - `text/AnchorText` jako definicja z kopią w bazie;
  - SPA: klucz `target` w `feedFilter.ts`, znaczniki „Cel” / „Spółka lub temat”, odnośniki karty, przeglądu i `DayTargetCard` z `target=<key>` zamiast `q=<key>`.
- `deploy-plan.md`:
  - krok 2 runbooka S-58 (`:3244`): „„Inwestycyjne N” equals the card's count (`target`, exact key)”;
  - nowa sekcja `target-exact-feed-filter` z linią „**Status:** delivered by PR #N; production verification and closure in issue #214.”, opisem migracji V19 (blokada i czas, z wersją Postgresa i liczbą wierszy `post_targets` z odczytu produkcji, kryterium 4.9) i krokiem weryfikacji po merge'u: agent przez `playwright-cli`, właściciel loguje się w jego oknie, karta częstego celu i karta dnia, M karty równe liczbie listy;
  - sekcje S-57 (`:2806`, `:2817`) zostają jako historia slice'u.
- Javadoc `TargetController:194`, `:228`: klucz to `target` listy jego postów.
- Komentarz `e2e/targets.spec.ts:16`.

#### 4. PR env i issue

**File**: brak (działania)

**Intent**: Sprawdzenie na prawdziwych danych i zapis kamieni milowych w issue.

**Contract**:
- W PR env agent zakłada jednorazowe konto admina (lekcja „W PR env agent sam zakłada jednorazowe konto admina…”), uruchamia przebieg z `/admin` na jednym dniu z danymi i przez `playwright-cli` sprawdza:
  - kartę częstego celu z `/targets?period=30d`;
  - kartę celu dnia z przeglądu tego dnia;
  - `DayTargetCard`.
- Zrzuty 1280/375 w obu motywach idą do opisu PR.
- Komentarz w #214 (kamień milowy). Komentarz w #217 z liczbami trasy z `evidence/read-cost-target.md` jako bazą.

### Success Criteria:

#### Automated Verification:

- Projekt: `node tools/design-check/design-check.mjs app`, `pages context/foundation/ui-design/prototypes/screens/posts-filters.html context/foundation/ui-design/prototypes/screens/state-empty.html`, `inventory context/foundation/ui-design/screens.json` i `doc --stage 4` zielone
- Wzorce: `cd szczur-radar-web && npm run visual:docker` zielone po `npm run visual:update` dla `view-posts-empty`, `view-posts-filters`, `kitchen-sink-filtry` i `state-filtry-znacznik-focus`
- Pełne bramki: `cd szczur-radar-api && ./mvnw -B verify`, `cd szczur-radar-web && npm test && npm run build && npm run e2e`
- Dokumenty: `grep -n "at least the card's count" context/deployment/deploy-plan.md` i `grep -n "both with \`q=<key>\`\|leads to \`/posts/<id>\` with \`q=<key>\`" REPOSITORY_GUIDELINES.md` nic nie zwracają; `deploy-plan.md` ma sekcję `target-exact-feed-filter` z linią Status w formie „delivered by PR #N; …”
- CI na PR zielone: `gh pr checks <PR> --watch` bez czerwonego joba (w tym `mutation`, `web-e2e`, `railway-config`, `db-backup-test`)
- PR env: migracja V19 przeszła w pre-deploy i API wystartowało bez ERROR (`railway logs` usługi `szczur-radar-api` w środowisku PR)
- PR env, agent z jednorazowym kontem admina: po przebiegu z `/admin` na jednym dniu `playwright-cli` pokazuje, że M w „Pokazano N z M” karty częstego celu (`/targets?period=30d`) i karty celu dnia (`/day/<klucz>?day=…`) równa się „Inwestycyjne M” listy po „Wszystkie posty o …”, znacznik to „Cel: <klucz>”, a adres ma `target=`; zrzuty 1280/375 w obu motywach w opisie PR
- Opis PR wymienia zmienione grupy wzorców F-06 i powód, wynik pomiaru kosztu i migrację V19; komentarze w #214 i #217 dodane (`gh issue view 214 --comments`, `gh issue view 217 --comments`)
- Produkcja tylko do odczytu, przed merge'em: `SELECT version(), count(*) FROM post_targets` pokazuje PostgreSQL ≥ 18 (`pg_unicode_fast`); wersja i liczba wierszy wpisane w opis V19 w sekcji `target-exact-feed-filter` `deploy-plan.md`

#### Manual Verification:

- Właściciel akceptuje na zrzutach znaczniki „Cel: …” i „Spółka lub temat: …” oraz zmienione prototypy; po akceptacji wiersz w sekcji „Decyzja właściciela” `ui-design.md`

---

## Testing Strategy

### Unit Tests:

- `TargetTallyTest`: grupowanie i karta po `key()`, także gdy klucz różni się od `normalize(quote)`.
- `PostFilterTest`: `target` jako warunek celu.
- `PostRepositoryQueriesTest`: przypięty tekst `MATCHING_TARGETS`.
- SPA: `feedFilter`, `FilterChips`, `FeedFilter`, `FeedView`, `TargetPanel`, `DayTargetCard`, `OverviewView`, `api/pipeline`, `mockApi`.

### Integration Tests:

- `TargetKeyRuleIT`: zgodność SQL–Java w bazie domyślnej i `C`, ze znanym wyjątkiem sigmy przypiętym jawnie.
- `PostFactsIT`: klucz wierszy zapisanych przez `PostFacts`.
- `MigrationsIT`: wersja 19.
- `PostsApiIT`: dokładnie, nie zawiera; formy jednego klucza; AND z innymi warunkami; walidacja.
- `PrEnvScenariosIT`: karta = lista dla kluczy prawdziwego przebiegu.
- `TargetsApiIT`, `TargetCardApiIT`, `OverviewApiIT` bez zmian (regresja źródła klucza).
- E2E: odnośniki karty i przeglądu z `target`, liczba listy równa liczbie karty, nowa nazwa znacznika `q`.

### Manual Testing Steps:

1. Owner: zrzuty listy z oboma znacznikami i zmienione prototypy obok siebie; akceptacja albo uwagi.

## Performance Considerations

- `target=` czyta `post_targets` po indeksie `ix_post_targets_target_key` zamiast przeglądać całą tabelę, jak robi to `q`.
- Pusty warunek `target` w starych trasach może kosztować coś w planie ogólnym. Sonda porównuje je z raportem S-54.
- Trasa #217 zostaje do osobnej zmiany. Jej świeże liczby trafiają do raportu i do issue #217.

## Migration Notes

- V19 jest fix-forward:
  - funkcja `target_key`;
  - kolumna generowana, która wypełnia istniejące wiersze w tym samym `ALTER`;
  - indeks.
- Bez backfillu w Javie i bez zmiany `PostFacts`.
- `ALTER` trzyma `ACCESS EXCLUSIVE` na `post_targets` do commitu. Odczyty katalogu i listy z warunkiem celu czekają przez ten czas (sekundy przy obecnej wielkości, szacunek).
- Collation `pg_unicode_fast` istnieje dopiero od PostgreSQL 18, a `postgres("postgres", …)` w `.railway/railway.ts` nie przypina wersji. Przed merge'em agent czyta produkcję tylko do odczytu: `SELECT version(), count(*) FROM post_targets` (kryterium 4.9). Wersja < 18 zatrzymuje merge, bo pre-deploy `migrate` by padł. Liczba wierszy zastępuje szacunek czasu blokady.
- `pg_dump` nie zapisuje wartości kolumn generowanych, a odtworzenie liczy je funkcją. `restore-check.sh` (Postgres 18, `C.UTF-8`) ma `pg_unicode_fast` (pomiar w obrazie `postgres:18`). `db-backup-test` w CI to potwierdza.
- `tools/db-backup/tables.sh` klasyfikuje tabele, nie kolumny, więc bez zmian.
- Wdrożenie: pre-deploy `migrate` dodaje kolumnę, zanim nowy kod ją czyta. Stara instancja w oknie wdrożenia nie czyta `target_key` i nie przeszkadza.

## References

- Issue: #214 (z komentarzem po S-59), powiązane #217
- Research: `context/changes/target-exact-feed-filter/research.md`
- Pomiar reguły w SQL: `context/changes/target-exact-feed-filter/evidence/key-rule-sql/README.md`
- Wzór reguły w bazie niezależnej od lokalizacji: `szczur-radar-api/src/main/resources/db/migration/V18__post_search_text.sql`
- Wzór reguły wspólnej dla tras: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/PublicationDay.java`
- Ostatni pełny raport sondy: `context/archive/2026-12-12-post-list-sorting/evidence/read-cost-order.md`
- Ostatni plan o tym samym kształcie (API → SPA → wzorce): `context/archive/2026-12-12-daily-overview/plan.md`

## Odchylenia od planu

- **Końcowe NFC w regule klucza** (faza 1, `ea360c7d`). Plan przewidywał w `text/AnchorText` tylko zmianę javadocu, a jego lista kroków kończyła się obcięciem spacji. `AnchorText.normalize` i `target_key()` (V19) kończą się jednak drugim NFC (`Normalizer.normalize(key, NFC)`, `pg_catalog.normalize(…, 'NFC')`).
  - Powód: zmiana na małe litery może zostawić tekst, który nie jest w NFC (`İ` + U+033B, `H` + U+0331, `W` + U+030A). Bez końcowego NFC reguła nie jest punktem stałym, a od tego zależy równość karty i listy: SPA odsyła klucz z `/api/targets`, a `TargetKey.parse` normalizuje go ponownie.
  - Wpływ: zmienia się definicja w Javie, z której korzysta też miara S-60 (`AnchorText.namesChannel`), ale tylko dla tych sekwencji znaków łączących. Mock (`dev/mock-api.js`) i kopia w `mockApi.test.ts` mają to samo NFC.
  - Testy: `AnchorTextTest` (punkt stały dla trzech wejść), `TargetKeyRuleIT` (punkt stały dla całego korpusu, w bazie domyślnej i `C`).
  - Opisane w V19, `deploy-plan.md` (sekcja `target-exact-feed-filter`), `REPOSITORY_GUIDELINES.md` i opisie PR #218 („Do decyzji właściciela”). Ustalenie F1 z `reviews/impl-review.md`.

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: Klucz celu w bazie (API)

#### Automated

- [x] 1.1 Testy fazy: `TargetKeyRuleIT`, `PostFactsIT`, `MigrationsIT`, `V17BackfillIT`, `TargetsApiIT`, `TargetCardApiIT`, `OverviewApiIT`, `JpaSchemaIT`, `TargetTallyTest` zielone — ea360c7d
- [x] 1.2 Pełna bramka API: `cd szczur-radar-api && ./mvnw -B verify` — ea360c7d
- [x] 1.3 Mutacje: `./mvnw -B -Pmutation test` bez nowych ocalałych mutantów `TargetTally` — ea360c7d
- [x] 1.4 Celowe złamanie: `lower()` bez `pg_unicode_fast` czerwieni bazę `C` w `TargetKeyRuleIT`, `normalize(quote)` zamiast `key()` czerwieni `TargetTallyTest`; cofnięte — ea360c7d

### Phase 2: Filtr `target` na liście i pomiar (API)

#### Automated

- [x] 2.1 Testy fazy: `PostsApiIT`, `TargetCardApiIT`, `PrEnvScenariosIT`, `PostRepositoryIT`, `ContractRoutesIT`, `AuthorizationCompletenessIT`, `PostFilterTest`, `PostRepositoryQueriesTest` zielone — 7130a765
- [x] 2.2 Pełna bramka API: `cd szczur-radar-api && ./mvnw -B verify` — 7130a765
- [x] 2.3 Mutacje: `./mvnw -B -Pmutation test` bez nowych ocalałych mutantów `PostFilter` — 7130a765
- [x] 2.4 Koszt: `ReadCostProbe` z progiem 450 ms; w `evidence/read-cost-target.md` trasy z warunkiem celu poza #217 ≤ 450 ms, trasa #217 podana z liczbami obu planów — 7130a765
- [x] 2.5 Celowe złamanie: `quote_lower LIKE` zamiast równości na `target_key` czerwieni `PostsApiIT` i scenariusz karta = lista w `PrEnvScenariosIT`; cofnięte — 7130a765

### Phase 3: Filtr `target` w SPA

#### Automated

- [x] 3.1 Testy SPA: `cd szczur-radar-web && npm test` — 4d3544a9
- [x] 3.2 Typy i build: `npm run build` — 4d3544a9
- [x] 3.3 E2E: `npm run e2e` — 4d3544a9
- [x] 3.4 Celowe złamanie: `FeedFilter.submit()` gubiący `target` czerwieni `FeedFilter.test.ts`, `q: key` w `TargetCardContent` czerwieni `TargetPanel.test.ts` i `e2e/target.spec.ts`; cofnięte — 4d3544a9

### Phase 4: Projekt, wzorce, dokumenty i weryfikacja

#### Automated

- [x] 4.1 Projekt: `design-check` `app`, `pages` (posts-filters, state-empty), `inventory` i `doc --stage 4` zielone — 606dad27
- [x] 4.2 Wzorce: `npm run visual:docker` zielone po `npm run visual:update` dla `view-posts-empty`, `view-posts-filters`, `kitchen-sink-filtry`, `state-filtry-znacznik-focus` — 606dad27
- [x] 4.3 Pełne bramki: `./mvnw -B verify`, `npm test && npm run build && npm run e2e` — 606dad27
- [x] 4.4 Dokumenty: brak „at least the card's count” w `deploy-plan.md` i `q=<key>` odnośników kart w `REPOSITORY_GUIDELINES.md`; sekcja `target-exact-feed-filter` z linią Status — 606dad27
- [x] 4.5 CI na PR zielone: `gh pr checks <PR> --watch` — 606dad27
- [x] 4.6 PR env: V19 w pre-deploy i start API bez ERROR (`railway logs`) — 606dad27
- [x] 4.7 PR env, agent z jednorazowym kontem admina: M karty celu i karty celu dnia równe liczbie listy po „Wszystkie posty o …”, znacznik „Cel: <klucz>”, `target=` w adresie; zrzuty w opisie PR — b098ca4d
- [x] 4.8 Opis PR (wzorce F-06, koszt, V19) i komentarze w #214 i #217 — 606dad27
- [x] 4.9 Produkcja tylko do odczytu: PostgreSQL ≥ 18 i liczba wierszy `post_targets`, wpisane w opis V19 w `deploy-plan.md` — 606dad27

#### Manual

- [x] 4.10 Właściciel akceptuje znaczniki i prototypy na zrzutach; wiersz w sekcji „Decyzja właściciela” — d60d0fe1
