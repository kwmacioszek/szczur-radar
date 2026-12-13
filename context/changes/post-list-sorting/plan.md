# S-54: sortowanie listy postów (post-list-sorting) — plan implementacji

## Overview

Użytkownik wybiera porządek listy `/posts` polem „Kolejność” w panelu „Filtry”. Do wyboru są dwie opcje: „od najnowszych” (domyślna, porządek z dziś) i „od najstarszych”. Porządek siedzi w adresie (`order=oldest`), API go przyjmuje i odsyła, a kroki panelu posta (S-53) idą w wybranym porządku. Sortowanie po źródle (reszta FR-008) i po polach oceny (FR-011b) właściciel odłożył 2026-12-12. Decyzję zapisujemy w PRD i w roadmapie (`## Parked`) razem z kosztem z badania.

Issue: #186. Badanie: `context/changes/post-list-sorting/research.md`.

## Current State Analysis

- `GET /api/posts` ma jeden stały porządek: `published_at DESC, id DESC`, strony przez `LIMIT :size OFFSET :offset`. W `posts/PostRepository.java` porządek stron jest w 5 liniach:
  - `:198` — `FEED_IDS`;
  - `:207` — `PAGE_END`, wspólny dla `FEED_PAGE` i `TARGET_FEED_PAGE`;
  - `:246` — `TARGET_FEED_IDS`;
  - `:348` i `:350` — `SEARCH_PAGE_END`, wspólny dla trzech tekstów wyszukiwania.
- Teksty to stałe `@Query(nativeQuery = true)`. Metody stron:
  - `findFeedPage` (`:216-218`);
  - `findTargetFeedPage` (`:256-258`);
  - `findSearchFeedIndexed`, `findSearchFeedScanned` i `findSearchTargetFeed` (`:378`, `:384`, `:390`).
- Wybór tekstu robią metody `default`: `findAssessedPage` (`:146`) i `findSearchedPage` (`:280`). Repozytorium nie łączy dróg w jeden tekst z przełącznikiem (`:142`, `:267`).
- Liczniki (`FEED_COUNTS`, `TARGET_FEED_COUNT`, CTE `counts`) nie mają `ORDER BY`, więc porządek ich nie zmienia.
- `PostRepositoryQueriesTest.java:33-60` przypina dosłowny tekst `FEED_PAGE`, `FEED_COUNTS`, `TARGET_FEED_PAGE` i `TARGET_FEED_COUNT`.
- Indeks `ix_posts_stage_published (stage, published_at DESC, id DESC) INCLUDE (investment)` (`V17__post_facts.sql:66-67`) daje się czytać wstecz. Porządek `published_at ASC, id ASC` nie wymaga więc nowego indeksu.
- `PostController.list` (`posts/api/PostController.java:119-143`) przyjmuje `page`, `size`, `q`, `kind`, `direction`, `from`, `to`, `scope` i `search`, a zwraca `PostPage` (`:220`: `items, page, size, total, scope, scopeCounts`). `findAssessedPage` ma jedno wywołanie w kodzie produkcyjnym (`:138`).
- Wartości z kontraktu wiąże `config/ContractValueBinding.java:35-39` (`ValueEditor`): nieznana wartość daje 400 `invalid_request`. Ten sam wzorzec obsługuje `TargetOrder` katalogu, odsyłany w `TargetPage` (`TargetController.java:90`, `:210`).
- `SpaRulesTest` (`contract/SpaRulesTest.java:171-190`) wymaga, żeby lista `values` w `rules.json` była dokładnie zbiorem enumów osiągalnych z typów odpowiedzi. Enum porządku musi więc być w `PostPage`.
- SPA:
  - `src/feedFilter.ts:143` — `FILTER_KEYS = ['search','q','kind','direction','date']`;
  - `:148-155` — `activeFilterKeys` i `panelFilterKeys`; `panelFilterKeys` pomija `search`, więc wyszukiwanie ma znacznik, ale nie liczy się w „Filtry: N”;
  - `:169-178` — `sameFilter`.
- `FeedView.vue:128-143` podaje `useListSteps` „tę samą listę” przez `sameFilter` i zakres. `fetchPosts` (`src/api/posts.ts:213-228`) nie wysyła porządku.
- `groupByDay` (`src/postDays.ts:46-57`) łączy w dzień kolejne posty, a `dayTitle` (`:34-40`) nie zależy od porządku. Przy „od najstarszych” dni idą rosnąco i grupowanie działa.
- Panel `FeedFilter.vue:262-291` ma pięć pól. Test `FeedFilter.test.ts:100-133` liczy pięć opisanych pól.
- Prototyp `posts-filters.html:159` pokazuje `select` „Kolejność” (`field wide`, ostatnie pole) z opcjami „od najnowszych” i „od najstarszych”.
- Atrapa `dev/mock-api.js:991-1021` buduje posty od najnowszego (`feedItem(n)`) i nie zna porządku. Wzorzec porządku i błędu 400 ma katalog (`:791-805`).

## Desired End State

- `GET /api/posts?order=newest|oldest`:
  - brak parametru znaczy `newest`, czyli porządek i teksty z dziś bez zmiany bajtu;
  - `oldest` znaczy `published_at ASC, id ASC` na każdej drodze: bez warunku, z warunkiem na cel i w trzech wyszukiwaniach;
  - nieznana wartość (`zzz`, `OLDEST`, `Oldest`) daje 400 `invalid_request`;
  - odpowiedź odsyła `order`;
  - liczby (`total`, `scopeCounts`) są takie same przy obu porządkach.
- Na liście `/posts`:
  - panel „Filtry” ma ostatnie pole „Kolejność” (natywny `select` na całą szerokość) z opcjami „od najnowszych” i „od najstarszych”;
  - „Filtruj” stosuje wybór: `?order=oldest` dla innego porządku niż domyślny, a dla domyślnego brak klucza;
  - nad listą stoi znacznik „Kolejność: od najstarszych” („Usuń filtr: Kolejność: od najstarszych”), który przywraca porządek domyślny;
  - porządek nie liczy się w „Filtry: N”;
  - „Wyczyść filtry” przywraca porządek domyślny, a zakresu nie rusza;
  - porządek zostaje przy stronicowaniu, przełączniku zakresu, otwarciu i zamknięciu posta oraz przy „Poprzedni”/„Następny post”, także przez brzeg strony;
  - zmiana porządku zaczyna listę od strony 1;
  - nieznany `order` w ręcznie zrobionym linku jest pomijany.
- PRD (FR-008, FR-011b) i roadmapa (S-54, `## Parked`, SVG) mówią, że S-54 dał kierunek daty, a źródło i pola oceny są odłożone.
- `ReadCostProbe` mierzy trasy „od najstarszych” i wszystkie mieszczą się w bramce 450 ms.

Weryfikacja: kryteria faz niżej, a na końcu kontrola w PR env i galeria zrzutów do akceptacji właściciela.

### Key Discoveries:

- Teksty „od najnowszych” muszą zostać bajt w bajt. Przypina je `PostRepositoryQueriesTest.java:33-60`, a `ReadCostProbe` (`feed(...)` ok. `:557-571`, `search(...)` ok. `:481-512`) binduje te same stałe. Raporty kosztu nowego i starego commita da się wtedy porównać.
- `@Query` wymaga stałych czasu kompilacji. Pary tekstów budujemy z konkatenacji stałych (np. wspólne ciało + `ORDER BY` danego kierunku), a nie przez `.replace()` w czasie działania.
- Wzorzec parametru, walidacji i echa: `TargetOrder` (`posts/TargetOrder.java`, `ContractValueBinding.java:39`, `TargetController.java:90`, `:210`, `TargetsApiIT.java:257-259`, `:285-286`). Wzorzec SPA: klucz `search` (`feedFilter.ts:136-155`, `FilterChips.vue:21-43`, `FilterChips.test.ts:52-70`).
- `PostsApiIT.java:860` (`anUnknownScopeIsAnInvalidRequest`) jest wzorem testu złej wartości. `PostsApiIT.java:280-301` zapisuje `posts-page.json`.
- `PrEnvScenariosIT` czyta `/api/posts` (m.in. `:297`, `:306`) i nie sprawdza porządku pozycji.

## What We're NOT Doing

- **Sortowanie po źródle** (reszta FR-008) i **po polach oceny** (FR-011b: liczba celów, liczba tez, trafność): odłożone decyzją właściciela z 2026-12-12. Zapis jest w PRD i w roadmapie `## Parked`, z kosztem z `research.md`.
- **Filtr po źródle:** poza zakresem. Wpis w Parked wspomina go tylko jako możliwy zamiennik porządku „po źródle”.
- **Nowa migracja, indeks albo fakt przy poście:** nie są potrzebne.
- **Stronicowanie kursorem (keyset):** zostaje OFFSET (`filter-by-assessment`, `research.md:190`).
- **Porządek w katalogu celów, na karcie celu i w przeglądzie dnia (S-59):** tylko lista `/posts`. Przegląd dnia może później przejąć parametr.
- **Zmiana porządku na podstawie odsyłanego `order`:** SPA bierze porządek z adresu, a echo służy kontraktowi i testom.

## Implementation Approach

Od dołu do góry, jak w S-55:

1. API z kontraktem i pomiarem kosztu, bo tam jest jedyne ryzyko wydajności.
2. Model filtra w SPA i atrapa.
3. Pole, znacznik i ekran.
4. Dokumenty fundamentu, kontrola w PR env i galeria.

Porządek w SPA jest kluczem filtra (`'order'` w `FILTER_KEYS`), a nie osobnym kluczem jak zakres. Dzięki temu `sameFilter`, adres listy, kroki panelu, znaczniki i „Wyczyść filtry” obejmują go bez nowej ścieżki. Licznik „Filtry: N” go pomija, tak jak `search`, bo porządek niczego nie zawęża.

## Critical Implementation Details

- **Kierunek obu kolumn i obu `ORDER BY` razem.** W tekstach „od najstarszych” `published_at` i `id` (`t.post_id`) muszą iść `ASC`. Oba `ORDER BY` danego tekstu (identyfikatory strony i końcowe dociągnięcie postów) też muszą iść w tę samą stronę. Mieszany kierunek wyłącza odczyt indeksu wstecz, a rozjechane `ORDER BY` psują porządek pozycji na stronie bez błędu.
- **Okno wdrożenia.** API i web wdrażają się osobno. Stare SPA na nowym API nie wysyła `order` i dostaje `newest`, a dodatkowy klucz `order` w odpowiedzi ignoruje. Nowe SPA na starym API wysyła `order=oldest`, którego stare API nie zna: Spring pomija nieznany parametr i zwraca porządek od najnowszych. Odpowiedź nie ma wtedy klucza `order`, więc SPA nie może od niego zależeć przy rysowaniu. Pokazuje porządek z adresu, a przeładowanie po obu wdrożeniach to naprawia.

## Faza 1: API, kontrakt i koszt

### Overview

`GET /api/posts` przyjmuje i odsyła `order`. Każda droga ma tekst „od najstarszych”. Kontrakt po obu stronach zna nową listę wartości. Sonda mierzy koszt, a scenariusz PR env obejmuje porządek.

### Changes Required:

#### 1. Enum porządku i wiązanie

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostOrder.java` (nowy), `config/ContractValueBinding.java`

**Intent**: Porządek listy jest zamkniętym zbiorem wartości (`lessons.md`: enumy, nie stringi), wiązanym i sprawdzanym tak samo jak `PostScope` i `TargetOrder`.

**Contract**:
- `enum PostOrder { NEWEST, OLDEST }`:
  - wartość w drucie to `newest` i `oldest`, przez `@JsonValue value()`, w stylu `PostScope`;
  - javadoc mówi, co znaczy każda wartość, łącznie z rozstrzyganiem remisu przez `id` w tym samym kierunku.
- `ContractValueBinding` dostaje `registerCustomEditor(PostOrder.class, ...)` i wzmiankę w javadocu.

#### 2. Teksty i wybór w repozytorium

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java`, `posts/FeedPage.java` (javadoc)

**Intent**: Każda droga strony ma drugi tekst z porządkiem `ASC, ASC`, wybierany w Javie według `PostOrder`. Tekst „od najnowszych” i liczniki zostają bez zmian.

**Contract**:
- `findAssessedPage(PostFilter, PostScope, PostOrder, int page, int size)` i `findSearchedPage(..., PostOrder, ...)` wybierają metodę strony według porządku. Wywołania w testach dostają jawny `PostOrder.NEWEST` albo przeciążenie bez porządku, które go zakłada; wybór należy do implementującego.
- Nowe stałe i metody „od najstarszych” obok obecnych:
  - `FEED_PAGE_OLDEST` → `findFeedPageOldest`;
  - `TARGET_FEED_PAGE_OLDEST` → `findTargetFeedPageOldest`;
  - `SEARCH_FEED_INDEXED_OLDEST`, `SEARCH_FEED_SCANNED_OLDEST` i `SEARCH_TARGET_FEED_OLDEST` → trzy metody wyszukiwania.
  - Parametry mają te same nazwy co w tekstach „od najnowszych”.
- Obecne stałe (`FEED_PAGE`, `TARGET_FEED_PAGE`, `SEARCH_FEED_*`, `SEARCH_TARGET_FEED`) zachowują nazwy i bajty. Fragmenty z porządkiem (`FEED_IDS`, `PAGE_END`, `TARGET_FEED_IDS`, `SEARCH_PAGE_END`) dostają pary przez konkatenację stałych.
- Javadoc `FeedPage` i komentarze „newest first” mówią o porządku wybranym.

#### 3. Kontroler i odpowiedź

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/PostController.java`

**Intent**: Trasa przyjmuje `order` z domyślnym `newest`, przekazuje go do repozytorium i odsyła go.

**Contract**:
- `@RequestParam(defaultValue = "newest") PostOrder order`.
- `record PostPage(List<PostItem> items, int page, int size, long total, PostScope scope, PostOrder order, ScopeCounts scopeCounts)`, z `order` obok `scope` jak w `TargetPage`, i `@param order` w javadocu.
- Javadoc klasy (`:48-52`) i metody `list` (`:94-118`) opisuje parametr.

#### 4. Kontrakt po obu stronach

**File**:
- `szczur-radar-api/src/test/java/pl/szczurradar/api/contract/SpaRulesTest.java`
- `szczur-radar-web/src/contract/rules.json`, `posts-page.json`, `samples.ts`, `rules.test.ts`
- `szczur-radar-web/src/api/posts.ts`, `src/labels.ts`
- `szczur-radar-web/dev/mock-api.js` (tylko echo)

**Intent**: Nowa lista wartości i nowe pole odpowiedzi trafiają do kontraktu w jednym PR (REPOSITORY_GUIDELINES: plik, próbka i typ TS razem).

**Contract**:
- `SpaRulesTest.VALUES` dostaje `postOrder` → `PostOrder.class`.
- `rules.json` `values.postOrder: ["newest", "oldest"]`, po `postScope`, w kolejności enuma.
- `src/api/posts.ts`:
  - `export type PostOrder = 'newest' | 'oldest'`;
  - stała `POST_ORDERS`;
  - `PostPage` dostaje `order: PostOrder` (bez `?:`).
- `labels.ts` `postOrder: { newest: 'od najnowszych', oldest: 'od najstarszych' }`.
- `rules.test.ts` dostaje krotkę `Exhaustive` dla `postOrder`.
- `posts-page.json` dostaje `"order": "newest"` obok `scope` (zapisuje go `PostsApiIT.aFeedPageMatchesTheSharedContract`). `samplePostsPage` w `samples.ts` dostaje `order: 'newest'`, a komentarz mówi o porządku domyślnym.
- Atrapa w tej fazie tylko odsyła `order` (domyślnie `newest`), żeby `mockApi.test.ts` porównał klucze z plikiem. Porządek i błąd 400 dochodzą w fazie 2.

#### 5. Testy API

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/posts/PostRepositoryIT.java`, `posts/api/PostsApiIT.java`, `posts/PostRepositoryQueriesTest.java`

**Intent**: Każda droga „od najstarszych” daje odwrotny porządek z remisem przez `id` rosnąco, te same liczby i rozłączne strony. Zła wartość daje 400.

**Contract**:
- `PostRepositoryIT`:
  - obok `aFeedPageIsNewestFirstWithTiesByIdAndCountsBothScopes` (`:370`) test „od najstarszych” bez warunku z remisem publikacji;
  - przy `eachSearchTextGivesThePageAndTheCountsOfThePostsWithEveryWord` (`:467`) pętla po `PostOrder` dla trzech tekstów wyszukiwania;
  - droga z warunkiem na cel z remisem.
- `PostsApiIT`:
  - `?order=oldest` na pierwszej i dalszej stronie;
  - strony bez powtórzeń przy równych czasach (jak `:526`, `:791`);
  - echo `order`, a bez parametru echo `newest`;
  - `anUnknownOrderIsAnInvalidRequest` (`zzz`, `OLDEST`, `Oldest`), na wzór `:860`;
  - puste `order=` daje 200 z echem `newest`, jak brak parametru (zachowanie `defaultValue` Springa, które przypina też sonda atrapy w fazie 2).
- `PostRepositoryQueriesTest` przypina teksty „od najstarszych”: oba `ORDER BY` z `ASC` dla każdej kolumny i nic poza porządkiem nie różni się od tekstu „od najnowszych”.

#### 6. Scenariusz PR env

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/scenario/PrEnvScenariosIT.java`

**Intent**: Krok weryfikacji „lista od najstarszych na prawdziwym przebiegu” odtwarzają fałszywki, więc należy do scenariusza (REPOSITORY_GUIDELINES, S-31), a nie do klikania w PR env.

**Contract**:
- W scenariuszu, który czyta `/api/posts` po przebiegu (`:297`/`:306`): `?scope=all&order=oldest` daje te same identyfikatory co `?scope=all`, w odwrotnej kolejności (przebieg mieści się na jednej stronie albo test bierze `size` co najmniej równy `total`), z tym samym `total` i `scopeCounts` i z echem `oldest`.

#### 7. Koszt odczytu

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java`, `measurement/README.md`, `context/changes/post-list-sorting/evidence/read-cost-order.md` (nowy)

**Intent**: Bramka PRD (ok. 1 s na trasę na produkcji, w sondzie 450 ms) obejmuje porządek „od najstarszych”.

**Contract**:
- `feed(...)` i `search(...)` dostają `PostOrder` i wybierają stałą „od najstarszych” tak, jak repozytorium.
- Nowe trasy „od najstarszych”:
  - bez filtra;
  - daleka strona bez filtra (`FAR_PAGE`, strona 2000);
  - rodzaj i kierunek (warunek na cel);
  - częste słowo wyszukiwania;
  - wyszukiwanie na dalekiej stronie.
- Opis tras w raporcie i w `README.md` wymienia nowe trasy.
- Jeden przebieg `./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450`. Raport trafia do `evidence/read-cost-order.md`, z porównaniem tras „od najnowszych” z `context/archive/2026-12-10-post-content-search/evidence/read-cost-search.md`.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi w całości, w tym `PostRepositoryIT`, `PostsApiIT`, `PostRepositoryQueriesTest`, `PrEnvScenariosIT`, `ContractRoutesIT`, `ContractVariantsTest` i `SpaRulesTest`: `cd szczur-radar-api && ./mvnw -B verify`
- Testy mutacyjne rdzenia przechodzą bez nowych wpisów w `AcceptedMutants`: `cd szczur-radar-api && ./mvnw -B -Pmutation test`
- Testy jednostkowe SPA przechodzą, w tym `rules.test.ts`, `shapes.test.ts`, `responseTypes.test.ts` i `mockApi.test.ts`: `cd szczur-radar-web && npm test`
- Typy i build SPA przechodzą: `cd szczur-radar-web && npm run build`
- Testy „od najstarszych” są czerwone na swoim złamaniu: tekst „od najstarszych” z `DESC` w jednej kolumnie, a osobno z `DESC` w końcowym `ORDER BY` (`evidence/breaks.md`)
- Sonda kosztu jest zielona z bramką 450 ms i ma trasy „od najstarszych”: `cd szczur-radar-api && ./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450`; raport w `evidence/read-cost-order.md`

**Implementation Note**: Po zielonej weryfikacji automatycznej tej fazy przejdź do następnej.

---

## Faza 2: Model SPA i atrapa

### Overview

Porządek staje się kluczem filtra listy w adresie i w żądaniu. Kroki panelu traktują go jako część „tej samej listy”. Atrapa sortuje i odrzuca złą wartość jak API.

### Changes Required:

#### 1. Model filtra i adres

**File**: `szczur-radar-web/src/feedFilter.ts`, `src/api/posts.ts`

**Intent**: Porządek żyje w adresie (`ui-design.md:68`) jako klucz filtra. Dzięki temu `sameFilter`, adres listy i „Wyczyść filtry” obejmują go bez nowej ścieżki.

**Contract**:
- `PostFilter` (SPA) dostaje `order?: 'oldest'`: tylko porządek inny niż domyślny ma wartość, a brak znaczy `newest`.
- `FILTER_KEYS` dostaje `'order'` na końcu, więc jego znacznik stoi ostatni.
- `filterFromQuery` czyta `order` łagodnie: tylko `oldest` daje wartość, a `newest`, puste i nieznane dają brak klucza.
- `filterToQuery` pisze `order=oldest` albo nic.
- `activeFilterKeys` zawiera `'order'` przy `oldest`.
- `panelFilterKeys` pomija `'search'` i `'order'`, a komentarz przy `FILTER_KEYS` mówi dlaczego.
- `isFilterActive` pomija `order`, bo porządek niczego nie zawęża. Od niego zależą puste stany (`noMatch`, `noInvestment` z „Pokaż wszystkie”), linia stanu (`resultText`) i tekst błędu (`errorText`) w `FeedView.vue:80-186`. Przy samym `?order=oldest` zostają takie jak bez filtra. Komentarz funkcji mówi dlaczego.
- `sameFilter` porównuje `order`.
- `withoutFilterKey(filter, 'order')` przywraca domyślny porządek.
- `fetchPosts` wysyła `order=oldest` tylko wtedy, gdy filtr go ma (domyślny porządek nie zmienia żądania), a doc comment mówi o porządku.

#### 2. Lista i kroki panelu

**File**: `szczur-radar-web/src/views/FeedView.vue`

**Intent**: Zmiana porządku to nowa lista od strony 1, a krok „Poprzedni”/„Następny post” przez brzeg strony nigdy nie przechodzi do listy w innym porządku.

**Contract**:
- `list` i `sameList` z `useListSteps` (`:128-143`) już idą przez `sameFilter`, więc wystarczy, że ten porównuje `order`. Obserwator `[page, filter, scope]` (`:334-370`) traktuje zmianę porządku jak zmianę filtra.
- `removeFilterKey('order')` idzie wspólną ścieżką.
- Wymaga potwierdzenia testem `FeedView.test.ts`:
  - zmiana `order` w adresie przeładowuje listę od strony 1;
  - przy `order=oldest` krok przez brzeg strony bierze pierwszy post następnej strony w tym porządku, a „N z M” liczy od najstarszego.

#### 3. Atrapa

**File**: `szczur-radar-web/dev/mock-api.js`, `src/contract/mockApi.test.ts`

**Intent**: Atrapa odpowiada jak API, więc E2E i zrzuty widzą prawdziwy porządek.

**Contract**:
- `/api/posts` czyta `order` (domyślnie `newest`, jak katalog `:791-805`):
  - `oldest` odwraca wynik po filtrach, przed cięciem strony (posty atrapy mają różne czasy, więc odwrócenie to porządek rosnący z remisem przez id);
  - nieznana wartość daje 400;
  - odpowiedź odsyła `order`;
  - nagłówek atrapy opisuje parametr.
- `mockApi.test.ts`:
  - wpis trasy postów dostaje `enums: { '$.order': 'postOrder' }`;
  - sondy: `order=oldest|newest|` (200) oraz `order=OLDEST|zzz` (400), obok sond zakresu (`:701-705`);
  - niezmiennik: strona `order=oldest` to odwrócony wynik `newest` przy tych samych liczbach.

### Success Criteria:

#### Automated Verification:

- Testy jednostkowe SPA przechodzą, w tym `feedFilter.test.ts`, `FeedView.test.ts` i `mockApi.test.ts`: `cd szczur-radar-web && npm test`
- Typy i build przechodzą: `cd szczur-radar-web && npm run build`
- Istniejące E2E przechodzą bez zmian: `cd szczur-radar-web && npm run e2e`

**Implementation Note**: Po zielonej weryfikacji automatycznej tej fazy przejdź do następnej.

---

## Faza 3: Panel, znacznik i ekran

### Overview

Panel „Filtry” dostaje pole „Kolejność”, nad listą pojawia się znacznik porządku, a katalog, E2E i wzorce F-06 to obejmują.

### Changes Required:

#### 1. Pole w panelu

**File**: `szczur-radar-web/src/components/FeedFilter.vue`, `FeedFilter.test.ts`

**Intent**: „Kolejność” jest częścią szkicu panelu, jak inne pola: stosuje ją „Filtruj”, a przy otwarciu przyjmuje zastosowany porządek. Wygląd idzie za prototypem.

**Contract**:
- `FormField` „Kolejność” (`class="wide"`, ostatnie w `.fields`, po „Do”) z natywnym `select`:
  - opcje „od najnowszych” (`newest`) i „od najstarszych” (`oldest`), etykiety z `labels.postOrder`;
  - globalny styl pól (`style.css`, typ `select` jest już na liście), bez stylu własnego.
- Szkic porządku:
  - `resetDraft` bierze go z `filter.order`;
  - `submit` z otwartym panelem stosuje go z resztą szkicu (domyślny daje brak klucza);
  - przy zamkniętym panelu porządek zastosowanego filtra zostaje.
- `FeedFilter.test.ts`:
  - test pól liczy sześć opisanych pól, z „Kolejność” na końcu;
  - nowe testy: wybór „od najstarszych” i „Filtruj” emituje `apply` z `order: 'oldest'`; powrót do „od najnowszych” emituje filtr bez klucza; „Filtry: N” nie liczy porządku; szkic porządku wraca do zastosowanego przy ponownym otwarciu.

#### 2. Znacznik

**File**: `szczur-radar-web/src/components/FilterChips.vue`, `FilterChips.test.ts`

**Intent**: Inny porządek niż domyślny widać nad listą także przy zamkniętym panelu, i da się go zdjąć jednym przyciskiem.

**Contract**:
- `NAMES.order = 'Kolejność'`. Tekst znacznika to `Kolejność: od najstarszych` (etykieta z `labels.postOrder`), a przycisk ma nazwę „Usuń filtr: Kolejność: od najstarszych”.
- Znacznik stoi ostatni, a zdjęcie emituje `remove` z `'order'`.
- Test: znacznik po pozostałych, zdjęcie emituje `['order']`, a bez porządku nie ma znacznika.

#### 3. Słowa stronicowania

**File**: `szczur-radar-web/src/components/PagerNav.vue`, `PagerNav.test.ts`, `src/views/FeedView.vue`

**Intent**: Przy „od najstarszych” pierwsza strona ma najstarsze posty, więc stałe słowa listy w czasie (`labels: 'time'`: wstecz „Nowsze”, dalej „Starsze”, `PagerNav.vue:23-25`) prowadziłyby odwrotnie. Słowa mają dalej mówić o czasie (ui-design.md, „Stronicowanie”).

**Contract**:
- `PagerNav` dostaje wariant `labels: 'time-ascending'`: `previous` „Starsze”, `next` „Nowsze”. Komentarz komponentu opisuje trzy warianty.
- `FeedView` podaje `labels="time-ascending"` przy `shown.filter.order === 'oldest'` (porządek strony na ekranie, nie adresu w trakcie ładowania), a w pozostałych przypadkach zostaje domyślne `'time'`.
- `PagerNav.test.ts`: wariant `time-ascending` ma „Starsze” wstecz i „Nowsze” dalej, a zajęty przycisk dalej to „Nowsze”.

#### 4. Katalog komponentów

**File**: `szczur-radar-web/src/views/KitchenSinkView.vue`

**Intent**: Sekcja „Filtry” pokazuje pole i znacznik porządku, a sekcja „Stronicowanie” wariant listy od najstarszych, więc wzorce obu sekcji je obejmują.

**Contract**:
- Przykład z filtrem `twoKeyFilter` (albo nowy) dostaje `order: 'oldest'`. Otwarty przykład panelu pokazuje pole „Kolejność”, a opis przykładu mówi, że porządek nie liczy się w „Filtry: N”.
- Sekcja „Stronicowanie” (`KitchenSinkView.vue:1216`) dostaje przykład `labels="time-ascending"` (np. strona 2 z 7) z opisem „lista od najstarszych”.

#### 5. Testy E2E

**File**: `szczur-radar-web/e2e/feed.spec.ts`

**Intent**: Przepływy porządku działają w przeglądarce na buildzie produkcyjnym. Każdy test nosi nazwę ryzyka, które pilnuje (REPOSITORY_GUIDELINES, F-05).

**Contract** (lokatory po roli i etykiecie, na wzór `:142` i `:368`):
- **„Kolejność” trafia do adresu i odwraca listę:**
  - w panelu „od najstarszych” i „Filtruj” daje `/posts?order=oldest`;
  - pierwszy nagłówek dnia to najstarszy dzień atrapy (10.10.2026), a „Filtry” bez liczby;
  - znacznik „Usuń filtr: Kolejność: od najstarszych” wraca do `/posts` i do najnowszego dnia na górze.
- **Porządek zostaje po przeładowaniu i z innym filtrem:** `/posts?q=orlen&order=oldest` po przeładowaniu ma wybraną opcję w panelu, znacznik i listę od najstarszego. „Wyczyść filtry” zdejmuje oba.
- **Krok panelu przez brzeg strony idzie w wybranym porządku:** przy `order=oldest` ostatni post strony 1 i „Następny post” otwiera najstarszy post strony 2, a panel mówi „Post 51 z …”.
- **Ręczny link z nieznanym porządkiem:** `/posts?order=zzz` pokazuje listę od najnowszych bez znacznika.
- **Stronicowanie mówi o czasie w wybranym porządku:** przy `order=oldest` przycisk „Nowsze” prowadzi na stronę 2 (`page=1` w adresie), a jej pierwszy post jest nowszy niż ostatni post strony 1; „Starsze” wraca na stronę 1. Przycisku „Starsze” na stronie 1 nie da się użyć.

#### 6. Wzorce F-06

**File**: `szczur-radar-web/visual/targets.ts`, `visual/__screenshots__/**`

**Intent**: Nowe pole zmienia wygląd otwartego panelu, więc wzorce rosną w tym samym PR (REPOSITORY_GUIDELINES, „Visual check”).

**Contract**:
- `view-posts-filters` dodaje do adresu `order=oldest`. `ready` czeka na znacznik „Kolejność: od najstarszych” i na wybraną opcję pola.
- Wzorce `view-posts-filters` (cztery projekty), `kitchen-sink-filtry` i `kitchen-sink-stronicowanie` (dwa projekty 375 px) są odświeżane przez `npm run visual:update`.
- Opis PR wymienia te grupy wzorców i powód.

### Success Criteria:

#### Automated Verification:

- Testy jednostkowe przechodzą, w tym `FeedFilter.test.ts`, `FilterChips.test.ts`, `PagerNav.test.ts` i `styleContract.test.ts`: `cd szczur-radar-web && npm test`
- Typy i build przechodzą: `cd szczur-radar-web && npm run build`
- Testy E2E przechodzą, w tym nowe przepływy porządku: `cd szczur-radar-web && npm run e2e`
- Każdy nowy test E2E jest czerwony na swoim złamaniu: porządek spoza `sameFilter`, `fetchPosts` bez `order`, znacznik bez porządku, łagodny odczyt bez filtra wartości, stronicowanie ze słowami `'time'` przy `oldest` (`evidence/e2e-breaks.md`)
- Testy wizualne i axe przechodzą bez osieroconych i brakujących wzorców: `cd szczur-radar-web && npm run visual:docker`
- `design-check app` przechodzi: `node tools/design-check/design-check.mjs app`
- Przy 320 px `/posts?q=orlen&order=oldest` z otwartym panelem nie przewija się w poziomie (test E2E w bloku 320 px `e2e/feed.spec.ts`)

**Implementation Note**: Po zielonej weryfikacji automatycznej tej fazy przejdź do następnej.

---

## Faza 4: Domknięcie i weryfikacja

### Overview

Dokumenty fundamentu mówią, co S-54 dał, a co jest odłożone. Agent sprawdza PR env, a właściciel ocenia zrzuty i edycję projektu.

### Changes Required:

#### 1. PRD i roadmapa

**File**: `context/foundation/prd.md`, `context/foundation/roadmap.md`, `tools/render_roadmap_svg.py`, `docs/visuals/roadmap.svg`

**Intent**: Dokumenty nie twierdzą, że FR-008 i FR-011b są zrobione w całości. Decyzja właściciela i koszt odłożonych porządków zostają zapisane.

**Contract**:
- **PRD.** Pod FR-008 i FR-011b doprecyzowanie z 2026-12-12 (S-54 `post-list-sorting`, decyzja właściciela): lista ma „Kolejność” od najnowszych i od najstarszych. Sortowanie po źródle i po polach oceny jest odłożone (nice-to-have), bo wymaga nowego indeksu albo faktu przy poście i innego rysowania listy (`research.md`). Priorytet obu FR zostaje.
- **Roadmapa:**
  - wiersz S-54 w „At a glance” i blok S-54 (Outcome, Unknowns: rozstrzygnięte 2026-12-12) opisują dwa porządki daty;
  - `## Parked` dostaje wpis „FR-008 (źródło) i FR-011b — sortowanie po źródle i po polach oceny” z „Why parked” i z kosztem (indeks `V19` albo kolumna faktu z backfillem, płaska lista bez nagłówków dni; po źródle przy dwóch źródłach lepszy może być filtr); kandydat na M-6;
  - frontmatter `updated`.
- **SVG:** opis S-54 w `tools/render_roadmap_svg.py` (`:243`) i nowe `docs/visuals/roadmap.svg` z `python3 tools/render_roadmap_svg.py` (REPOSITORY_GUIDELINES).
- Pole `Status` roadmapy zmieniają skille cyklu (`/10x-implement`, `/10x-archive`), nie ta faza.

#### 2. Projekt, zasady repozytorium i runbook

**File**: `context/foundation/ui-design.md`, `REPOSITORY_GUIDELINES.md`, `context/deployment/deploy-plan.md`

**Intent**: Następny agent (S-59) znajdzie parametr `order`, klucz `'order'` i znacznik zamiast budować je od nowa. Projekt mówi o zachowaniu, którego prototyp nie pokazuje.

**Contract**:
- **`ui-design.md`**, do akceptacji właściciela:
  - sekcja Filtry (`:443`): pole „Kolejność” z dwiema opcjami; znacznik „Kolejność: …” ostatni, bez liczenia w „Filtry: N”; „Wyczyść filtry” przywraca porządek domyślny;
  - wiersz `posts-filters` kontraktu E2E (`:582`): przepływy z fazy 3;
  - wiersz mapy testów (`:614`): sześć opisanych pól, a przy okazji poprawka nieaktualnego „three” na stan faktyczny;
  - tabela S-54 (`:731`): dwa porządki daty, a reszta w roadmapie Parked;
  - sekcja Stronicowanie (`:446`): lista postów „od najstarszych” ma „Starsze” wstecz i „Nowsze” dalej (S-54).
- **`REPOSITORY_GUIDELINES.md`:**
  - opis `posts` dostaje `order` w `GET /api/posts` (`PostOrder`: `newest` domyślny, `oldest` z `ASC, ASC`; drugi tekst każdej drogi, wybór w Javie; echo w odpowiedzi; liczby niezależne od porządku);
  - opis `/posts` (SPA): klucz adresu `order` (tylko `oldest`), klucz filtra `'order'` ze znacznikiem bez liczenia w „Filtry: N”.
- **`deploy-plan.md`**, sekcja „S-54: sortowanie listy (post-list-sorting)” na wzór S-55:
  - „**Status:** delivered by PR #N; production verification and closure in issue #186.”;
  - co się zmienia; brak migracji, zmiennych i zmian IaC;
  - okno wdrożenia (Critical Implementation Details);
  - kontrola po merge'u: agent przez `playwright-cli`, właściciel loguje się w oknie agenta; `/posts?order=oldest` ma najstarszy dzień na górze, te same liczby przełącznika co bez porządku, a znacznik wraca do najnowszych;
  - wycofanie przez revert.
  - Kroki produkcji nie wchodzą do Progress (`lessons.md`).

#### 3. Kontrola w PR env i galeria

**File**: `context/changes/post-list-sorting/evidence/pr-env/README.md` (nowy), opis PR, galeria jako Artifact (poza repozytorium)

**Intent**: Nowe SPA i nowe API działają razem na prawdziwych postach, czego atrapa nie pokazuje. Właściciel ocenia wygląd obok prototypu `posts-filters`.

**Contract**:
- Galeria zestawia:
  - wzorce `view-posts-filters` i `kitchen-sink-filtry` z `ui-design/screens/posts-filters-*`, w jasnym i ciemnym motywie, przy 375 i 1280 px;
  - zrzuty `playwright-cli` stanów spoza wzorców: zamknięty panel ze znacznikiem samego porządku; otwarty panel z rozwiniętą listą opcji, jeśli przeglądarka ją rysuje; lista `order=oldest` z panelem posta „Post 51 z …”.
- Opis PR:
  - wymienia zmienione grupy wzorców i edycję `ui-design.md` do akceptacji;
  - zawiera `Refs #186`.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi: `cd szczur-radar-api && ./mvnw -B verify`
- Testy jednostkowe, E2E i wizualne przechodzą: `cd szczur-radar-web && npm test && npm run e2e && npm run visual:docker`
- `roadmap.svg` jest aktualne: `python3 tools/render_roadmap_svg.py && git diff --exit-code docs/visuals/roadmap.svg` po commicie wygenerowanego pliku
- CI na PR jest zielone, w tym `web-e2e` (krok wizualny), `mutation` i `web-container-smoke`: `gh pr checks`
- W PR env porządek działa na prawdziwym API. Po wdrożeniu sprawdzanego commita agent wykonuje kontrolę w Chromium przez `playwright-cli`:
  1. Zakłada w PR env jednorazowe konto `--role admin`, aktywuje je i uzyskuje ciasteczko sesji według procedury z `lessons.md` („W PR env agent sam zakłada jednorazowe konto admina…”). Link, token, hasło i ciasteczko są tylko w zmiennych powłoki i w pliku w scratchpadzie, usuniętym po kontroli.
  2. Gdy `GET /api/posts?scope=all` daje `scopeCounts.all = 0`, uruchamia przebieg `POST /api/admin/pipeline-runs` (oba źródła, dni D-2…D-1) i czeka na jego koniec. Do wyniku trafiają id przebiegu, status i liczby. Kontrola potrzebuje postów z co najmniej dwóch dni warszawskich, inaczej jest czerwona.
  3. W panelu „Filtry” wybiera „od najstarszych” i „Filtruj”. Adres ma `order=oldest`, pierwszy nagłówek dnia to najstarszy dzień, liczby przełącznika są takie same jak bez porządku, a `GET /api/posts?order=oldest` odsyła `"order":"oldest"`.
  4. Znacznik „Usuń filtr: Kolejność: od najstarszych” wraca do najnowszego dnia na górze.
  5. Przy 375 px otwarty panel z polem „Kolejność” mieści się (`scrollWidth <= 375`).

  Wyniki (bez sekretów) trafiają do `evidence/pr-env/README.md`.

#### Manual Verification:

- Właściciel akceptuje wygląd pola „Kolejność” i znacznika porządku w galerii zrzutów obok prototypu `posts-filters` (jasny i ciemny, 375 i 1280 px)
- Właściciel akceptuje edycję `ui-design.md` (pole „Kolejność”, znacznik bez liczenia w „Filtry: N”, „Wyczyść filtry” przywraca porządek, słowa stronicowania przy „od najstarszych”, wiersze S-54) oraz zapisy o odłożonych porządkach w PRD i roadmapie

---

## Testing Strategy

### Unit Tests:

- `PostRepositoryQueriesTest`: teksty „od najstarszych” różnią się od „od najnowszych” tylko porządkiem, a teksty „od najnowszych” są bez zmian.
- `feedFilter.test.ts`: odczyt łagodny (`oldest` tak; `newest`, puste i `zzz` bez klucza); zapis; `sameFilter`; `panelFilterKeys` bez `order`; `isFilterActive({ order: 'oldest' })` fałszywe; `withoutFilterKey('order')`.
- `FeedFilter.test.ts`, `FilterChips.test.ts`, `FeedView.test.ts`: szkic, znacznik, przeładowanie i kroki przy `oldest`.
- `PagerNav.test.ts`: wariant `time-ascending` („Starsze” wstecz, „Nowsze” dalej).
- `rules.test.ts`, `shapes.test.ts`, `mockApi.test.ts`: lista `postOrder`, pole `order` i atrapa.

### Integration Tests:

- `PostRepositoryIT` i `PostsApiIT` na Postgres 18: każda droga, remisy, dalekie strony, liczby, 400.
- `PrEnvScenariosIT`: porządek na prawdziwym przebiegu.
- `ReadCostProbe`: koszt tras „od najstarszych” na ok. 200 tys. postów (raz, lokalnie).

### Manual Testing Steps:

1. Galeria zrzutów i edycja `ui-design.md` do akceptacji właściciela (faza 4).

## Performance Considerations

- „Od najstarszych” bez warunku czyta ten sam indeks wstecz, więc nie dochodzi sortowanie. Drogi z warunkiem na cel i wyszukiwania sortują w pamięci tak jak dziś, zmienia się tylko kierunek.
- Daleka strona „od najstarszych” czyta indeks od drugiego końca. Koszt powinien być taki jak dzisiejszej dalekiej strony (282,7 ms przy bramce 450 ms), ale potwierdza to dopiero sonda (faza 1).

## Migration Notes

- Brak migracji, zmiennych i zmian IaC.
- Wycofanie przez revert.
- Okno wdrożenia opisuje „Critical Implementation Details”.

## References

- Badanie: `context/changes/post-list-sorting/research.md`
- Wzorzec wycinka panelu filtrów: `context/archive/2026-12-07-publication-date-filter/plan.md`
- Wzorzec porządku i echa: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetOrder.java`, `posts/api/TargetController.java:90`, `:210`
- Wzorzec klucza ze znacznikiem bez liczenia: `szczur-radar-web/src/feedFilter.ts:136-155`
- Prototyp: `context/foundation/ui-design/prototypes/screens/posts-filters.html:159`
- Koszty odniesienia: `context/archive/2026-12-10-post-content-search/evidence/read-cost-search.md`

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: API, kontrakt i koszt

#### Automated

- [x] 1.1 Backend przechodzi w całości, w tym `PostRepositoryIT`, `PostsApiIT`, `PostRepositoryQueriesTest`, `PrEnvScenariosIT`, `ContractRoutesIT`, `ContractVariantsTest` i `SpaRulesTest`: `cd szczur-radar-api && ./mvnw -B verify` — 39cdbde9
- [x] 1.2 Testy mutacyjne rdzenia przechodzą bez nowych wpisów w `AcceptedMutants`: `cd szczur-radar-api && ./mvnw -B -Pmutation test` — 39cdbde9
- [x] 1.3 Testy jednostkowe SPA przechodzą, w tym `rules.test.ts`, `shapes.test.ts`, `responseTypes.test.ts` i `mockApi.test.ts`: `cd szczur-radar-web && npm test` — 39cdbde9
- [x] 1.4 Typy i build SPA przechodzą: `cd szczur-radar-web && npm run build` — 39cdbde9
- [x] 1.5 Testy „od najstarszych” są czerwone na swoim złamaniu: tekst „od najstarszych” z `DESC` w jednej kolumnie, a osobno z `DESC` w końcowym `ORDER BY` (`evidence/breaks.md`) — 39cdbde9
- [x] 1.6 Sonda kosztu jest zielona z bramką 450 ms i ma trasy „od najstarszych”: `cd szczur-radar-api && ./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450`; raport w `evidence/read-cost-order.md` — 39cdbde9

### Phase 2: Model SPA i atrapa

#### Automated

- [x] 2.1 Testy jednostkowe SPA przechodzą, w tym `feedFilter.test.ts`, `FeedView.test.ts` i `mockApi.test.ts`: `cd szczur-radar-web && npm test` — 82c528d9
- [x] 2.2 Typy i build przechodzą: `cd szczur-radar-web && npm run build` — 82c528d9
- [x] 2.3 Istniejące E2E przechodzą bez zmian: `cd szczur-radar-web && npm run e2e` — 82c528d9

### Phase 3: Panel, znacznik i ekran

#### Automated

- [x] 3.1 Testy jednostkowe przechodzą, w tym `FeedFilter.test.ts`, `FilterChips.test.ts`, `PagerNav.test.ts` i `styleContract.test.ts`: `cd szczur-radar-web && npm test` — 42128ac6
- [x] 3.2 Typy i build przechodzą: `cd szczur-radar-web && npm run build` — 42128ac6
- [x] 3.3 Testy E2E przechodzą, w tym nowe przepływy porządku: `cd szczur-radar-web && npm run e2e` — 42128ac6
- [x] 3.4 Każdy nowy test E2E jest czerwony na swoim złamaniu: porządek spoza `sameFilter`, `fetchPosts` bez `order`, znacznik bez porządku, łagodny odczyt bez filtra wartości, stronicowanie ze słowami `'time'` przy `oldest` (`evidence/e2e-breaks.md`) — 42128ac6
- [x] 3.5 Testy wizualne i axe przechodzą bez osieroconych i brakujących wzorców: `cd szczur-radar-web && npm run visual:docker` — 42128ac6
- [x] 3.6 `design-check app` przechodzi: `node tools/design-check/design-check.mjs app` — 42128ac6
- [x] 3.7 Przy 320 px `/posts?q=orlen&order=oldest` z otwartym panelem nie przewija się w poziomie (test E2E w bloku 320 px `e2e/feed.spec.ts`) — 42128ac6

### Phase 4: Domknięcie i weryfikacja

#### Automated

- [x] 4.1 Backend przechodzi: `cd szczur-radar-api && ./mvnw -B verify` — 13df5ff4
- [x] 4.2 Testy jednostkowe, E2E i wizualne przechodzą: `cd szczur-radar-web && npm test && npm run e2e && npm run visual:docker` — 13df5ff4
- [x] 4.3 `roadmap.svg` jest aktualne: `python3 tools/render_roadmap_svg.py && git diff --exit-code docs/visuals/roadmap.svg` po commicie wygenerowanego pliku — 13df5ff4
- [x] 4.4 CI na PR jest zielone, w tym `web-e2e` (krok wizualny), `mutation` i `web-container-smoke`: `gh pr checks` — 13df5ff4
- [x] 4.5 W PR env porządek działa na prawdziwym API (kontrola agenta przez `playwright-cli`, `evidence/pr-env/README.md`) — f6357d70

#### Manual

- [ ] 4.6 Właściciel akceptuje wygląd pola „Kolejność” i znacznika porządku w galerii zrzutów obok prototypu `posts-filters` (jasny i ciemny, 375 i 1280 px)
- [ ] 4.7 Właściciel akceptuje edycję `ui-design.md` (pole „Kolejność”, znacznik bez liczenia w „Filtry: N”, „Wyczyść filtry” przywraca porządek, słowa stronicowania przy „od najstarszych”, wiersze S-54) oraz zapisy o odłożonych porządkach w PRD i roadmapie
