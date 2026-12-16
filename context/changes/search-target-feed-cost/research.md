---
date: 2026-12-16T10:14:34+01:00
researcher: Claude (Opus 5.5)
git_commit: 0bb1e748b3e0ca58de9fbb9d2d88c0dd04c02d54
branch: feature/search-target-feed-cost
repository: szczur-radar
topic: "Wyszukiwanie z warunkiem celu ponad progiem sondy kosztu (#217)"
tags: [research, posts, PostRepository, SEARCH_TARGET_FEED, ReadCostProbe, plan-cache]
status: complete
last_updated: 2026-12-16
last_updated_by: Claude (Fable 5.2)
last_updated_note: "Dopisano sekcję „Uzupełnienie z planowania”: JIT, niestabilny plan wariantu A, kształty E i G; zastępuje wnioski o wariantach A, C i D"
---

# Research: wyszukiwanie z warunkiem celu ponad progiem sondy kosztu (#217)

**Date**: 2026-12-16T10:14:34+01:00
**Researcher**: Claude (Opus 5.5)
**Git Commit**: `0bb1e748` (`origin/main` z target-exact-feed-filter)
**Branch**: `feature/search-target-feed-cost`
**Repository**: szczur-radar

## Research Question

Issue #217 pyta, dlaczego trasa sondy „Wyszukiwanie, `jest`, rodzaj i kierunek” (`SEARCH_TARGET_FEED`) ma w planie niestandardowym 405–604 ms, a w ogólnym ok. 290–310 ms. Kierunek z issue:

- `EXPLAIN (ANALYZE, BUFFERS)` obu planów na danych sondy;
- porównanie pomiarem możliwych dróg: inny kształt zapytania, indeks albo stały plan;
- ustalenie priorytetu według PRD przed planowaniem.

## Summary

> **Uwaga (2026-12-16, planowanie):** wnioski tej sekcji o wariantach A, C i D oraz zdanie „żaden kształt nie wygrywa” zastępuje sekcja „Uzupełnienie z planowania” na końcu dokumentu. Diagnoza przyczyny i pomiary obecnego tekstu obowiązują.

- **Przyczyna jest potwierdzona przez `EXPLAIN`.** `SEARCH_TARGET_ROWS` sprawdza słowa podzapytaniem `t.post_id IN (SELECT p.id FROM posts p WHERE <strpos…>)` bez wzorca trygramów (`PostRepository.java:480-482`). Słowa siedzą w podzapytaniach skalarnych (`PostRepository.java:402`), więc planista nie zna ich selektywności i przyjmuje domyślną (szacunek 85 tys. postów, w rzeczywistości 15,7 tys.). Dlatego:
  - **plan niestandardowy** czyta tekst każdego z 204 tys. postów (`Parallel Seq Scan on posts`, `strpos`: 371 ms z 394 ms; `evidence/explain/routes-r1-custom.txt`);
  - **plan ogólny** zakłada 1 wiersz celów i robi `Nested Loop`: dla każdego z 55 222 wierszy celów `company`/`bullish` jedno wyszukanie posta po kluczu i `strpos` (ok. 200 ms; `routes-r1-generic.txt`);
  - koszt nie zależy więc od maszyny, tylko od tego, który z dwóch złych sposobów wybierze planista.
- **Problem jest szerszy niż trasa sondy.** Na tych samych danych (gorsza mediana obu planów):
  - dziesięć słów z rodzajem i kierunkiem: **548–596 ms**, ponad progiem 450 ms;
  - rzadkie słowo `zabka` z rodzajem i kierunkiem: 308 ms, choć to 206 postów;
  - `na` (bez słowa dla indeksu) z rodzajem i kierunkiem: 355–384 ms;
  - `jest` z częstym `target`: 305–309 ms;
  - żadnej z czterech pierwszych tras sonda dziś nie mierzy (`evidence/explain/README.md`).
- **Zmierzone kształty** (wszystkie dają identyczne wyniki):
  - **A, wzorzec trygramów w podzapytaniu** (Fix A z S-56). Plan niestandardowy wybiera wtedy dobrze w każdej trasie: indeks dla szerokiego warunku celu, czytanie tekstów postów celów dla wąskiego. Plan ogólny zawsze idzie przez indeks GIN, co jest znaną cechą `LIKE` z parametrem. Efekt:
    - trasa #217: 383–395 → 175–182 ms;
    - `jest` i częsty `target`: 305–309 → 174–182 ms;
    - `zabka`: 308 → 7–9 ms;
    - dziesięć słów: 548–596 → 409–426 ms;
    - pogorszenie dla wąskiego warunku celu: `market` i rzadkie `q` 92–94 → 217–235 ms, `jest` i rzadki `target` 81 → 174–179 ms.
  - **B (`EXISTS`)** nic nie zmienia.
  - **C (bariera `OFFSET 0`, „teksty tylko postów pasujących celów”, następny krok z README sondy)** jest gorsza w planie ogólnym.
  - **D (CTE postów z indeksu)** wypada jak A.
  - Indeks na `post_targets (kind, direction…)` nie pomoże: przegląd `post_targets` to 13–78 ms z 394 ms.
  - Szczegóły w tabeli poniżej.
- **Żaden kształt nie wygrywa w obu planach na wszystkich trasach.**
  - Kosztu zaporowego nie ma przy przejściu od celów, gdy wierszy celów jest mało, i przy przejściu od indeksu, gdy postów ze słowem jest mało. W planie ogólnym planista nie umie wybrać między nimi.
  - Najlepszy zmierzony wynik najgorszej trasy daje A (najgorsza trasa 409–426 ms, wszystkie zmierzone trasy ≤ 450 ms).
  - Drugą możliwą drogą jest wybór tekstu w Javie, już przyjęty w repozytorium: A dla warunku celu bez `q` i `target` (tylko rodzaj lub kierunek), tekst obecny dla `q` lub `target`. Zachowuje on 81–94 ms tras wąskich, ale zostawia 305 ms `jest` z częstym `target` w planie niestandardowym.
  - Wybór należy do właściciela, bo w S-56 Fix A został odrzucony.
- **Priorytet.** FR-036 jest must-have (`context/foundation/prd.md:292`). NFR czasu odpowiedzi nie ma priorytetu i nie jest twardym wymogiem: „miarą planowania … jest około 1 s czasu serwera na trasę …, a nie gwarancja ani twardy wymóg” (`prd.md:329-330`). Próg sondy 450 ms to ta miara podzielona przez 2,21. Sonda nie działa w CI, więc zmiana nie odblokowuje żadnego PR. Decyzja, czy i jak naprawiać, należy do właściciela.

## Detailed Findings

### Zapytanie i jego wybór

- `findSearchedPage` (`PostRepository.java:343`) wybiera w Javie jeden z trzech tekstów:
  - z warunkiem celu (`filter.hasTargetCondition()`, `PostRepository.java:357`; `PostFilter.java:78`) zawsze `SEARCH_TARGET_FEED` / `_OLDEST`, niezależnie od tego, czy słowo ma ciąg trzech znaków dla indeksu;
  - bez warunku celu `SEARCH_FEED_INDEXED`, gdy `PostFilter.searchPattern()` nie jest `null` (`PostFilter.java:123`), inaczej `SEARCH_FEED_SCANNED`.
- `SEARCH_TARGET_ROWS` (`PostRepository.java:480-482`) to `MATCHING_TARGETS` (`PostRepository.java:275`, warunki `IS NULL OR …` na jednej tabeli) i `t.post_id IN (SELECT p.id FROM posts p WHERE SEARCH_WORDS)`, potem `GROUP BY t.post_id, t.published_at`.
- `SEARCH_WORDS` (`PostRepository.java:402-411`) to dziesięć slotów `(CAST(:wN AS text) = '' OR strpos(p.search_text, (SELECT search_fold(CAST(:wN AS text)))) > 0)`. Słowo jest składane raz na zapytanie, w podzapytaniu skalarnym (InitPlan). Plan niestandardowy też nie zna więc jego wartości przy planowaniu i szacuje `strpos > 0` domyślną selektywnością.
- `SEARCH_INDEXED_ROWS` (`PostRepository.java:454-456`) składa wzorzec trygramów **w miejscu** (`p.search_text LIKE search_fold(CAST(:pattern AS text))`), żeby plan niestandardowy złożył go do stałej i oszacował z indeksu (Javadoc `PostRepository.java:446-452`). Ścieżka z warunkiem celu tego nie ma.
- `post_targets` ma tylko dwa indeksy (`V17__post_facts.sql:32`, `V19__post_target_key.sql:44`; przegląd wszystkich migracji przez agenta):
  - klucz `(post_id, ordinal)`;
  - `ix_post_targets_target_key (target_key)`.
- Nie ma indeksu na `kind`, `direction`, `quote_lower` ani `published_at`.

### Plany obecnego tekstu (trasa sondy #217, r1)

Dane sondy z commitu `0bb1e748`, ten sam generator i stan bazy (`evidence/explain/probe-data-header.md`).

- **Niestandardowy** (`evidence/explain/routes-r1-custom.txt`, 372–394 ms):
  - `Parallel Hash Join`: hash z `Parallel Seq Scan on posts p` z filtrem `strpos(search_text, (InitPlan 1).col1) > 0`;
  - szacunek 28 333 wierszy na proces (×3), w rzeczywistości 5 224 (×3);
  - 371 ms, `shared read=19027` (`posts` ma 528 MB przy `shared_buffers` 128 MB);
  - po stronie celów `Parallel Seq Scan on post_targets`, 12,7 ms.
- **Ogólny** (`routes-r1-generic.txt`, ok. 200–239 ms):
  - `Nested Loop`: `Parallel Seq Scan on post_targets` z niezłożonymi warunkami `($3 IS NULL OR kind = $4) …`, szacunek 1 wiersz, w rzeczywistości 55 222;
  - potem `Index Scan using posts_pkey` z dziesięcioma filtrami `strpos`, 55 222 pętli.
- **`jest` i częsty `target`** (r2, `routes-r2-custom.txt`): plan niestandardowy robi to samo. Bierze 19 949 wierszy celów z `ix_post_targets_target_key`, a mimo to robi `Parallel Seq Scan on posts` (242 ms z 300 ms). Plan ogólny przechodzi od celów (91–101 ms).

### Kształty zmierzone na danych sondy

Gorsza mediana z planu niestandardowego i ogólnego, w ms. Pomiar psql na kontenerze sondy (`evidence/explain/timings-psql.txt`; dla obecnego tekstu i A w nawiasie drugi bieg na nowo zbudowanych danych, `timings-psql-run2.txt`). Wszystkie warianty zwracają te same liczniki i te same wiersze (md5, `result.sh`).

| Trasa | Obecny | A: trygramy w podzapytaniu | B: `EXISTS` | C: `EXISTS … OFFSET 0` | D: CTE z indeksu |
| --- | ---: | ---: | ---: | ---: | ---: |
| r1 `jest`, rodzaj i kierunek (#217) | 394,9 (383,0) | 182,4 (174,7) | 311,7 | 365,1 | 195,4 |
| r2 `jest`, częsty `target` | 309,3 (305,4) | 182,0 (173,9) | 310,1 | 253,8 | 185,1 |
| r3 `zabka`, rodzaj i kierunek | 308,0 (309,3) | 9,3 (7,0) | 317,4 | 334,3 | 5,8 |
| r4 `market`, rzadkie `q` | 94,2 (92,6) | 217,3 (234,8) | 93,4 | 221,2 | 221,9 |
| r5 `na`, rodzaj i kierunek | 354,8 (384,0) | — | 397,9 | 345,7 | — |
| r6 dziesięć słów, rodzaj i kierunek | 595,9 (547,8) | 408,9 (425,5) | 591,6 | 388,3 | 407,2 |
| r7 `jest`, rzadki `target` | 81,3 (81,7) | 174,4 (179,0) | 50,9 | 199,1 | 173,2 |

Mediany obu planów osobno są w plikach czasów. Najważniejsze:

- **A, plan niestandardowy:**
  - r1 111,6–113,5 ms (`variant-A-r1-custom.txt`: `Bitmap Index Scan on ix_posts_search_trgm` dla `'%jest%'`, `Parallel Hash Join` z celami);
  - r4 91–92 ms;
  - r7 14–17 ms.
- **A, plan ogólny:**
  - r1 175–182 ms;
  - r4 217–235 ms (`variant-A-r4-generic.txt`: `Bitmap Heap Scan on posts` z wzorcem `$36` po 11 840 postach ze słowem `market` i `Nested Loop` do `post_targets_pkey`, 222 ms w samym skanie);
  - r7 174–179 ms.
  - To reguła z S-56: „W planie ogólnym planista zawsze bierze indeks GIN dla `LIKE`” (`context/archive/2026-12-10-post-content-search/plan.md:49`).
- **r6 (dziesięć słów)** w A to 409–426 ms w obu planach (`variant-A-r6-custom.txt`: 405 ms w `Bitmap Heap Scan` z dziesięcioma `strpos` po postach ze słowem `market`). To koszt samego sprawdzania dziesięciu słów. Ta sama trasa bez warunku celu ma w sondzie 346,5 ms (`read-cost-target.md`), więc A zbliża się tu do dolnej granicy przejścia przez indeks. Przejście od celów daje w planie ogólnym obecnego tekstu 237–248 ms, ale w planie niestandardowym 548–596 ms.
- **r5 (`na`)** nie ma słowa dla indeksu. A i D go nie dotyczą: tekst obecny zostałby dla tej drogi. Ma 355–384 ms, jest w bramce, bo zwolnienie z bramki obejmuje tylko wyszukiwania bez warunku celu (`measurement/README.md`, akapit „The gate and the searches without a word for the index”).

### Sonda (`ReadCostProbe`)

- Trasy z wyszukiwaniem i warunkiem celu w sondzie:
  - „`market` i rzadkie `q`” (`ReadCostProbe.java:472-473`);
  - „`jest`, rodzaj i kierunek” (`ReadCostProbe.java:474-476`);
  - „`jest` i częsty `target`” (`ReadCostProbe.java:499-500`).
- Sonda nie mierzy r3, r5, r6 ani r7, więc obecny przypadek ponad progiem (r6) jest dla niej niewidoczny.
- Moje czasy psql dla r1 (394,9 / 200,5 ms) zgadzają się z sondą z 2026-12-15 (395,9 / 187,5 ms, `context/archive/2026-12-15-target-exact-feed-filter/evidence/read-cost-target.md`). Psql nie mierzy odczytu postów strony po kluczu, który sonda dolicza (kilka ms przy 50 postach).

## Code References

- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:343-394`: `findSearchedPage`, wybór tekstu w Javie (gałąź z warunkiem celu od wiersza 357).
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:275-283`: `MATCHING_TARGETS`.
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:402-411`: `SEARCH_WORDS` (słowa w podzapytaniach skalarnych).
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:446-456`: `SEARCH_INDEXED_ROWS` i Javadoc o składaniu wzorca w miejscu.
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:476-491`: `SEARCH_TARGET_ROWS`, `SEARCH_TARGET_FEED`, `SEARCH_TARGET_FEED_OLDEST`.
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFilter.java:78,105,123`: `hasTargetCondition`, `indexWord`, `searchPattern`.
- `szczur-radar-api/src/test/java/pl/szczurradar/api/posts/PostRepositoryQueriesTest.java:57`: pilnuje tekstów `SEARCH_TARGET_FEED*`. Nowy tekst albo zmiana tekstu dotknie tego testu i `PostRepositoryIT`.
- `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java:472-476,499-500`: trasy sondy z wyszukiwaniem i warunkiem celu.
- `szczur-radar-api/src/main/resources/db/migration/V17__post_facts.sql:24-38`, `V19__post_target_key.sql:44`: `post_targets` i jego indeksy.

## Architecture Insights

Te zasady zawężają wybór kształtu. Pochodzą z historii zmian, nie z `lessons.md`, które nie ma wpisu o planach.

- **Osobne teksty wybierane w Javie, nigdy jeden tekst z przełącznikiem** (`context/archive/2026-12-09-target-projection/plan.md:80`, `2026-12-12-post-list-sorting/research.md:75`). Druga droga (A tylko dla szerokiego warunku celu) mieści się w tej regule: Java zna już `kind`, `direction`, `quotePattern()` i `target()`.
- **Sonda mierzy oba tryby planu i ocenia gorszą medianę** (`2026-12-09-target-projection/reviews/plan-review.md:54-65`). pgjdbc po 5 wykonaniach przygotowuje polecenie na serwerze, a Postgres może wtedy przejść na plan ogólny. Kształt dobry tylko w jednym trybie nie wystarczy.
- **Parametr składany raz w podzapytaniu skalarnym, wzorzec trygramów w miejscu** (`2026-12-10-post-content-search/plan.md:50,78`, `reviews/impl-review.md` F3).
- **W planie ogólnym `LIKE` z parametrem zawsze idzie przez GIN** (`2026-12-10-post-content-search/plan.md:49`). Wzorzec trygramów w tekście z warunkiem celu obciąża więc trasy z wąskim warunkiem celu. Stąd pogorszenie r4 i r7 w A.
- Koszt trasy to koszt sprawdzania tekstów. Ten sam wynik można dostać dwoma przejściami, a każde jest drogie w innym przypadku:

  | Przejście | Proporcjonalne do | Tanie, gdy |
  | --- | --- | --- |
  | Od celów | liczby pasujących wierszy celów | warunek celu jest wąski |
  | Od indeksu trygramów | liczby postów ze słowem | słowo jest rzadkie |

  Ani tekst obecny, ani A nie daje planiście w obu trybach informacji, której z dróg użyć.

## Historical Context (from prior changes)

- `context/archive/2026-12-10-post-content-search/research.md:84-88`, `plan.md:138`: kształt `SEARCH_TARGET_FEED` przejęto z drogi z warunkiem celu, bez pomiaru alternatyw.
  - Werdykt: potwierdzone.
- `context/archive/2026-12-10-post-content-search/reviews/impl-review.md:39-63` (F1): Fix A zmierzono i właściciel go odrzucił. Trasa #217 spadła wtedy 439,1 → 399,5 ms w planie niestandardowym i 289 → 178 ms w ogólnym, a „`market` i rzadkie `q`” wzrosła 97,6 → 222,9 ms. Werdykt częściowy:
  - pogorszenie r4 i liczba planu ogólnego (175–182 ms) zgadzają się z dzisiejszym pomiarem;
  - **liczba planu niestandardowego się nie zgadza:** dziś A daje w planie niestandardowym 111,6–113,5 ms, nie 399,5 ms (dwie niezależnie zbudowane bazy, plan `variant-A-r1-custom.txt`).
  - Przyczyna różnicy jest nieustalona. Możliwe przyczyny to inny tekst Fix A niż ten z impl-review, inny stan danych przed V19 albo plan niestandardowy, który wtedy wybrał inną drogę. Nie zostały sprawdzone. Zob. Open Questions.
- `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/README.md:303-313`: jako następny krok wskazuje „a shape chosen with `EXPLAIN` … (for example: the texts checked only for the posts of the matching targets), not that fourth text”.
  - Werdykt: przykład obalony. Kształt C, czyli teksty tylko postów pasujących celów wymuszone barierą, daje gorszą medianę 254–365 ms na r1/r2 i 221 ms na r4.
- `context/archive/2026-12-12-daily-overview/reviews/impl-review.md:106-113` (F8): wartości 439 → 405 → 501 → 604 ms skaczą z wyborem planu. Werdykt: potwierdzone przez `EXPLAIN`, plan niestandardowy czyta teksty wszystkich postów.
- `context/archive/2026-12-15-target-exact-feed-filter/research.md:223-232` przypuszczał, że koszt to pełny przegląd `post_targets` i semi-join `IN`. Werdykt częściowy:
  - semi-join z przeglądem całych `posts` potwierdzony;
  - przegląd `post_targets` jest tani (12,7 ms), więc indeks `(kind, direction, published_at)` tej trasy nie naprawi.

## Related Research

- `context/archive/2026-12-10-post-content-search/research.md` z `evidence/read-cost-search.md` i `search-200k-one-pass-E-F.md`.
- `context/archive/2026-12-15-target-exact-feed-filter/research.md` z `evidence/read-cost-target.md` (baza sondy dla #217).
- `context/archive/2026-12-12-daily-overview/evidence/read-cost-overview.md`.

## Open Questions

Do decyzji właściciela przed `/10x-plan`:

1. **Czy naprawiać.** Za naprawą przemawiają:
   - FR-036 jest must-have;
   - r6 (dziesięć słów z rodzajem i kierunkiem) jest dziś ponad progiem;
   - r1 waha się 383–604 ms.

   Przeciw: NFR to miara planowania, a nie wymóg, a sonda nie blokuje CI.
2. **Która droga:**
   - (a) A dla każdej trasy z warunkiem celu i słowem dla indeksu: najgorsza trasa 409–426 ms, kosztem r4 i r7 (do 235 ms);
   - (b) A tylko dla warunku celu bez `q` i `target`, tekst obecny dla `q` i `target`: r4 i r7 bez zmian, ale r2 zostaje na ok. 305 ms w planie niestandardowym, a dla Javy to drugi wybór tekstu;
   - (c) pozostawienie kodu i aktualizacja README sondy oraz deploy-plan o nowe liczby.

   Każda zmiana tekstu dotyka `PostRepositoryQueriesTest`, `PostRepositoryIT` i ewentualnie mutantów `findSearchedPage` (`PostFilter` jest w PIT).
3. **Sonda.** Czy dodać trasy z warunkiem celu, których dziś brak:
   - r6 (dziesięć słów z rodzajem i kierunkiem);
   - r3 (rzadkie słowo z rodzajem i kierunkiem);
   - r5 (bez słowa dla indeksu z warunkiem celu; w bramce czy poza nią, jak `s&p`/`ai`/`na` bez celu);
   - r7.

   Bez nich bramka nie widzi przypadku, który dziś jest ponad progiem.
4. **Rozbieżność z S-56 (Fix A w planie niestandardowym 399,5 ms wobec dzisiejszych 112 ms).** W planie trzeba ją rozstrzygnąć samą sondą (JDBC, `prepareThreshold=1`) na tekście A, zanim ta liczba posłuży za argument.
5. **Dolna granica r6.** Ok. 400 ms przy przejściu przez indeks to koszt sprawdzania dziesięciu słów na postach z najdłuższym słowem. Plan może przyjąć, że ta trasa zostaje blisko progu, albo szukać tańszego doboru słowa dla indeksu. To wykracza poza ten research.

## Uzupełnienie z planowania (2026-12-16)

Trzecia baza z tych samych danych sondy. Metoda jak wyżej (`evidence/explain/README.md`): mediana z 10 wykonań psql po 3 rozgrzewkach, osobno dla planu niestandardowego i ogólnego. Wszystkie kształty zwracają te same liczniki i wiersze co tekst obecny.

### Co się zmienia we wnioskach

- **Wariant C przegrywał przez JIT, nie przez kształt.** W r1 kompilacja JIT to 89,6 ms z 294,8 ms w planie niestandardowym i 160,2 ms z 330,2 ms w ogólnym (`variant-C-r1-generic.txt`). Planista mnoży koszt podzapytania `EXISTS … OFFSET 0` przez wszystkie wiersze `post_targets`, więc szacunek (2,6 mln) przekracza `jit_above_cost` = 100 000. Werdykt „przykład z README sondy obalony” jest cofnięty.
- **Wariant A ma niestabilny plan niestandardowy.** Na dwóch pierwszych bazach r1 dawało ok. 112 ms, na trzeciej 415,6 ms: planista wrócił do `Parallel Seq Scan on posts` (`variant-A-third-database-r1-custom.txt`). Koszty obu planów są bliskie, a każda baza ma inną próbkę `ANALYZE`. To wyjaśnia 399,5 ms z S-56 (Open Question 4), a odrzucenie Fix A było słuszne.
- **Spłaszczona postać z `EXISTS` w `SEARCH_INDEXED_ROWS` (`Gflat`) ma tę samą wadę:** r1 318,5 ms w planie niestandardowym.

### Dwa kształty, które trzymają się w obu planach

- **E, od celów** (`final-E.sql`, `variant-E.sql`): unikalne posty pasujących celów (`MATCHING_TARGETS … GROUP BY`), potem `CROSS JOIN LATERAL (SELECT 1 FROM posts p WHERE p.id = t.post_id AND <słowa> OFFSET 0)`. Bariera zostawia planiście jedną drogę: tekst posta po kluczu. Koszt rośnie z liczbą postów pasujących celów.
- **G, od słowa** (`final-G.sql`): `WITH searched AS MATERIALIZED (<SEARCH_INDEXED_ROWS>)`, potem `matching` z postów `searched`, dla których istnieje cel o danym rodzaju i kierunku. Wiersze `searched` to istniejący tekst z S-56, bez zmian. Koszt rośnie z liczbą postów ze słowem. Wymaga słowa dla indeksu.

Gorsza mediana z obu planów, w ms. Pliki: `timings-psql-run3-3.txt` (r1–r7, kształt E), `run3-4` (r8–r13), `run3-5` (JIT wyłączony), `run3-6` (kształty G, E i obecny na r1, r3, r6, r8–r10, r14–r18).

| Trasa | Obecny | E | G |
| --- | ---: | ---: | ---: |
| r1 `jest`, rodzaj i kierunek (#217) | 386,3 | 203,4 | **176,6** |
| r3 `zabka`, rodzaj i kierunek | 396,9 | 201,9 | **5,5** |
| r6 dziesięć słów, rodzaj i kierunek | 597,1 | 284,1 | **401,8** |
| r8 `jest`, sam rodzaj (86 778 postów) | 386,5 | 438,4 | **175,6** |
| r9 `jest`, sam kierunek (69 797 postów) | 303,6 | 380,6 | **172,0** |
| r10 dziesięć słów, sam rodzaj | 595,1 | 582,5 | **402,3** |
| r15 `jest`, rodzaj i kierunek, tydzień dat | 17,4 | 47,8 | **43,9** |
| r16 `jest`, sam rodzaj, od 2026-01-01 | 333,4 | 382,7 | **175,9** |
| r18 `market`, sam rodzaj | 374,9 | 447,2 | **222,8** |
| r2 `jest`, częsty `target` | 350,6 | **113,8** | — |
| r4 `market`, rzadkie `q` | 94,2 | **91,0** | — |
| r7 `jest`, rzadki `target` | 77,8 | **68,9** | — |
| r13 `jest`, szerokie `q` (`ra`) | 197,8 | **147,7** | — |
| r14 `jest`, `q` = `a` | 506,5 | **335,3** | — |
| r5 `na`, rodzaj i kierunek | 383,4 | **220,9** | — |
| r12 `na`, sam rodzaj | 415,5 | **499,3** (bez JIT 349,6) | — |
| r17 `na`, sam rodzaj, tydzień dat | 48,2 | **18,5** | — |

Pogrubiony jest kształt, który wybierałaby reguła: G, gdy warunek celu to tylko rodzaj lub kierunek i jest słowo dla indeksu; w pozostałych przypadkach E.

### Co z tego wynika

- Reguła wyboru w Javie korzysta z tego, co `PostFilter` już wie: `quote()`, `target()` i `searchPattern()`. Z tą regułą każda zmierzona trasa poza r12 ma ≤ 402,3 ms.
- **r12 to jedyna trasa ponad progiem.** W planie niestandardowym 106,6 ms z 481,2 ms zajmuje JIT (`variant-E-r12-custom.txt`). Bez JIT trasa ma 349,6 ms. Sterownik pozwala wyłączyć JIT na połączeniach API właściwością `options` = `-c jit=off` (dokumentacja pgjdbc, „Connection Parameters”).
- r15 (krótki zakres dat) rośnie z 17 do 44 ms w planie ogólnym.
- r6 i r10 zostają przy ok. 400 ms: to koszt sprawdzenia dziesięciu słów w postach ze słowem `market`.

### Zastrzeżenie do pomiaru

Na trzeciej bazie dwa zapytania stanęły na odczycie pliku (`DataFileRead`): wariant D dla r1 na ponad 21 minut (przerwane) i E dla r8 na ok. 7 minut. Oba mają zwykłe plany, a po ponowieniu pierwsze trwało 84 ms. Dotknęło to dwóch różnych kształtów, więc traktuję to jako zawieszenie wejścia/wyjścia kontenera (OrbStack), ale przyczyny nie ustaliłem. Wszystkie liczby z tej sekcji są z psql; wynik musi potwierdzić `ReadCostProbe` przez JDBC.
