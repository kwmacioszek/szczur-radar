# Lista postów celu po dokładnym kluczu — Plan Brief

> Full plan: `context/changes/target-exact-feed-filter/plan.md`
> Research: `context/changes/target-exact-feed-filter/research.md`

## What & Why

Karta celu i karty „Najczęściej omawiane” liczą posty po kluczu celu (`AnchorText.normalize(quote)`), a ich odnośniki prowadzą do listy z filtrem „zawiera” (`q`). Lista pokazuje więc inny zbiór niż karta: więcej (`pkn orlen` pod `orlen`) albo mniej (inny zapis znaków, spacje, a w bazie `C` polskie wielkie litery). Issue #214 każe, żeby te odnośniki prowadziły do dokładnie tych postów, które liczy karta.

## Starting Point

Reguła klucza żyje tylko w Javie. `TargetTally` liczy ją z surowego cytatu przy każdym odczycie katalogu, karty i przeglądu. `post_targets` ma `quote_lower` (`lower()` w collation bazy) i nie ma kolumny klucza ani indeksu pod warunek celu. W SPA odnośniki z kluczem budują dwa miejsca: `TargetCardContent` i `OverviewView`.

## Desired End State

„Wszystkie posty o …”, tytuły wypowiedzi na karcie (nad katalogiem i nad przeglądem) oraz posty w `DayTargetCard` prowadzą do `/posts?target=<klucz>&from&to`. Lista ma wtedy tyle postów, ile podaje karta. Nad listą stoi znacznik „Cel: <klucz>”. Filtr wpisany w polu „Spółka lub temat” dalej działa jako „zawiera” i ma znacznik „Spółka lub temat: …”.

## Key Decisions Made

| Decision | Choice | Why (1 sentence) | Source |
| --- | --- | --- | --- |
| Klucz w bazie | Kolumna `post_targets.target_key GENERATED … STORED` z funkcją SQL `target_key()` (NFC, `lower(… COLLATE pg_unicode_fast)`, `#`, białe znaki) i indeksem | Pomiar: 105 różnic z Javą na 1,6 mln wejść, tylko `Σ` końcowa; wynik niezależny od lokalizacji bazy; kolumna sama wypełnia istniejące wiersze | Research |
| Kolumna pisana przez `PostFacts` | Odrzucona | `PROJECT` to jedno polecenie SQL z JSON-a; klucz w Javie wymagałby rozbicia go albo nadpisywania wierszy | Research |
| Źródło klucza dla karty, katalogu i przeglądu | Kolumna z bazy (`TargetStance.key`) | Karta i lista porównują te same bajty, więc równość zbiorów wynika z budowy, a nie z testu dwóch kopii | Plan (właściciel) |
| Parametr listy | `target=<klucz>` obok `q`; reguła klucza z żądania wspólna z kartą (`TargetKey`: limit 400, normalizacja, pusty → 400) | `q` zostaje „zawiera” dla wpisanego tekstu; jedna reguła klucza dla obu tras | Research / Plan |
| Znaczniki | `target` → „Cel: …”; `q` → „Spółka lub temat: …” (jak pole panelu) | Dla wchodzącego z karty nic się nie zmienia, a dwa filtry naraz nie mają tej samej nazwy | Plan (właściciel) |
| „Filtry: N” | `target` się nie liczy, jak `search` | Nie jest polem panelu; zdejmuje go znacznik albo „Wyczyść filtry” | Plan |
| #217 | Osobna zmiana po tej; tu tylko świeży pomiar trasy jako baza | Czysty pomiar przed i po każdej zmiany; #214 nie czeka na badanie planu zapytania | Plan (właściciel) |
| Różnica „dokładnie / zawiera” w mocku | Test w `mockApi.test.ts` (`target=pk` → 0, `q=pk` > 0), bez nowych danych | Nowe cele w mocku zmieniłyby liczby wielu testów i wzorców | Plan |

## Scope

**In scope:**
- migracja V19 (funkcja, kolumna, indeks) i `TargetKeyRuleIT` (zgodność SQL–Java, także w bazie `C`);
- katalog, karta i przegląd na kluczu z kolumny;
- `GET /api/posts?target=`, `TargetKey`, `PostsApiIT`, scenariusz karta = lista w `PrEnvScenariosIT`, `ReadCostProbe` z raportem;
- SPA: klucz `target` w adresie, znaczniki, `FeedFilter`, odnośniki z kart, mock z testami, testy jednostkowe i E2E;
- projekt UI (opis, kontrakt E2E, trzy prototypy), wzorce F-06, `REPOSITORY_GUIDELINES.md`, runbook S-58 i nowa sekcja `deploy-plan.md`, komentarze „co najmniej”.

**Out of scope:** przebudowa `SEARCH_TARGET_ROWS` (#217), filtr karty w SQL, zmiana znaczenia `q`, miara S-60 (zostaje w Javie), nowe dane mocka, echo `target` w odpowiedzi API.

## Architecture / Approach

Funkcja `target_key()` w V19 to kopia `AnchorText.normalize` w bazie. Kolumna generowana zapisuje klucz każdego celu, a indeks obsługuje równość. `TARGET_STANCES` czyta klucz z bazy, a `TargetTally` grupuje po nim. `MATCHING_TARGETS` dostaje opcjonalny warunek `target_key = :target`, który obejmuje wszystkie teksty listy z warunkiem celu. Java zostaje definicją reguły dla klucza z żądania i miary S-60, a `TargetKeyRuleIT` pilnuje zgodności obu kopii. SPA wysyła `target` z adresu, a odnośniki kart zamiast `q` niosą `target`.

## Phases at a Glance

| Phase | What it delivers | Key risk |
| --- | --- | --- |
| 1. Klucz celu w bazie (API) | V19, `TargetKeyRuleIT`, katalog, karta i przegląd na kluczu z kolumny | Funkcja SQL różna od Javy dla znaku, którego test nie ma; łagodzi to korpus z każdym punktem kodowym BMP i baza `C` |
| 2. Filtr `target` na liście i pomiar (API) | `target=` z walidacją, scenariusz karta = lista, raport sondy (też baza dla #217) | Pusty warunek pogorszy plan ogólny starych tras; mierzy to sonda |
| 3. Filtr `target` w SPA | Klucz w adresie, znaczniki, odnośniki z kart, mock, testy i E2E | `FeedFilter` gubi `target` przy „Filtruj”; pilnuje tego nowy test |
| 4. Projekt, wzorce, dokumenty i weryfikacja | Projekt UI, wzorce F-06, dokumenty, CI, PR env, akceptacja zrzutów | Zmiana tekstu znacznika `q` dotyka wielu testów i czterech grup wzorców |

**Prerequisites:** gałąź `feature/target-exact-feed-filter` (jest); issue #214; Docker do `verify`, `visual:docker` i sondy; dostęp agenta do PR env (`railway`).
**Estimated effort:** ~3–4 sesje w 4 fazach (podobnie jak S-58).

## Open Risks & Assumptions

- Znany wyjątek: `Σ` po literze spoza BMP daje inny klucz w SQL (`ς`) i w Javie (`σ`). Karta i lista czytają kolumnę, więc wyjątek dotyczy tylko klucza wpisanego ręcznie w adres karty i miary S-60.
- Aktualizacja Postgresa albo JDK może zmienić klucz egzotycznego znaku, a kolumna `STORED` nie przelicza się sama. `TargetKeyRuleIT` w CI pokaże rozjazd po aktualizacji obrazu.
- Czas `ALTER` na produkcji (blokada `post_targets`) to szacunek: dziesiątki tysięcy wierszy, sekundy. Wielkość tabeli nie jest zapisana.
- Sonda jest już czerwona na trasie #217, więc bramką tej zmiany jest tabela raportu, a nie kod wyjścia.

## Success Criteria (Summary)

- Z karty celu (katalog lub przegląd) „Wszystkie posty o …” daje listę z tą samą liczbą postów, co M w „Pokazano N z M”. Sprawdzają to scenariusz CI i agent w PR env.
- Filtr wpisany w „Spółka lub temat” działa jak dotąd („zawiera”) z nowym znacznikiem.
- Nowe trasy z `target` i stare trasy z warunkiem celu mieszczą się w 450 ms sondy. Trasa #217 ma świeży pomiar w issue.
