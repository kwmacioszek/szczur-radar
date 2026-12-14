---
date: 2026-12-12T21:40:55Z
researcher: Claude (Opus 5.5) z podagentami (Sonnet 5.5 — analiza zapytań API; Haiku 5.5 — lokalizowanie SPA i wcześniejszych decyzji)
git_commit: be9ac5ec
branch: feature/post-list-sorting
repository: szczur-radar
topic: "S-54 post-list-sorting: jakie porządki listy postów da się dać po target-projection i S-56 bez łamania miary PRD"
tags: [research, posts, feed, sorting, PostRepository, ReadCostProbe, feedFilter, FeedFilter, panelSteps, rules.json]
status: complete
last_updated: 2026-12-12
last_updated_by: Claude (Opus 5.5)
---

# Research: porządki listy postów (S-54, FR-008, FR-011b)

**Date**: 2026-12-12T21:40:55Z
**Researcher**: Claude (Opus 5.5) z podagentami
**Git Commit**: be9ac5ec (`origin/main` po S-58)
**Branch**: feature/post-list-sorting
**Repository**: szczur-radar

## Research Question

S-54 M-5 (issue #186), nice-to-have. Jakie porządki listy postów da się dać po target-projection i S-56 bez łamania miary PRD (ok. 1 s czasu serwera na trasę przy ok. 200 tys. postów; bramka `ReadCostProbe` 450 ms)? Zbadać: (1) obecne zapytania listy i ich stałą kolejność oraz indeksy; (2) kandydatów — data rosnąco/malejąco, źródło, liczba celów lub tez — i co każdy wymaga (kolumna faktów, indeks, inny plan); (3) stronicowanie i stabilność kolejności, sąsiednie posty panelu z S-53; (4) pole „Kolejność” w `FeedFilter`, klucz w adresie i w `feedFilter.ts`, enum w `rules.json`. Wynik: lista porządków z kosztem i rekomendacja do decyzji właściciela.

## Summary

- **Dziś jest jeden porządek.** Każda ścieżka `GET /api/posts` sortuje `published_at DESC, id DESC` i stronicuje `LIMIT :size OFFSET :offset`. Dotyczy to listy bez warunku na cel, listy z warunkiem na cel i trzech tekstów wyszukiwania. Porządek stron jest zapisany w 5 liniach `PostRepository.java`: :198, :207, :246, :348 i :350. Trzy teksty wyszukiwania dzielą `SEARCH_PAGE_END` (:345-350), więc go nie powtarzają. Lista bez warunku czyta indeks `ix_posts_stage_published (stage, published_at DESC, id DESC) INCLUDE (investment)` (`V17__post_facts.sql:66-67`) bez sortowania.
- **„Od najstarszych” jest prawie darmowe po stronie bazy.** Ten sam indeks czyta się wstecz, jeśli obie kolumny zmienią kierunek razem (`published_at ASC, id ASC`). Nie trzeba migracji, a ścieżki z warunkiem na cel i wyszukiwania już dziś sortują w pamięci. Kosztem jest druga wersja każdego tekstu: repozytorium wybiera teksty w Javie, „never one text with a switch” (`PostRepository.java:142`, `:267`). Ten porządek pokazuje prototyp (`posts-filters.html:159`), a grupowanie po dniach i kroki panelu działają z nim bez zmian.
- **Źródło jako porządek kosztuje nowy indeks i nie daje wiele.** Na liście bez warunku trzeba indeksu `(stage, source, published_at DESC, id DESC) INCLUDE (investment)`. Bez niego baza sortuje na każde żądanie wszystkie ok. 200 tys. ocenionych postów, a dziś czyta 50 wierszy indeksu. Na ścieżce z warunkiem na cel `post_targets` nie ma `source`, więc potrzebne jest złączenie albo kopia kolumny. Przy dwóch źródłach (`ck_posts_source`, `V12:25`) porządek „po źródle” to dwa bloki: najpierw cały Wykop, potem cały Reddit. Rozbija też nagłówki dni (niżej).
- **Liczba celów i liczba tez (FR-011b) wymagają nowego faktu.** Żadna z nich nie jest zapisana przy poście. Cele są wierszami `post_targets`, ale `count(*)` na każde żądanie oznacza agregację po ok. 160 tys. postów inwestycyjnych, a potem sortowanie (niezmierzone, ryzykowne wobec bramki). Tezy są tylko w JSON oceny (`output->'claims'`, `contract-v2.md:94`, `:170`). Każda z tych miar wymaga kolumny `posts.*_count` w `V19`, zapisu w `PostFacts.PROJECT` (`PostFacts.java:52-62`), backfillu z zamrożoną kopią reguły (jak `V17` z `V17BackfillIT`), osobnego wykrywania postów z faktami bez nowej kolumny (`projectMissing` szuka tylko `investment IS NULL`), nowego indeksu i tras w `ReadCostProbe`. Kontrakt V2 nie ma miary „ważności” ani liczbowego `score` (`contract-v2.md:30-32`). Liczba celów czy tez nie jest więc sygnałem jakości, tylko rozmiarem oceny.
- **Każdy porządek inny niż data psuje dzisiejszy widok.** `groupByDay` łączy w dzień tylko kolejne posty (`postDays.ts:46-57`). Przy porządku po źródle lub liczbie celów te same dni wracają kilka razy, a `FeedView` używa `day.key` jako `:key` i `id` (`FeedView.vue:38-39`, za raportem lokalizującym), więc klucze się zderzają. Kroki panelu działają przy każdym porządku jednoznacznym (z remisem rozstrzyganym przez `id`), pod warunkiem że klucz porządku jest w `sameList` (`FeedView.vue:128-143`, `panelSteps.ts:84-98`).
- **Rekomendacja:** w S-54 dać dwa porządki daty, „od najnowszych” (domyślny, brak klucza w adresie) i „od najstarszych”. Domyka to FR-008 w części „po dacie” zgodnie z prototypem. Sortowanie po źródle i polach oceny (FR-011b) właściciel powinien świadomie odłożyć, i trzeba to zapisać w PRD (nice-to-have) i roadmapie. Pełny wybór z kosztami jest w tabeli w sekcji „Porządki i ich koszt”.

## Detailed Findings

### 1. Obecne zapytania listy i ich porządek

Zbadany plik: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java`.

- `findAssessedPage` (ok. :155-178) wybiera jedną z trzech dróg:
  - jest `search` → `findSearchedPage`;
  - brak warunku na cel → `FEED_PAGE` i `FEED_COUNTS`;
  - jest warunek na cel → `TARGET_FEED_PAGE` i `TARGET_FEED_COUNT`; oba liczniki zakresu są wtedy tą samą liczbą.
- `FEED_IDS` (:196-198) to `SELECT p.id, p.published_at` + `WITH_FACTS` + `FEED_PUBLISHED` + filtr zakresu + `ORDER BY p.published_at DESC, p.id DESC LIMIT :size OFFSET :offset` (:198). `FEED_PAGE` owija go w `PAGE_START` / `PAGE_END`. `PAGE_END` (:207) dociąga posty po kluczu i sortuje 50 wierszy jeszcze raz (`ORDER BY page.published_at DESC, page.id DESC`).
- `TARGET_FEED_IDS` (:245-247) czyta same `post_targets` (`MATCHING_TARGETS`, :232-238), `GROUP BY t.post_id, t.published_at ORDER BY t.published_at DESC, t.post_id DESC LIMIT :size OFFSET :offset`. Jedyny indeks `post_targets` to klucz `(post_id, ordinal)` (`V17:24-37`), więc ta droga przegląda tabelę i sortuje w pamięci.
- Wyszukiwanie (S-56):
  - `SEARCH_PAGE_START` / `SEARCH_PAGE_END` (:337, :345-350) materializują `matching` i liczą oba zakresy;
  - stronę biorą przez `ORDER BY published_at DESC, id DESC LIMIT :size OFFSET :offset` (:348), a końcowy wynik porządkują jeszcze raz (:350);
  - `findSearchedPage` (:280-318) czyta potem posty po kluczu w kolejności identyfikatorów (`ids.stream().map(found::get)`), bez własnego `ORDER BY`;
  - wszystkie trzy teksty (`SEARCH_FEED_INDEXED`, `SEARCH_FEED_SCANNED`, `SEARCH_TARGET_FEED`; :362-375) sortują `matching` w pamięci.
- Liczniki (`FEED_COUNTS` :213, `TARGET_FEED_COUNT` :253, CTE `counts`) nie mają `ORDER BY`. **Zmiana porządku nie zmienia żadnej liczby.**
- Stronicowanie:
  - `offset = page * size`, `PageLimits.MAX_SIZE = 100` (`config/PageLimits.java:13`), `MAX_PAGE = Integer.MAX_VALUE / MAX_SIZE` (:16);
  - kursora (keyset) nie ma i nie był rozważany: `filter-by-assessment` rozstrzygnął „offset” (`context/archive/2026-10-12-filter-by-assessment/research.md:190`).
- Kontroler: `posts/api/PostController.java:119-143` przyjmuje `page`, `size`, `q`, `kind`, `direction`, `from`, `to`, `scope` i `search`. Parametru porządku nie ma.

### 2. Kandydaci i ich koszt

Wzorce kosztów to ostatni pomiar `ReadCostProbe` przy 200 030 postach, w tym 159 996 inwestycyjnych (`context/archive/2026-12-10-post-content-search/evidence/read-cost-search.md:54-62`, „gorsza mediana”):

| Trasa | Gorsza mediana | Bramka |
| --- | ---: | ---: |
| Lista bez filtra | 201,0 ms | 450 ms |
| Daleka strona (2000) bez filtra | 282,7 ms | 450 ms |
| Rzadkie `q` | 119,6 ms | 450 ms |
| Rodzaj i kierunek | 99,7 ms | 450 ms |

Wszystkie nowe koszty poniżej to analiza planów bez uruchomienia. Nie ma pomiaru żadnego nowego porządku.

- **Data rosnąco (`published_at ASC, id ASC`).**
  - Lista bez warunku: `ix_posts_stage_published` czytany wstecz, bez sortowania i bez nowego indeksu. Mieszanie kierunków (`ASC, id DESC`) zepsułoby użycie indeksu, więc remis rozstrzyga `id ASC`.
  - Daleka strona przy „od najstarszych” czyta indeks od drugiego końca. Koszt powinien być taki jak „daleka strona” dziś (ten sam OFFSET), ale bez pomiaru to wniosek.
  - Z warunkiem na cel i w wyszukiwaniu sortowanie i tak jest w pamięci, więc zmienia się tylko kierunek.
  - Zmiany w kodzie: druga wersja każdego tekstu z `ORDER BY` (5 tekstów stron: `FEED_PAGE`, `TARGET_FEED_PAGE` i trzy teksty wyszukiwania). Wersje mają się różnić porządkiem, a nie przełącznikiem w SQL: `CASE` w `ORDER BY` wyłączyłby indeks, a reguła „never one text with a switch” (:142, :267) tego zakazuje.
  - Trasa w sondzie: kilka nowych wpisów `routes.add(feed(...))` (`ReadCostProbe.java:402-447`), przede wszystkim „od najstarszych” bez filtra i na dalekiej stronie.
- **Źródło (`source, published_at DESC, id DESC`).**
  - Lista bez warunku: nowy indeks `(stage, source, published_at DESC, id DESC) INCLUDE (investment)` w `V19`, wielkości zbliżonej do obecnego. Bez niego baza sortuje wszystkie posty ocenione na każde żądanie.
  - Z warunkiem na cel: `post_targets` nie ma `source`, więc albo złączenie z `posts` i sortowanie wszystkich pasujących wierszy, albo kopia kolumny w `post_targets` (jak kopia `published_at`). Kopia wymaga zmiany `PostFacts`, backfillu i `V17BackfillIT`.
  - Wyszukiwanie: `p.source` trzeba dodać do `SEARCH_POSTS` (:353) i do `SEARCH_TARGET_FEED`.
  - Wartość dla czytelnika: przy dwóch źródłach porządek dzieli listę na dwa bloki. Do decyzji, czy FR-008 „po źródle” nie lepiej zrobić filtrem. To decyzja produktowa, sprzeczności z PRD w kodzie nie ma, bo kod nie ma ani filtra, ani porządku po źródle (`prd.md:257`).
- **Liczba celów.**
  - Nie jest zapisana przy poście. Wersja bez zapisu, `(SELECT count(*) FROM post_targets t WHERE t.post_id = p.id)` w `ORDER BY`, policzy liczbę dla każdego pasującego posta przed top-N (do ok. 160 tys. sond w kluczu `post_targets` na jedno żądanie). Nie zmierzono tego, ale jest to klasa planu, którą target-projection usuwał (przed: 892,5 ms na liście bez filtra).
  - Wersja z zapisem:
    - kolumna `posts.target_count` (`NULL` = brak faktów, jak `investment`) z `CHECK` na etap;
    - zapis w tym samym `UPDATE` co `investment` w `PostFacts.PROJECT` (`PostFacts.java:52-62`; liczba to długość `output->'targets'` dla posta inwestycyjnego, a dla nieinwestycyjnego 0, bo D15 `contract-v2.md:359` daje mu `targets = []`);
    - backfill w `V19` z zamrożoną kopią reguły i test porównujący go z `PostFacts`, jak `V17BackfillIT`;
    - wykrywanie postów, które mają `investment`, ale nie mają nowej kolumny (stara instancja w czasie wdrożenia; `projectMissing` szuka tylko `investment IS NULL`, `PostFacts.java:106`);
    - indeks `(stage, target_count DESC, published_at DESC, id DESC) INCLUDE (investment)`;
    - zmiany w `PostSeeds` (`ok`, `prefiltered`, `refreshFacts`, `clearFacts`, `unassess`), w generatorze `ReadCostProbe` (wstawia posty sam, `ReadCostProbe.java:1138`) i w `tools/db-backup/tables.sh` tylko wtedy, gdy powstanie nowa tabela, a tu jej nie ma.
  - Z warunkiem na cel liczba celów posta wymaga złączenia albo funkcji okna, bo `post_targets` jest wierszem celu, a nie postu.
- **Liczba tez.**
  - Tez nie ma w faktach w ogóle: są w `assessments.output->'claims'`, tablicy najwyższego poziomu (`contract-v2.md:94`, `:170-183`), z limitem 24 (`:274`). Bez zapisu porządek wymagałby najnowszej oceny `ok` każdego pasującego posta (`findLatestOk`, dziś tylko dla 50 postów strony). To jest wykluczone wobec bramki.
  - Wersja z zapisem to ta sama praca co przy liczbie celów, z drugą kolumną (`claim_count`). Obie miary można zrobić w jednej migracji.
- **Trafność (`relevance`).** Trzy wartości bez zdefiniowanego porządku (`contract-v2.md:113`); `posts.investment` już ją streszcza, a zakres (S-52) już ją filtruje. Jako porządek nic nie dodaje do przełącznika zakresu.

### 3. Stronicowanie, stabilność i kroki panelu (S-53)

- Każdy z kandydatów musi kończyć porządek kluczem `id` w tym samym kierunku co poprzednie kolumny. Wtedy porządek jest całkowity, a OFFSET daje rozłączne strony. Dziś to spełniają wszystkie teksty (:198, :246, :348).
- Kroki panelu:
  - `useListSteps` liczy miejsce jako `shown.page * pageSize + index + 1` z `total` listy (`panelSteps.ts:84-98`) i przy przejściu przez brzeg strony bierze pierwszy albo ostatni post sąsiedniej strony;
  - jest to poprawne przy dowolnym porządku całkowitym, jeśli porządek jest częścią „tej samej listy”;
  - `FeedView` podaje `list: () => ({ filter, scope })` i `sameList` z `sameFilter` i zakresem (`FeedView.vue:128-143`), więc klucz porządku musi tam wejść, razem z `listQuery`, `applyFilter`, `clearFilter`, `changeScope` (`FeedView.vue:274-300`) i obserwatorem `[page, filter, scope]` (:334-370);
  - zmiana porządku to nowa lista od strony 0.
- Grupowanie po dniach: `groupByDay` (`postDays.ts:46-57`) otwiera nowy dzień, gdy klucz dnia różni się od poprzedniego posta.
  - Przy „od najstarszych” dni idą rosnąco i grupowanie działa (tytuł dnia zależy od dnia, a nie od kierunku; weryfikacja w testach planu).
  - Przy porządku po źródle lub liczbie dni powtarzają się na stronie, a `FeedView` używa `day.key` jako klucza `v-for` i `id` nagłówka. Taki porządek wymaga innego rysowania listy: płaskiej, bez nagłówków dni albo z dniem w wierszu. To dodatkowa praca UI i nowe wzorce F-06.

### 4. „Kolejność” w SPA i w kontrakcie

- **Projekt.**
  - Prototyp `context/foundation/ui-design/prototypes/screens/posts-filters.html:159` ma pole `select#fl-sort` „Kolejność”, `field wide`, ostatnie w panelu, z opcjami „od najnowszych” i „od najstarszych”.
  - `ui-design.md:582` wymienia „Kolejność” wśród pól panelu w kontrakcie E2E (`posts-filters`).
  - `ui-design.md:731`: „prototyp pokazuje tylko „od najnowszych” i „od najstarszych”; pola oceny zostają niewiadomą właściciela”.
  - `ui-design.md:179` mówi, że pola sortowania to „propozycja niewiążąca do czasu planu danego wycinka”.
  - `ui-design.md:68`: „Filtr i sortowanie żyją w adresie strony.”
- **Panel (`FeedFilter.vue`).** Pola są w siatce dwóch kolumn `.fields` (L262-291, za raportem lokalizującym), w kolejności tekst, rodzaj, stanowisko, Od, Do. „Kolejność” dochodzi po „Do” jako szkic do „Filtruj”, jak reszta panelu (`resetDraft` L97-103, `submit` L137-177). Test `FeedFilter.test.ts` liczy dziś pięć opisanych pól (`ui-design.md:606`, `:614`), więc zmienia się na sześć.
- **Adres (`feedFilter.ts`).** Dwa wzorce do wyboru, projekt nie rozstrzyga:
  - jak zakres: `scopeFromQuery` / `scopeToQuery` (L185-192), czyli wartość domyślna bez klucza, nieznana wartość wraca do domyślnej, klucz bez znacznika, bez liczenia w „Filtry: N” i bez czyszczenia przez „Wyczyść filtry”;
  - jak filtr: wpis w `FILTER_KEYS` (L143), znacznik w `FilterChips`, liczenie w „Filtry: N”.
  - Ponieważ pole leży w panelu filtrów, a `panelFilterKeys` liczy klucze panelu (L153), zachowania trzeba ustalić w planie. Poprzedni wzorzec klucza porządku to `order` katalogu celów (`targetsQuery.ts`; domyślny `posts` bez klucza w adresie), ale tam sterowaniem jest przycisk przełączający w `TargetsView`, a nie pole panelu.
- **API SPA.** `fetchPosts` (`src/api/posts.ts:213-228`) nie wysyła porządku, `PostFilter` (L182-190) go nie ma. Katalog wysyła `order` zawsze (`src/api/targets.ts:56-68`).
- **Kontrakt i `rules.json`.**
  - Nowa lista wartości (np. `values.postOrder`) wymaga etykiet w `labels.ts` i krotki `Exhaustive` (`rules.test.ts:157-170`, `:355-364`).
  - Po stronie API `SpaRulesTest` wymaga, by każda lista `values` była enumem osiągalnym z typów odpowiedzi `ContractRegistry.SHAPES` i odwrotnie (`SpaRulesTest.java:171-190`). Enum porządku tylko w żądaniu byłby więc czerwony. Odpowiedź listy musi go odsyłać, jak katalog odsyła `order` (`targets-page.json:46`), albo enum nie trafia do `values`.
  - Echo pola zmienia `posts-page.json`, `samples.ts` i typ `PostPage` w jednym PR.
- **Atrapa i testy.**
  - `dev/mock-api.js` buduje posty od najnowszego z konstrukcji (`publishedAt = … - n*17 min`, ok. L545) i nie sortuje (L991-1021). Porządek wymaga obsługi `order` z 400 dla nieznanej wartości, jak w katalogu (L791-805), sond w `mockApi.test.ts` (L699-725) i wpisu w mapach `enums`.
  - E2E (`e2e/feed.spec.ts`) i wzorce F-06 (`visual/targets.ts` `view-posts-filters` L241) nie mają porządku. Nowe pole w otwartym panelu zmienia wzorce `view-posts-filters` we wszystkich czterech projektach.

## Porządki i ich koszt (do decyzji właściciela)

„API” to teksty i kontroler, „baza” to migracje, indeksy i fakty, „SPA” to pole, adres, atrapa, E2E i wzorce. Koszt czasu odpowiedzi to wniosek z planów; zmierzy go dopiero sonda.

| Porządek | FR | API | Baza | SPA | Ryzyko dla bramki 450 ms | Uwagi |
| --- | --- | --- | --- | --- | --- | --- |
| Od najnowszych (domyślny, dziś) | FR-007 | — | — | — | — (201,0 ms; daleka strona 282,7 ms) | bez klucza w adresie |
| Od najstarszych | FR-008 (data) | druga wersja 5 tekstów stron + parametr | — | pole, adres, echo, atrapa, E2E, wzorce panelu | niskie: ten sam indeks wstecz | zgodne z prototypem; dni i kroki bez zmian |
| Po źródle, w nim od najnowszych | FR-008 (źródło) | jak wyżej + `source` w wyszukiwaniu i na drodze z celem | nowy indeks `V19`; na drodze z celem złączenie albo kopia kolumny w `post_targets` + backfill | jak wyżej + inne rysowanie listy (dni się powtarzają) | średnie: droga z celem bez indeksu, sortuje wszystkie pasujące | przy 2 źródłach to dwa bloki; filtr po źródle może lepiej służyć |
| Liczba celów (malejąco), remis od najnowszych | FR-011b | jak wyżej + kolumna w tekstach | kolumna faktu, zapis w `PostFacts`, backfill z testem, wykrywanie braków, indeks | jak wyżej + inne rysowanie listy | średnie przy zapisie; wysokie bez zapisu | rozmiar oceny, nie „ważność” (brak takiej miary, FR-007) |
| Liczba tez (malejąco) | FR-011b | jak wyżej | jak wyżej (tez nie ma w faktach) | jak wyżej | jak wyżej; bez zapisu wykluczone | jak wyżej |
| Trafność | FR-011b | — | — | — | — | nie dodaje niczego do przełącznika zakresu (S-52) |

**Rekomendacja:** S-54 = „od najnowszych” i „od najstarszych”. Dalsze porządki właściciel może jawnie odłożyć jako nice-to-have (FR-008 „po źródle”, FR-011b) z zapisem w PRD i roadmapie. Gdyby chciał jednego porządku z oceny, rozsądniej jest liczba celów, zrobiona jako osobny wycinek na faktach (`V19` + `PostFacts`), z płaską listą bez nagłówków dni.

## Code References

- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:142` — „never one text with a switch” (lista z warunkiem na cel i bez niego)
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:196-198` — `FEED_IDS`, porządek i OFFSET listy bez warunku
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:207` — `PAGE_END`, drugi `ORDER BY` po dociągnięciu postów
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:245-247` — `TARGET_FEED_IDS` z `post_targets`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:267` — ta sama reguła dla wyszukiwania
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:345-350` — `SEARCH_PAGE_END`, porządek strony wyszukiwania (dwa miejsca)
- `szczur-radar-api/src/main/resources/db/migration/V17__post_facts.sql:24-37` — `post_targets` (tylko klucz główny `(post_id, ordinal)`)
- `szczur-radar-api/src/main/resources/db/migration/V17__post_facts.sql:66-67` — `ix_posts_stage_published ... INCLUDE (investment)`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFacts.java:52-62` — `PROJECT`, jedno miejsce zapisu faktów
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/PostController.java:119-143` — parametry `GET /api/posts`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/config/PageLimits.java:13-16` — `MAX_SIZE`, `MAX_PAGE`
- `szczur-radar-api/src/test/java/pl/szczurradar/api/contract/SpaRulesTest.java:171-190` — `values` równe enumom osiągalnym z odpowiedzi
- `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java:402-447` — trasy sondy
- `szczur-radar-web/src/postDays.ts:46-57` — `groupByDay` grupuje tylko kolejne posty
- `szczur-radar-web/src/panelSteps.ts:84-98` — miejsce „N z M” ze strony i indeksu
- `szczur-radar-web/src/views/FeedView.vue:128-143` — `useListSteps` z `list` i `sameList`
- `szczur-radar-web/src/feedFilter.ts:143`, `:153`, `:169-178`, `:185-192` — `FILTER_KEYS`, `panelFilterKeys`, `sameFilter`, wzorzec zakresu
- `szczur-radar-web/src/api/posts.ts:213-228` — `fetchPosts` (bez porządku)
- `szczur-radar-web/src/contract/targets-page.json:46` — precedens echa `order`
- `context/foundation/ui-design/prototypes/screens/posts-filters.html:159` — pole „Kolejność” w prototypie

Kotwice SPA oznaczone „za raportem lokalizującym” sprawdził podagent. Linie `groupByDay`, `position`, prototypu, `SpaRulesTest` i `PostRepository` sprawdziłem bezpośrednio.

## Architecture Insights

- Repozytorium trzyma jeden tekst SQL na drogę i wybiera go w Javie, żeby plan ogólny (generic plan) nie był gorszy od niestandardowego. Każdy porządek mnoży więc teksty stron (dziś 5). Dlatego tanie są tylko porządki, które obsługuje istniejący indeks albo sortowanie w pamięci na małym zbiorze.
- Fakty posta (`investment`, `post_targets`) są zapisywane raz i nigdy nie nadpisywane (`PostFacts`; „written once” w REPOSITORY_GUIDELINES). Nowa miara do sortowania to nowy fakt z backfillem, a nie wyliczenie na żądanie.
- `rules.json` `values` jest domknięty z obu stron względem odpowiedzi API. Parametr żądania z wartościami z etykietą wymaga echa w odpowiedzi, jak `scope` i `order` katalogu.

## Historical Context (from prior changes)

- `context/archive/2026-10-06-first-assessed-wykop-feed/plan.md:392-399` — stronicowanie offsetowe, `published_at DESC, id DESC`. Obowiązuje.
- `context/archive/2026-10-12-filter-by-assessment/research.md:190` — „offset vs kursor… rozstrzygnięte na offset”. Obowiązuje.
- `context/archive/2026-12-10-post-content-search/plan-brief.md:50` — „kolejność według trafności” poza zakresem S-56. Obowiązuje.
- `context/archive/2026-12-10-post-content-search/reviews/plan-review.md:73` — „sortowanie po UUID zepsułoby chronologię”: remis zawsze po `published_at`, potem `id`. Obowiązuje.
- `context/changes/post-m4-ui-readiness-audit/research.md:152-153` — „stała kolejność `publishedAt DESC, id DESC`”. Obowiązuje, choć dziś w innych liniach (`PostRepository.java:198`).
- `context/foundation/roadmap.md:345-346` — niewiadoma „po których polach oceny sortować” (właściciel, nie blokuje) i ryzyko „sortowanie po polach JSONB… innego zapytania”. Ryzyko jest częściowo nieaktualne: target-projection przeniósł cele do `post_targets`, ale liczba celów i tez nadal nie jest faktem przy poście.
- `context/domain/glossary.md:37` — „ważność” to zakazany synonim „trafności”. Miary ważności nie ma (`prd.md:111-115`).

## Related Research

- `context/archive/2026-12-09-target-projection/` — fakty z oceny, `V17`, backfill i `V17BackfillIT`
- `context/archive/2026-12-10-post-content-search/research.md` i `evidence/read-cost-search.md` — wyszukiwanie i ostatnie koszty odczytu
- `context/changes/post-m4-ui-readiness-audit/research.md` — luki listy przed M-5

## Open Questions

1. **Decyzja właściciela:** które porządki wchodzą do S-54 (rekomendacja: tylko dwa porządki daty) i czy FR-008 „po źródle” oraz FR-011b zostają odłożone, z zapisem w PRD i roadmapie, czy wchodzą jako osobny wycinek na faktach.
2. **Projekt UI (decyzja agenta w planie, do oceny na zrzutach):** czy porządek liczy się w „Filtry: N” i ma znacznik w `FilterChips`, czy zachowuje się jak zakres. Pole leży w panelu, ale porządek nie zawęża wyniku. Ma to związek z `ui-design.md:71`: „Miary, które wymagają objaśnienia (proporcje, kolejność), mają je pod nagłówkiem”.
3. **Nazwy:** klucz w adresie (`order`, jak katalog) i wartości (np. `newest` / `oldest`), etykiety „od najnowszych” / „od najstarszych”, echo `order` w `PostPage`.
4. **Pomiar:** koszt „od najstarszych” na dalekiej stronie i z warunkiem na cel nie był mierzony. Plan powinien dodać te trasy do `ReadCostProbe` i uruchomić sondę raz.
5. **Dzień w panelu kroków przy „od najstarszych”:** czy przejście przez brzeg strony i komunikat „Post N z M” wymagają czegoś poza `sameList`. Wniosek: nie, ale do potwierdzenia testem.
