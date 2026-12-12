---
date: 2026-12-10T22:33:00+01:00
researcher: Claude (Claude Code) z kwmacioszek
git_commit: 442bfb5da78f31ec49c977b073c6f86bf45d92d7
branch: feature/post-content-search
repository: szczur-radar
topic: "Wyszukiwanie postów po słowach w tytule i treści w mierze ok. 1 s przy ok. 200 tys. postów (S-56, issue #188)"
tags: [research, posts, feed, postgres, search, read-cost]
status: complete
last_updated: 2026-12-10
last_updated_by: Claude (Claude Code)
---

# Research: wyszukiwanie postów po słowach w tytule i treści (S-56)

## Research Question

Jak wyszukiwać posty po słowach w tytule i treści tak, żeby lista mieściła się w mierze z PRD (ok. 1 s czasu serwera
na trasę przy ok. 200 tys. ocenionych postów)? (1) dzisiejsze zapytanie i miejsce na warunek, (2) opcje Postgresa i ich
dostępność i koszt, (3) lokalizacja bazy, (4) białe znaki w wpisanej frazie, (5) osobność pola „Spółka lub temat”.

## Summary

**Rekomendacja: kolumna wyliczana z tekstem bez wielkości liter i bez polskich znaków, wyszukiwanie przez `strpos`,
bez indeksu i bez rozszerzeń, z liczbami i stroną z jednego przejścia (wariant E).**

- Na 204 tys. postów w kształcie produkcji 12 z 13 zmierzonych tras E mieści się w progu sondy 450 ms. Jedyna ponad
  progiem to słowo `na`, trafiające w ok. 45 % postów: 488 ms ([raport](evidence/search-200k-one-pass-E-F.md)).
- Drugi wariant (F: ta sama kolumna + indeks `pg_trgm`) przyspiesza słowa od 3 znaków bez warunku celu (0–230 ms wobec 97–395 ms w E),
  ale **nie poprawia najgorszych tras**: słowa 2-znakowe nie korzystają z indeksu (`na`: 451 ms). Miara jest spełniona
  bez indeksu, więc indeks to krok na później (migracja z `pg_trgm` i `CREATE INDEX` oraz `LIKE` dla najdłuższego słowa).
- Bez migracji (`ILIKE` na `title`/`body`) 8 z 11 tras trwa 1,9–2,9 s przy cięższych tekstach pierwszego przebiegu
  ([raport](evidence/search-200k-first-run-A-D.md)); na produkcji jedno przejście `ILIKE` po 25 tys. postów to dziś
  117 ms ([liczby](evidence/production-stats.md)), więc miara pękłaby w przybliżeniu przy 100 tys. postów (szacunek
  liniowy, dwa przejścia na trasę).
- Kształt zapytania jest równie ważny jak indeks: dzisiejszy układ „osobno strona, osobno liczby” przeszukuje teksty
  dwa razy i dawał w E 595–715 ms na trzech trasach ([raport](evidence/search-200k-two-pass-E-F.md)).

## Pomiar dwóch najlepszych wariantów

Sonda: kopia `ReadCostProbe` (Postgres 18, 1 CPU, 204 000 postów, 54,8 mln znaków; 11 % Reddit z tytułami, Wykop
średnio ok. 133 znaki, teksty z prawdziwych próbek z repo), plany niestandardowy i ogólny, 3 rozgrzewki i 10 pomiarów;
liczba to gorsza z dwóch median. Zapytanie jednoprzebiegowe. Kontrola: oryginalna sonda w tym samym środowisku dała
wyniki bliskie raportowi kalibracyjnemu (208 wobec 203 ms, 301 wobec 292 ms), więc próg 450 ms się stosuje
([kontrola](evidence/control-read-cost.md)).

| Trasa | Trafienia (inw. / wsz.) | E: `strpos` | F: + `pg_trgm` |
| --- | ---: | ---: | ---: |
| rzadkie słowo (`zabka` → `Żabka`) | 807 / 930 | 278 ms | 3 ms |
| bez trafień | 0 | 211 ms | 0 ms |
| częste słowo (`jest`) | 15 402 / 17 712 | 305 ms | 76 ms |
| częste słowo, strona 40 | 15 402 / 17 712 | 300 ms | 75 ms |
| średnie słowo (`market`) | 10 369 / 12 051 | 386 ms | 197 ms |
| 3 znaki (`usd`) | 5 443 / 6 256 | 306 ms | 54 ms |
| 2 znaki (`ai`) | 20 204 / 23 620 | 417 ms | 422 ms |
| 2 znaki, wszędzie (`na`) | 79 645 / 91 884 | **488 ms** | **451 ms** |
| dwa słowa | 6 102 / 7 115 | 388 ms | 230 ms |
| pięć słów | 3 904 / 4 559 | 395 ms | 224 ms |
| rzadkie słowo i tydzień dat | 11 / 14 | 97 ms | 2 ms |
| słowo + rzadki cel | 408 | 93 ms | 96 ms |
| słowo + rodzaj i kierunek celu | 4 259 | 351 ms | 386 ms |

| Koszt | E | F |
| --- | --- | --- |
| Migracja przy ok. 25 tys. (sonda, lokalnie) | kolumna 0,6 s | + indeks 1,7 s |
| Migracja przy 204 tys. | kolumna 4,6–5,7 s | + indeks 14–15 s |
| Miejsce | rząd kopii tekstu (produkcja: ok. +7 MB, szacunek z liczby znaków) | + indeks 16 MB przy 25 tys., 118 MB przy 204 tys. |
| Zapis 480 postów (zmiana etapu) | 27–32 ms | 206–212 ms |
| Rozszerzenia | brak | `pg_trgm` |
| Przy 25 tys. (dwa przejścia) | 14–64 ms | 2–67 ms |

Przelicznik 2,21 zmierzono na zapytaniach katalogu. Jeden punkt dla skanu tekstu (117 ms na produkcji) sugeruje raczej
ok. 1,4; to zgrubne porównanie różnych danych. Przy tych dwóch przelicznikach 488 ms lokalnie to ok. 0,7–1,1 s na
produkcji.

## Detailed Findings

### 1. Dzisiejsze zapytanie i miejsce na warunek

- `findAssessedPage` wybiera między dwiema parami tekstów (`posts/PostRepository.java:136-152`): bez warunku celu
  `FEED_PAGE`/`FEED_COUNTS` na indeksie `posts` (`:197-200`), z warunkiem `TARGET_FEED_PAGE`/`TARGET_FEED_COUNT` na
  samym `post_targets` (`:219-240`). `q` dopasowuje tylko `post_targets.quote_lower`.
- `title` i `body` to `TEXT NULL` bez indeksu (`V3__create_pipeline_and_posts.sql:90-91`); żadna migracja V1–V17 nie
  tworzy rozszerzenia. Wykop zwykle nie ma tytułu.
- Warunek na treść dochodzi jako **osobne teksty SQL wybierane w Javie**, gdy filtr ma słowa (reguła
  `target-projection`: nigdy jeden tekst z przełącznikiem):
  - bez warunku celu: z `posts` (`WITH_FACTS` + `FEED_PUBLISHED` + słowa);
  - z warunkiem celu: `MATCHING_TARGETS ... AND t.post_id IN (SELECT p.id FROM posts p WHERE <słowa>)`.
- Kształt zmierzony: jedno polecenie zwraca obie liczby i tablicę id strony, potem posty po kluczu:

  ```sql
  WITH m AS MATERIALIZED (SELECT p.id, p.published_at, p.investment FROM posts p WHERE <fakty, daty, słowa>)
  SELECT count(*) FILTER (WHERE m.investment), count(*),
         (SELECT array_agg(x.id) FROM (SELECT p.id FROM m p WHERE (p.investment OR NOT :investmentOnly)
            ORDER BY p.published_at DESC, p.id DESC LIMIT :size OFFSET :offset) x)
    FROM m
  ```

- Kolumna i warunek (E). Mapa `translate` musi mieć też wielkie litery, żeby nie zależeć od lokalizacji (sekcja 3);
  sonda mierzyła mapę z samymi małymi:

  ```sql
  ALTER TABLE posts ADD COLUMN search_text text GENERATED ALWAYS AS (
    translate(lower(coalesce(title, '') || ' ' || coalesce(body, '')),
              'ąćęłńóśźżĄĆĘŁŃÓŚŹŻ', 'acelnoszzacelnoszz')) STORED;
  -- na słowo: strpos(p.search_text, (SELECT translate(lower(CAST(:w1 AS text)), …))) > 0
  ```

  `strpos` nie ma metaznaków, więc słów nie trzeba escapować (`%`, `_` dopasowują same siebie). `STORED` jest
  obowiązkowe: w PG18 domyślne kolumny wyliczane są wirtualne.
- Sonda używała 5 stałych miejsc na słowa; puste miejsce to `''`, które pasuje do każdego tekstu.

### 2. Opcje Postgresa

| Wariant | Wynik pomiaru (204 tys.) | Uwagi |
| --- | --- | --- |
| A: `ILIKE` na `title`/`body`, bez migracji | 1,9–2,9 s na 8 z 11 tras | bez składania polskich znaków |
| B: kolumna (`unaccent`+`lower`) + `LIKE`, bez indeksu | 600–900 ms na 9 z 11 tras | `LIKE` wyraźnie wolniejszy niż `strpos` |
| C: B + GIN `pg_trgm`, `LIKE` także dla 2 znaków | 2,4–2,5 s dla 2 znaków | krótki wzorzec = pełny skan indeksu i recheck |
| D: `tsvector('simple')` + GIN, prefiksy | 3–581 ms; z celem do 990 ms | tylko od początku słowa; sterta 436 MB |
| E: kolumna (`translate`) + `strpos` | tabela wyżej | rekomendacja |
| F: E + GIN `pg_trgm` (krótkie słowa przez `strpos`) | tabela wyżej | drugi wybór |

A–D mierzono w układzie dwuprzebiegowym i na cięższych tekstach (20 % Reddit, 87,7 mln znaków), więc ich liczb nie
porównuje się wprost z E i F.

- **Dostępność:** `pg_trgm` 1.6 i `unaccent` 1.1 są na produkcji (niezainstalowane), rola aplikacji to superuser; są też
  w obrazie `postgres:18` (Testcontainers) i oba są „trusted”.
- **`unaccent`** (gdyby wybrać zamiast `translate`): funkcja nie jest `IMMUTABLE`, więc potrzebuje opakowania z pełnymi
  nazwami `public.…`; zamienia pełnoszerokie `％ ＿` na metaznaki `% _`, więc przy `LIKE` escapuje się dopiero po nim;
  obejmuje też znaki spoza polskich i dekompozycję NFD, czego `translate` nie robi.
- **Pełnotekstowe:** PG18 nie ma polskiej konfiguracji ani słownika; ispell wymagałby własnego obrazu bazy. Słownik
  `english` psuje polskie słowa i gubi stop-słowa (`IT`). Według podagenta dokumentacja PG19 zapowiada polski stemmer
  (nie sprawdzałem tego sam).
- **Odmiana (E i F):** podciąg `orlen` znajduje „Orlenu”; `spółka` nie znajduje „spółki” (użytkownik może wpisać
  `spółk`).
- **Plany:** przy GIN w planie ogólnym planista zawsze brał indeks, także dla wzorców 2-znakowych; `LIKE ALL (…)` nie
  używa indeksu. Dlatego F: `LIKE` tylko dla najdłuższego słowa od 3 znaków, reszta przez `strpos`.

### 3. Lokalizacja bazy

- Produkcja: `c | en_US.utf8`, potwierdzone 2026-12-10 (zgodne ze sprawdzeniem z 2026-10-18). Pytanie otwarte 1
  roadmapy nie blokuje S-56.
- W lokalizacji `C`: `lower()` nie zmienia `ŻÓŁ…`, `ILIKE` nie znajduje „ŻABKA” po „żabka”, `pg_trgm` pomija litery
  spoza ASCII, `to_tsvector` nie zmniejsza polskich liter.
- E z mapą obejmującą wielkie i małe litery daje w `C` poprawne „zabka lodz” (sprawdzone na `postgres:18`); mapa z
  samymi małymi literami zawodzi. `restore-check.sh` odtwarza kopię w `C.UTF-8`, gdzie `lower()` działa dla polskich
  liter; odtworzenia dumpa z tą konkretną kolumną nie sprawdzałem.

### 4. Białe znaki w wpisanej frazie

- Zbiór §10: `text/Whitespace.java`, `szczur-radar-web/src/whitespace.ts`, `rules.json` (`whitespace`), strzeżone przez
  `SpaRulesTest` i `rules.test.ts`.
- Dziś `q`: SPA `normalizeQuery` (`feedFilter.ts:38-41`: usuwa U+0000, przycina końce zbiorem §10, tnie do 100
  jednostek UTF-16), API `Whitespace.strip` (`PostFilter` konstruktor), 400 dla ponad 100 znaków i NUL.
- Dla wyszukiwania: te same reguły, a na słowa dzieli **API** (`Whitespace.normalize(...)`, potem podział po spacji).
  Atrapa `dev/mock-api.js` dostaje tę samą regułę.
- Zapisanego tekstu nie trzeba normalizować: słowa nie zawierają białych znaków, więc twarda spacja lub nowa linia w
  treści nie psuje dopasowania. To argument za „wszystkie słowa” zamiast „cała fraza”.
- NFD: wpisana lub zapisana litera rozłożona nie pasuje do złożonej przy `translate` (sprawdzone). Czy takie teksty
  występują, nie wiadomo.

### 5. Filtr „Spółka lub temat” zostaje osobny

- `q` zostaje filtrem celu: katalog celów linkuje do `/posts?q=<klucz>`. Wyszukiwanie dostaje własny parametr
  (propozycja: `text`).
- Razem działają jako AND: post ma pasujący cel **i** wszystkie słowa w tytule lub treści (nie musi to być to samo
  miejsce).
- Samo wyszukiwanie daje różne liczby „Inwestycyjne” i „Wszystkie” (posty ukryte mogą pasować); z warunkiem celu obie
  są równe, jak dziś. S-52 to przewidział (`PostsApiIT.java:712-716`).
- Filtr celu nadal nie składa polskich znaków, więc „zabka” zadziała w wyszukiwarce, a w „Spółka lub temat” nie.
  Zmiana filtra celu jest poza S-56.

## Code References

- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:136-250` – teksty i wybór zapytań listy
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFilter.java` – nowy komponent, `isEmpty`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/PostController.java:112-133` – parametr i walidacja
- `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java` – trasy i generator
- `szczur-radar-web/src/api/posts.ts:174-222`, `src/feedFilter.ts`, `src/views/FeedView.vue`,
  `src/components/FeedFilter.vue`, `src/components/FilterChips.vue` – filtr w adresie i formularzu
- `szczur-radar-web/src/views/KitchenSinkView.vue:1059-1062` – gotowy wygląd dużego pola (lokalny, nie komponent)
- `szczur-radar-web/dev/mock-api.js`, `src/contract/mockApi.test.ts`, `src/contract/rules.json`

## Architecture Insights

- Obecna sonda nie nadaje się na bramkę dla wyszukiwania: ma tylko Wykop, bez tytułów, treść 4–94 słów z 50-słowowego
  słownika. Plan powinien dołożyć do niej realistyczne teksty (z Redditem i tytułami) i trasy wyszukiwania.
- `FEED_PAGE` i `TARGET_FEED_PAGE` robią `SELECT p.*`, więc po dodaniu kolumny zwrócą ją dla strony; encja `Post` jej
  nie mapuje (do potwierdzenia testami). Stara instancja może w oknie deployu dać jeden błąd „cached plan must not
  change result type” (precedens w sekcji `target-projection` planu wdrożenia).
- `ADD COLUMN ... STORED` przepisuje `posts` pod blokadą `ACCESS EXCLUSIVE`; przy dzisiejszym rozmiarze to rząd sekundy.
- Nowy parametr listy to pełna lista z S-55: API, `PostsApiIT`, scenariusz w `PrEnvScenariosIT`, SPA, atrapa, E2E,
  zrzuty F-06, kitchen sink, `REPOSITORY_GUIDELINES.md`.

## Historical Context

- `context/archive/2026-10-12-filter-by-assessment/` – „zawiera” bez wielkości liter, bez `unaccent`, escape `!`.
- `context/archive/2026-12-09-target-projection/` – odrzucony `pg_trgm` dla krótkich cytatów celów (nie dotyczy
  długich treści), osobne teksty SQL, pułapki planu ogólnego, kalibracja sondy.
- `context/archive/2026-12-02-investment-posts-by-default/` – zapowiedź różnych liczb zakresów przy wyszukiwaniu.
- `context/foundation/ui-design.md:443,522,581` – pole „Szukaj w postach”, tekst zastępczy „Szukaj w tytule i treści”.
- Roadmapa i issue #188 mówią o „~10 tys. postów”; na 2026-12-10 jest ich 25 007.

## Related Research

- `context/changes/post-m4-ui-readiness-audit/research.md` – sekcja 2 (wyszukiwanie, „zabka” i „ŻABKA”).

## Open Questions

Decyzje produktowe dla `/10x-plan` (projekt UI ich nie rozstrzyga):

1. Składanie polskich znaków: „zabka” znajduje „Żabka”? (rekomendacja: tak; skutek uboczny: „laska” znajdzie „łaska”).
2. Znaczenie kilku słów: każde jako podciąg, wszystkie naraz (rekomendacja) czy cała fraza.
3. Limit słów i co przy przekroczeniu (sonda: 5 miejsc; pole ma 100 znaków).
4. Zatwierdzanie: Enter czy szukanie w trakcie pisania; znacznik w „Włączone filtry”, liczenie w „Filtry: N”,
   „Wyczyść filtry”; nazwa parametru; tekst pustego wyniku.

Luki dowodowe, które nie zmieniają rekomendacji: występowanie NFD w treściach, odtworzenie dumpa z nową kolumną,
czasy na samej produkcji.

## Jak powstał ten dokument

Podagenci: lokalizacja kodu (Haiku 5.5), opcje Postgresa i historia decyzji (Sonnet 5.5). Pomiar i synteza w sesji
głównej. Kod sondy: [evidence/probe/](evidence/probe/). Zmiany w repo ograniczone do folderu tej zmiany.
