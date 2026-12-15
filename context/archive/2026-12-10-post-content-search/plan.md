# S-56: wyszukiwanie postów po słowach w tytule i treści — plan implementacji

## Overview

Lista postów dostaje wyszukiwanie po słowach w tytule i treści (FR-036, issue #188). To nowy parametr `search` obok filtra celu `q`, który się nie zmienia. Post pasuje, gdy zawiera każde wpisane słowo jako fragment tytułu albo treści, bez względu na wielkość liter i polskie znaki („zabka” znajduje „ŻABKA”). Słów może być najwyżej 10. Pod spodem jest kolumna wyliczana `posts.search_text` z indeksem GIN `pg_trgm`, a liczby obu zakresów i strona wychodzą z jednego przejścia po pasujących postach. W SPA nad listą stoi duże pole „Szukaj w postach” z przyciskiem „Szukaj” obok „Filtry”. Zastosowane wyszukiwanie ma znacznik „Szukaj: …”, nie liczy się w „Filtry: N”, a „Wyczyść filtry” je zdejmuje.

## Current State Analysis

- **Lista:** `PostRepository.findAssessedPage` (`szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:136-152`) wybiera w Javie jedną z dwóch par tekstów SQL:
  - bez warunku celu `FEED_PAGE` i `FEED_COUNTS` na indeksie `ix_posts_stage_published` (`:183-200`);
  - z warunkiem celu `TARGET_FEED_PAGE` i `TARGET_FEED_COUNT` na samym `post_targets` (`:219-240`).

  Zasada z `target-projection`: osobne teksty wybierane w Javie, nigdy jeden tekst z przełącznikiem. `q` dopasowuje tylko `post_targets.quote_lower`.
- **Teksty postów:** `posts.title` i `posts.body` to `TEXT NULL` bez indeksu (`V3__create_pipeline_and_posts.sql:90-91`). Wykop prawie nie ma tytułów (306 z 22 314 na produkcji). Żadna migracja V1–V17 nie tworzy rozszerzenia.
- **Produkcja (2026-12-10, `evidence/production-stats.md`):**
  - PostgreSQL 18.7, lokalizacja `en_US.utf8`;
  - `pg_trgm` 1.6 dostępne, rola `postgres` jest superuserem;
  - 25 007 postów, 7,0 mln znaków tytułów i treści;
  - jedno przejście `ILIKE` po tytule i treści trwa 117 ms.
- **Pomiar (`research.md`, `evidence/search-200k-one-pass-E-F.md`):** kolumna z tekstem bez wielkości liter i polskich znaków, GIN `pg_trgm` i zapytanie jednoprzebiegowe dają w sondzie (204 tys. postów, 1 CPU) 0–230 ms dla słów od 3 znaków. Słowa krótsze czytają wszystkie teksty: 417–451 ms. Dwa przejścia (osobno strona i liczby) kosztowały do 715 ms.
- **Filtr w SPA:**
  - `src/feedFilter.ts` trzyma filtr w adresie (`filterFromQuery`, `filterToQuery`, `compact`, `sameFilter`, `isFilterActive`);
  - `FILTER_KEYS` i `activeFilterKeys` liczą „Filtry: N” i rysują znaczniki;
  - `src/components/FeedFilter.vue` to formularz `role="search"` „Filtr postów” z przyciskiem „Filtry” i panelem: szkic, `submit` przy „Filtruj” i Enterze, `resetDraft` przy zmianie filtra;
  - `src/components/FilterChips.vue` rysuje znaczniki z nazwą (`NAMES`).
- **Projekt:** `context/foundation/ui-design.md:443,522,579,581` opisuje duże pole „Szukaj w postach” (`aria-label`, tekst zastępczy „Szukaj w tytule i treści”) obok „Filtry”, bez przycisku wyszukiwania. Wygląd dużego pola z ikoną jest tylko lokalnie w kitchen sinku (`src/views/KitchenSinkView.vue:1059-1062`, style `:1641-1675`).
- **Sonda:** `measurement/ReadCostProbe` generuje tylko Wykop, bez tytułów, z treścią 4–94 słów z 50-słowowego słownika. Nie nadaje się więc na bramkę wyszukiwania.

## Desired End State

- `GET /api/posts?search=<słowa>`:
  - zwraca posty, których tytuł lub treść zawiera każde słowo jako podciąg, bez wielkości liter i polskich znaków, razem z pozostałymi filtrami (AND);
  - `scopeCounts` są liczbami obu zakresów po tym samym filtrze; z samym wyszukiwaniem mogą się różnić, z warunkiem celu są równe;
  - ponad 10 słów, ponad 100 znaków albo znak NUL daje 400 `invalid_request`;
  - puste albo same białe znaki znaczą brak warunku.
- W SPA:
  - Enter w polu „Szukaj w postach” albo przycisk „Szukaj” stosuje słowa: adres dostaje `search=…`, nad listą staje znacznik „Szukaj: …”;
  - „Filtry: N” liczy tylko klucze z panelu;
  - „Usuń filtr: Szukaj: …” i „Wyczyść filtry” czyszczą pole i adres;
  - ponad 10 słów to błąd pod polem, a adres się nie zmienia.
- Sonda mierzy trasy wyszukiwania na realistycznych tekstach. Trasy ze słowem od 3 liter lub cyfr mieszczą się w 450 ms. Trasy z samymi krótkimi słowami są raportowane, bez bramki.
- `ui-design.md` i prototypy opisują przycisk „Szukaj” i zachowanie pola, zaakceptowane przez właściciela na zrzutach.

### Key Discoveries:

- `findAssessedPage` jest jedynym wejściem listy, a `PostController.list` buduje `PostFilter` (`PostController.java:112-133`). Nowy komponent `PostFilter` zmienia wszystkich wołających konstruktora (testy, `ReadCostProbe`).
- `FEED_PAGE` i `TARGET_FEED_PAGE` czytają `SELECT p.*` (`PostRepository.java:191-197`). Po dodaniu kolumny stara instancja może w oknie deployu raz dostać „cached plan must not change result type” (precedens: `deploy-plan.md`, sekcja `target-projection`).
- PG18 tworzy domyślnie kolumny wyliczane wirtualne. Indeks wymaga `STORED`, a funkcja w wyrażeniu musi być `IMMUTABLE` (`research.md`, sekcja 2).
- W planie ogólnym planista zawsze bierze indeks GIN dla `LIKE`, także dla wzorca bez trygramu: 2-znakowe słowo dawało 2,4 s. `LIKE ALL (...)` indeksu nie używa (`research.md`, sekcje 2 i A–D).
- `(SELECT f(:param))` w warunku `strpos` liczy się raz na zapytanie (InitPlan), a nie dla każdego wiersza w planie ogólnym. Ten kształt zmierzyła sonda.
- `restore-check.sh` odtwarza kopię w `C.UTF-8`, gdzie mapa polskich liter musi obejmować także wielkie (sprawdzone w `C`: sama mała mapa zawodzi).
- Katalog celów linkuje do `/posts?q=<klucz>`, więc `q` zostaje filtrem celu (`REPOSITORY_GUIDELINES.md`, S-57).

## What We're NOT Doing

- Bez zmiany filtra celu „Spółka lub temat”: dalej rozróżnia polskie znaki.
- Bez odmiany (stemmingu) i pełnotekstowego `tsvector`: „spółka” nie znajduje „spółki”, ale „spółk” znajduje.
- Bez frazy w cudzysłowie, OR i NOT.
- Bez wyszukiwania na żywo w trakcie pisania.
- Bez podświetlania znalezionych słów w wierszu i w panelu posta.
- Bez kolejności „według trafności”: lista zostaje chronologiczna.
- Bez `unaccent`: składanie znaków obejmuje polskie litery, nie inne znaki diakrytyczne ani tekst w NFD.
- Bez wyszukiwania w katalogu celów.
- Bez nowej zmiennej, usługi i zmiany IaC.

## Implementation Approach

1. **Backend.** Najpierw migracja i zapytania, przypięte testami IT i scenariuszem PR env.
2. **Sonda.** Mierzy prawdziwe teksty SQL z repozytorium na realistycznych danych, zanim powstanie UI. Gdyby trasa ze słowem od 3 znaków przekroczyła próg, kształt zapytania wraca do fazy 1.
3. **SPA.** Model filtra i atrapa bez zmian wyglądu, potem projekt i ekran.

Reguła składania znaków ma jedno miejsce w kodzie: funkcję SQL `search_fold` z migracji. Kolumna i parametry składa ta sama funkcja. Atrapa ma kopię wpisaną do `rules.json` i sprawdzaną z obu stron.

## Critical Implementation Details

- **Wybór tekstu SQL.** Indeksowy tekst dostaje tylko słowo zawierające ciąg co najmniej 3 liter lub cyfr (`Character.isLetterOrDigit`). Wybierane jest słowo z najdłuższym takim ciągiem. Bez takiego słowa („ai”, „s&p”, „c++”) zapytanie idzie tekstem bez indeksu: `pg_trgm` wyciąga trygramy tylko z ciągów alfanumerycznych, więc taki wzorzec zwróciłby z indeksu prawie wszystkie wiersze do ponownego sprawdzenia (pomiar: 26 293 kandydatów na 0 wyników).
- **Kolejność escapowania.** Wzorzec `LIKE` escapuje `!`, `%` i `_` w Javie (`PostFilter.LIKE_ESCAPE`), a dopiero baza składa go przez `search_fold`. `lower()` i mapa polskich liter nie tworzą tych znaków, więc ta kolejność jest bezpieczna. Słowa `strpos` nie mają metaznaków i nie są escapowane.
- **Funkcja `search_fold` ma się dać wstawić w zapytanie:** `LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE` z jednym `RETURN` na funkcjach `pg_catalog`. Tylko wtedy plan niestandardowy składa stałą przy planowaniu, a wyrażenie indeksu i kolumny jest tym samym wyrażeniem.
- **Fokus i panel przy „Szukaj”.** Gdy panel jest zamknięty, Enter w polu i „Szukaj” stosują słowa razem z filtrem już zastosowanym, a nie z szkicem panelu. Szkic po zamknięciu Escape może być nieaktualny, a błędna data w ukrytym polu zablokowałaby wyszukiwanie. Fokus zostaje na polu albo na przycisku „Szukaj”, a nie wraca na „Filtry”, jak przy „Filtruj”. Gdy panel jest otwarty, Enter w dowolnym polu to „Filtruj” dla całego szkicu razem ze słowami.

## Faza 1: Schemat i API

### Overview

Migracja dodaje kolumnę i indeks, a `GET /api/posts` dostaje parametr `search` z regułami i trzema nowymi tekstami SQL. Testy przypinają znaczenie wyszukiwania.

### Changes Required:

#### 1. Migracja V18

**File**: `szczur-radar-api/src/main/resources/db/migration/V18__post_search_text.sql`

**Intent**: Tekst postu do wyszukiwania jest liczony raz, przy zapisie, i ma indeks trygramowy.

**Contract**:
- `CREATE EXTENSION IF NOT EXISTS pg_trgm`;
- funkcja `search_fold(text)`, czyli `translate(lower(value), 'ąćęłńóśźżĄĆĘŁŃÓŚŹŻ', 'acelnoszzacelnoszz')` jako `LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE`;
- `posts.search_text text GENERATED ALWAYS AS (search_fold(coalesce(title, '') || ' ' || coalesce(body, ''))) STORED`;
- `CREATE INDEX ix_posts_search_trgm ON posts USING gin (search_text gin_trgm_ops)`.

Encja `Post` nie mapuje kolumny. `JpaSchemaIT` zostaje zielony, a `tools/db-backup/tables.sh` się nie zmienia, bo nie ma nowej tabeli. `search_text` trafia do `SET_ONCE` w `pipeline/state/PostColumnsIT` (`everyPostColumnIsClassified` jest czerwony na nieklasyfikowanej kolumnie `posts`), obok `title` i `body`.

#### 2. Słowa w filtrze

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFilter.java`

**Intent**: Filtr niesie wpisany tekst i podaje jego słowa w jednej regule.

**Contract**:
- nowy komponent `@Nullable String search`, przycinany zbiorem §10 jak `quote`; pusty daje `null`;
- `searchWords()`: `Whitespace.normalize`, potem podział po spacji, w kolejności wpisania;
- `MAX_SEARCH_WORDS = 10`;
- `isEmpty()` uwzględnia `search`, a `hasTargetCondition()` się nie zmienia;
- metoda wybierająca słowo do indeksu albo jego brak według reguły z „Critical Implementation Details”, z wzorcem `LIKE` „zawiera” escapowanym jak `quotePattern()`.

#### 3. Parametr trasy

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/PostController.java`

**Intent**: `search` ma te same reguły wejścia co `q` i własny limit słów.

**Contract**:
- `@RequestParam(required = false) @Size(max = PostFilter.MAX_QUERY_LENGTH) @Pattern(regexp = "[^\\x00]*") @Nullable String search`;
- ponad `MAX_SEARCH_WORDS` słów daje 400 `invalid_request` (wyjątek i handler jak `InvalidDaysException`);
- Javadoc trasy opisuje znaczenie: każde słowo jako podciąg tytułu lub treści, bez wielkości liter i polskich znaków, AND z pozostałymi warunkami.

#### 4. Zapytania wyszukiwania

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java`

**Intent**: Lista z wyszukiwaniem czyta teksty raz, a strona i obie liczby pochodzą z tego samego przejścia.

**Contract**:
- `findAssessedPage` z `filter.search() == null` działa jak dziś.
- Ze słowami wybiera w Javie jeden z trzech nowych tekstów:
  - `SEARCH_FEED_INDEXED`: bez warunku celu, ze słowem do indeksu: `p.search_text LIKE search_fold(CAST(:pattern AS text)) ESCAPE '!'` oraz warunki `strpos` wszystkich słów;
  - `SEARCH_FEED_SCANNED`: bez warunku celu i bez słowa do indeksu: same warunki `strpos`;
  - `SEARCH_TARGET_FEED`: z warunkiem celu: `MATCHING_TARGETS` oraz `t.post_id IN (SELECT p.id FROM posts p WHERE <warunki strpos>)`; obie liczby równe, jak dziś.
- Warunki słów to 10 stałych miejsc `(CAST(:wN AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:wN AS text)))) > 0)`, N = 1…10. Puste miejsce wiąże `''`: rozstrzyga je porównanie parametru, bez wywołania `strpos`, więc nie rozpakowuje tekstu postu (sonda z researchu miała 5 miejsc bez tej osłony).
- Każdy tekst zwraca wiersze `(investment, all, id)`. Posty strony są czytane po kluczu (`findAllById`, który kolejności nie zachowuje) i układane w Javie w kolejności listy id zwróconej przez zapytanie (`published_at DESC, id DESC`), nigdy po samym id; nowa ścieżka nie robi `SELECT p.*`. Kształt jednoprzebiegowy:

  ```sql
  WITH matching AS MATERIALIZED (
    SELECT p.id, p.published_at, p.investment <WITH_FACTS><FEED_PUBLISHED> AND <słowa>),
  counts AS (SELECT count(*) FILTER (WHERE investment) AS investment, count(*) AS all_posts FROM matching),
  page AS (SELECT id, published_at FROM matching WHERE investment OR NOT CAST(:investmentOnly AS boolean)
            ORDER BY published_at DESC, id DESC LIMIT :size OFFSET :offset)
  SELECT c.investment, c.all_posts, page.id FROM counts c LEFT JOIN page ON true
   ORDER BY page.published_at DESC, page.id DESC
  ```

  Strona poza zakresem daje jeden wiersz z `id` `null` i liczbami.

#### 5. Testy API i reguły

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/posts/api/PostsApiIT.java`, `.../posts/PostRepositoryIT.java`, `.../posts/PostFilterTest.java` (nowy albo istniejący), `.../contract/SpaRulesTest.java`, `.../pipeline/state/PostColumnsIT.java`, `szczur-radar-web/src/contract/rules.json`, `szczur-radar-api/pom.xml` (profil `mutation`)

**Intent**: Znaczenie wyszukiwania i wybór tekstu SQL są przypięte, a limity i mapa znaków zapisane w rejestrze reguł.

**Contract**:
- `PostsApiIT`:
  - „zabka” znajduje „ŻABKA” i „Żabka”; „lodz” znajduje „Łódź”; „ŁÓDŹ” znajduje „lodz”;
  - „orlen” znajduje „Orlenu”;
  - dwa słowa: jedno w tytule, drugie w treści, pasuje; brak jednego słowa, nie pasuje; kolejność słów bez znaczenia;
  - twarda spacja i nowa linia między słowami w zapytaniu i w treści nie przeszkadzają;
  - `50%` i `a_b` dopasowują tylko siebie;
  - słowo 2-znakowe i `s&p` znajdują posty (ścieżka bez indeksu);
  - z `q`, z rodzajem i kierunkiem oraz z `from`/`to` działa jak AND;
  - przypięty test S-52 (`PostsApiIT.java:712-716`) pokazuje różne liczby zakresów przy samym wyszukiwaniu;
  - 400 dla 11 słów, 101 znaków i NUL; 10 słów to wynik poprawny; puste `search=` znaczy brak warunku;
  - strona poza zakresem daje pustą stronę z liczbami.
- `PostRepositoryIT`: każdy z trzech tekstów zwraca stronę (w kolejności `published_at DESC, id DESC`, także przy równym `published_at`) i liczby zgodne z liczeniem w Javie na tych samych postach. Test zapytania `SELECT search_fold(<rules.json searchFold.from>)` daje `searchFold.to`.
- Test jednostkowy `PostFilter`: podział słów zbiorem §10, wybór słowa do indeksu („ab orlen” daje „orlen”, „s&p ai” nie daje żadnego, „c++ kghm” daje „kghm”), escapowanie wzorca.
- `rules.json`:
  - `limits.feedSearchMaxWords: 10`;
  - `searchFold: { "from": "ąćęłńóśźżĄĆĘŁŃÓŚŹŻ", "to": "acelnoszzacelnoszz" }`;
  - `SpaRulesTest`: `searchFold` w dokładnym zbiorze kluczy najwyższego poziomu (`:134`), a `feedSearchMaxWords` → `PostFilter.MAX_SEARCH_WORDS` w mapie `LIMITS` (`:77-85`).
- Profil `mutation` w `szczur-radar-api/pom.xml` obejmuje `posts/PostFilter` (podział słów, wybór słowa do indeksu, escapowanie), jak `posts/TargetTally` w S-57; jego ocalałe mutanty zabijają testy zachowania z `PostFilterTest`.

#### 6. Scenariusz PR env

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/scenario/PrEnvScenariosIT.java`

**Intent**: Krok „wyszukiwanie na postach prawdziwego przebiegu” odgrywa CI na podróbkach.

**Contract**:
- Po przebiegu scenariusza (tam, gdzie czyta listę) wyszukiwanie słowa z polską literą z postu dnia fikstury, wpisanego bez polskich znaków, zwraca ten post.
- Wyszukiwanie słowa, którego nie ma w żadnej fiksturze, zwraca pustą stronę i liczby 0.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi w całości, w tym `PostsApiIT`, `PostRepositoryIT`, `PrEnvScenariosIT`, `JpaSchemaIT`, `ContractRoutesIT` i `SpaRulesTest`: `cd szczur-radar-api && ./mvnw -B verify`
- Testy mutacyjne rdzenia, z `posts/PostFilter` w profilu `mutation`, przechodzą bez nowych wpisów w `AcceptedMutants`: `cd szczur-radar-api && ./mvnw -B -Pmutation test`
- Kopia zapasowa z migracją V18 tworzy się i odtwarza: `tools/db-backup/test.sh`
- Testy składania znaków i wyboru słowa do indeksu są czerwone na swoich złamaniach: mapa bez wielkich liter i wybór słowa po samej długości (`evidence/breaks.md`)

---

## Faza 2: Sonda kosztu

### Overview

`ReadCostProbe` generuje teksty w kształcie produkcji i mierzy trasy wyszukiwania na prawdziwych tekstach SQL z repozytorium. Trasy ze słowem do indeksu mają bramkę 450 ms.

### Changes Required:

#### 1. Realistyczne teksty

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java`, `szczur-radar-api/src/test/resources/measurement/search-corpus/` (nowy)

**Intent**: Dane sondy mają długości i słowa tekstów z produkcji, więc koszt skanu jest wiarygodny.

**Contract**:
- Korpus to prawdziwe, zanonimizowane teksty już w repozytorium:
  - Wykop z `fixtures/assessor/gold/posts.json` (czytany na miejscu);
  - Reddit (tytuły i treści) skopiowany do `search-corpus/` z `context/archive/2026-10-30-reddit-quality-and-cost/sample/posts.json`.
- 11 % postów z Reddita, każdy z tytułem; średnia treść Wykopu ok. 133 znaki (`evidence/production-stats.md`). Sposób jak w `evidence/probe/SearchPart.java.txt`: ciągi 4–14 kolejnych słów korpusu do długości wylosowanej z próbek.
- Ok. 0,5 % postów dostaje „Żabka”, „ŻABKA” albo „żabka” jako rzadkie słowo z polską literą.
- Kształt okna katalogu nadal mieści się w sprawdzanych przedziałach.

#### 2. Trasy wyszukiwania i bramka

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java`, `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/README.md`

**Intent**: Sonda mierzy to, co wyśle aplikacja, a bramka wyłącza świadomie tylko wyszukiwania z samymi krótkimi słowami (decyzja właściciela, 2026-12-10).

**Contract**:
- Nowe trasy listy wiążą wartości, które wiąże `findAssessedPage`:
  - rzadkie słowo `zabka`, bez trafień, częste (`jest`), średnie (`market`), `usd`, dwa słowa, pięć słów, dziesięć słów;
  - rzadkie słowo i tydzień dat, częste słowo na stronie 40;
  - słowo z rzadkim celem `q`, słowo z rodzajem i kierunkiem;
  - `s&p` oraz 2-znakowe `ai` i `na` (ścieżka bez indeksu).
- Trasa wie, czy jest ścieżką bez indeksu. `-Dcost.threshold` ocenia wszystkie trasy poza nimi, a raport oznacza je „bez bramki”.
- Stare trasy zostają z kolumną „Przed”; nowe mają tam „—”. Asercja nazw sprawdza, że stare trasy są wśród zmierzonych.
- README sondy opisuje teksty, nowe trasy i wyłączenie z bramki.

#### 3. Raport

**File**: `context/changes/post-content-search/evidence/read-cost-search.md` (nowy)

**Intent**: Zmierzony stan po zmianie jest dowodem dla deploy-plan i przeglądu.

**Contract**: raport sondy z `-Dcost.out` na commicie fazy. Raport zestawia trasy bez bramki (`ai`, `na`, `s&p`) z liczbami z researchu (417–451 ms przy 5 miejscach na słowa), na których oparto ich wyłączenie z bramki.

### Success Criteria:

#### Automated Verification:

- Sonda przechodzi z bramką i zapisuje raport: `cd szczur-radar-api && ./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450 -Dcost.out=../context/changes/post-content-search/evidence/read-cost-search.md` (Docker; na tej maszynie OrbStack, `DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock`)
- Raport ma każdą trasę wyszukiwania z punktu 2, a trasy `ai`, `na` i `s&p` są oznaczone „bez bramki”: `grep` w `evidence/read-cost-search.md`
- Testy jednostkowe nadal przechodzą bez Dockera i bez profilu: `cd szczur-radar-api && ./mvnw -B test`

---

## Faza 3: Model filtra w SPA i atrapa

### Overview

SPA zna parametr `search` w typie, żądaniu i adresie. Atrapa szuka jak API, a jej strażnik to przypina. Wygląd się jeszcze nie zmienia.

### Changes Required:

#### 1. Typ i żądanie

**File**: `szczur-radar-web/src/api/posts.ts`

**Intent**: Filtr listy niesie słowa do API.

**Contract**: `PostFilter.search?: string` (to typ żądania, nie odpowiedzi); `fetchPosts` ustawia `search` tylko z wartością. Kontrakt odpowiedzi się nie zmienia.

#### 2. Wyszukiwanie w adresie i w regule filtra

**File**: `szczur-radar-web/src/feedFilter.ts`

**Intent**: Wyszukiwanie jest kluczem filtra (znacznik, czyszczenie, przeładowanie listy), ale nie liczy się w „Filtry: N”.

**Contract**:
- klucz adresu `search`; `filterFromQuery` czyta go przez `normalizeQuery` i odrzuca tekst z ponad `MAX_SEARCH_WORDS` słowami (API dałoby 400);
- `compact`, `isFilterActive` i `sameFilter` uwzględniają `search`;
- `FILTER_KEYS = ['search', 'q', 'kind', 'direction', 'date']`; `withoutFilterKey` zdejmuje `search`;
- nowa funkcja `panelFilterKeys(filter)`: aktywne klucze bez `search`, z których powstaje „Filtry: N”;
- `searchWords(text)` to `normalizeWhitespace(text).split(' ')` z istniejącego `src/whitespace.ts` (odpowiednik `Whitespace.normalize` API), pusty tekst daje `[]`; bez własnej kopii reguły; `MAX_SEARCH_WORDS = 10`;
- `rules.test.ts` porównuje oba z `rules.json`.

#### 3. Atrapa i jej strażnik

**File**: `szczur-radar-web/dev/mock-api.js`, `szczur-radar-web/src/contract/mockApi.test.ts`

**Intent**: Atrapa szuka tak jak API, więc E2E i zrzuty pokazują prawdziwe zachowanie.

**Contract**:
- `/api/posts` z `search`: każde słowo podciągiem `fold(title + ' ' + body)`, gdzie `fold` to `toLowerCase` i mapa `searchFold` przepisana z `rules.json`;
- 400 dla ponad 10 słów, 101 znaków i NUL; pusty `search` to brak warunku;
- przynajmniej jeden post atrapy ma słowo z polską literą, które da się znaleźć bez niej;
- strażnik:
  - mapa atrapy równa się `rules.json`;
  - tabela przypadków (`search=zabka`, dwa słowa, `search` z `q`, 11 słów: 400, 10 słów: 200);
  - liczby obu zakresów po wyszukiwaniu;
  - nagłówek atrapy opisuje parametr.

#### 4. Testy jednostkowe modelu

**File**: `szczur-radar-web/src/feedFilter.test.ts`, `szczur-radar-web/src/api/posts.test.ts` (jeśli jest)

**Intent**: Reguły adresu i liczenia są przypięte.

**Contract**:
- `?search=` z NUL, twardą spacją na końcach i 11 słowami;
- `panelFilterKeys` bez `search`;
- `withoutFilterKey(…, 'search')`;
- `sameFilter` różni się samym `search`;
- `fetchPosts` wysyła `search`.

### Success Criteria:

#### Automated Verification:

- Testy jednostkowe SPA przechodzą, w tym `mockApi.test.ts`, `rules.test.ts`, `feedFilter.test.ts`, `shapes.test.ts` i `responseTypes.test.ts`: `cd szczur-radar-web && npm test`
- Typy i build przechodzą: `cd szczur-radar-web && npm run build`
- Istniejące E2E przechodzą bez zmian: `cd szczur-radar-web && npm run e2e`

---

## Faza 4: Pole, znacznik i ekran

### Overview

Projekt dostaje przycisk „Szukaj” (odstępstwo od prototypu, decyzja właściciela z 2026-12-10). Lista dostaje duże pole z przyciskiem, błąd przy zbyt wielu słowach i znacznik. Testy E2E i wzorce F-06 to przypinają.

### Changes Required:

#### 1. Projekt

**File**: `context/foundation/ui-design.md`, `context/foundation/ui-design/prototypes/components.html`, `context/foundation/ui-design/prototypes/screens/*.html` (każdy ekran z paskiem filtra listy: co najmniej `posts`, `posts-all`, `posts-filters`, `state-empty`, `state-error`, `state-loading`), `context/foundation/ui-design/screens/`

**Intent**: Zmiana wyglądu jest najpierw zmianą projektu, a dopiero potem pikseli.

**Contract**:
- Sekcja „Filtry” (`ui-design.md:443`):
  - pole „Szukaj w postach”, obok przycisk „Szukaj”, potem „Filtry”;
  - Enter albo „Szukaj” stosuje słowa;
  - znaczenie słów: wszystkie, fragmenty wyrazów, bez wielkości liter i polskich znaków, najwyżej 10;
  - błąd „Wpisz najwyżej 10 słów.” pod polem; znacznik „Szukaj: …”, który nie liczy się w „Filtry: N”; „Wyczyść filtry” czyści też pole;
  - poniżej 900 px pole zajmuje cały wiersz, a przyciski stoją pod nim.
- Teksty interfejsu (`:522`): przycisk „Szukaj”, błąd i znacznik.
- Kontrakt E2E (`:579`, `:581`) i tabela S-56 (`:731`): przepływy z punktu 5.
- Prototypy dostają przycisk. Zrzuty i kontrole projektu powstają ponownie (`design-check pages`, `shots`, `doc`).

#### 2. Komponent dużego pola

**File**: `szczur-radar-web/src/components/SearchField.vue` (nowy), `szczur-radar-web/src/style.css`, `szczur-radar-web/src/views/KitchenSinkView.vue`

**Intent**: Duże pole wyszukiwania jest wspólnym komponentem zamiast lokalnego stylu kitchen sinka.

**Contract**:
- `SearchField`:
  - `v-model`, `label` (jako `aria-label`), `placeholder`, `maxlength`, opcjonalny `error`;
  - `input type="search"`, wysokość `--control-height-lg`, `--font-size-lg`, ikona `search` na początku;
  - błąd ze znakiem i zdaniem pod polem, połączony `aria-describedby` i `aria-invalid`, ogłaszany przez region `aria-live="polite"`, jak w `FormField`;
  - `focus()` w `defineExpose`.
- Bez literałów kolorów i rozmiarów (plik na liście `CLEANED` w `styleContract.test.ts`).
- Kitchen sink, sekcja „Pola”: lokalna próbka zastąpiona komponentem, z wariantami pusty, z tekstem i z błędem.

#### 3. Formularz filtra

**File**: `szczur-radar-web/src/components/FeedFilter.vue`

**Intent**: Pole i „Szukaj” są częścią formularza „Filtr postów”, a ich zachowanie wynika z „Critical Implementation Details”.

**Contract**:
- Układ: `SearchField` „Szukaj w postach” (tekst zastępczy „Szukaj w tytule i treści”, `maxlength` 100), `AppButton` „Szukaj” (`size="lg"`, `type="submit"`), potem „Filtry”.
- Szkic `search` idzie za zastosowanym filtrem jak inne pola (`resetDraft`).
- Wysłanie formularza:
  - przy zamkniętym panelu stosuje zastosowany filtr ze słowami z pola, a przy otwartym cały szkic;
  - ponad 10 słów daje błąd pod polem, fokus na polu, nic się nie stosuje; błąd znika przy zmianie pola;
  - fokus po zastosowaniu słów przy zamkniętym panelu zostaje na polu albo na „Szukaj”.
- „Filtry: N” z `panelFilterKeys`.

#### 4. Znacznik i ekran

**File**: `szczur-radar-web/src/components/FilterChips.vue`, `szczur-radar-web/src/views/FeedView.vue`

**Intent**: Zastosowane słowa widać jako pierwszy znacznik, a lista reaguje jak na każdy filtr.

**Contract**:
- `NAMES.search = 'Szukaj'`: znacznik „Szukaj: zabka”, nazwa przycisku „Usuń filtr: Szukaj: zabka”.
- `FeedView` nie zmienia logiki: `filterToQuery` niesie `search` do każdego adresu listy (pager, wiersz, panel posta, krok przez granicę strony), a `noMatch` obejmuje samo wyszukiwanie.
- Po zdjęciu znacznika wyszukiwania fokus przechodzi jak dziś przy innych znacznikach.

#### 5. Testy E2E

**File**: `szczur-radar-web/e2e/feed.spec.ts`, `context/changes/post-content-search/evidence/e2e-breaks.md` (nowy)

**Intent**: Przepływy z kontraktu są pokryte w przeglądarce, a każdy nowy test jest czerwony na udokumentowanym złamaniu.

**Contract**:
- „słowa wpisane bez polskich znaków znajdują post, trafiają do adresu i stoją jako znacznik”: wpisane `zabka` i Enter; adres ma `search=zabka`; wiersze mają post ze słowem z polską literą; znacznik „Usuń filtr: Szukaj: zabka”; przycisk pokazuje „Filtry”, bez liczby.
- „przycisk „Szukaj” łączy słowa z filtrem celu”: `/posts?q=orlen`, słowo i „Szukaj”; adres ma oba klucze; „Filtry: 1”; liczby przełącznika zawężone.
- „ponad 10 słów pokazuje błąd pod polem i nie zmienia adresu”.
- „„Wyczyść filtry” czyści pole i adres”, a zdjęcie znacznika wyszukiwania zostawia resztę filtra.
- W bloku 320 px: pole w całym wierszu, przyciski pod nim, `scrollWidth <= 320`.
- `evidence/e2e-breaks.md` zapisuje złamanie każdego testu, np. `search` pominięte w `fetchPosts`, `sameFilter` bez `search`, licznik z `activeFilterKeys`.

#### 6. Wzorce F-06

**File**: `szczur-radar-web/visual/targets.ts`, `szczur-radar-web/visual/__screenshots__/**`

**Intent**: Wygląd pola, przycisku i znacznika jest przypięty.

**Contract**:
- `view-posts-filters` dostaje `search` w adresie (np. `/posts?search=zabka&q=orlen&from=2026-10-11&to=2026-10-12`) i gotowość na tekst pola.
- Nowy stan `STATES`: fokus na „Szukaj”.
- Zmieniają się wzorce widoku `posts` (pole jest nowe w każdym projekcie), `view-posts-filters`, sekcje kitchen sinka „Pola” i „Filtry”. Powstają przez `npm run visual:update`, a opis PR wymienia te grupy.

### Success Criteria:

#### Automated Verification:

- Testy jednostkowe przechodzą, w tym `FeedFilter.test.ts`, `FilterChips.test.ts`, `SearchField.test.ts` i `styleContract.test.ts`: `cd szczur-radar-web && npm test`
- Typy i build przechodzą: `cd szczur-radar-web && npm run build`
- Testy E2E przechodzą, w tym nowe przepływy wyszukiwania: `cd szczur-radar-web && npm run e2e`
- Każdy nowy test E2E jest czerwony na swoim złamaniu (`evidence/e2e-breaks.md`)
- Testy wizualne i axe przechodzą bez osieroconych i brakujących wzorców: `cd szczur-radar-web && npm run visual:docker`
- Kontrole projektu przechodzą: `node tools/design-check/design-check.mjs app && node tools/design-check/design-check.mjs pages && node tools/design-check/design-check.mjs doc --stage 4`

---

## Faza 5: Domknięcie i weryfikacja

### Overview

Dokumentacja opisuje wyszukiwanie, agent sprawdza PR env, a właściciel ocenia zrzuty i zmianę projektu.

### Changes Required:

#### 1. Dokumentacja

**File**: `REPOSITORY_GUIDELINES.md`, `context/deployment/deploy-plan.md`

**Intent**: Następne wycinki (S-54, S-58, S-59) znajdą wyszukiwanie i jego koszt zamiast budować je od nowa. Operator ma runbook migracji.

**Contract**:
- **`REPOSITORY_GUIDELINES.md`:**
  - `posts`: parametr `search`, `posts.search_text` z `search_fold` i `ix_posts_search_trgm` (`V18`), trzy teksty jednoprzebiegowe, reguła słowa do indeksu, limit 10 słów;
  - `/posts` (SPA): klucz `search`, znacznik bez licznika, „Wyczyść filtry”;
  - lista komponentów: `SearchField`;
  - `FeedFilter`: pole i „Szukaj”;
  - `ReadCostProbe`: teksty i trasy bez bramki.
- **`deploy-plan.md`**, nowa sekcja „S-56: wyszukiwanie w treści (post-content-search)”:
  - linia „**Status:** delivered by PR #N; production verification and closure in issue #188.”;
  - okno deployu: V18 w jednej transakcji, przepisanie `posts` pod `ACCESS EXCLUSIVE` i budowa indeksu, rząd kilku sekund oczekiwania odczytów przy 25 tys.; jeden możliwy błąd „cached plan must not change result type” starej instancji; nieudana migracja zatrzymuje deploy;
  - rozmiar: indeks ok. 16 MB dziś, ok. 118 MB przy 200 tys.;
  - trasy bez bramki z ich zmierzonymi czasami z `evidence/read-cost-search.md`;
  - kontrola po merge'u (tylko do odczytu, kroki produkcji poza Progress): `\dx pg_trgm`, `EXPLAIN (ANALYZE, BUFFERS)` zapytania `SEARCH_FEED_INDEXED` z rzadkim słowem pokazuje `Bitmap Index Scan on ix_posts_search_trgm`, czas trasy; w aplikacji (agent przez `playwright-cli`) słowo bez polskich znaków znajduje post.

#### 2. Kontrola w PR env i galeria

**File**: `context/changes/post-content-search/evidence/pr-env/README.md` (nowy), opis PR, galeria jako Artifact (poza repozytorium)

**Intent**: Wyszukiwanie działa na prawdziwym API, a właściciel ocenia wygląd obok prototypu.

**Contract**:
- Galeria zestawia `posts` i `view-posts-filters` (jasny i ciemny, 375 i 1280 px) z prototypami oraz zrzuty `playwright-cli` stanów spoza wzorców: błąd przy 11 słowach, pusta lista po słowie bez trafień, fokus na „Szukaj”.
- Opis PR wymienia zmienione grupy wzorców i edycję `ui-design.md` do akceptacji, z `Refs #188`.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi: `cd szczur-radar-api && ./mvnw -B verify`
- Testy jednostkowe, E2E i wizualne przechodzą: `cd szczur-radar-web && npm test && npm run e2e && npm run visual:docker`
- CI na PR jest zielone, w tym `db-backup-test`, `web-e2e` (krok wizualny), `mutation` i `api-container-smoke`: `gh pr checks`
- W PR env wyszukiwanie działa na prawdziwym API. Po wdrożeniu sprawdzanego commita agent wykonuje kontrolę w Chromium przez `playwright-cli`:
  1. Zakłada w PR env jednorazowe konto `--role admin`, aktywuje je i uzyskuje ciasteczko sesji według procedury z `lessons.md` („W PR env agent sam zakłada jednorazowe konto admina…”). Link, token, hasło i ciasteczko są tylko w zmiennych powłoki i w pliku w scratchpadzie, usuniętym po kontroli.
  2. Gdy `GET /api/posts?scope=all` daje `scopeCounts.all = 0`, uruchamia przebieg `POST /api/admin/pipeline-runs` (oba źródła, dni D-2…D-1) i czeka na jego koniec.
  3. Wybiera słowo z polską literą z treści jednego z postów i wpisuje je bez polskich znaków. Post jest na liście, adres ma `search`, a znacznik ma słowo. Dwa słowa z tego samego posta zawężają listę do co najwyżej tylu postów co jedno.
  4. 11 słów daje błąd pod polem bez zmiany adresu; „Wyczyść filtry” przywraca liczby bez filtra.
  5. Przy 375 px `scrollWidth <= 375`.

  Wyniki (bez sekretów i bez treści postów poza wybranym słowem) trafiają do `evidence/pr-env/README.md`.

#### Manual Verification:

- Właściciel akceptuje wygląd pola „Szukaj w postach”, przycisku „Szukaj”, znacznika i błędu w galerii zrzutów obok prototypu (jasny i ciemny, 375 i 1280 px)
- Właściciel akceptuje edycję `ui-design.md` i prototypów (przycisk „Szukaj”, znaczenie słów, błąd, znacznik bez licznika, wiersze S-56)

---

## Testing Strategy

### Unit Tests:

- **API:** `PostFilter` (słowa, limit, wybór słowa do indeksu, escapowanie).
- **SPA:** `feedFilter.ts` (adres, `panelFilterKeys`, `sameFilter`), `FeedFilter` (zamknięty i otwarty panel, fokus, błąd), `FilterChips` (znacznik), `SearchField` (nazwa, błąd), `rules.test.ts`, strażnik atrapy.

### Integration Tests:

- `PostsApiIT`: znaczenie wyszukiwania na trasie HTTP, 400, połączenie z filtrami i zakresem.
- `PostRepositoryIT`: trzy teksty SQL i `search_fold` wobec `rules.json`.
- `PrEnvScenariosIT`: słowo bez polskich znaków na postach prawdziwego przebiegu.
- `tools/db-backup/test.sh`: kopia i odtworzenie z rozszerzeniem i indeksem.

### Manual Testing Steps:

1. Galeria: pole, „Szukaj”, znacznik, błąd, 375 i 1280 px, oba motywy.
2. Akceptacja edycji `ui-design.md` i prototypów.

## Performance Considerations

- Bramka sondy: 450 ms lokalnie (miara 1 s na produkcji podzielona przez 2,21). Trasy wyszukiwania z samymi słowami bez ciągu 3 liter lub cyfr są bez bramki: w pomiarze 417–451 ms przy 204 tys., czyli ok. 0,6–1,0 s na produkcji za ok. rok (decyzja właściciela).
- Zapis: indeks GIN spowalnia aktualizację wierszy `posts` (w sondzie 480 postów: ok. 210 zamiast 30 ms), co w nocnym przebiegu jest pomijalne.
- Miejsce: kolumna ok. +7 MB, indeks ok. 16 MB dziś; przy 200 tys. kolumna i indeks ok. 170 MB.

## Migration Notes

- V18 w predeployowym `migrate`, w jednej transakcji, przy działającej starej instancji. `ADD COLUMN … STORED` przepisuje `posts` pod `ACCESS EXCLUSIVE` do commita, więc odczyty czekają kilka sekund przy 25 tys. postów.
- Stara instancja nie czyta nowej kolumny. Jej przygotowane `SELECT p.*` może raz dać błąd zmiany typu wyniku, a następne żądanie przygotuje polecenie od nowa.
- Fix-forward: nieudana migracja zatrzymuje deploy, a stary kod działa dalej na V17.

## References

- Research: `context/changes/post-content-search/research.md` i `evidence/`
- Wzorzec planu filtra: `context/archive/2026-12-07-publication-date-filter/plan.md`
- Teksty i pułapki zapytań listy: `context/archive/2026-12-09-target-projection/plan.md`
- Projekt: `context/foundation/ui-design.md:443,522,579,581,731`
- PRD: FR-036, FR-011a, FR-007, NFR czasu odpowiedzi (doprecyzowanie 2026-12-09)

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: Schemat i API

#### Automated

- [x] 1.1 Backend przechodzi w całości, w tym `PostsApiIT`, `PostRepositoryIT`, `PrEnvScenariosIT`, `JpaSchemaIT`, `ContractRoutesIT` i `SpaRulesTest`: `cd szczur-radar-api && ./mvnw -B verify` — 297678e4
- [x] 1.2 Testy mutacyjne rdzenia, z `posts/PostFilter` w profilu `mutation`, przechodzą bez nowych wpisów w `AcceptedMutants`: `cd szczur-radar-api && ./mvnw -B -Pmutation test` — 297678e4
- [x] 1.3 Kopia zapasowa z migracją V18 tworzy się i odtwarza: `tools/db-backup/test.sh` — 297678e4
- [x] 1.4 Testy składania znaków i wyboru słowa do indeksu są czerwone na swoich złamaniach: mapa bez wielkich liter i wybór słowa po samej długości (`evidence/breaks.md`) — 297678e4

### Phase 2: Sonda kosztu

#### Automated

- [x] 2.1 Sonda przechodzi z bramką i zapisuje raport: `cd szczur-radar-api && ./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450 -Dcost.out=../context/changes/post-content-search/evidence/read-cost-search.md` — 4edd7a53
- [x] 2.2 Raport ma każdą trasę wyszukiwania z punktu 2, a trasy `ai`, `na` i `s&p` są oznaczone „bez bramki”: `grep` w `evidence/read-cost-search.md` — 4edd7a53
- [x] 2.3 Testy jednostkowe nadal przechodzą bez Dockera i bez profilu: `cd szczur-radar-api && ./mvnw -B test` — 4edd7a53

### Phase 3: Model filtra w SPA i atrapa

#### Automated

- [x] 3.1 Testy jednostkowe SPA przechodzą, w tym `mockApi.test.ts`, `rules.test.ts`, `feedFilter.test.ts`, `shapes.test.ts` i `responseTypes.test.ts`: `cd szczur-radar-web && npm test` — 40eea687
- [x] 3.2 Typy i build przechodzą: `cd szczur-radar-web && npm run build` — 40eea687
- [x] 3.3 Istniejące E2E przechodzą bez zmian: `cd szczur-radar-web && npm run e2e` — 40eea687

### Phase 4: Pole, znacznik i ekran

#### Automated

- [x] 4.1 Testy jednostkowe przechodzą, w tym `FeedFilter.test.ts`, `FilterChips.test.ts`, `SearchField.test.ts` i `styleContract.test.ts`: `cd szczur-radar-web && npm test` — 95aafda2
- [x] 4.2 Typy i build przechodzą: `cd szczur-radar-web && npm run build` — 95aafda2
- [x] 4.3 Testy E2E przechodzą, w tym nowe przepływy wyszukiwania: `cd szczur-radar-web && npm run e2e` — 95aafda2
- [x] 4.4 Każdy nowy test E2E jest czerwony na swoim złamaniu (`evidence/e2e-breaks.md`) — 95aafda2
- [x] 4.5 Testy wizualne i axe przechodzą bez osieroconych i brakujących wzorców: `cd szczur-radar-web && npm run visual:docker` — 95aafda2
- [x] 4.6 Kontrole projektu przechodzą: `node tools/design-check/design-check.mjs app && node tools/design-check/design-check.mjs pages && node tools/design-check/design-check.mjs doc --stage 4` — 95aafda2

### Phase 5: Domknięcie i weryfikacja

#### Automated

- [x] 5.1 Backend przechodzi: `cd szczur-radar-api && ./mvnw -B verify` — 3e3251f4
- [x] 5.2 Testy jednostkowe, E2E i wizualne przechodzą: `cd szczur-radar-web && npm test && npm run e2e && npm run visual:docker` — 3e3251f4
- [x] 5.3 CI na PR jest zielone, w tym `db-backup-test`, `web-e2e` (krok wizualny), `mutation` i `api-container-smoke`: `gh pr checks` — 3e3251f4
- [x] 5.4 W PR env wyszukiwanie działa na prawdziwym API (kontrola agenta przez `playwright-cli`, `evidence/pr-env/README.md`) — 3e3251f4

#### Manual

- [x] 5.5 Właściciel akceptuje wygląd pola „Szukaj w postach”, przycisku „Szukaj”, znacznika i błędu w galerii zrzutów obok prototypu — zaakceptowane 2026-12-12
- [x] 5.6 Właściciel akceptuje edycję `ui-design.md` i prototypów (przycisk „Szukaj”, znaczenie słów, błąd, znacznik bez licznika, wiersze S-56) — zaakceptowane 2026-12-12
