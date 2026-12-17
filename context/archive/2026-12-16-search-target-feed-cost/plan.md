# Wyszukiwanie z warunkiem celu w progu sondy kosztu — plan implementacji

## Overview

`GET /api/posts?search=` z warunkiem celu dostaje dwa teksty SQL zamiast jednego, a Java wybiera między nimi według filtra. Połączenia API mają wyłączony JIT. Dzięki temu trasy wyszukiwania z warunkiem celu w sondzie kosztu, razem z ośmioma nowymi, mieszczą się w progu 450 ms w obu planach Postgresa (#217, FR-036). Długie wyszukiwania z wielu częstych słów zostają ponad progiem („What We're NOT Doing”).

## Current State Analysis

- `findSearchedPage` dla każdego filtra z warunkiem celu wybiera `SEARCH_TARGET_FEED` (`PostRepository.java:343-394`, gałąź od wiersza 357). `SEARCH_TARGET_ROWS` (`PostRepository.java:480-482`) sprawdza słowa podzapytaniem `t.post_id IN (SELECT p.id FROM posts p WHERE <strpos>)`.
- Planista nie zna selektywności słów. W planie niestandardowym czyta teksty wszystkich 204 tys. postów sondy, a w ogólnym szuka posta po kluczu dla każdego wiersza celów (`evidence/explain/routes-r1-custom.txt`, `routes-r1-generic.txt`).
- Dziś (gorsza mediana obu planów, psql na danych sondy): trasa #217 386 ms, dziesięć słów z rodzajem i kierunkiem 597 ms, dziesięć słów z samym rodzajem 595 ms. Dwóch ostatnich sonda nie mierzy.
- JIT Postgresa jest włączony domyślnie, także na produkcji (`context/archive/2026-12-09-target-projection/frame.md:64-65`). W planach o wysokim szacowanym koszcie sama kompilacja zajmuje 90–160 ms.

## Desired End State

- Wyszukiwanie z warunkiem celu zwraca te same posty, kolejność i liczniki co dziś.
- `ReadCostProbe` z `-Dcost.threshold=450` kończy się kodem 0 z ośmioma nowymi trasami w bramce.
- `SHOW jit` na połączeniu z puli API daje `off`.
- README sondy, `REPOSITORY_GUIDELINES.md` i `deploy-plan.md` opisują nowe teksty, regułę wyboru i wynik pomiaru.

### Key Discoveries:

- Wzorzec trygramów wpisany wprost w podzapytanie (Fix A z S-56) ma niestabilny plan: ok. 112 ms na dwóch bazach i 416 ms na trzeciej. Dopiero `AS MATERIALIZED` odbiera planiście drogę przez wszystkie posty (`research.md`, „Uzupełnienie z planowania”).
- `SEARCH_INDEXED_ROWS` (`PostRepository.java:454-456`) daje gotowe wiersze `(id, published_at, investment)` postów ze słowem, z etapem i datami. Kształt G używa go bez zmian.
- `LATERAL … OFFSET 0` zostawia jedną drogę: tekst posta po kluczu. Grupowanie celów przed `LATERAL` sprawdza każdy post raz.
- `PostRepositoryQueriesTest` przypina zmierzone teksty bajt w bajt, ale `SEARCH_TARGET_FEED` sprawdza tylko względem jego odpowiednika `_OLDEST`.
- `PostFilter` jest w PIT, `PostRepository` nie.
- Sterownik przyjmuje `options` = `-c jit=off` jako właściwość połączenia (dokumentacja pgjdbc, „Connection Parameters”).

## What We're NOT Doing

- Nie zmieniamy odpowiedzi API, parametrów, limitów, reguły składania słów (`search_fold`) ani wyboru słowa dla indeksu. SPA i kontrakt zostają bez zmian.
- Nie dodajemy migracji ani indeksu na `post_targets` (przegląd tej tabeli to kilkanaście ms z 394 ms).
- Nie zmieniamy `SEARCH_FEED_INDEXED`, `SEARCH_FEED_SCANNED` ani tekstów listy bez wyszukiwania.
- Nie wyłączamy JIT w bazie ani na roli: ustawienie dotyczy połączeń aplikacji.
- Nie zmieniamy progu 450 ms ani zwolnienia trzech tras `s&p`, `ai`, `na` bez warunku celu. Nowe trasy z `na` i warunkiem celu są w bramce.
- Nie przyspieszamy sprawdzania wielu słów. Dziesięć słów sondy z samym rodzajem zostaje przy ok. 400 ms. Ponad progiem zostają (psql, `reviews/plan-review.md`): dziesięć częstych polskich słów (`nie na do to ze od po za ja w`) z `company` (dziś 790, po zmianie ok. 819 ms) i dziesięć słów dwuliterowych z `company` (dziś 900, po zmianie ok. 599 ms). Te same polskie słowa bez warunku celu mają dziś 792 ms, więc to osobny problem: dostaje osobne issue (faza 3).
- Nie dodajemy tras sondy dla jednoliterowego `q` (335 ms) ani rzadkiego `target` (69 ms).

## Implementation Approach

Najpierw sonda dostaje brakujące trasy i mierzy obecny kod. Potem zmieniają się zapytania, reguła wyboru i JIT, a ta sama sonda porównuje wynik.

Reguła wyboru, gdy jest warunek celu:

| Warunek celu | Słowo dla indeksu | Tekst |
| --- | --- | --- |
| dokładnie jeden: rodzaj albo kierunek, bez dat | jest | G, od słowa: `SEARCH_TARGET_FEED_INDEXED` |
| dokładnie jeden: rodzaj albo kierunek, bez dat | brak | E, od celów: `SEARCH_TARGET_FEED` |
| rodzaj i kierunek razem | dowolnie | E, od celów: `SEARCH_TARGET_FEED` |
| z `q`, `target` lub datą publikacji | dowolnie | E, od celów: `SEARCH_TARGET_FEED` |

Rodzaj z kierunkiem i daty zawężają cele, więc E jest wtedy tanie, a G płaci za każdy post ze słowem. Dla częstego `nie` (ok. 74 tys. postów sondy) G z `unknown` i `unclear` ma 372 ms, a E 12 ms (`reviews/plan-review.md`, F1). Znany koszt reguły: pojedynczy wąski rodzaj z częstym słowem zwalnia (`nie` z `unknown`: 50 → ok. 399 ms), ale mieści się w progu.

## Critical Implementation Details

- **Kształt jest kontraktem.** `AS MATERIALIZED` w G i `OFFSET 0` w E wyglądają na zbędne, ale bez nich planista wraca do czytania wszystkich tekstów. Javadoc musi to mówić, a test przypina cały tekst.
- **`:pattern` znaczy co innego w obu tekstach.** W `SEARCH_INDEXED_ROWS` to wzorzec słowa (`PostFilter.searchPattern()`), w `MATCHING_TARGETS` wzorzec `q` (`quotePattern()`). Dlatego G nie używa `MATCHING_TARGETS`, tylko własnych warunków rodzaju i kierunku; filtr z `q` nigdy do G nie trafia.
- **Pomiar.** Sonda działa na wolnej maszynie, bez równoległych buildów i testów. W planowaniu dwa zapytania stanęły na odczycie pliku w kontenerze na wiele minut. Gdy bieg sondy trwa ponad 15 minut, przerwij go i powtórz.

## Phase 1: Sonda — brakujące trasy i pomiar bazowy

### Overview

`ReadCostProbe` mierzy osiem dodatkowych tras z wyszukiwaniem i warunkiem celu, a raport na niezmienionych zapytaniach staje się bazą porównania.

### Changes Required:

#### 1. Trasy sondy

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java`

**Intent**: Dodać trasy, które pokazują szeroki warunek celu i wyszukiwanie bez słowa dla indeksu. Dziś bramka ich nie widzi, a dwie są ponad progiem.

**Contract**: W `routes(...)` osiem tras `search(...)`, zakres „Inwestycyjne”, strona 0, od najnowszych, wszystkie w bramce:

- `TEN_WORDS` + `company` + `bullish`;
- `TEN_WORDS` + `company`;
- `jest` + `company`;
- `zabka` + `company` + `bullish`;
- `na` + `company` + `bullish`;
- `na` + `company`;
- `nie` + `company` + `bullish`;
- `nie` + `company`.

`nie` to słowo z indeksem w ok. 74 tys. postów sondy; „częste” `jest` ma ich ok. 15 tys.

Nazwy zgodne z istniejącym wzorem („…, rodzaj i kierunek”, „…, sam rodzaj”) i unikalne. Asercja, że poza bramką są dokładnie trzy trasy, zostaje bez zmian.

#### 2. Raport „przed”

**File**: `context/changes/search-target-feed-cost/evidence/read-cost-before.md`

**Intent**: Zapisać wynik sondy na obecnych zapytaniach, jako bazę dla fazy 2.

**Contract**: Wynik `-Dcost.out`, bieg bez `-Dcost.threshold` (dwie trasy są z założenia ponad progiem). Pod raportem krótka ocena: trasy ponad 450 ms i zgodność z pomiarem psql z `research.md`.

### Success Criteria:

#### Automated Verification:

- Sonda mierzy osiem nowych tras i zapisuje raport: `./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.out=../context/changes/search-target-feed-cost/evidence/read-cost-before.md` kończy się kodem 0
- Raport ma osiem nowych tras z oznaczeniem „w bramce”, a poza bramką są nadal dokładnie trzy
- Testy jednostkowe przechodzą: `./mvnw -B test`

---

## Phase 2: Zapytania, reguła wyboru i JIT

### Overview

Tekst E zastępuje obecny `SEARCH_TARGET_FEED`, G dochodzi jako `SEARCH_TARGET_FEED_INDEXED`, `PostFilter` mówi, kiedy wybrać G, a połączenia API i sondy mają JIT wyłączony.

### Changes Required:

#### 1. Reguła wyboru

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFilter.java`

**Intent**: Jedno miejsce mówi, czy wyszukiwanie z warunkiem celu zaczyna od słowa, a sonda i repozytorium go używają zamiast kopiować regułę.

**Contract**: Publiczna metoda `boolean searchesByWordFirst()`: prawda, gdy `searchPattern() != null`, `quote == null`, `target == null`, `publishedFrom == null`, `publishedBefore == null` i podano dokładnie jedno z `kind` i `direction`. Javadoc podaje powód (jeden szeroki warunek celu: posty ze słowem są tańsze niż posty pasujących celów; dwa warunki albo daty zawężają cele) i dowód (`evidence/read-cost-after.md`).

#### 2. Teksty zapytań i wybór

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java`

**Intent**: Dać planiście po jednej drodze w każdym tekście, żeby plan niestandardowy i ogólny kosztowały podobnie.

**Contract**: `SEARCH_TARGET_ROWS` zmienia się w kształt E. Dochodzą `SEARCH_TARGET_FEED_INDEXED` i `SEARCH_TARGET_FEED_INDEXED_OLDEST` (G) z metodami repozytorium dla obu. `findSearchedPage` w gałęzi z warunkiem celu wybiera G, gdy `filter.searchesByWordFirst()`, inaczej E. Metody G dostają `searchPattern()` jako `pattern` oraz `stage`, jak `findSearchFeedIndexed`. Końce `SEARCH_PAGE_END` i `SEARCH_PAGE_END_OLDEST` zostają bajt w bajt. Javadoc `findAssessedPage` i `findSearchedPage` opisuje cztery teksty. Zmierzone kształty:

```sql
-- E: wiersze matching (SEARCH_TARGET_ROWS)
SELECT t.post_id AS id, t.published_at, true AS investment
FROM (SELECT t.post_id, t.published_at <MATCHING_TARGETS> GROUP BY t.post_id, t.published_at) t
CROSS JOIN LATERAL (SELECT 1 FROM posts p WHERE p.id = t.post_id AND <SEARCH_WORDS> OFFSET 0) found

-- G: początek SEARCH_TARGET_FEED_INDEXED, potem SEARCH_PAGE_END
WITH searched AS MATERIALIZED (<SEARCH_INDEXED_ROWS>),
matching AS MATERIALIZED (SELECT s.id, s.published_at, s.investment FROM searched s
  WHERE EXISTS (SELECT 1 FROM post_targets t WHERE t.post_id = s.id
    AND (CAST(:kind AS text) IS NULL OR t.kind = CAST(:kind AS text))
    AND (CAST(:direction AS text) IS NULL OR t.direction = CAST(:direction AS text)))
```

#### 3. JIT na połączeniach API

**File**: `szczur-radar-api/src/main/resources/application.properties`

**Intent**: Zapytania API są krótkie, a kompilacja JIT dokłada do nich ok. 100 ms i przenosi `na` z samym rodzajem ponad próg.

**Contract**: `spring.datasource.hikari.data-source-properties.options=-c jit=off`, obok `socketTimeout`, z komentarzem w stylu sąsiednich: powód, dowód, i że ustawienie jest tutaj, nie w URL, więc obejmuje też Testcontainers i polecenia operatora.

#### 4. Testy

**Files**: `PostFilterTest.java`, `PostRepositoryQueriesTest.java`, `PostRepositoryIT.java` w `szczur-radar-api/src/test/java/pl/szczurradar/api/posts/`; nowy `szczur-radar-api/src/test/java/pl/szczurradar/api/persistence/DatabaseSessionIT.java`

**Intent**: Przypiąć regułę wyboru, oba teksty i równość wyników z regułą policzoną w Javie.

**Contract**:

- `PostFilterTest`: `searchesByWordFirst()` prawdziwe dla samego rodzaju i samego kierunku; fałsz dla obu naraz, z `q`, z `target`, z każdą z dwóch granic dat osobno, bez warunku celu, bez wyszukiwania i bez słowa dla indeksu.
- `PostRepositoryQueriesTest`: pełny tekst `SEARCH_TARGET_FEED` i `SEARCH_TARGET_FEED_INDEXED`; para `_OLDEST` nowego tekstu w mapie `OLDEST`.
- `PostRepositoryIT`: `eachSearchTextGivesThePageAndTheCountsOfThePostsWithEveryWord` obejmuje każdy z czterech tekstów w obu kolejnościach i zakresach (G przez sam rodzaj i przez sam kierunek); komentarze o „three texts” w tej klasie (Javadoc i koniec testu) mówią o czterech. Osobne przypadki:
  - post z dwoma pasującymi celami liczy się raz (w E i w G);
  - rodzaj jednego celu i kierunek innego nie dają trafienia (E);
  - granice dat działają w E (od włącznie, do wyłącznie), także z samym rodzajem;
  - post bez faktów oceny nie wchodzi do wyniku.
- `DatabaseSessionIT`: `SHOW jit` przez `DataSource` aplikacji daje `off`.

#### 5. Sonda na nowym kodzie

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java`, raport `context/changes/search-target-feed-cost/evidence/read-cost-after.md`

**Intent**: Mierzyć to, co wysyła aplikacja, i porównać z bazą.

**Contract**: `search(...)` wybiera tekst przez `searchesByWordFirst()` i wiąże wartości jak repozytorium. `connect(...)` bierze `options` z `application.properties` na ścieżce klas, żeby sonda i aplikacja nie rozjechały się. Opis tras w raporcie wymienia nowy tekst i stan JIT. Pod raportem tabela „przed / po” dla wszystkich tras z warunkiem celu i ocena pozostałych.

Gdy trasa w bramce przekracza 450 ms w dwóch biegach na wolnej maszynie, zatrzymaj się i pokaż właścicielowi wynik. Nie podnoś progu ani nie zwalniaj trasy.

### Success Criteria:

#### Automated Verification:

- Testy jednostkowe i integracyjne przechodzą: `./mvnw -B verify`
- Testy mutacyjne rdzenia przechodzą: `./mvnw -B -Pmutation test`
- Każdy z dwóch tekstów raz zepsuty ręcznie (G bez warunku kierunku, E bez `GROUP BY`) daje czerwony `PostRepositoryIT`, potem zmiana jest cofnięta
- Sonda z progiem jest zielona: `./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450 -Dcost.out=../context/changes/search-target-feed-cost/evidence/read-cost-after.md` kończy się kodem 0
- Raport „po” pokazuje JIT wyłączony, a żadna trasa bez wyszukiwania z warunkiem celu nie wzrosła względem „przed” jednocześnie o ponad 25 % i 25 ms (przy przekroczeniu rozstrzyga drugi bieg)

**Odstępstwo (2.5), przyjęte przez właściciela 2026-12-16:** jedna trasa, „Lista, rzadki `target` i tydzień dat”, przekroczyła to kryterium w obu biegach (plan ogólny z ok. 49 do ok. 82 ms). Zostaje daleko od progu 450 ms. Szczegóły: `evidence/read-cost-after.md`.

---

## Phase 3: Dokumentacja i PR

### Overview

Dokumenty opisują cztery teksty i nowy wynik, a PR jest gotowy do merge'u przez właściciela.

### Changes Required:

#### 1. README sondy

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/README.md`

**Intent**: Usunąć nieaktualny opis „The slowest route in the gate” i powiedzieć, dlaczego kształty są takie.

**Contract**: Sekcja „Search routes” wymienia cztery teksty i nowe trasy. Akapit o najwolniejszej trasie dostaje nowe liczby, odrzucone kształty (wzorzec w podzapytaniu: niestabilny plan; `EXISTS` z barierą: JIT) i link do dowodów. Opis połączeń mówi o `jit=off`. Wzmianka o #217 w akapicie `target-exact-feed-filter` przestaje mówić „as before”.

#### 2. Zasady repozytorium

**File**: `REPOSITORY_GUIDELINES.md`

**Intent**: Agent czytający zasady ma znać regułę wyboru i powód wyłączonego JIT.

**Contract**: W opisie `posts` „`findSearchedPage` has three texts” staje się czterema, z regułą wyboru i listą `_OLDEST` uzupełnioną o nowy tekst. Jedno zdanie o `jit=off` przy `PG*` lub persistence. W opisie `ReadCostProbe` nowe trasy w bramce. Zmiany w miejscu, bez rozbudowy pliku ponad potrzebę.

#### 3. Runbook wdrożenia

**File**: `context/deployment/deploy-plan.md`

**Intent**: Opisać zmianę, weryfikację po merge'u i wycofanie.

**Contract**: Nowa sekcja po `target-exact-feed-filter`, w jej układzie: Status prawdziwy po merge'u („delivered by PR #N; production verification and closure in issue #217”), „What changes”, „Runbook — after the merge”, „Rollback”. Runbook: CI na `main`, `/api/ready` 200, start API bez ERROR, potem po zalogowaniu właściciela trzy wyszukiwania (`jest` z rodzajem i kierunkiem, dziesięć słów z rodzajem, `na` z rodzajem) z czasem odpowiedzi i licznikami w issue. Wycofanie to revert commita, bez danych do cofania. W sekcji S-56 przy opisie trzech tekstów i kosztu `**Update**` z odesłaniem.

#### 4. PR i issue

**Intent**: Zostawić gałąź gotową do przeglądu i nie zgubić problemu wielu częstych słów.

**Contract**: Jeden PR z `feature/search-target-feed-cost`, treść z `Refs #217` i tabelą „przed / po”. Komentarz w issue #217 z id zmiany, gałęzią i PR. Nowe issue o koszcie wyszukiwania wielu częstych słów, z liczbami z `reviews/plan-review.md` (F2), także bez warunku celu, i z uwagą, że dziesięć słów sondy jest po angielsku (11 % postów). Merge robi właściciel.

### Success Criteria:

#### Automated Verification:

- Dokumenty nie mówią już o trzech tekstach wyszukiwania jako stanie obecnym: `grep -nE "three texts|between the three" REPOSITORY_GUIDELINES.md szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/README.md szczur-radar-api/src/test/java/pl/szczurradar/api/posts/PostRepositoryIT.java` nic nie zwraca
- CI na PR jest zielone: `gh pr checks <N>`
- W PR env `/api/ready` na publicznym adresie odpowiada 200, więc baza Railway przyjmuje połączenia z `jit=off`
- Issue o koszcie wielu częstych słów istnieje i jest podlinkowane w PR: `gh issue view <M>`

#### Manual Verification:

- Właściciel akceptuje tabelę „przed / po” i przejście na cztery teksty przed merge'em

---

## Testing Strategy

### Unit Tests:

- `PostFilterTest`: cała reguła `searchesByWordFirst()`; PIT pilnuje warunków granicznych.
- `PostRepositoryQueriesTest`: dokładne teksty E i G oraz ich wersje od najstarszych.

### Integration Tests:

- `PostRepositoryIT`: wyniki czterech tekstów równe regule policzonej w Javie na tych samych postach.
- `DatabaseSessionIT`: JIT wyłączony na połączeniu aplikacji.
- Istniejące `PostsApiIT` i `PrEnvScenariosIT` przechodzą bez zmian: odpowiedź API się nie zmienia.

### Manual Testing Steps:

1. Przejrzeć tabelę „przed / po” w `evidence/read-cost-after.md`.

## Performance Considerations

Oczekiwane gorsze mediany (psql, 204 tys. postów sondy; sonda przez JDBC ma je potwierdzić):

| Trasa | Dziś | Po zmianie |
| --- | ---: | ---: |
| `jest`, rodzaj i kierunek (#217) | 386 ms | ok. 195–215 ms |
| dziesięć słów, rodzaj i kierunek | 597 ms | ok. 235 ms |
| dziesięć słów, sam rodzaj | 595 ms | ok. 402 ms |
| `jest`, sam rodzaj | 387 ms | ok. 176 ms |
| `zabka`, rodzaj i kierunek | 397 ms | ok. 192 ms |
| `jest`, częsty `target` | 351 ms | ok. 114 ms |
| `market`, rzadkie `q` | 94 ms | ok. 91 ms |
| `na`, rodzaj i kierunek | 383 ms | ok. 192 ms |
| `na`, sam rodzaj | 416 ms | ok. 350 ms |
| `nie`, rodzaj i kierunek | 397 ms | ok. 203 ms |
| `nie`, sam rodzaj | 416 ms | ok. 396 ms |

Koszt E rośnie z liczbą postów pasujących celów, a G z liczbą postów ze słowem. Najmniej zapasu do progu, ok. 11–12 %, mają dziesięć słów z samym rodzajem i `nie` z samym rodzajem.

## Migration Notes

Bez migracji i zmiennych środowiskowych. Wycofanie to revert commita.

## References

- Research: `context/changes/search-target-feed-cost/research.md` (obowiązuje sekcja „Uzupełnienie z planowania”)
- Dowody: `context/changes/search-target-feed-cost/evidence/explain/README.md`
- Przegląd planu z pomiarami reguły: `context/changes/search-target-feed-cost/reviews/plan-review.md`
- Issue: #217
- Podobna zmiana: `context/archive/2026-12-15-target-exact-feed-filter/plan.md`
- Odrzucony Fix A: `context/archive/2026-12-10-post-content-search/reviews/impl-review.md:39-63`

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: Sonda — brakujące trasy i pomiar bazowy

#### Automated

- [x] 1.1 Sonda mierzy osiem nowych tras i zapisuje raport: `./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.out=../context/changes/search-target-feed-cost/evidence/read-cost-before.md` kończy się kodem 0 — a9ff68e5
- [x] 1.2 Raport ma osiem nowych tras z oznaczeniem „w bramce”, a poza bramką są nadal dokładnie trzy — a9ff68e5
- [x] 1.3 Testy jednostkowe przechodzą: `./mvnw -B test` — a9ff68e5

### Phase 2: Zapytania, reguła wyboru i JIT

#### Automated

- [x] 2.1 Testy jednostkowe i integracyjne przechodzą: `./mvnw -B verify` — 90f287e1
- [x] 2.2 Testy mutacyjne rdzenia przechodzą: `./mvnw -B -Pmutation test` — 90f287e1
- [x] 2.3 Każdy z dwóch tekstów raz zepsuty ręcznie (G bez warunku kierunku, E bez `GROUP BY`) daje czerwony `PostRepositoryIT`, potem zmiana jest cofnięta — 90f287e1
- [x] 2.4 Sonda z progiem jest zielona: `./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450 -Dcost.out=../context/changes/search-target-feed-cost/evidence/read-cost-after.md` kończy się kodem 0 — 90f287e1
- [x] 2.5 Raport „po” pokazuje JIT wyłączony, a żadna trasa bez wyszukiwania z warunkiem celu nie wzrosła względem „przed” jednocześnie o ponad 25 % i 25 ms (przy przekroczeniu rozstrzyga drugi bieg) — 90f287e1

### Phase 3: Dokumentacja i PR

#### Automated

- [x] 3.1 Dokumenty nie mówią już o trzech tekstach wyszukiwania jako stanie obecnym: `grep -nE "three texts|between the three" REPOSITORY_GUIDELINES.md szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/README.md szczur-radar-api/src/test/java/pl/szczurradar/api/posts/PostRepositoryIT.java` nic nie zwraca — 9ae688c1
- [x] 3.2 CI na PR jest zielone: `gh pr checks <N>` — 9ae688c1
- [x] 3.3 W PR env `/api/ready` na publicznym adresie odpowiada 200, więc baza Railway przyjmuje połączenia z `jit=off` — 9ae688c1
- [x] 3.4 Issue o koszcie wielu częstych słów istnieje i jest podlinkowane w PR: `gh issue view <M>` — 9ae688c1

#### Manual

- [x] 3.5 Właściciel akceptuje tabelę „przed / po” i przejście na cztery teksty przed merge'em — 986d08db
