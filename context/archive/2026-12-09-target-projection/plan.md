# Fakty z oceny dla listy postów i katalogu celów (target-projection) — plan implementacji

## Overview

Lista postów i katalog celów liczą dziś przy każdym żądaniu „najnowszą ocenę `ok`” każdego posta i rozpakowują jej JSON. Po tej zmianie ocena `ok` zapisuje raz, w swojej transakcji, dwa fakty: znacznik „post inwestycyjny” na poście i wiersze celów posta w nowej tabeli. Lista i katalog czytają te fakty. Odpowiedzi API, ekran, mock i pliki kontraktu się nie zmieniają.

Miara (frame, ustalona przez właściciela): ok. 1 s czasu serwera na trasę ekranu, na rozgrzanym API, na produkcji, także przy ok. 200 tys. ocenionych postów. Zmiana ma wejść przed S-58, żeby karta celu i przegląd dnia (S-59) czytały już fakty.

Źródła prawdy:
- `context/changes/target-projection/frame.md` (problem, miara, zakres, liczby z produkcji z 2026-12-09).
- `context/foundation/prd.md:327` (brak sztywnego wymogu czasu odpowiedzi), FR-007, FR-011a, FR-037, FR-038, FR-039.
- `context/foundation/llm-assessment/contract-v2.md:359` (D15: post spoza zakresu inwestycyjnego nie ma celów).
- `context/foundation/roadmap.md:483` (pozycja „Wydajność filtra feedu przy dużej liczbie postów” w „Parked”), S-58 i S-59 (:135–136).

## Current State Analysis

- **Odczyt.** `posts/PostRepository.java`:
  - `LATEST_OK` (:159) to `CROSS JOIN LATERAL` po `assessments` z `ORDER BY assessed_at DESC, id DESC LIMIT 1`. Używają go `FEED` (:171), `FEED_PAGE` (:200), `FEED_COUNTS` (:204), `TARGET_STANCES` (:253) i `PERIOD_COUNTS` (:282).
  - Reguła zakresu `INVESTMENT` (:193) czyta `result_source` i `output ->> 'relevance'` najnowszej oceny.
  - Filtr celu to `EXISTS` po `jsonb_array_elements(latest.output -> 'targets')` z `ILIKE … ESCAPE '!'` na `anchor.quote`.
  - Druga kopia reguły „najnowsza ocena `ok`” to `AssessmentRepository.findLatestOk` (`posts/AssessmentRepository.java:28–41`); używa jej `PostController` (:128, :139) dla ocen postów ze strony.
- **Katalog.** `posts/TargetCatalog.page` czyta strumień `TARGET_STANCES` (500 wierszy naraz) do `posts/TargetTally`, który liczy klucz celu przez `text/AnchorText.normalize` i grupuje, filtruje, sortuje i stronicuje w Javie. To jedyna definicja klucza; SQL nie ma jej kopii.
- **Zapis.** Ocenę zapisuje tylko `pipeline/state/PostTransitions.record` (:93–112), wołane z `pipeline/assess/ConcurrentAssessmentDispatcher.java:312`. W jednej transakcji robi warunkowy `UPDATE posts` i `assessments.save`. Wyjątek z `record` dispatcher liczy jako błąd techniczny posta.
- **Etap `assessed` jest końcowy.** `claim` bierze post tylko ze `stored` albo `failed`, `restore` tylko z `dead`. Post dostaje więc przez kod najwyżej jedną ocenę `ok`. Baza tego nie wymusza, a testy celowo budują stany nieosiągalne: dwie oceny `ok`, post `failed` z oceną `ok`, post `assessed` bez oceny `ok`.
- **Start serwera.** `pipeline/PipelineStartupRecovery` (`SmartInitializingSingleton`, tylko w serwerze) działa przed otwarciem portu; błąd loguje i zgłasza jako `RECOVERY_FAILED`, a serwer startuje dalej. Komenda `migrate` (pre-deploy Railway) otwiera kontekst bez serwera, więc ten komponent w niej nie istnieje.
- **Testy.** Prawie wszystkie IT listy i katalogu wstawiają oceny przez `posts/PostSeeds` (`ok` :105–114, `prefiltered` :120–124), z pominięciem `record`. `PostsApiIT:159` zmienia zapisaną ocenę surowym SQL po wstawieniu. `TargetsApiIT:310` wstawia nieznany rodzaj celu i oczekuje błędu przy odczycie.
- **Liczby z produkcji (frame, 24 326 ocenionych postów).** `/api/targets?period=30d` trwa 664–850 ms, z czego baza ok. 459 ms. `FEED_COUNTS` trwa 180–239 ms, z filtrem `q` 276–387 ms.
- **Pomiar planistyczny (2026-12-09).** Jednorazowa baza Postgres 18 z 1 CPU, poza repozytorium, 196 tys. ocenionych postów, okno 30 dni: 21,4 tys. wierszy celów i 7,8 tys. kluczy. Dzisiejsze zapytania wyszły na niej ok. 4 razy szybciej niż na produkcji w tym samym oknie, więc szacunek dla produkcji to czas lokalny × 4. Liczby są w „Performance Considerations”; surowych wyników nie ma w repozytorium, faza 1 odtwarza pomiar sondą.

## Desired End State

- Każdy post `assessed` z oceną `ok` ma `posts.investment` (`true` albo `false`), a post inwestycyjny ma swoje cele w `post_targets`. Post bez faktów nie jest w żadnym zakresie listy.
- `GET /api/posts` i `GET /api/targets` zwracają te same odpowiedzi co przed zmianą dla tych samych danych. Istniejące IT listy i katalogu przechodzą bez zmiany oczekiwanych odpowiedzi, poza jednym testem opisanym w fazie 3.
- `PostRepository.LATEST_OK` nie istnieje. Reguła „najnowsza ocena `ok`” ma w kodzie jedno miejsce: `AssessmentRepository.findLatestOk`.
- Sonda w repozytorium mierzy trasy listy i katalogu na danych o kształcie produkcji przy ok. 200 tys. postów. Każda trasa mieści się w 250 ms lokalnie, co odpowiada ok. 1 s na produkcji.
- Miara jest zapisana w PRD jako datowane doprecyzowanie, a runbook w `deploy-plan.md` opisuje sprawdzenie na produkcji po merge'u.

Weryfikacja: `./mvnw -B verify`, `./mvnw -B -Pmutation test`, `tools/db-backup/test.sh`, sonda z progiem i porównanie odpowiedzi w środowisku PR przed zmianą i po niej.

### Key Discoveries:

- Fakty da się wyprowadzić w samym SQL z zapisanego wiersza oceny, więc backfill ok. 25 tys. ocen jest zwykłą migracją Flyway.
- Liczenie klucza celu w Javie to ok. 5 ms z 52 ms całego żądania katalogu 30 dni. Zapisany klucz nie jest potrzebny do miary.
- Filtr po kopii cytatu zapisanej małymi literami (`lower()` tej samej bazy) daje ten sam wynik co `ILIKE` i skanuje 300 tys. wierszy celów w ok. 14 ms; `ILIKE` potrzebuje 101–116 ms. `pg_trgm` nie jest potrzebne.
- Plan ogólny (tak baza planuje zapytania aplikacji po kilku wykonaniach) psuje złączenie celów z postami: liczniki z szerokim `q` 622 ms, strona z `q` bez trafień 460 ms lokalnie. Odczyt z samej tabeli celów jest przewidywalny: jedno przejście sekwencyjne, 20–160 ms lokalnie.
- `posts.published_at` jest kolumną zapisywaną raz (`PostColumnsIT.SET_ONCE`, `pipeline/state/PostColumnsIT.java:78`), więc jej kopia przy celu się nie zestarzeje.
- Testy, które wstawiają `not_investment_related`, mają puste cele (`PostsApiIT:1089`, `TargetsApiIT:336`), czyli trzymają D15.

## What We're NOT Doing

- Nie zapisujemy klucza celu. Liczy go dalej `AnchorText.normalize` przy żądaniu.
- Nie budujemy gotowych agregatów (liczników dziennych, tabel na klucz) ani pamięci podręcznej w procesie.
- Nie dodajemy `pg_trgm` ani żadnego indeksu na `post_targets` poza kluczem głównym.
- Nie zmieniamy odpowiedzi API, plików kontraktu, `dev/mock-api.js` ani niczego w `szczur-radar-web`.
- Nie zmieniamy znaczenia filtra `q`: dalej podciąg surowego cytatu bez rozróżniania wielkości liter, bez usuwania znaków diakrytycznych.
- Nie budujemy karty celu (S-58) ani przeglądu dnia (S-59). Dane strony tych ekranów (teza, jej rodzaj i cytat, „(ostrożnie)”) zostają do odczytu z JSON ocen kilku postów ze strony.
- Nie zmieniamy `AssessmentRepository.findLatestOk` ani sposobu, w jaki `PostController` wczytuje oceny postów ze strony.
- Nie skracamy budzenia API po uśpieniu (poza miarą według frame).
- Nie stroimy autovacuum i nie piszemy migracji wstecznej.

## Implementation Approach

Jedna gałąź `feature/target-projection`, jeden PR i jedno issue `target-projection: …`, założone na początku fazy 1 (`REPOSITORY_GUIDELINES.md`, „Workflow”). Kolejność faz daje pomiar przed zmianą i po niej z tej samej sondy oraz próbę backfillu na prawdziwych ocenach: środowisko PR powstaje w fazie 1 na schemacie V16, dostaje oceniony dzień, a migracja V17 z fazy 2 przelicza te oceny.

Decyzje projektowe:

1. **Fakty są dwa i dosłowne.** `posts.investment` (wynik reguły zakresu) oraz `post_targets`: jeden wiersz na cel z cytatem, rodzajem, kierunkiem, kopią cytatu małymi literami i kopią dnia publikacji posta. Wszystko wynika wprost z wiersza oceny i posta.
2. **Cele ma tylko post inwestycyjny w etapie `assessed`.** To reguła D15 kontraktu przeniesiona na fakty. Dzięki niej odczyt z filtrem celu czyta samą tabelę celów, a liczba trafień jest ta sama w obu zakresach.
3. **Jedno polecenie wyprowadza fakty** z wiersza oceny w SQL. Używają go zapis oceny, uzupełnianie przy starcie i helper testów. Migracja ma własną, zamrożoną kopię do backfillu, a test backfillu porównuje jej wynik z wynikiem kodu.
4. **Fakty zapisuje się raz.** Kod produkcyjny ich nie usuwa ani nie nadpisuje, więc `post_targets` w kopii zapasowej jest tabelą liczoną.
5. **Zapis w jednej transakcji** (decyzja właściciela): ocena i fakty zapisują się razem albo wcale; błąd wraca post do kolejki jako błąd techniczny.
6. **Uzupełnianie przy starcie serwera** zamyka okno deployu, w którym stary egzemplarz API zapisał ocenę bez faktów.

## Critical Implementation Details

**Kolumna generowana.** Postgres 18 tworzy kolumny generowane domyślnie jako wirtualne. Kopia cytatu małymi literami musi mieć jawne `STORED`; wirtualna liczyłaby `lower()` przy każdym wierszu skanu i filtr nie zyskałby nic.

**Wzorzec filtra.** Wzorzec `q` zamienia na małe litery baza, tą samą funkcją co kolumna generowana, i robi to raz na zapytanie (podzapytanie skalarne), nie w Javie i nie przy każdym wierszu. `lower()` na parametrze w planie ogólnym liczy się przy każdym wierszu: 86–106 ms zamiast ok. 20 ms.

**Osobne teksty zapytań.** Odczyt z filtrem celu i bez niego to osobne teksty SQL wybierane w Javie. Jeden tekst z przełącznikiem `parametr IS NULL OR EXISTS (…)` daje w planie ogólnym sondę po celach dla każdego posta.

**Kolejność w `record`.** Najpierw warunkowy `UPDATE posts` (etap `assessed`), potem `assessments.saveAndFlush(assessment)`, na końcu fakty. Sam `save` nie wystarczy: `Assessment` ma `@GeneratedValue(strategy = UUID)` (`Assessment.java:60–62`), więc `save` robi `persist` i odkłada `INSERT` do flush, a polecenie faktów idzie przez `JdbcClient`, który omija auto-flush Hibernate'a i nie zobaczyłby oceny. Polecenie faktów wymaga etapu `assessed`.

**Kolejność w migracji.** Backfill ustawia `posts.investment` przed wstawieniem celów i przed dodaniem ograniczenia wiążącego znacznik z etapem; wymiana indeksu dzieje się w tej samej transakcji Flyway.

## Faza 1: Sonda i punkt odniesienia

### Overview

Sonda pomiarowa na danych o kształcie produkcji mierzy trasy listy i katalogu tak, jak wysyła je aplikacja. Zapisuje wynik dzisiejszego kodu i kalibrację przelicznika. Środowisko PR dostaje oceniony dzień i zapisane odpowiedzi odniesienia.

### Changes Required:

#### 1. Sonda kosztu odczytu

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java` (nowy; zastępuje i usuwa `FeedScopeCostProbe.java`), `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/README.md` (:15, :198–211), `szczur-radar-api/pom.xml` (:219–221, komentarz profilu)

**Intent**: Stara sonda ma 270 postów dziennie i 401 kluczy, a zapytania wpisuje jako literały, więc mierzy inny plan niż aplikacja. Nowa sonda daje powtarzalny pomiar tras przy ok. 200 tys. postów i jest bramką miary w fazie 3.

**Contract**:
- Uruchomienie: `./mvnw -Pmeasurement test -Dtest=ReadCostProbe [-Dcost.out=<plik>] [-Dcost.threshold=<ms>]`. Znacznik `measurement`, bez Springa, Postgres 18 z Testcontainers ograniczony do 1 CPU, schemat z migracji Flyway.
- Dane: ok. 204 tys. postów po 480 dziennie wstecz od stałego dnia warszawskiego. Udziały: 2 % nieocenionych, 8 % odsianych prefiltrem, 12 % `not_investment_related`, 25 % inwestycyjnych bez celów, 55 % z 1–6 celami. Cytaty: 23 % jednorazowych fraz, reszta z 3000 nazw o rozkładzie potęgowym w czterech pisowniach. Wiersz oceny ma rozmiar produkcyjny (`output` ok. 600 B), ok. 3 % postów ma drugą, nieudaną próbę.
- Sonda sama sprawdza kształt: okno 30 dni ma 19–24 tys. wierszy celów i 6,5–8,5 tys. kluczy (produkcja: 21 867 i 7 583); inaczej test jest czerwony.
- Stan bazy przed pomiarem: `VACUUM ANALYZE`, po nim zmiana najnowszych 20 % postów (najgorszy stan mapy widoczności).
- Zapytania to stałe `PostRepository` z wartościami, które wiążą `findAssessedPage`, `findTargetStances` i `countPublishedIn`. Idą jako parametry polecenia przygotowanego po stronie serwera. Każda trasa jest mierzona w dwóch trybach planu, na połączeniu z `SET plan_cache_mode = force_custom_plan` i osobno z `force_generic_plan`: przy domyślnym trybie pgjdbc przygotowuje polecenie na serwerze dopiero po 5. wykonaniu, a Postgres rozważa plan ogólny po 5 kolejnych planach niestandardowych, więc krótka seria mierzyłaby głównie plan niestandardowy, a połączenia puli na produkcji wykonują plan ogólny. W każdym trybie 3 wykonania rozgrzewki i 10 mierzonych; raport podaje medianę i maksimum obu trybów.
- Trasy listy: bez filtra w obu zakresach; rzadkie `q` (ok. 2 % celów); `q` bez trafień; szerokie `q` (dwie litery); rodzaj z kierunkiem; `q` z tygodniem dat; daleka strona bez filtra (od 100 000. wyniku) i z rzadkim `q` (strona 40). Trasa to strona razem z licznikami.
- Trasy katalogu: 30 dni, 7 dni oraz 30 dni z `q` i kolejnością po nazwie. Trasa to strumień wierszy, `TargetTally`, pierwsza strona i liczniki okresu, bez HTTP i JSON.
- Raport w markdown: nagłówek środowiska (wersja Postgresa, limit CPU, liczby wierszy, kształt okna) i tabela tras. Z `-Dcost.threshold` test jest czerwony dla każdej trasy, której gorsza z dwóch median (plan niestandardowy, plan ogólny) przekracza próg, i wymienia je.

#### 2. Punkt odniesienia i kalibracja

**File**: `context/changes/target-projection/evidence/read-cost-before.md` (nowy)

**Intent**: Wynik dzisiejszego kodu jest dowodem „przed” i jedyną okazją do kalibracji: po fazie 3 dzisiejszych zapytań już nie ma.

**Contract**: Raport sondy na kodzie sprzed zmiany odczytu oraz wiersz kalibracji: stosunek czasów z produkcji (frame: `TARGET_STANCES` 30 dni 327–372 ms, `PERIOD_COUNTS` 105–158 ms) do czasów sondy tych samych zapytań. Przelicznik poza przedziałem 3–5 zatrzymuje pracę i wraca do właściciela, bo próg 250 ms zakłada 4.

#### 3. Odpowiedzi odniesienia ze środowiska PR

**File**: `context/changes/target-projection/evidence/pr-env-before.md` (nowy)

**Intent**: Środowisko PR powstaje na schemacie V16. Dzień oceniony starym kodem daje prawdziwe oceny, które przeliczy migracja V17, i odpowiedzi do porównania po fazach 2 i 3.

**Contract**: Agent zakłada jednorazowe konto admina (link i hasło tylko w zmiennych powłoki) i uruchamia przebieg jednego dnia, nie starszego niż D-2, żeby ten dzień został w oknie 30 dni katalogu aż do porównania w fazie 3. Po końcu przebiegu wysyła żądania: `GET /api/posts` z jawnymi `from` i `to` w obu zakresach, z `q` trafiającym i nietrafiającym, z rodzajem i kierunkiem, oraz `GET /api/targets?period=30d` w obu zakresach. Dla każdego żądania zapisuje jego adres, SHA-256 ciała odpowiedzi, liczniki zakresu i liczbę pozycji. Skrót `/api/targets` liczy się po usunięciu pól `from` i `to`, bo okno kończy się wczoraj i przesuwa codziennie. Porównania w fazach 2 i 3 idą po tych skrótach. Ciała odpowiedzi zostają lokalnie, poza repozytorium. Plik nie zawiera treści postów (tytułów, tekstu, autorów), sekretów ani adresu konta: repozytorium jest publiczne.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi w całości: `./mvnw -B verify` z `szczur-radar-api/`
- Sonda zapisuje raport punktu odniesienia wszystkich tras przy ok. 200 tys. postów w `evidence/read-cost-before.md`
- Okno 30 dni sondy ma kształt produkcji (19–24 tys. wierszy celów, 6,5–8,5 tys. kluczy)
- Przelicznik produkcja/sonda zapisany w dowodzie mieści się w przedziale 3–5
- Środowisko PR ma oceniony dzień, a jego odpowiedzi odniesienia są w `evidence/pr-env-before.md`

---

## Faza 2: Zapis faktów

### Overview

Schemat, backfill, zapis faktów z oceną `ok` i uzupełnianie przy starcie. Odczyty zostają na starych zapytaniach, więc odpowiedzi API się nie zmieniają.

### Changes Required:

#### 1. Migracja V17

**File**: `szczur-radar-api/src/main/resources/db/migration/V17__post_facts.sql` (nowy)

**Intent**: Dodaje miejsce na fakty i wypełnia je dla istniejących ocen, żeby po deployu każdy oceniony post miał fakty bez pracy w Javie.

**Contract**:
- `posts.investment boolean NULL`: `NULL` znaczy „brak faktów”. Ograniczenie `CHECK`: znacznik ma wartość tylko w etapie `assessed`.
- `post_targets`: `post_id` (klucz obcy do `posts` z `ON DELETE CASCADE`), `ordinal` (pozycja celu w ocenie), `published_at` (kopia z posta), `quote`, `quote_lower` (`GENERATED ALWAYS AS (lower(quote)) STORED`), `kind` i `direction` z `CHECK` równym wartościom enumów `TargetKind` i `Direction`. Klucz główny `(post_id, ordinal)`, wszystkie kolumny `NOT NULL`, bez innych indeksów.
- `ix_posts_stage_published` zostaje wymieniony na indeks o tych samych kluczach z `INCLUDE (investment)`, żeby liczniki listy szły samym indeksem.
- Backfill: każdy post `assessed` z oceną `ok` dostaje `investment` według reguły zakresu (`result_source <> 'prefilter'` i `relevance` różne od `not_investment_related`) ze swojej najnowszej oceny `ok` (`assessed_at DESC, id DESC`). Post inwestycyjny dostaje wiersze celów tej oceny. Post w innym etapie i post bez oceny `ok` zostają bez faktów.

#### 2. Polecenie faktów

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFacts.java` (nowy)

**Intent**: Jedno miejsce w kodzie, które wyprowadza fakty z oceny. Dzięki niemu zapis, uzupełnianie i testy nie mają własnych kopii reguły zakresu ani kształtu celu.

**Contract**:
- `project(postId, assessmentId)`: dla posta w etapie `assessed` bez faktów i jego oceny `ok` ustawia `posts.investment`, a dla posta inwestycyjnego wstawia jego cele z kopią `published_at`. Zwraca, czy zapisało fakty; nie zmienia `updated_at`. Post, który już ma fakty, nie jest w etapie `assessed` albo nie ma takiej oceny `ok`, zostaje bez zmian.
- `projectMissing()`: dla każdego posta `assessed` bez faktów bierze najnowszą ocenę `ok` z `AssessmentRepository.findLatestOk` i woła `project`. Zwraca liczbę postów, które dostały fakty; post bez oceny `ok` pomija.
- Reguła zakresu przenosi się tutaj z `PostRepository.INVESTMENT` (w tej fazie stała odczytu jeszcze zostaje, znika w fazie 3).

#### 3. Zapis z oceną

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/state/PostTransitions.java` (:93–112)

**Intent**: Ocena `ok` i jej fakty mają być zapisane razem albo wcale, żeby oceniony post nigdy nie znikał z listy.

**Contract**: `record` zapisuje ocenę przez `assessments.saveAndFlush` (zamiast `save`, zob. „Kolejność w `record`”) i po ocenie `ok` woła `PostFacts.project` w tej samej transakcji. Wynik „nie zapisano” albo wyjątek bazy przerywa transakcję wyjątkiem: nie zostaje ani ocena, ani zmiana etapu, a dispatcher liczy błąd techniczny posta jak przy każdym błędzie zapisu. Ocena nieudana nie zapisuje faktów. Sygnatura `record` się nie zmienia.

#### 4. Uzupełnianie przy starcie

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/PipelineStartupRecovery.java`, `szczur-radar-api/src/main/java/pl/szczurradar/api/alerts/AlertEvent.java`

**Intent**: W trakcie deployu stary egzemplarz API może zapisać ocenę bez faktów. Taki post zniknąłby z listy, więc start serwera uzupełnia braki.

**Contract**: Po odzyskaniu przebiegów, także gdy ono się nie udało (dziś `recover()` wraca wtedy wcześnie), w osobnej transakcji woła `PostFacts.projectMissing()` i loguje liczbę uzupełnionych postów, gdy jest większa od zera. Błąd loguje (ERROR) i zgłasza nową stałą `AlertEvent.POST_FACTS_FAILED`, której opis mówi, co sprawdzić: ocenione posty bez faktów nie są na liście ani w katalogu, dostaną je przy następnym starcie, szczegóły w logu API. Tak każe reguła `pipeline/CLAUDE.md` dla nowej ścieżki błędu. Opis `RECOVERY_FAILED` odsyła do zawieszonego przebiegu, a kolejka odrzuciłaby drugie zdarzenie tego samego rodzaju bez przebiegu w oknie 10 min. Błąd nie zatrzymuje startu i nie cofa odzyskania przebiegów. Działa tylko w serwerze, przed otwarciem portu, jak reszta komponentu.

#### 5. Strażnicy schematu i kopia zapasowa

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/pipeline/state/PostColumnsIT.java`, `.../persistence/ClosedSetsIT.java`, `.../persistence/ClosedSetsGuard.java`, `.../MigrationsIT.java` (:38), `tools/db-backup/tables.sh`, `tools/db-backup/test.sh` (:520)

**Intent**: Nowa kolumna, tabela i zbiory wartości muszą przejść istniejące bramki, które pilnują każdej kolumny `posts`, każdego `CHECK` i każdej tabeli w kopii zapasowej.

**Contract**:
- `PostColumnsIT`: `investment` należy do `STATE`; każdy scenariusz podaje jego wartość po przejściu (`NULL` wszędzie poza `record` z oceną `ok`: `false` dla prefiltra, `true` dla oceny modelu z celami). Dziś jest jeden scenariusz `record ok`, z oceną prefiltra (`:100–103`, `:314–316`), więc dochodzi drugi: ocena modelu z celami, wynik `true`. Komentarz klasy (`:57–59`: zapisy `PostTransitions` to jedyne `UPDATE`-y `posts`) wymienia `PostFacts` jako drugi zapis, tylko kolumny `investment`.
- `ClosedSetsIT`: wpisy rejestru dla `post_targets.kind` (`TargetKind`) i `post_targets.direction` (`Direction`). Rejestr bierze dziś wartości enuma tylko z jego `@Converter` (`ClosedSetsGuard.java:247`), a jedyny wyjątek to zaszyte `pipeline_runs.sources` (`ClosedSetsIT.java:332`). Te enumy nie mają konwerterów, więc `StoredEnum` dostaje źródło wartości z `value()` enuma dla kolumny zapisywanej tylko przez SQL (uogólnienie wyjątku `sources()`). Ograniczenie wiążące `investment` z etapem nie trafia do `NOT_A_VALUE_LIST`: strażnik czyta je jako parę kolumna–literał (`stage = 'assessed'`), tak jak inne złożone `CHECK` (`ClosedSetsIT.java:131–133`).
- `MigrationsIT`: lista wersji kończy się na „17”.
- `tables.sh`: `post_targets 17 counted` (kod produkcyjny nie usuwa wierszy).
- `tools/db-backup/test.sh:520`: `truncate assessments, posts, raw_payloads` dostaje `post_targets`; bez tego klucz obcy do `posts` odrzuci `TRUNCATE` i `db-backup-test` będzie czerwony.

#### 6. Testy zapisu, backfillu i helper

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/posts/PostFactsIT.java` (nowy), `.../persistence/V17BackfillIT.java` (nowy, wzór `V16BackfillIT`), `.../posts/PostSeeds.java` (:105–124), `.../pipeline/PipelineRunIT.java` (:260; cofnięcia etapu :370, :440, :493, :516, :552, :664, :666, :705, :747), `.../pipeline/RunWatchdogIT.java` (:178; cofnięcia etapu :215, :302, :391), `.../pipeline/NightSummaryIT.java` (:78), `.../scenario/PrEnvScenariosIT.java` (:234), istniejące testy `PostTransitions` i `PipelineStartupRecovery`

**Intent**: Testy listy i katalogu wstawiają oceny z pominięciem `record`, więc bez odświeżania faktów w helperze przestałyby widzieć posty po fazie 3. Nowe testy pilnują reguł faktów tam, gdzie nie sięgają testy tras.

**Contract**:
- `PostSeeds`: po `ok` i `prefiltered` fakty posta są przeliczane od nowa z jego najnowszej oceny `ok` (wyczyszczenie faktów to SQL tylko w teście, potem `PostFacts`). Helper wystawia to przeliczenie także wprost, dla testów zmieniających ocenę surowym SQL (`PostsApiIT:159`). To samo dla własnych helperów `PostRepositoryIT`.
- Cofnięcie ocenionego posta w teście: `PostSeeds` wystawia helper, który w jednej transakcji usuwa wiersze `post_targets` posta, ustawia `investment = NULL` oraz nowy etap i liczbę prób. Wołają go testy, które po prawdziwym przebiegu przesuwają post oceniony przez model z `assessed` surowym SQL (`PipelineRunIT` i `RunWatchdogIT`, wiersze w polu „File”); bez tego ograniczenie z V17 odrzuci ich `UPDATE`. Ograniczenie zostaje, bo odczyt z filtrem celu w fazie 3 czyta samo `post_targets`, bez warunku etapu.
- `PostFactsIT`: ocena modelu z celami; prefiltr i `not_investment_related` dają `false` bez celów; ręcznie zbudowana ocena `not_investment_related` z celami nie zapisuje celów; post poza etapem `assessed` zostaje bez faktów; drugie wywołanie nic nie zmienia; nieznany rodzaj celu odrzuca `CHECK` i nie zostaje żaden fakt; `quote_lower` dla polskich liter; `projectMissing` bierze najnowszą z dwóch ocen `ok` i pomija post bez oceny `ok`.
- Test `record`: ocena `ok` zostawia fakty w tej samej transakcji; gdy fakty nie dają się zapisać (wiersz celu wstawiony wcześniej surowym SQL), nie ma oceny, a post zostaje w etapie sprzed `record`.
- Test startu: post `assessed` z oceną `ok` bez faktów dostaje je przy starcie; błąd uzupełniania nie zatrzymuje startu i daje `POST_FACTS_FAILED`; uzupełnianie działa także po błędzie odzyskania przebiegów.
- `V17BackfillIT`: baza na V16 z postami w każdym kształcie (ocena modelu z celami, prefiltr, `not_investment_related`, dwie oceny `ok`, post `failed` z oceną `ok`, post `assessed` bez oceny `ok`, cytat z polskimi literami i znakami `%`, `_`, `!`), migracja do V17, sprawdzenie faktów. Potem fakty są czyszczone, `projectMissing()` je odtwarza i obie wersje są równe.
- Cztery listy `TRUNCATE` dostają `post_targets`.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi w całości, w tym `PostFactsIT`, `V17BackfillIT`, `PostColumnsIT`, `ClosedSetsIT`, `MigrationsIT`, `JpaSchemaIT` i `PrEnvScenariosIT`: `./mvnw -B verify`
- Testy mutacyjne przechodzą: `./mvnw -B -Pmutation test`
- Test narzędzia kopii zapasowej przechodzi z nową tabelą: `tools/db-backup/test.sh`
- Test zapisu oceny z faktami w jednej transakcji jest czerwony na swoim złamaniu (fakty zapisane poza transakcją oceny)
- `V17BackfillIT` jest czerwony na swoim złamaniu (reguła zakresu w migracji inna niż w `PostFacts`)
- API w środowisku PR wstało po migracji V17 (`/api/ready` 200), a odpowiedzi z `evidence/pr-env-before.md` się nie zmieniły

---

## Faza 3: Odczyt z faktów

### Overview

Lista i katalog czytają fakty. Znika `LATEST_OK`, a sonda przechodzi próg miary.

### Changes Required:

#### 1. Zapytania listy

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java` (:135–216)

**Intent**: Strona i liczniki listy mają nie dotykać `assessments`: bez filtra celu czytają indeks `posts`, z filtrem samą tabelę celów.

**Contract**:
- Post jest na liście, gdy jest w etapie `assessed` i ma fakty; zakres `investment` to `posts.investment`. Granice dni działają jak dziś.
- Bez filtra celu: liczniki obu zakresów w jednym przejściu po `posts`; strona według `published_at DESC, id DESC`.
- Z filtrem celu (`q`, rodzaj, kierunek; jeden wiersz celu spełnia wszystkie warunki): strona i liczba trafień z `post_targets`, z granicami dni na kopii `published_at`. Oba liczniki zakresu są równe liczbie trafień. `q` to `quote_lower LIKE` z wzorcem `PostFilter.quotePattern()` zamienionym na małe litery przez bazę, z `ESCAPE '!'`.
- Każda strona wybiera najpierw identyfikatory postów strony, a wiersze postów dołącza po nich; kolejność wyniku zostaje `published_at DESC, id DESC`.
- `findAssessedPage` wybiera tekst zapytania według tego, czy filtr ma warunek celu. Sygnatura i `FeedPage` się nie zmieniają.
- `LATEST_OK`, `FEED` i `INVESTMENT` w dzisiejszej postaci znikają.

#### 2. Zapytania katalogu

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java` (:227–282), `.../posts/TargetCatalog.java`

**Intent**: Katalog czyta wiersze celów okresu z jednej tabeli, a liczniki okresu z indeksu `posts`.

**Contract**:
- `findTargetStances` zwraca strumień `TargetStance` z `post_targets` dla `published_at` w oknie, dalej po 500 wierszy. Zakres nie zmienia wierszy (cele ma tylko post inwestycyjny), więc parametr zakresu wierszy znika, a `TargetCatalog` dostosowuje wywołanie.
- `countPublishedIn` liczy oba zakresy okresu z `posts` (etap `assessed`, fakty obecne).
- `TargetTally`, `TargetCatalog.page` jako wejście trasy i odpowiedź `GET /api/targets` się nie zmieniają.

#### 3. Testy odczytu

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/posts/PostRepositoryQueriesTest.java`, `.../posts/PostRepositoryIT.java`, `.../posts/api/PostsApiIT.java`, `.../posts/api/TargetsApiIT.java` (:303–317)

**Intent**: Istniejące testy tras są dowodem, że odpowiedzi się nie zmieniły. Dochodzą przypadki, które nowa postać zapytań mogłaby zepsuć po cichu.

**Contract**:
- `PostRepositoryQueriesTest` przypina nowe teksty zapytań listy.
- `TargetsApiIT.anUnknownKindIsAnErrorNotARowLeftOut` znika: nieznany rodzaj nie może już trafić do odczytu, a jego odrzucenie przy zapisie pilnuje `PostFactsIT` z fazy 2.
- Nowe przypadki listy: `q` wielkimi literami znajduje cytat z polskimi literami pisany małymi i odwrotnie; `%`, `_` i `!` w `q` są dosłowne; liczniki obu zakresów są równe przy filtrze celu; post z dwoma pasującymi celami jest na stronie raz i liczy się raz; daleka strona z filtrem trzyma kolejność i nie powtarza postów sąsiedniej strony; post `assessed` bez faktów nie jest w żadnym zakresie.
- Pozostałe oczekiwane odpowiedzi w `PostsApiIT`, `TargetsApiIT` i `PrEnvScenariosIT` zostają bez zmian.

#### 4. Sonda po zmianie

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/ReadCostProbe.java`, `context/changes/target-projection/evidence/read-cost-after.md` (nowy)

**Intent**: Te same trasy, nowe zapytania i próg miary jako bramka.

**Contract**: Sonda wypełnia fakty swoich danych tym samym poleceniem co migracja i mierzy nowe stałe `PostRepository`. Wiersz kalibracji znika z sondy (zostaje w dowodzie „przed”). Raport z `-Dcost.threshold=250` trafia do `evidence/read-cost-after.md` obok liczb „przed” dla każdej trasy.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi w całości, w tym `PostRepositoryQueriesTest`, `PostRepositoryIT`, `PostsApiIT`, `TargetsApiIT` i `PrEnvScenariosIT`: `./mvnw -B verify`
- Testy mutacyjne przechodzą: `./mvnw -B -Pmutation test`
- W kodzie produkcyjnym nie ma `LATEST_OK` ani odczytu `assessments` w zapytaniach listy i katalogu `PostRepository` (`findAssessedPage`, `findTargetStances`, `countPublishedIn`); zapytanie nocy `countWhoseLatestAssessmentIsIn` zostaje
- Sonda przechodzi z progiem 250 ms dla każdej trasy, a raport jest w `evidence/read-cost-after.md`
- Test równości liczników obu zakresów przy filtrze celu jest czerwony na swoim złamaniu
- Odpowiedzi środowiska PR po deployu tej fazy są identyczne z `evidence/pr-env-before.md`

---

## Faza 4: Miara, dokumentacja i weryfikacja w środowisku PR

### Overview

Miara trafia do PRD, dokumenty opisują fakty, runbook prowadzi sprawdzenie na produkcji, a środowisko PR potwierdza nowy przebieg na nowym kodzie.

### Changes Required:

#### 1. Miara w PRD

**File**: `context/foundation/prd.md` (:327)

**Intent**: Plany S-58 i S-59 czytają PRD, więc mają wziąć tę samą miarę zamiast własnego progu.

**Contract**: Datowane doprecyzowanie pod wymaganiem o czasie odpowiedzi: miarą planowania tras ekranów jest ok. 1 s czasu serwera na rozgrzanym API, także przy ok. 200 tys. ocenionych postów; to nie gwarancja i nie sztywny wymóg, a budzenie API po uśpieniu jest poza miarą. Zdanie wymagania zostaje bez zmian.

#### 2. Wytyczne i dokumenty modułów

**File**: `REPOSITORY_GUIDELINES.md` (akapit `posts`, `pipeline`, „Coding Style & Testing”), `szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/CLAUDE.md`, `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/README.md`

**Intent**: Następna zmiana ma wiedzieć, że lista i katalog czytają fakty, kto je zapisuje i jak je odświeżyć w teście.

**Contract**: Opis `posts.investment` i `post_targets`, `PostFacts` jako jedynego miejsca reguły zakresu, zapisu w `record`, uzupełniania przy starcie (z wierszem `POST_FACTS_FAILED` w tabeli zdarzeń S-18 w `pipeline/CLAUDE.md`), odświeżania faktów w `PostSeeds` oraz sondy `ReadCostProbe` z progiem. Zdania o `LATEST_OK`, `FEED`, `TARGET_STANCES` i `INVESTMENT` zostają przepisane na stan po zmianie.

#### 3. Runbook

**File**: `context/deployment/deploy-plan.md` (nowa sekcja `target-projection` przed `## Phases`; dopiski w sekcjach S-52 i S-57)

**Intent**: Sprawdzenie na produkcji dzieje się po merge'u, więc należy do runbooka i issue, nie do Progress.

**Contract**:
- Status: „delivered by PR #N; production verification and closure in issue #M”.
- „What changes”, „Deploy window” (stary kod działa na schemacie V17; ocena zapisana przez stary egzemplarz dostaje fakty przy następnym starcie API), „Rollback” (powrót do starego obrazu bez migracji wstecznej).
- Przed merge'em, za decyzją właściciela: zapytanie tylko do odczytu, które liczy oceny niemieszczące się w nowych ograniczeniach (rodzaj albo kierunek spoza zbioru, cel bez cytatu, cele przy ocenie spoza zakresu inwestycyjnego). Wynik inny niż zero wraca do właściciela przed merge'em.
- Po merge'u: migracja V17 zastosowana; liczba postów `assessed` z oceną `ok` bez faktów równa zero; `EXPLAIN (ANALYZE, BUFFERS)` zapytań listy i katalogu w transakcji tylko do odczytu, z liczbą `Heap Fetches`; czasy tras wobec miary z PRD. Krok opcjonalny, za decyzją operatora: gdy `Heap Fetches` liczników bez filtra jest bliskie liczbie ocenionych postów (mapa widoczności po backfillu jeszcze nieodświeżona), `VACUUM (ANALYZE) posts` poza transakcją i ponowny pomiar.
- W sekcjach S-52 i S-57 jeden datowany wiersz przy progach 300 ms: miarę zastępuje doprecyzowanie PRD z tej zmiany.

#### 4. Roadmapa

**File**: `context/foundation/roadmap.md` (:483, bloki S-58 i S-59), `tools/render_roadmap_svg.py`, `docs/visuals/roadmap.svg`

**Intent**: Pozycja z „Parked” jest tą zmianą załatwiona, a S-58 i S-59 mają wiedzieć, z czego czytać.

**Contract**: Pozycja „Wydajność filtra feedu przy dużej liczbie postów” dostaje datowany dopisek: załatwione przez `target-projection` tabelą `post_targets` bez `pg_trgm`, druga kopia reguły usunięta. Bloki S-58 i S-59 dostają zdanie o faktach i mierze z PRD. Dane w `tools/render_roadmap_svg.py` i obraz są odświeżone, gdy zmiana roadmapy ich dotyczy.

#### 5. Nowy przebieg w środowisku PR

**File**: `context/changes/target-projection/evidence/pr-env-after.md` (nowy)

**Intent**: Porównanie z fazy 3 sprawdza backfill. Ten krok sprawdza zapis faktów przez nowy kod na prawdziwym przebiegu.

**Contract**: Agent uruchamia przebieg innego dnia niż w fazie 1 i po jego końcu zapisuje: posty tego dnia są na liście w obu zakresach, filtr `q` po celu z tego dnia je znajduje, a katalog 30 dni pokazuje ich cele. Żaden przebieg nie jest w toku przy pushu na gałąź.

### Success Criteria:

#### Automated Verification:

- Backend przechodzi: `./mvnw -B verify`
- CI na gałęzi PR jest zielone we wszystkich zadaniach
- Doprecyzowanie miary jest w `prd.md` pod wymaganiem o czasie odpowiedzi
- Sekcja `target-projection` jest w `deploy-plan.md` ze statusem, oknem deployu, runbookiem i powrotem
- Roadmapa ma dopisek przy pozycji z „Parked” i w blokach S-58 i S-59, a `docs/visuals/roadmap.svg` odpowiada danym
- Nowy przebieg w środowisku PR daje posty na liście i cele w katalogu, zapisane w `evidence/pr-env-after.md`

#### Manual Verification:

- Właściciel zdecydował, czy przed merge'em sprawdzić dane produkcji zapytaniem tylko do odczytu z runbooka, i zna wynik

**Implementation Note**: Po tej fazie agent wypycha gałąź i zatrzymuje się na „PR gotowy, CI zielone”. Merge robi właściciel; sprawdzenie na produkcji idzie według runbooka i issue.

---

## Testing Strategy

### Unit Tests:

- `PostRepositoryQueriesTest`: przypięte teksty nowych zapytań listy.
- `TargetTallyTest` bez zmian; testy mutacyjne `TargetTally` zostają zielone.

### Integration Tests:

- `PostFactsIT`: reguły faktów, w tym D15 na poziomie faktów, zapis jednokrotny i odrzucenie wartości spoza zbioru.
- `V17BackfillIT`: migracja na danych w każdym kształcie i równość z wynikiem `PostFacts`.
- Test `record` i test startu: jedna transakcja oraz uzupełnianie braków.
- `PostColumnsIT`, `ClosedSetsIT`, `MigrationsIT`: nowa kolumna, zbiory wartości i wersja.
- `PostsApiIT`, `TargetsApiIT`, `PostRepositoryIT`: odpowiedzi tras bez zmian oraz nowe przypadki filtra.
- `PrEnvScenariosIT`: cały przebieg od `record` do listy i katalogu na faktach.

### Manual Testing Steps:

1. Właściciel decyduje o zapytaniu kontrolnym na produkcji przed merge'em (runbook).
2. Po merge'u runbook w `deploy-plan.md`, śledzony w issue.

## Performance Considerations

Pomiar planistyczny z 2026-12-09 (lokalnie, 1 CPU, 196 tys. ocenionych postów; produkcja ok. 4 razy wolniejsza). Liczby są poglądowe; wiążący jest raport sondy z fazy 3.

| Trasa | Dziś, lokalnie | Z faktów, lokalnie | Szacunek dla produkcji |
| --- | ---: | ---: | ---: |
| Lista, liczniki bez filtra | 466–502 ms | 13–16 ms (30–100 ms przy starej mapie widoczności) | 0,05–0,4 s |
| Lista, liczniki z rzadkim `q` | 750 ms | ok. 20 ms | ok. 0,1 s |
| Lista, liczniki z szerokim `q` | — | 110–160 ms | 0,45–0,65 s |
| Lista, strona z rzadkim `q` | 10 ms | 20–67 ms | 0,1–0,3 s |
| Lista, strona z `q` bez trafień | — | 24–87 ms | 0,1–0,35 s |
| Lista, daleka strona bez filtra | 181 ms | 19 ms | ok. 0,1 s |
| Katalog 30 dni, całe żądanie | 196 ms | ok. 60–75 ms | ok. 0,3 s |
| Katalog 7 dni | 42 ms | ok. 15–25 ms | ok. 0,1 s |

- Odczyt z filtrem celu to jedno przejście `post_targets` (34 MB przy 200 tys. postów); rośnie liniowo z liczbą celów w historii.
- Katalog rośnie z liczbą postów dziennie, nie z historią. Przy czterokrotnie większym napływie zbliża się do miary; wtedy do rozważenia są zapisany klucz albo agregaty (odrzucone w tej zmianie).
- Zapis faktów kosztuje ok. 0,15 ms na post.
- Liczniki bez filtra zależą od mapy widoczności `posts`; runbook odczytuje `Heap Fetches` na produkcji.

## Migration Notes

- Migracja V17 działa w pre-deployu (`migrate`); błąd zatrzymuje deploy, a stary kod działa dalej na schemacie V16.
- Backfill przelicza ok. 25 tys. ocen i wstawia ok. 32 tys. wierszy celów w jednej transakcji. `ADD COLUMN`, `ADD CONSTRAINT` i `DROP INDEX` biorą na `posts` blokadę `ACCESS EXCLUSIVE` aż do końca transakcji Flyway, więc stary egzemplarz czeka z odczytami (lista, katalog, strona posta) i zapisami `posts` przez całą migrację, szacunkowo kilka sekund; żądania czekają, nie dostają błędu.
- `UPDATE` wszystkich ocenionych postów czyści mapę widoczności `posts`: liczniki bez filtra czytają stronę tabeli (`Heap Fetches`), dopóki autovacuum jej nie odświeży. Runbook to sprawdza.
- Stary egzemplarz, który ma `SELECT p.*` (`FEED_PAGE`) przygotowane po stronie serwera, może po `ADD COLUMN` raz dostać błąd „cached plan must not change result type” na jednym żądaniu listy; następne przygotowuje polecenie od nowa.
- Stary kod działa na schemacie V17: nie czyta nowej kolumny ani tabeli. Ocena zapisana przez niego po migracji dostaje fakty przy następnym starcie nowego API (API zasypia codziennie). Do tego czasu taki post jest oceniony, lecz niewidoczny na liście; zasady „bez merge'a w trakcie przebiegu” i strażnik deployu ograniczają to do przebiegu przerwanego deployem.
- Powrót do starego obrazu nie wymaga migracji wstecznej.

## References

- Frame: `context/changes/target-projection/frame.md`
- Wzór backfillu: `szczur-radar-api/src/test/java/pl/szczurradar/api/persistence/V16BackfillIT.java`
- Wzór sondy: `szczur-radar-api/src/test/java/pl/szczurradar/api/measurement/FeedScopeCostProbe.java`
- Wcześniejsze pomiary: `context/archive/2026-12-07-target-catalog/evidence/targets-cost.md`, `context/archive/2026-12-02-investment-posts-by-default/evidence/feed-scope-cost.md`
- Runbooki z progiem 300 ms: `context/deployment/deploy-plan.md`, sekcje S-52 (:2650) i S-57 (:2794)
- Kod: `posts/PostRepository.java:135–282`, `posts/AssessmentRepository.java:28–41`, `posts/TargetCatalog.java`, `posts/TargetTally.java`, `text/AnchorText.java`, `pipeline/state/PostTransitions.java:93–112`, `pipeline/PipelineStartupRecovery.java`, `pipeline/assess/ConcurrentAssessmentDispatcher.java:312`

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: Sonda i punkt odniesienia

#### Automated

- [x] 1.1 Backend przechodzi w całości — 7967380
- [x] 1.2 Sonda zapisuje raport punktu odniesienia wszystkich tras przy ok. 200 tys. postów w `evidence/read-cost-before.md` — 7967380
- [x] 1.3 Okno 30 dni sondy ma kształt produkcji (19–24 tys. wierszy celów, 6,5–8,5 tys. kluczy) — 7967380
- [x] 1.4 Przelicznik produkcja/sonda zapisany w dowodzie mieści się w przedziale 3–5 — 7967380 (przelicznik 2,21 → próg 450 ms, decyzja właściciela, zob. `change.md`)
- [x] 1.5 Środowisko PR ma oceniony dzień, a jego odpowiedzi odniesienia są w `evidence/pr-env-before.md` — 0e05ffc

### Phase 2: Zapis faktów

#### Automated

- [x] 2.1 Backend przechodzi w całości, w tym `PostFactsIT`, `V17BackfillIT`, `PostColumnsIT`, `ClosedSetsIT`, `MigrationsIT`, `JpaSchemaIT` i `PrEnvScenariosIT` — a13d6fa
- [x] 2.2 Testy mutacyjne przechodzą — a13d6fa
- [x] 2.3 Test narzędzia kopii zapasowej przechodzi z nową tabelą — a13d6fa
- [x] 2.4 Test zapisu oceny z faktami w jednej transakcji jest czerwony na swoim złamaniu — a13d6fa
- [x] 2.5 `V17BackfillIT` jest czerwony na swoim złamaniu — a13d6fa
- [x] 2.6 API w środowisku PR wstało po migracji V17, a odpowiedzi z `evidence/pr-env-before.md` się nie zmieniły — 42e5c12

### Phase 3: Odczyt z faktów

#### Automated

- [x] 3.1 Backend przechodzi w całości, w tym `PostRepositoryQueriesTest`, `PostRepositoryIT`, `PostsApiIT`, `TargetsApiIT` i `PrEnvScenariosIT` — 8f766b2
- [x] 3.2 Testy mutacyjne przechodzą — 8f766b2
- [x] 3.3 W kodzie produkcyjnym nie ma `LATEST_OK` ani odczytu `assessments` w zapytaniach listy i katalogu `PostRepository` (`findAssessedPage`, `findTargetStances`, `countPublishedIn`); zapytanie nocy `countWhoseLatestAssessmentIsIn` zostaje — 8f766b2
- [x] 3.4 Sonda przechodzi z progiem 250 ms dla każdej trasy, a raport jest w `evidence/read-cost-after.md` — 8f766b2 (przelicznik 2,21 → próg 450 ms, decyzja właściciela, zob. `change.md`)
- [x] 3.5 Test równości liczników obu zakresów przy filtrze celu jest czerwony na swoim złamaniu — 8f766b2
- [x] 3.6 Odpowiedzi środowiska PR po deployu tej fazy są identyczne z `evidence/pr-env-before.md` — 0fcd6f8

### Phase 4: Miara, dokumentacja i weryfikacja w środowisku PR

#### Automated

- [x] 4.1 Backend przechodzi — 6cb56a3
- [x] 4.2 CI na gałęzi PR jest zielone we wszystkich zadaniach — 6cb56a3
- [x] 4.3 Doprecyzowanie miary jest w `prd.md` pod wymaganiem o czasie odpowiedzi — 6cb56a3
- [x] 4.4 Sekcja `target-projection` jest w `deploy-plan.md` ze statusem, oknem deployu, runbookiem i powrotem — 6cb56a3
- [x] 4.5 Roadmapa ma dopisek przy pozycji z „Parked” i w blokach S-58 i S-59, a `docs/visuals/roadmap.svg` odpowiada danym — 6cb56a3
- [x] 4.6 Nowy przebieg w środowisku PR daje posty na liście i cele w katalogu, zapisane w `evidence/pr-env-after.md` — 6cb56a3

#### Manual

- [x] 4.7 Właściciel zdecydował, czy przed merge'em sprawdzić dane produkcji zapytaniem tylko do odczytu z runbooka, i zna wynik — 2026-12-10 (kontrola powtórzona 11:09 UTC: 0/0/0/0 przy 24 899 postach `assessed`, komentarz w #210)
