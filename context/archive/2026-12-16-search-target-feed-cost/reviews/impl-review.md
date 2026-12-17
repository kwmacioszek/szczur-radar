<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: Wyszukiwanie z warunkiem celu w progu sondy kosztu

- **Plan**: context/changes/search-target-feed-cost/plan.md
- **Scope**: Full plan
- **Reviewed phases**: 1, 2, 3
- **Date**: 2026-12-16
- **Verdict**: APPROVED
- **Findings**: 0 critical, 2 warnings, 4 observations

Przejrzany commit: `92e1ad0d` (head PR #220). Kod, testy i dokumenty zgadzają się z planem; błędu poprawności nie znaleziono. Wiersz 3.5 (akceptacja właściciela) czeka; przed nim warto rozstrzygnąć F1.

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | PASS |
| Success Criteria | WARNING |

## Success criteria

| Kryterium | Wynik w przeglądzie |
| --- | --- |
| 1.1 sonda na kodzie „przed” | niepowtarzane; raporty „przed” (dwa biegi) sprawdzone skryptem |
| 1.2 osiem nowych tras w bramce, trzy poza nią | zgodne we wszystkich czterech raportach |
| 1.3, 2.1 `./mvnw -B verify` | kod 0: 1476 testów jednostkowych, 508 integracyjnych, 0 błędów |
| 2.2 `./mvnw -B -Pmutation test` | kod 0, `SurvivingMutantsTest` zielony |
| 2.3 ręczne zepsucie G i E | niepowtarzane; jedyny ślad to opis PR |
| 2.4 sonda z progiem 450 ms | kod 0 (trzeci bieg „po”); najwolniejsza trasa w bramce: dziesięć słów z samym rodzajem, 421,3 ms |
| 2.5 brak wzrostu innych tras o ponad 25 % i 25 ms | nie przechodzi dla jednej trasy, odstępstwo opisane (F2) |
| 3.1 grep o trzech tekstach | nic nie zwraca |
| 3.2 CI na PR #220 | wszystkie kontrole zielone na `92e1ad0d` |
| 3.3 `/api/ready` w PR env | 200 |
| 3.4 issue #219 | istnieje, podlinkowane w PR |
| 3.5 akceptacja właściciela | czeka |

Pierwsze dwa lokalne biegi `verify` i pierwszy bieg sondy padły przez środowisko powłoki przeglądu (brak `/var/run/docker.sock` przy OrbStacku, brak `LLM_*`), nie przez kod. Wyniki w tabeli są z biegów po ustawieniu tych zmiennych.

## Findings

### F1 — Koszt reguły wyboru pominięty w PR, a Javadoc podaje zły powód

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFilter.java:132; treść PR #220 („Jedyny koszt”)
- **Detail**: Plan (`plan.md:53`) zna koszt reguły: `nie` z samym rodzajem `unknown` zwalnia z 50 do ok. 399 ms (psql), bo tekst od słowa płaci za każdy post ze słowem. Treść PR mówi „Jedyny koszt: trasa listy «rzadki `target` i tydzień dat»”, a `read-cost-after.md`, README sondy i sekcja w `deploy-plan.md` też o nim milczą. Na tej podstawie właściciel ma zaakceptować wiersz 3.5. Dziesięć częstych polskich słów z `company` też lekko zwalnia (789,7 → 818,7 ms). Javadoc reguły mówi, że jeden warunek „matches the targets of most posts”, a `company` pasuje do ok. 87 tys. z 204 tys. postów, a `unknown` do ok. 2 % celów.
- **Fix A ⭐ Recommended**: Poprawić Javadoc, treść PR, `read-cost-after.md`, README sondy i `deploy-plan.md`: nazwać koszt wąskiego rodzaju z częstym słowem i jego liczby.
  - Strength: Decyzja 3.5 opiera się na pełnym obrazie; bez zmiany zachowania i pomiarów.
  - Tradeoff: Sonda nadal nie ma trasy z wąskim rodzajem ani z samym kierunkiem.
  - Confidence: HIGH — koszt tekstu od słowa zależy od słowa, a `nie` z `company` (393,7 ms, w bramce) mierzy prawie to samo co `nie` z `unknown` (398,6 ms).
  - Blind spot: Sam kierunek zmierzono tylko raz w psql.
- **Fix B**: Jak A, a do tego dwie trasy sondy: `nie` z `unknown` i `nie` z samym kierunkiem.
  - Strength: Bramka pilnuje wprost najgorszego zwolnienia i obu wariantów reguły.
  - Tradeoff: Nowe biegi sondy na wolnej maszynie i aktualizacja raportu „po”; ponad osiem tras z planu.
  - Confidence: MED — ok. 399 ms w psql daje ok. 11 % zapasu do progu.
  - Blind spot: Tych tras nie zmierzono jeszcze przez JDBC.
- **Decision**: FIXED (Fix A): Javadoc `searchesByWordFirst()`, treść PR #220, `read-cost-after.md`, README sondy, `deploy-plan.md`

### F2 — Kryterium 2.5 odhaczone, choć nie przeszło

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Success Criteria
- **Location**: context/changes/search-target-feed-cost/plan.md:316
- **Detail**: „Lista, rzadki `target` i tydzień dat” wzrosła z 48,3 / 49,7 do 81,0 / 82,2 ms (w przeglądzie 83,1), czyli ponad 25 % i 25 ms w każdym biegu. `read-cost-after.md:133` mówi „kryterium 2.5 nie przechodzi”, a wiersz 144 zapisuje przyjęcie odstępstwa przez właściciela. PR też o tym mówi. Sam plan nie: wiersz 2.5 wygląda na zwykłe przejście. Zapis decyzji właściciela istnieje tylko w plikach napisanych przez agenta, więc właściciel powinien go potwierdzić.
- **Fix**: Po potwierdzeniu właściciela dopisać pod kryteriami fazy 2 w `plan.md` jedno zdanie o odstępstwie z linkiem do `read-cost-after.md`, bez zmiany tytułu wiersza Progress.
- **Decision**: FIXED: właściciel potwierdził odstępstwo w triage 2026-12-16; nota w `plan.md` pod kryteriami fazy 2

### F3 — Nieścisłości w opisie pomiarów

- **Severity**: 👁️ OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Success Criteria
- **Location**: context/changes/search-target-feed-cost/evidence/read-cost-after.md:115
- **Detail**: Liczby w tabeli zgadzają się z surowymi raportami, ale opis nie wszędzie. (1) Wiersz 144: wyszukiwania „spadły mniej więcej o połowę”; tak jest dla 7 z 11, a `nie` i `na` z samym rodzajem spadły o 3 % i 5 %. (2) PR, README i `deploy-plan.md` podają `jit=off` jako przyczynę wzrostu z F2, choć raport mówi, że `EXPLAIN` nie sprawdzono. (3) W drugim biegu „przed” trasa #217 miała 601,3 ms (w pierwszym 408,9) i nikt o tym nie wspomina; na korzyść zmiany, ale pokazuje rozrzut bazy. (4) Żaden plik `*-run2.md` nie mówi, po co powstał.
- **Fix**: Poprawić zdanie o połowie, dopisać „przyczyna wywnioskowana, bez `EXPLAIN`” i jedno zdanie o drugich biegach z liczbą 601,3 ms.
- **Decision**: FIXED: `read-cost-after.md`, README sondy, `deploy-plan.md`, treść PR #220. Nota o drugich biegach jest w `read-cost-after.md`; surowe pliki `*-run2.md` bez zmian

### F4 — Słowa od trzeciego do dziesiątego bez testu przy warunku celu

- **Severity**: 👁️ OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:368
- **Detail**: Cztery wywołania z warunkiem celu przekazują `w[0]`…`w[9]` pozycyjnie. Są poprawne, ale żaden test z warunkiem celu nie używa więcej niż dwóch słów. Pomyłka w późniejszej edycji (np. dwa razy `w[8]`) skompiluje się, pominie słowo i nie zaczerwieni testów.
- **Fix**: W `PostRepositoryIT` dodać przypadek z dziesięcioma słowami dla obu tekstów i kolejności: jeden post ze wszystkimi słowami i dziesięć, z których każdemu brakuje innego.
- **Decision**: FIXED: `PostRepositoryIT.eachOfTheTenWordsNarrowsASearchWithATargetCondition`, czerwony po zepsuciu każdego z czterech wywołań

### F5 — Nieaktualne zdania w PostFacts, deploy-plan i #219

- **Severity**: 👁️ OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFacts.java:34
- **Detail**: (1) Javadoc `PostFacts` mówi, że lista z warunkiem celu nie pyta o etap ani flagę posta, a `SEARCH_TARGET_FEED_INDEXED` już o nie pyta (wyniki są te same, dopóki trzyma się niezmiennik). (2) `context/deployment/deploy-plan.md:3260` (S-54) nadal mówi o „the three texts of the search”. (3) Issue #219 twierdzi, że koszt nie zależy od wyboru tekstu SQL, a jego tabela pokazuje 542,8 ms (E) i 818,7 ms (G) dla tej samej trasy.
- **Fix**: Dopisać po jednym zdaniu w Javadoc i w sekcji S-54 oraz poprawić zdanie w #219, z informacją, że reguła wybiera dla tej trasy G.
- **Decision**: FIXED: Javadoc `PostFacts`, sekcja S-54 w `deploy-plan.md`, treść issue #219

### F6 — Szeroki zakres dat z samym rodzajem może przekroczyć próg

- **Severity**: 👁️ OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFilter.java:139
- **Detail**: Każda data, także bardzo wczesne „Od”, przełącza na tekst od celów. Dziesięć słów z samym rodzajem w tym tekście miało w przeglądzie planu 451 ms z `jit=off`, więc z szerokim zakresem dat trasa może wyjść ok. progu. To wniosek z pomiaru bez dat; samego filtra nikt nie zmierzył. Nie jest to regres: stary tekst bez dat miał ok. 590 ms.
- **Fix**: Dopisać ten przypadek do #219 jako znany limit, bez zmiany reguły.
- **Decision**: FIXED: znany limit dopisany do issue #219
