<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: S-56: wyszukiwanie postów po słowach w tytule i treści

- **Plan**: context/changes/post-content-search/plan.md
- **Scope**: Full plan (faza 5 włączona: jej wiersze Automated są `[x]`, oczekują tylko Manual 5.5 i 5.6 właściciela)
- **Reviewed phases**: 1, 2, 3, 4, 5
- **Date**: 2026-12-11
- **Verdict**: APPROVED
- **Findings**: 0 critical, 1 warning, 2 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | WARNING |
| Success Criteria | PASS |

Kryteria sukcesu:
- CI na HEAD `435e77ae` (PR #213) jest zielone 11 z 11, w tym `backend`, `mutation`, `db backup test`, `web E2E tests` z krokiem wizualnym i `api container smoke test`.
- Lokalnie przechodzą: `npm test` (1713 testów), `npm run build`, `design-check app`, `design-check pages` (20 prototypów), `design-check doc --stage 4`.
- `evidence/read-cost-search.md` ma 15 tras wyszukiwania; trasy `ai`, `na` i `s&p` są oznaczone „bez bramki”.
- Krok 5.4 jest udokumentowany w `evidence/pr-env/README.md`. Web PR env był wgrany przez `railway up` z `git archive 95aafda2`, a nie wdrożony z GitHuba. Opisano to tam, a kod API pochodzi z wdrożenia z GitHuba.
- Manual 5.5 i 5.6 (akceptacja galerii i `ui-design.md` przez właściciela) oczekują.

Pliki spoza planu są uzasadnione:
- `MigrationsIT`: lista wersji i indeksów;
- `api/pipeline.test.ts`: tu jest test URL `fetchPosts`;
- `responseTypes.test.ts`: `search?` w typie żądania;
- `FeedView.test.ts`: dwa pola `type=search`.

Jedyne odstępstwo od tekstu planu jest udokumentowane w nagłówku `FeedFilter.vue` i w `REPOSITORY_GUIDELINES.md`: `resetDraft` przy otwarciu panelu nie nadpisuje wpisanych słów.

## Findings

### F1 — Wyszukiwanie z warunkiem celu bez indeksu, 439 ms przy bramce 450 ms

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:370-372
- **Detail**:
  - **Zapytanie.** `SEARCH_TARGET_FEED` sprawdza słowa podzapytaniem `t.post_id IN (SELECT p.id FROM posts p WHERE <SEARCH_WORDS>)`. Podzapytanie ma same `strpos`, bez `search_text LIKE` (indeks trygramowy), bez etapu i bez dat. Planista może więc rozpakować tekst każdego postu.
  - **Pomiar.** W sondzie trasa „`jest`, rodzaj i kierunek” ma medianę planu niestandardowego 439,1 ms (maks. 498,6 ms) przy bramce 450 ms (`evidence/read-cost-search.md:77`). To najwolniejsza trasa w bramce: zapas wynosi 2,4 %, a przegląd planu szacował 386 ms (`reviews/plan-review.md`). Plan ogólny potrzebuje 289 ms.
  - **Skutek.** Wzrost danych albo zmiana korpusu sondy prawdopodobnie przekroczy bramkę.
- **Fix A ⭐ Recommended**: Gdy `filter.searchPattern() != null`, użyć czwartego tekstu `SEARCH_TARGET_FEED_INDEXED`. Podzapytanie dostaje w nim `AND p.search_text LIKE search_fold(CAST(:searchPattern AS text)) ESCAPE '!'`; nazwa parametru jest osobna, bo `:pattern` należy do `q`. Potem trzeba zmierzyć sondę ponownie.
  - Strength: To ten sam mechanizm co w `SEARCH_FEED_INDEXED`, gdzie `jest` kosztuje 68 ms. Zachowuje też regułę „osobne teksty wybierane w Javie”.
  - Tradeoff: Przybywa czwarty tekst SQL, metoda repozytorium, przypadek w `PostRepositoryIT` i ewentualnie mutanty `findSearchedPage`.
  - Confidence: MED — korzyść wynika z analogii do trasy bez celu; planu tej trasy nie oglądano przez `EXPLAIN`.
  - Blind spot: Dla rzadkiego `q` (97,6 ms dziś) indeks może nie pomóc albo zaszkodzić, jeśli planista zacznie od `posts`.
- **Fix B**: Zostawić kod, zapisać w deploy-plan (sekcja S-56) i w README sondy, że to najwolniejsza trasa w bramce, i przyjąć ryzyko.
  - Strength: Zero zmian w kodzie tuż przed merge'em, CI jest zielone.
  - Tradeoff: Zgłoszenie tylko się odracza. Następna zmiana sondy (S-58, S-59) może zastać czerwoną bramkę, której przyczyny nie wprowadziła.
  - Confidence: HIGH — liczby są zmierzone.
  - Blind spot: Tempo wzrostu kosztu przy rosnącej liczbie postów.
- **Decision**: FIXED via Fix B. Najpierw sprawdzono Fix A. Pomiar sondy z bramką 450 ms przeszedł:
  - „`jest`, rodzaj i kierunek”: 439,1 → 399,5 ms w planie niestandardowym, 289 → 178 ms w ogólnym;
  - „`market` i rzadkie `q`”: 97,6 → 222,9 ms.

  Właściciel wybrał cofnięcie Fix A. Ryzyko, pomiar odrzuconego wariantu i następny krok (kształt wybrany przez `EXPLAIN`) są zapisane w `measurement/README.md` i w `deploy-plan.md`, w sekcji S-56.

### F2 — `search_fold` jako `IMMUTABLE` zależy od reguł `lower()` bazy dla liter spoza mapy

- **Severity**: 💬 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/resources/db/migration/V18__post_search_text.sql:20-22
- **Detail**:
  - **Co jest dobrze.** Mapa obejmuje polskie wielkie litery, więc polskie wyszukiwanie działa tak samo w `C`, `C.UTF-8` i `en_US.utf8`. Przypina to `searchFoldFoldsThePolishCapitalsInTheLocaleC`. Odtworzenie kopii liczy kolumnę `STORED` od nowa.
  - **Ryzyko.** Inne wielkie litery spoza ASCII (Ü, Š, cyrylica) składa `lower()` zależnie od kolacji. Zmiana kolacji albo glibc na miejscu, bez przepisania tabeli, zostawiłaby `search_text` i indeks złożone po staremu. Zapytania składałyby po nowemu.
  - **Dlaczego to tylko obserwacja.** To zwykła praktyka Postgresa, a polskie słowa nie są zagrożone.
- **Fix**: Dodać w deploy-plan, sekcja S-56, jedno zdanie: po aktualizacji systemu lub kolacji bazy przepisać `posts` (np. `UPDATE posts SET title = title`), jeśli wyszukiwanie liter spoza polskiej mapy zacznie zawodzić.
- **Decision**: FIXED — zdanie runbooka „The fold and the database's collation” w `deploy-plan.md`, sekcja S-56.

### F3 — Wzorzec `:pattern` bez podzapytania, w przeciwieństwie do słów

- **Severity**: 💬 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:359-361
- **Detail**:
  - **Różnica.** `SEARCH_WORDS` i `MATCHING_TARGETS` zawijają funkcję parametru w `(SELECT …)` (InitPlan: liczona raz w planie ogólnym). `SEARCH_FEED_INDEXED` zostawia `search_fold(CAST(:pattern AS text))` gołe.
  - **Dlaczego tak może być.** Wygląda to na zamierzone: plan niestandardowy składa stałą i szacuje selektywność indeksu, a sonda mierzy plan ogólny tej trasy jako szybki (`zabka` 4,8 ms).
  - **Ryzyko.** Bez komentarza ktoś „ujednolici” to w przyszłości.
- **Fix**: Dodać do Javadocu `SEARCH_FEED_INDEXED` zdanie, dlaczego wzorzec nie jest w `(SELECT …)` (wyrażenie indeksu i szacowanie w planie niestandardowym).
- **Decision**: FIXED — Javadoc `SEARCH_FEED_INDEXED` wyjaśnia, dlaczego wzorzec nie jest w podzapytaniu.
