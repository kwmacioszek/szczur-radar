<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: S-59: Przegląd dnia (daily-overview)

- **Plan**: context/changes/daily-overview/plan.md
- **Scope**: Full plan (faza 5 z otwartym wierszem Manual 5.9, przejrzana jawnie)
- **Reviewed phases**: 1, 2, 3, 4, 5
- **Date**: 2026-12-13
- **Verdict**: APPROVED
- **Findings**: 0 critical, 1 warning, 7 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | WARNING |
| Success Criteria | PASS |

Dowody kryteriów: CI na HEAD `1c9bfa78` zielone we wszystkich 13 zadaniach (`verify`, `mutation`, `web-e2e` z testami wizualnymi, Vitest, build obrazu). Lokalnie `design-check app`, `doc --stage 4` i `inventory` OK. `grep` z 5.4 nic nie zwraca, a sekcja S-59 w `deploy-plan.md:3254` ma linię Status „delivered by PR #215; …”. Wiersz Manual 5.9 jest otwarty: czeka na decyzję właściciela.

## Findings

### F1 — Karta nad przeglądem może czytać inny „wczoraj” niż tabela po północy

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/views/OverviewView.vue:46, szczur-radar-web/src/overviewQuery.ts:47-49
- **Detail**: `OverviewView` liczy „wczoraj” raz, przy montowaniu (`const yesterday = warsawYesterday(new Date())`). `overviewRange`, czyli `rangeFromQuery` karty, liczy je przy każdej zmianie trasy z `new Date()`. Karta zostaje otwarta pod adresem `/`, który nie ma klucza `day`, bo `overviewToQuery` nie pisze wartości domyślnej. Jeśli taka karta jest otwierana w karcie przeglądarki, która przeżyła północ w Warszawie, tabela pokazuje stary dzień, a karta czyta `/api/targets/card?day=<nowy wczoraj>`. Liczby karty, jej wypowiedzi i dzień w pasku nie zgadzają się wtedy z wierszem, z którego ją otwarto. Do przeładowania nie da się też wybrać nowego wczoraj, bo `max` pola, „Następny dzień” i obcięcie w `overviewFromQuery` używają starej wartości.
- **Fix A ⭐ Recommended**: Jedno „wczoraj” w ekranie. `OverviewView` trzyma je w `ref`, który odświeża przy powrocie do zakładki (`visibilitychange`, jak `AppShell` dla daty danych) i przy nawigacji w ekranie, a karta bierze dzień z tego samego źródła zamiast z własnego `new Date()`.
  - Strength: Tabela i karta zawsze liczą ten sam dzień. Nowy wczoraj pojawia się bez przeładowania strony.
  - Tradeoff: Trzeba przekazać dzień z widoku do karty (provide/inject albo funkcja zakresu korzystająca ze wspólnego stanu). Do tego test z przesuniętym zegarem.
  - Confidence: MED — odświeżanie przy `visibilitychange` jest wzorcem z `AppShell`, ale sposób przekazania do `rangeFromQuery` trzeba zaprojektować.
  - Blind spot: Nie sprawdzone, czy kroki `useListSteps` przez krawędź strony przy zmianie „wczoraj” w trakcie nie przeładują tabeli pod kartą.
- **Fix B**: Odnośniki do karty (z karty celu dnia i z wiersza) zawsze niosą jawne `day` tabeli, także dla wczoraj.
  - Strength: Mała zmiana. Karta czyta dzień z adresu, więc zawsze ten sam co tabela.
  - Tradeoff: Adres karty i powrotu po zamknięciu ma `?day=…` dla wartości domyślnej, wbrew regule „bez wartości domyślnych w adresie”. Kilka asercji E2E i jednostkowych do zmiany. Nie rozwiązuje drugiego skutku (nowy wczoraj niedostępny do przeładowania).
  - Confidence: HIGH — mechanizm kluczy adresu jest prosty i dobrze pokryty testami.
  - Blind spot: Nie sprawdzone, ile asercji adresu w `overview.spec.ts` zakłada brak `day`.
- **Decision**: FIXED via Fix A (2026-12-14). Wspólne `overviewYesterday` i `refreshOverviewYesterday` w `overviewQuery.ts`; `overviewRange` czyta je zamiast `new Date()`. `OverviewView` odświeża je przy tworzeniu i po `visibilitychange`; nowy dzień wczytuje się bez przesuwania fokusu. Odstępstwo, za zgodą właściciela: bez odświeżania przy nawigacji w ekranie, bo przełączyłoby tabelę pod właśnie otwartą kartą. Testy: `overviewQuery.test.ts` oraz 3 nowe w `OverviewView.test.ts`; break-check czerwony w obu kierunkach. Vitest 2022/2022, `vue-tsc` czysty, `e2e/overview.spec.ts` 12/12.

### F2 — Domyślny dzień przeglądu pochodzi z zegara przeglądarki

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/views/OverviewView.vue:46, szczur-radar-web/src/api/overview.ts:52
- **Detail**: SPA zawsze wysyła `day`, więc domyślne „wczoraj” z `Clock` serwera (`OverviewController`) nie jest używane. Okresy katalogu liczy serwer. Przy zegarze przeglądarki przesuniętym o dzień przegląd i `/targets` różnią się co do wczoraj. Skutek jest łagodny: pusty dzień pokazuje `earlierDay`.
- **Fix**: Przyjąć świadomie i dopisać zdanie w `ui-design.md` (kontrakt `overview`), że wczoraj liczy przeglądarka; zmiana źródła prawdy dopiero przy F1.
- **Decision**: FIXED (2026-12-14). W wierszu `overview` kontraktu E2E w `ui-design.md` jest teraz zdanie: wczoraj liczy przeglądarka, jedno dla przeglądu i karty, odświeżane przy otwarciu ekranu i po powrocie do zakładki; okresy `/targets` liczy serwer. `doc --stage 4` OK.

### F3 — `TargetTally.day` powtarza regułę klucza z `add`

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetTally.java:186-194 (wobec :64-70)
- **Detail**: `day` sam normalizuje klucz, pomija pusty i robi `byKey.computeIfAbsent(...)`, zamiast wywołać `add`. Javadoc mówi „The rules of the keys and their rows are add's”, a plan chciał regułę wydzieloną, nie skopiowaną. To 4 linie, a zachowanie jest dziś zgodne.
- **Fix**: Wydzielić prywatne `String addKeyed(TargetStance)` (zwraca klucz albo `null`), używane przez `add` i `day`; `TargetTallyTest` i PIT bez nowych ocalałych mutantów.
- **Decision**: FIXED (2026-12-14), w zmienionej formie. Wersja `addKeyed` z `null` zostawiała 2 równoważne ocalałe mutanty: `""` zamiast `null` oraz brak sprawdzenia `key != null`. Zamiast niej jest prywatne `add(TargetStance, BiConsumer<String, TargetStance> counted)`, jedna reguła klucza. Publiczne `add` podaje pustą funkcję, a `day` zbiera posty klucza w funkcji, bez nowej gałęzi. `TargetTallyTest` zielony; `-Pmutation`: 1085 mutantów, `SurvivingMutantsTest` zielony, bez wpisów w `AcceptedMutants`.

### F4 — Nieużywany parametr `scope` w `TargetCatalog.day`

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetCatalog.java:156
- **Detail**: `day(LocalDate, ZoneId, PostScope scope)` nie czyta `scope`; zakres źródeł wybiera `OverviewController` (:80-84). To ten sam wzorzec co nieużywany `scope` w `card(...)`, więc spójne, ale mylące.
- **Fix**: Usunąć parametr z `day` (i ewentualnie z `card` w osobnym kroku) albo dopisać w javadocu, że zakres wybiera trasa.
- **Decision**: FIXED (2026-12-14). Usunięto `scope` z `TargetCatalog.day` i z `TargetCatalog.card`; javadoc obu mówi teraz, że wynik jest ten sam w obu zakresach, a zakres wybiera trasa. Wywołania w `OverviewController` i `TargetController` są poprawione. `OverviewApiIT` i `TargetCardApiIT`: 20/20.

### F5 — Trzy prywatne wyjątki złego dnia z osobnymi handlerami

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-api/src/main/java/pl/szczurradar/api/posts/api/OverviewController.java:96-108, TargetController.java:174-197, PostController.java (InvalidDaysException)
- **Detail**: Reguła dnia jest w `PublicationDay`, ale każdy kontroler ma własny prywatny wyjątek i `@ExceptionHandler` mapujący go na `invalid_request`. Mapowanie błędu żyje w trzech miejscach.
- **Fix**: Jeden pakietowy `InvalidDayException` obok `PublicationDay` z jednym handlerem (np. `@RestControllerAdvice` ograniczony do `posts/api`); IT 400 bez zmian.
- **Decision**: FIXED (2026-12-14). Nowe są pakietowy `posts/api/InvalidDayException` i `InvalidDayExceptionHandler`: `@RestControllerAdvice(assignableTypes = {PostController, TargetController, OverviewController})`, 400 `invalid_request`, wzorem `PipelineRunExceptionHandler`. Z trzech kontrolerów usunięto prywatne wyjątki i ich handlery. IT bez zmian: `TargetCardApiIT`, `OverviewApiIT`, `TargetsApiIT`, `PostsApiIT` i `AuthorizationCompletenessIT`, 99/99. Break-check: bez handlera `OverviewApiIT.badParametersAreAnInvalidRequest` jest czerwony.

### F6 — Nazwy tras karty typowane jako `string`

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/src/views/TargetPanel.vue:38-40 (props `listRoute`, `cardRoute`)
- **Detail**: Props przyjmują tylko zamknięty zbiór `'targets'`/`'target'` i `'overview'`/`'overview-target'`, ale są typu `string`. Literówka w `router/index.ts` przejdzie `vue-tsc` i wyjdzie dopiero w `router.replace` w czasie działania (duch reguły o zamkniętych zbiorach z `lessons.md`).
- **Fix**: Unia nazw tras (`'targets' | 'overview'`, `'target' | 'overview-target'`) albo jeden opis `{ list, card, range }` eksportowany z routera.
- **Decision**: FIXED (2026-12-14). Nowy moduł `src/targetCardRoutes.ts` ma `TargetListRoute`, `TargetCardRoute` i `TargetCardRouteProps`. Props `TargetPanel` używają tych unii, a obiekty `props` obu tras karty w `router/index.ts` (i trasy testowej w `TargetPanel.test.ts`, przemianowanej na `overview`/`overview-target`) są sprawdzane przez `satisfies TargetCardRouteProps`. Sama unia w propsach nie złapałaby literówki, bo props trasy nie są typowane. Break-check: literówka `'overview-targt'` w routerze daje błąd `vue-tsc`. Vitest panelu i widoków 115/115.

### F7 — Fokus po dniu wpisanym w pole zostaje w polu, plan mówił o nagłówku

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: szczur-radar-web/src/views/OverviewView.vue:399-407 (`onDayChange` → `changeDay(value, 'none')`)
- **Detail**: Plan (faza 4 §2, „Fokus i dostępność”) przenosi fokus na `PageHeader` po wczytaniu nowego dnia. Przyciski, przełącznik zakresu i ponowienie tak robią, ale dzień wpisany w pole zostawia fokus w polu, a liczbę ogłasza linia `role="status"`. To świadoma i lepsza dla klawiatury decyzja (opisana w komentarzu kodu), ale niezapisana w projekcie.
- **Fix**: Zostawić zachowanie i dopisać je w wierszu `overview` kontraktu E2E w `ui-design.md`.
- **Decision**: ACCEPTED (2026-12-14). Zachowanie zostaje. Wiersz `overview` kontraktu E2E w `ui-design.md` już je opisuje („fokus na nagłówku 1 (po wpisaniu dnia zostaje w polu)”), więc dopisywać nie trzeba. Odstępstwo od fazy 4 planu jest zapisane tutaj; planu nie edytuję, bo bloki faz są tylko do odczytu.

### F8 — Sonda kosztu czerwona jako całość na trasie S-56

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Success Criteria
- **Location**: context/changes/daily-overview/evidence/read-cost-overview.md:68-70, 87, 93-94
- **Detail**: Trzy trasy dnia mają 16,9 / 16,2 / 18,4 ms (kryterium 2.5 spełnione, bez migracji). Polecenie sondy kończy się jednak kodem 1 przez trasę „Wyszukiwanie, `jest`, rodzaj i kierunek” (S-56): 501 ms wobec 439 ms w raporcie S-56, przy równoległym obciążeniu maszyny. Raport i opis PR mówią to uczciwie; decyzja należy do właściciela poza S-59.
- **Fix**: Powtórzyć sondę na nieobciążonej maszynie przed archiwizacją; jeśli trasa S-56 dalej przekracza 450 ms, otworzyć osobną zmianę (nie w S-59).
- **Decision**: FIXED (powtórzono, 2026-12-14). Sonda na kodzie po merge'u z `main` (`1c5c1e91`): trasy dnia 14,5 / 14,9 / 16,9 ms, w bramce. Trasa S-56 „Wyszukiwanie, `jest`, rodzaj i kierunek” jest dalej czerwona: 604,3 ms w planie niestandardowym wobec ok. 310 ms w ogólnym. W kolejnych raportach ta trasa miała 439 → 405 → 501 → 604 ms, czyli wartość skacze z wyborem planu, nie z obciążeniem. Wynik jest dopisany w `evidence/read-cost-overview.md` (sekcja „Powtórka po przeglądzie implementacji”). Zgodnie z poprawką potrzebna jest osobna zmiana poza S-59; zgłoszenie zakłada właściciel albo agent za jego zgodą.
