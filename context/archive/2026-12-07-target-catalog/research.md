---
date: 2026-12-07T14:43:56+01:00
researcher: Claude (Opus 5.5; podagenci Haiku 5.5 i Sonnet 5.5)
git_commit: e13815e3f63a99c7c7accfd584054e521bef3645
branch: feature/target-catalog
repository: szczur-radar
topic: "S-57: jak policzyć w API katalog celów (znormalizowany anchor → liczba postów i udział stanowisk) dla okresu i zakresu postów, wspólnie dla S-58 i S-59"
tags: [research, target-catalog, S-57, posts, PostRepository, AnchorText, contract, FR-037, FR-038, FR-011a]
status: complete
last_updated: 2026-12-07
last_updated_by: Claude (Opus 5.5)
---

# Research: katalog celów w API (S-57)

**Date**: 2026-12-07T14:43:56+01:00
**Researcher**: Claude (Opus 5.5); lokalizowanie na Haiku 5.5, analiza na Sonnet 5.5
**Git Commit**: e13815e (= `origin/main`)
**Branch**: feature/target-catalog
**Repository**: szczur-radar
**Issue**: #189

## Research Question

Jak policzyć w API katalog celów (znormalizowany tekst `anchor` → liczba postów i udział stanowisk wzrostowe / spadkowe / pozostałe) dla okresu i zakresu postów z S-52, tak żeby S-58 i S-59 użyły tej samej agregacji? Pięć obszarów: (1) zapytanie natywne z LATERAL na `assessments.output`, GROUP BY, koszt i indeks; (2) normalizacja i lokalizacja bazy; (3) liczenie stanowisk `mixed`, `hedged` i podwójnych celów; (4) koszt nowej trasy w kontraktach i testach; (5) przejście do postów celu filtrem listy.

## Summary

**Rekomendacja.** Jedno zapytanie SQL zwraca wiersze celów, a Java grupuje je przez `AnchorText.normalize`. Zapytanie bierze najnowszą ocenę `ok` postu w okresie `published_at` i zakresie z S-52 i rozwija jej cele przez `jsonb_array_elements`. Grupowanie odbywa się w Javie, bez `GROUP BY` w SQL. Tak samo działają już miary S-36 i S-60 (`AssessmentQuality`). S-58 i S-59 mogą korzystać z tego samego strumienia wierszy i tej samej klasy liczącej. S-58 zawęża wynik do jednego klucza, a S-59 do jednego dnia.

**Najważniejsze ustalenia z liczbami:**

1. **Zapytanie i koszt.** Okres ogranicza istniejący indeks `ix_posts_stage_published (stage, published_at DESC, id DESC)` (`V3__create_pipeline_and_posts.sql:125`). Najnowszą ocenę `ok` daje `ix_assessments_post_latest` (`V3…sql:178`). Nowy indeks nie jest potrzebny.
   - Szacunek przy ~270 postach dziennie (`roadmap.md:483`; liczba sprzed Reddita):
     - 7 dni to ~1,9 tys. postów i ~2,5 tys. wierszy celów;
     - 30 dni to ~8,1 tys. postów i ~11 tys. wierszy;
     - średnio 1,34 celu na post: 161 celów na 120 odpowiedzi modelu `luna` w nagraniach.
   - Najbliższy pomiar to S-52: zliczanie całego feedu przy 20 tys. postów trwa 148,8 ms, a przy 100 tys. postów 761 ms (`context/archive/2026-12-02-investment-posts-by-default/evidence/feed-scope-cost.md:29,191`).
   - Okno 7 i 30 dni powinno więc zmieścić się w progu 300 ms z runbooka S-52. To szacunek, nie pomiar.
   - Indeks GIN nie pomaga przy agregacji.
2. **Normalizacja w Javie, nie w SQL.** `text/AnchorText.normalize` (`szczur-radar-api/src/main/java/pl/szczurradar/api/text/AnchorText.java:36-40`) robi kolejno: NFC, białe znaki §10, `toLowerCase(Locale.ROOT)`, zdjęcie wiodących `#` (także z białymi znakami między nimi). Jej javadoc nazywa ją „the one definition … for the measure "channel as target" (S-60) and the catalogue of targets (S-57)” (`AnchorText.java:8-12`).
   - SQL nie ma dokładnego odpowiednika: brakuje w nim zbioru białych znaków §10, a wielkość liter zależy od `LC_CTYPE` bazy. Kopia w SQL byłaby drugą kopią reguły.
   - Open Question 1 roadmapy jest nieaktualne. Lokalizację produkcji sprawdzono 2026-10-18: `c | en_US.utf8 | en_US.utf8` (`context/deployment/deploy-plan.md:707`). Przy grupowaniu w Javie lokalizacja bazy nie ma znaczenia.
3. **„#orlen” i „Orlen” to jedna pozycja.** Tak mówi PRD v4 (`prd.md:140`: „bez rozróżniania wielkości liter i bez wiodącego `#`”) i tak działa `AnchorText`. Założenie z pytania oraz linia Risk w roadmapie i w issue #189 („Orlen”, „Orlenu”, „#orlen” osobno) są z nimi sprzeczne; rozstrzyga PRD.
   - Osobno zostają tylko odmiany („Orlen” / „Orlenu” / „Orlenie”), diakrytyki i interpunkcja.
   - W nagraniach `luna` normalizacja łączy formy w 7 ze 125 kluczy, a 2 z nich to formy z `#`: `#xtb`/`XTB`/`xtb` i `#orlen`/`Orlen`.
4. **Stanowiska.** Wzrostowe to `bullish`, spadkowe to `bearish`, a pozostałe to `neutral`, `mixed`, `unclear` i `not_expressed`.
   - Tę definicję podaje `ui-design.md:456`. Prototyp mówi to samo (`ui-design/prototypes/screens/targets.html:183`).
   - `hedged` nie zmienia koszyka. `mixed` to jedno stanowisko jednego celu i idzie w całości do „pozostałych”.
   - Prototyp liczy na post: w każdym wierszu „Posty” = Wzrostowe + Spadkowe + Pozostałe, np. 61 = 33 + 17 + 11 (`targets.html:165-179`).
   - Post z dwoma celami o tym samym kluczu nie wystąpił ani razu w 513 nagranych odpowiedziach (4 × 120 nagrań + 33 odpowiedzi scenariuszy). Kontrakt jednak go nie zabrania, bo D1 wymaga tylko unikalnych ID (`contract-v2.md:345`), więc potrzebna jest reguła. Proponuję: jeden post daje jedną jednostkę na klucz; koszyki zgodne → ten koszyk, różne → „pozostałe”.
5. **Przełącznik zakresu nie zmienia tabeli katalogu.**
   - D15: `not_investment_related ⇒ targets = []` (`contract-v2.md:359`), a wynik odsiewu ma puste cele (`agents/assessor/Prefilter.java:42`). Posty, które zakres `investment` ukrywa, nie mają więc żadnych celów. Tabela, karta celu i proporcje przeglądu są takie same w obu zakresach.
   - Różnić się mogą tylko liczby postów przy przełączniku („Inwestycyjne N / Wszystkie M”).
   - To decyzja produktowa dla planu: FR-007 v4 (`prd.md:116`) i projekt (`ui-design.md:119,125`) każą postawić przełącznik.
6. **Przejście do postów.** Istniejący filtr `q` to `anchor.quote ILIKE '%q%'` (`posts/PostRepository.java:153`). Z kluczem katalogu jako `q` lista pokaże nadzbiór postów katalogu: `q=orlen` znajdzie też „Orlenu”, „Orlenie” i „PKN Orlen”, a liczba na liście będzie większa niż w katalogu.
   - Projekt i tak prowadzi z karty celu do listy przez znacznik „Cel: …”, czyli filtr `q` (`ui-design.md:581`; `FilterChips.vue:3`).
   - Dokładne dopasowanie wymagałoby nowego parametru i reguły `AnchorText` w SQL feedu.
7. **Koszt trasy.** Wzorcem jest S-35 (`f2ee5fa`), które dodało `GET /api/admin/assessment-quality` z plikiem kontraktu.
   - Testy tras i autoryzacji (`ContractRoutesIT`, `AuthorizationCompletenessIT`) same znajdą nową trasę. Ręcznie trzeba dopisać: `ContractRegistry.SHAPES`, plik JSON z próbką w `samples.ts`, wiersz `ROUTES` w `mockApi.test.ts`, obsługę w `dev/mock-api.js` oraz wpis `rules.json` dla nowego enuma, jeśli odpowiedź go zwraca.
   - Nowe w SPA: komponent paska proporcji (`ui-design.md:456`, brak go w `src/components/`), pozycja „Cele” w nawigacji, test E2E i baseline'y wizualne.

## Detailed Findings

### 1. Zapytanie: dzisiejszy feed i jego rozszerzenie

**Dziś** (`szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:147-177`):

- `FEED` dołącza do `posts` najnowszą ocenę `ok` przez `CROSS JOIN LATERAL (SELECT a.output, a.result_source FROM assessments a WHERE a.post_id = p.id AND a.status = :status ORDER BY a.assessed_at DESC, a.id DESC LIMIT 1) latest`, z warunkiem `p.stage = :stage` (`:147-148`).
- Filtr celu to `EXISTS (SELECT 1 FROM jsonb_array_elements(latest.output -> 'targets') t WHERE …)`. Wszystkie trzy warunki (`q`, `kind`, `direction`) muszą trafić w ten sam element `targets[]` (`:149-155`).
- `INVESTMENT` to jedna reguła zakresu: `latest.result_source <> :prefilter AND (latest.output ->> 'relevance') IS DISTINCT FROM :irrelevant` (`:166-167`). Javadoc (`:157-165`) mówi wprost, że katalog, karta celu i przegląd mają jej używać, a nie kopiować. Wymaga ona LATERAL `latest` i tych samych parametrów.
- `FEED_COUNTS` liczy oba zakresy w jednym przejściu: `count(*) FILTER (WHERE INVESTMENT), count(*)` (`:177`).
- Feed nie ma dziś warunku na okres. `published_at` jest tylko kluczem sortowania (`:173-174`), a filtr dat to S-55 (FR-035).
- Dzień warszawski zamienia na przedział `[Instant, Instant)` metoda `AssessmentQuality.startOf` (`posts/AssessmentQuality.java:335-337`). Stosuje go do `assessed_at`, a katalog potrzebuje `published_at`.

**Rozszerzenie (rekomendacja).** Nowe zapytanie w `PostRepository` buduje się z `FEED` (LATERAL `latest`) i `INVESTMENT`, bez kopii. Do tego dochodzi drugi LATERAL po celach:

```sql
SELECT p.id, p.published_at, p.source,
       t -> 'anchor' ->> 'quote'     AS quote,
       t -> 'stance' ->> 'direction' AS direction,
       <INVESTMENT>                  AS investment
FROM posts p
CROSS JOIN LATERAL (… latest jak w FEED …) latest
CROSS JOIN LATERAL jsonb_array_elements(
    CASE WHEN jsonb_typeof(latest.output -> 'targets') = 'array'
         THEN latest.output -> 'targets' ELSE CAST('[]' AS jsonb) END) t
WHERE p.stage = :stage
  AND p.published_at >= :from AND p.published_at < :until
  AND jsonb_typeof(t -> 'anchor' -> 'quote') = 'string'
```

- Strażnik `CASE jsonb_typeof` i warunek na `quote` pochodzą z `AssessmentRepository.findTargetsWith` (`posts/AssessmentRepository.java:143-152`), czyli z precedensu S-60.
- Wiersze czyta się jako strumień (fetch size 500) w `@Transactional(readOnly = true)`, jak `AssessmentQuality.channelsIn` (`AssessmentQuality.java:183-187`).
- Kolumna `investment` w wierszu pozwala policzyć oba zakresy w jednym przejściu, tak jak robi to `FEED_COUNTS`. Ze względu na D15 (sekcja 5) w obu zakresach wyjdzie ta sama tabela.
- Jednym przejściem nie da się policzyć liczb postów dla przełącznika: posty bez celów nie dają wierszy (sekcja 5).

**Dlaczego nie `GROUP BY` w SQL.**

- Wyrażenie grupujące musiałoby odtworzyć `AnchorText.normalize`, czyli NFC, białe znaki §10, małe litery i wiodące `#`:
  - `normalize(text, NFC)` istnieje w PostgreSQL;
  - zbiór białych znaków §10 trzeba by skopiować do wyrażenia regularnego;
  - `lower()` zależy od `LC_CTYPE`, a `Locale.ROOT` nie.
- To byłaby druga kopia reguły, której pilnowałby tylko test porównujący obie. S-60 wybrało Javę świadomie: „jedna definicja, z której skorzysta S-57; bez zależności od locale bazy” (`context/archive/2026-12-02-channel-as-target-quality/plan-brief.md:38`).
- Sortowanie, filtr nazwy i stronicowanie i tak wymagają zgrupowania całego okna. Przy kilku tysiącach wierszy Java nie traci na tym wobec SQL.

**Koszt** (szacunek, nie pomiar):

- Indeksy na tych tabelach (z migracji):

  | Indeks | Miejsce |
  |---|---|
  | `ix_posts_stage_published (stage, published_at DESC, id DESC)` | `V3…sql:125` |
  | `ix_assessments_post_latest (post_id, assessed_at DESC, id DESC)` | `V3…sql:178` |
  | `ix_assessments_assessed_at` | `V15…sql:9` |
  | `ix_posts_assessing_run` | `V8` |
  | `ix_posts_first_run` | `V14` |
  | `ix_assessments_run` | `V14` |

  Na kolumnach JSONB nie ma żadnego indeksu GIN, `pg_trgm` ani `lower()`.
- Okres `stage='assessed' AND published_at` przechodzi przez `ix_posts_stage_published`. Na każdy post przypada jeden odczyt `ix_assessments_post_latest`; w próbie S-52 było to ok. 4 µs na rozgrzanej pamięci.
- Przy ~270 postach dziennie (`roadmap.md:483`, wartość sprzed Reddita, który działa na produkcji od 2026-11-01, więc dziś jest ich więcej):

  | Okres | Posty | Wiersze celów |
  |---|---|---|
  | 7 dni | ~1,9 tys. | ~2,5 tys. |
  | 30 dni | ~8,1 tys. | ~11 tys. |

  Czas powinien być rzędu dziesiątek ms. Przy 30 dniach i ~10 tys. postów na produkcji (`roadmap.md:373`) zapytanie zbliża się do kosztu przejścia całej tabeli. Według S-52 to 148,8 ms przy 20 tys. postów (`feed-scope-cost.md:29`).
- Kiedy wrócić do tematu: przy wzroście liczby postów działa runbook S-52 (próg 300 ms, pomiar powtórzyć przy podwojonej liczbie postów; `context/deployment/deploy-plan.md`, sekcja S-52, issue #184). Lekarstwem jest wtedy projekcja z Parked, czyli `latest_ok_assessment_id` w `posts` albo tabela `post_targets` (`roadmap.md:483`).
- GIN pomaga przy zawieraniu, nie przy grupowaniu.
- Indeks wyrażenia na kluczu przydałby się dopiero przy filtrze równości jednego klucza w S-58, i tylko gdyby klucz był w SQL.

**Wspólna agregacja dla S-58 i S-59.** Repozytorium daje strumień wierszy dla `[from, until)` i zakresu. Klasa w `posts/` (np. „tally” celów) grupuje je po `AnchorText.normalize(quote)`, liczy posty i koszyki na klucz, a do tego zapamiętuje najczęstszą formę wyświetlaną i identyfikatory postów. Konsumenci:

- S-57: sortowanie, filtr nazwy i strona tabeli.
- S-58: ten sam strumień i jeden klucz, czyli proporcje oraz posty celu.
- S-59: okno jednego dnia, trzy cele z największą liczbą postów i tabela dnia.

Klasa liczy w czystej Javie, więc przetestują ją testy `*Test`. Jeśli plan doda ją do listy klas PIT, obejmie ją też profil `mutation` (S-45).

### 2. Normalizacja i lokalizacja bazy

- **`AnchorText.normalize`** (`AnchorText.java:36-40`):
  - kolejno: NFC → `Whitespace.normalize` → `toLowerCase(Locale.ROOT)` → zdjęcie `^[#\s§10]+` → ponownie `Whitespace.normalize`;
  - nie zwija diakrytyków, nie zdejmuje interpunkcji ani `r/`;
  - `r/` zdejmuje tylko `namesChannel`, i to wyłącznie na potrzeby miary S-60 (`AnchorText.java:48-51`; `prd.md:283`).
  - Testy: `AnchorTextTest.java:57-90`, w tym wynik niezależny od tureckiej domyślnej lokalizacji. Brakuje jawnych przypadków `KĘTY`/`Żabka` → małe litery. Pokrywa to pośrednio przypadek `Ś` (NFD → NFC).
  - SPA ani SQL nie mają kopii tej reguły; `rules.json` nie ma wpisu o kotwicy.
- **Lokalizacja bazy:**
  - Produkcja, sprawdzona 2026-10-18 według runbooka S-04, krok 2: `c | en_US.utf8 | en_US.utf8`, dostawca libc (`deploy-plan.md:700-707`).
  - Środowisko PR (PG 18.6): to samo, a `q=KĘTY` znalazło „Kęty” (`context/archive/2026-10-12-filter-by-assessment/ui-after/README.md:109,120`).
  - Testcontainers to zwykły `postgres:18` bez argumentów initdb (`TestcontainersConfiguration.java:25`), czyli `en_US.utf8`.
  - Klaster próbnego odtworzenia ma `C.UTF-8` (`tools/db-backup/restore-check.sh:69`), ale nie uruchamia zapytań, które zmieniają wielkość liter.
  - Żadna migracja, `.railway/railway.ts` ani narzędzie nie ustawia `LC_COLLATE`/`LC_CTYPE`.
  - Werdykt: Open Question 1 (`roadmap.md:456`) jest rozstrzygnięte dla produkcji z 2026-10-18 i czeka tylko na aktualizację wpisu. Przy grupowaniu w Javie katalog i tak od lokalizacji nie zależy. Zależy od niej tylko filtr `q` (ILIKE), czyli przejście do listy postów (sekcja 5 Findings).
- **„#orlen” vs „Orlen”:**
  - `prd.md:140` i `AnchorText.java:8-11` łączą je w jedną pozycję.
  - Linia Risk S-57 (`roadmap.md:387`) i treść issue #189 wymieniają „#orlen” wśród osobnych pozycji. Pochodzi to prawdopodobnie z audytu sprzed decyzji v4 (`context/changes/post-m4-ui-readiness-audit/research.md:56`), więc linię trzeba poprawić.
  - Wskazanie z pytania „Non-Goals prd.md:369” prowadzi dziś do innej pozycji listy. Doprecyzowanie Non-Goals o katalogu jest w `prd.md:374`.
- **Ile łączy normalizacja** (nagrania `szczur-radar-api/src/test/resources/fixtures/llm/recordings/<konfiguracja>/`, 120 postów Wykopu, przybliżenie `AnchorText` skryptem Pythona):

  | Konfiguracja | Cele | Klucze | Klucze z >1 formą | Z nich łączące formę z `#` |
  |---|---|---|---|---|
  | `luna` (produkcja, `models.json:2`) | 161 | 125 | 7 | 2 |
  | `luna-low` | 156 | 123 | 7 | 2 |
  | `deepseek-flash` | 142 | 112 | 7 | 2 |
  | `gemini-flash-lite` | 149 | 107 | 8 | 1 |

  Przykłady połączonych form: `#xtb`/`XTB`/`xtb`, `#orlen`/`Orlen`, `MICRON`/`Micron`/`micron`. Osobno zostają `Orlenu`, `Orlenie` i `Microna`.

### 3. Stanowiska: koszyki, `mixed`, `hedged`, podwójne cele

- **Kontrakt V2** (`context/foundation/llm-assessment/contract-v2.md`):
  - `stance.direction` ∈ `bullish | bearish | neutral | mixed | not_expressed | unclear` (`:119`);
  - `assertiveness` ∈ `hedged | unhedged | null` (`:120`), `null` przy `mixed`/`unclear`/`not_expressed`;
  - `mixed` oznacza oba kierunki wobec tego samego celu (`:164`);
  - każdy cel ma dokładnie jedno `stance`.
- **Koszyki FR-038** (`ui-design.md:456`, `targets.html:183`):

  | Kierunek | Koszyk |
  |---|---|
  | `bullish` | wzrostowe |
  | `bearish` | spadkowe |
  | `neutral`, `mixed`, `unclear`, `not_expressed` | pozostałe |

  - `hedged` nie przenosi do innego koszyka.
  - Sam PRD (`prd.md:294`) koszyków nie definiuje.
- **Udział w nagraniach `luna`** (161 celów): bullish 34, bearish 39, not_expressed 81, unclear 4, mixed 3, czyli „pozostałe” to 88 z 161 (55 %). Ekran musi to wyjaśnić; projekt każe to zrobić pod tabelą (`ui-design.md:456`).
- **Jednostka liczenia.**
  - FR-037 mówi o „liczbie wpisów”, a prototyp spełnia w każdym wierszu Posty = suma koszyków (`targets.html:165-179`).
  - FR-038 liczy „ze stanowisk wobec tego celu”, a audyt pisał o agregacji „per cel” (`post-m4-ui-readiness-audit/research.md:166`).
  - Oba odczyty różnią się tylko wtedy, gdy post ma dwa cele o tym samym kluczu.
  - Kontrakt tego nie zabrania. §6.7 „Jeden cel na podmiot” (`contract-v2.md:225`) jest regułą promptu, nie walidatora; D1 (`:345`) sprawdza tylko unikalność ID.
  - W 4 × 120 nagraniach i 33 odpowiedziach scenariuszy było 0 takich postów.
  - Rekomendacja: jednostką jest para (post, klucz), więc Posty = suma koszyków jak w prototypie. Gdy cele jednego posta o tym samym kluczu mają różne koszyki, para trafia do „pozostałych”, bo to w praktyce stanowisko mieszane.

### 4. Koszt nowej trasy (lista plików)

Wzorzec to S-35 `f2ee5fa`, które dodało `GET /api/admin/assessment-quality`: 77 plików, z czego większość dotyczyła podsumowania nocy i alertów, a nie samej trasy. S-50 i S-52 nie dodały tras.

**API** (`szczur-radar-api/src/test/java/pl/szczurradar/api/`):

| Plik | Co dopisać |
|---|---|
| `contract/ContractRegistry.java:63` | wpis w `SHAPES` na wzór `:94` (`GET /api/posts` → `posts-page.json`); trasy nie może być w `NOT_READ_BY_SPA` (`:66`) |
| `contract/ContractRoutesIT.java:37-55` | nic: sam znajdzie trasę (`web/MappedRoutes.java`) i jest czerwony, gdy brak jej wpisu |
| `contract/ContractVariantsTest.java:50,103` | każdy komponent `@Nullable` w pliku z `null` i bez `null`, każda `List` choć raz niepusta; inaczej wpis w `KNOWN_GAPS` z powodem |
| `contract/SpaRulesTest.java:95-122,160` | nowy enum w odpowiedzi (np. okres) → wpis w `values` i w `rules.json`; precedens `postScope` |
| `auth/AuthorizationCompletenessIT.java:51-58,99` | nic: trasa jest prywatna domyślnie i test sam ją sprawdza |
| `AdminRoleIT` | nie dotyczy (trasa spoza `/api/admin/`) |

Implementacja: kontroler w `posts/api/` z testem IT na wzór `AssessmentQualityController` / `AssessmentQualityControllerIT`.

**Web** (`szczur-radar-web/`):

- `src/contract/<plik>.json`: próbki odpowiedzi. Prawdopodobnie dwa warianty, np. z celami i pusty.
- `src/contract/samples.ts:1075` `SAMPLES`; pilnuje go `shapes.test.ts:14-15`.
- `src/contract/mockApi.test.ts:172` `ROUTES`: nowy wiersz; `NOT_COVERED` (`:63`) ma zostać bez nowego pliku.
- `dev/mock-api.js`: obsługa w `:693-770` i opis w nagłówku `:1-141`. Nowy tryb mocka, np. pusty katalog, to dodatkowo `MODE_VALUES` (`:162`), `MOCK_MODE_VALUES` (`src/contract/mockModes.ts:6`) i przypadek w `mockApi.test.ts`.
- `src/api/<domena>.ts`: typy bez pól `?:`, których pilnuje `responseTypes.test.ts:32-53`, plus funkcja `apiFetch`.
- `src/contract/rules.json`: tylko przy nowym enumie lub kodzie błędu, np. 400 dla złego okresu, jeśli powstanie nowy kod.
- Poza kontraktem:
  - route `targets` z `meta.section` (dziś `AppSection` zna `posts` i `admin`; `src/router/index.ts:42,68,76`) i pozycja „Cele” w `AppBar`/`AppShell`;
  - nowy komponent paska proporcji (`ui-design.md:456`; w `src/components/` go nie ma) na kitchen sinku, z baseline'ami wizualnymi `kitchen-sink-<slug>`;
  - wpis `VIEWS` w `visual/targets.ts` i cztery baseline'y widoku;
  - test E2E przepływu (NFR `prd.md:328`).

### 5. Przejście do postów celu

- **API:** `q` to `t -> 'anchor' ->> 'quote' ILIKE '%q%' ESCAPE '!'` (`PostRepository.java:153`). Wzorzec buduje `PostFilter.quotePattern` (`PostFilter.java:47-55`): zdejmuje białe znaki §10 i escapuje `!%_`. `#` nie jest zdejmowany. W kontrolerze `q` ma `@Size(max = 100)` (`posts/api/PostController.java:92-98`). SPA czyta `q`, `kind`, `direction` z adresu (`src/feedFilter.ts`, `MAX_QUERY_LENGTH = 100`).
- **Klucz katalogu jako `q`** daje nadzbiór postów katalogu:
  - każda forma klucza zawiera klucz bez względu na wielkość liter, w tym formy z `#`, bo zawieranie dopasowuje środek napisu;
  - `q` łapie też odmiany i dłuższe kotwice: `orlen` ⊂ `Orlenu`, `Orlenie`, `PKN Orlen`;
  - wyjątki w drugą stronę (forma klucza, której `q` nie znajdzie): kotwica z podwójną spacją lub innym białym znakiem §10 w środku, w formie NFD, i różnice `Locale.ROOT` vs `en_US.utf8` dla znaków spoza polskiego alfabetu (np. `İ`). Polskie litery zachowują się tak samo w obu.
  - Przykład z nagrań `luna`: klucz `orlen` łączy 2 formy, a `q=orlen` znajdzie też posty z `Orlenu` i `Orlenie`, więc lista pokaże więcej postów niż kolumna „Posty”.
- **Projekt:** wiersz katalogu prowadzi do `/targets/:name` (S-58, `ui-design.md:103`), a karta ma odnośnik „Wszystkie posty o …” ze znacznikiem „Cel: …” (`ui-design.md:581`). „Cel: …” to etykieta znacznika filtra `q` (`FilterChips.vue:3`). Projekt zakłada więc dopasowanie „zawiera”.
- Do decyzji w planie:
  - (a) S-57 prowadzi z wiersza do `/posts?q=<klucz>` bez zmiany API (nadzbiór), a S-58 zamienia odnośnik na kartę;
  - (b) nowy parametr równości po kluczu w `FEED`, który wymaga reguły `AnchorText` w SQL. Odrzucam, bo to druga kopia reguły (sekcja 1);
  - (c) karta S-58 sama listuje posty klucza z tego samego „tally” (identyfikatory postów), a „Wszystkie posty o …” zostaje przy `q`.

  Rekomendacja: (a) w S-57 i (c) w S-58.

## Code References

- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:147-155` — `FEED`: LATERAL najnowszej oceny `ok` i filtr celu
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:157-177` — `INVESTMENT` (reguła zakresu do ponownego użycia), `FEED_PAGE`, `FEED_COUNTS`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/AssessmentRepository.java:143-152` — `findTargetsWith`: strumień celów z LATERAL `jsonb_array_elements` (precedens S-60)
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/AssessmentQuality.java:183-187,273-289,335-337` — strumień w transakcji tylko do odczytu, liczenie w Javie, dzień warszawski → `Instant`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/text/AnchorText.java:8-12,36-40` — normalizacja FR-011a, „one definition” dla S-57
- `szczur-radar-api/src/test/java/pl/szczurradar/api/text/AnchorTextTest.java:57-90` — tabela przypadków `normalize`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/agents/assessor/Prefilter.java:42` — wynik odsiewu bez celów
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFilter.java:47-55` — wzorzec `q` (ILIKE zawiera)
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/PostController.java:84-98` — parametry `GET /api/posts`
- `szczur-radar-api/src/main/resources/db/migration/V3__create_pipeline_and_posts.sql:125,178` — dwa indeksy, na których stoi zapytanie
- `szczur-radar-api/src/test/java/pl/szczurradar/api/contract/ContractRegistry.java:63-94` — `SHAPES`
- `szczur-radar-web/src/contract/mockApi.test.ts:63,172` — `NOT_COVERED`, `ROUTES`
- `szczur-radar-web/dev/mock-api.js:162,693-770` — tryby i trasy mocka
- `context/foundation/llm-assessment/contract-v2.md:119-120,164,225,345,359` — kierunki, `assertiveness`, `mixed`, §6.7, D1, D15
- `context/foundation/ui-design.md:103,456,580-581` — adresy `/targets`, definicja „Pozostałe”, kontrakt E2E katalogu i karty
- `context/foundation/ui-design/prototypes/screens/targets.html:141-183` — przełącznik, okres, tabela, przypis o „pozostałych”

## Architecture Insights

- Katalog nie jest nowym modelem danych. To widok na najnowszą ocenę `ok`, ten sam co feed. Reguła „najnowsza ocena `ok`” ma dziś dwie kopie: LATERAL w `FEED` i `DISTINCT ON` w `AssessmentRepository.findLatestOk` (`roadmap.md:480`). Katalog powinien dołączyć do pierwszej (`FEED`), a nie tworzyć trzecią.
- Wzór „SQL rozwija JSONB, Java klasyfikuje” ma już dwa zastosowania (S-36 język, S-60 kanał). Trzymanie reguł tekstowych w jednym miejscu w Javie jest w tym repozytorium decyzją, nie przypadkiem.
- Zakres (S-52) to filtr postów, a katalog liczy cele. Przez D15 te dwie rzeczy się nie przecinają (Summary, pkt 5).

## Historical Context (from prior changes)

- `context/changes/post-m4-ui-readiness-audit/research.md:56,166,198-202,354` — luka „brak trasy katalogu celów i agregacji stanowisk”; `q` jako ILIKE; decyzja 2: normalizacja (wielkość liter, wiodący `#`), odmiany osobno. Werdykt: aktualne, z wyjątkiem przykładu „#orlen” jako osobnej odmiany w `:56` (sprzed v4, zastąpione przez `prd.md:140`).
- `context/archive/2026-12-02-investment-posts-by-default/plan.md:120-129,461` — `ScopeCounts`, `ScopeSwitch` i reguła zakresu przygotowane dla S-57–S-59. Werdykt: aktualne; nazwa stałej w kodzie to `INVESTMENT`.
- `context/archive/2026-12-02-investment-posts-by-default/evidence/feed-scope-cost.md:29,191` — 148,8 ms przy 20 tys. i 761 ms przy 100 tys. postów (zliczanie). Werdykt: aktualne jako górna granica pełnego przejścia; to dane syntetyczne, nie produkcja.
- `context/archive/2026-12-02-channel-as-target-quality/plan-brief.md:38,47` — `AnchorText` jako jedna definicja dla S-57, bez zależności od lokalizacji bazy. Werdykt: aktualne.
- `context/archive/2026-10-12-filter-by-assessment/` oraz `deploy-plan.md:700-707` — lokalizacja produkcji `en_US.utf8` (2026-10-18). Werdykt: aktualne na tę datę; Open Question 1 w roadmapie jest nieaktualne.
- `roadmap.md:483` (Parked) — projekcja celów (`latest_ok_assessment_id` / `post_targets` + `pg_trgm`) jako lekarstwo na wydajność przy dużej bazie. Werdykt: aktualne, nie dla S-57.

## Related Research

- `context/changes/post-m4-ui-readiness-audit/research.md`
- `context/archive/2026-10-12-filter-by-assessment/research.md`

## Open Questions

1. **Domyślny okres i próg** (roadmapa, Unknowns S-57; owner: użytkownik). Projekt proponuje „Dziś / 7 dni / 30 dni”, domyślnie 7 dni, bez progu (`ui-design.md:519,726`). Granica okresu w dniach warszawskich, np. „7 dni” = dziś i 6 poprzednich, to decyzja planu.
2. **Przełącznik zakresu w katalogu** (owner: użytkownik). Przy D15 tabela jest taka sama w obu zakresach. Do wyboru: zostawić przełącznik zgodnie z FR-007 v4 i projektem, a w liczbach przy nim pokazać posty okresu w obu zakresach, albo zapytać o zmianę projektu.
3. **Liczby przy przełączniku w katalogu.** „Inwestycyjne N / Wszystkie M” mogą znaczyć posty okresu (wtedy osobne zliczenie jak `FEED_COUNTS` z okresem) albo posty z celami (wtedy obie liczby są równe). Decyzja planu.
4. **Jednostka liczenia przy dwóch celach o tym samym kluczu** — rekomendacja w Findings, sekcja 3. W nagraniach 0 przypadków; do potwierdzenia w planie.
5. **Wyświetlana nazwa celu.** Klucz jest pisany małymi literami (`orlen`), a prototyp pokazuje „Orlen”. Propozycja: najczęstsza oryginalna forma w okresie, przy remisie pierwsza alfabetycznie. Adres `/targets/:name` z S-58 powinien jednak nieść klucz, nie formę.
6. **Wolumen po Reddicie.** Szacunki używają ~270 postów dziennie sprzed 2026-11-01; dzisiejszej liczby z produkcji nie sprawdzono. Plan może dodać pomiar `EXPLAIN ANALYZE` okna 30 dni na danych syntetycznych, wzorem `FeedScopeCostProbe` (`src/test/java/.../measurement/`).
7. **Poprawki dokumentów** (poza tym badaniem, plik `context/` edytuje się w miejscu): linia Risk S-57 w `roadmap.md:387` i w issue #189 („#orlen” osobno) oraz Open Question 1 w `roadmap.md:456` (lokalizacja sprawdzona 2026-10-18).
