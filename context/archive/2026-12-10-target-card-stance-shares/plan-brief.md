# Karta celu z proporcjami stanowisk (S-58) — Plan Brief

> Full plan: `context/changes/target-card-stance-shares/plan.md`

## What & Why

W katalogu celów (`/targets`, S-57) nazwa celu prowadzi dziś tylko na listę postów. FR-038 i zaakceptowany projekt (`target.html`) chcą karty celu w panelu z prawej, pod własnym adresem i w tym samym wzorcu co panel posta. Karta ma pokazywać proporcje stanowisk autorów z wybranego okresu (migawka, bez trendu), przełącznik zakresu i wypowiedzi o celu z przejściem do posta.

## Starting Point

Katalog liczy wiersze z faktów oceny (`post_targets`, `posts.investment`) przez `TargetTally`, ale umie tylko „zawiera”, a nie jeden klucz. Fakty nie mają „(ostrożnie)”, które jest tylko w JSON oceny; fakty mają za to `ordinal` celu. SPA ma gotowy wzorzec panelu nad listą (`FeedView` + `PostPanel` + `SidePanel`), a katalog nie ma jeszcze trasy potomnej.

## Desired End State

Klik nazwy celu otwiera dialog z kartą pod `/targets/<klucz>`. Katalog zostaje pod spodem, „Poprzedni/Następny cel” idą po kolejności katalogu, a „Zamknij cel” oddaje fokus wierszowi. Na karcie są:
- duży pasek proporcji z liczbami;
- przełącznik „Zakres postów o celu”;
- do 20 najnowszych wypowiedzi (źródło i kanał, czas, każde stanowisko z „(ostrożnie)”, tytuł do posta);
- „Pokazano N z M” i „Wszystkie posty o …”.

Proporcje i wypowiedzi pochodzą z faktów, „(ostrożnie)” z najnowszych ocen `ok` co najwyżej 20 pokazanych postów, a koszt trasy mieści się w progu sondy `ReadCostProbe`.

## Key Decisions Made

| Decision | Choice | Why (1 sentence) | Source |
| --- | --- | --- | --- |
| Dane karty | Fakty (`post_targets`, `posts.investment`) i `TargetTally`; JSON ocen tylko dla „(ostrożnie)” pokazanych postów | Jedna reguła stanowisk i klucza; JSON najwyżej 20 ocen | Zadanie / przegląd planu F4 |
| Teza przy wypowiedzi | Brak tezy i cytatu; prototyp poprawiony | Automatyczny wybór tezy łamie Non-Goals, a fakty nie niosą twierdzeń | Zadanie / roadmapa |
| „(ostrożnie)” | Z najnowszych ocen `ok` ≤20 pokazanych postów (`findLatestOk`, `targets[ordinal - 1]`), w transakcji `REPEATABLE READ` | Bez migracji, wypełnienia i okna deployu; wzorzec listy postów | Przegląd planu F4 |
| Liczba wypowiedzi | 20 najnowszych, stopka „Pokazano N z M” | Stały koszt odpowiedzi; pełna lista jest na `/posts` | Plan |
| „Wszystkie posty o …” | `/posts?q=<klucz>&from&to` w zakresie karty | Lista pokazuje to samo okno co karta | Plan |
| Krok na krawędzi strony | Wczytanie sąsiedniej strony katalogu pod panelem, jak panel posta | Ten sam wzorzec, „N z M” w całym katalogu | Plan |
| Post z różnymi stanowiskami wobec celu | Jedna wypowiedź, każde różne stanowisko | Pokazuje autora wiernie; pasek liczy go jako „pozostałe” | Plan |
| F7 (pigułka) | Osobna faza: `ScopeSwitch` na `OptionGroup` | Karta dokłada kolejną grupę; zamyka odłożoną poprawkę | Plan |
| Klucz w API | `GET /api/targets/card?key=…` (parametr, nie ścieżka) | Klucz może mieć `/`, którego Spring nie przepuści w ścieżce | Plan |
| Cel bez postów w okresie | 200 z zerami, pusty stan | Bez nowego kodu błędu; stary adres działa | Plan |

## Scope

**In scope:**
- `GET /api/targets/card` z kontraktem, IT, PIT i sondą;
- klient, atrapa i próbki;
- trasa `target`, `TargetPanel`, `TargetPanelBar`, duży `ProportionBar` z legendą;
- F7;
- E2E `target.spec.ts` i zmiany `targets.spec.ts`;
- wzorce `view-target` i sekcji arkusza;
- prototyp, zrzuty i `ui-design.md`;
- `REPOSITORY_GUIDELINES.md` i `deploy-plan.md`;
- PR env ze zrzutem obok prototypu.

**Out of scope:**
- nowa kolumna lub migracja w faktach;
- teza i cytat przy wypowiedzi;
- trend i łączenie odmian celu;
- stronicowanie wypowiedzi;
- indeks `post_targets (published_at)`, chyba że sonda go wymusi;
- przegląd dnia (S-59).

## Architecture / Approach

`TargetCatalog.card` czyta ten sam strumień okresu co katalog (`TARGET_STANCES`, rozszerzony o `ordinal`, `published_at`) do `TargetTally`. Ta zwraca wiersz jednego klucza i jego najnowsze posty z celami klucza. Jedno zapytanie dociąga meta co najwyżej 20 postów, a `findLatestOk` ich oceny dla „(ostrożnie)”. Kontroler zwraca `TargetCard`. W SPA `targets` dostaje dziecko `target`, `TargetsView` rysuje `RouterView` z pozycją i krokami (wzorzec `FeedView`), a `TargetPanel` w `SidePanel` wczytuje kartę z adresu.

## Phases at a Glance

| Phase | What it delivers | Key risk |
| --- | --- | --- |
| 1. Jeden wygląd pigułki (F7) | `ScopeSwitch` na `OptionGroup`, wzorce bez zmian | Różnica bajtowa we wzorcach F-06 |
| 2. Trasa karty w API | `GET /api/targets/card`, `TargetTally` dla jednego klucza, „(ostrożnie)” z ocen, kontrakt, pomiar | Mutanty nowych metod tally; koszt przy dużej historii |
| 3. Dane karty w SPA i atrapie | Klient, `mock-api`, `ROUTES`, frazy okresu | Atrapa rozjedzie się z regułą API |
| 4. Panel karty w SPA | Trasa potomna, jeden ekran, panel, kroki, arkusz | Wejście wprost na kartę i przejście przez krawędź strony |
| 5. E2E, wzorce i projekt | `target.spec.ts`, `view-target`, prototyp, dokumenty, PR env | Akceptacja zmienionego prototypu przez właściciela |

**Prerequisites:** S-57 i `target-projection` na `main` (są); gałąź `feature/target-card-stance-shares` z `origin/main`; issue #190.
**Estimated effort:** ~4 sesje w 5 fazach.

## Open Risks & Assumptions

- Przełącznik zakresu na karcie zawsze pokaże równe liczby (D15: cele mają tylko posty inwestycyjne). Zostaje, bo wymaga go FR-007 v4, a prototyp (61/64) dostaje poprawkę.
- Klucz z `/` w adresie SPA (`/targets/usd%2Fpln`): vue-router go koduje; potwierdza to `TargetPanel.test.ts` (parametr `usd/pln`) i `targets.test.ts` (zapytanie).
- Odnośnik „Wszystkie posty o …” filtruje listę przez „zawiera” na `quote_lower`, a nie regułą klucza, więc lista może mieć więcej postów niż „M” na karcie (inne cele zawierające klucz), ale też mniej (forma różniąca się NFC albo białymi znakami), jak link z katalogu w S-57.

## Success Criteria (Summary)

- Użytkownik otwiera kartę celu z katalogu, widzi proporcje równe wierszowi katalogu i najnowsze wypowiedzi, przechodzi do posta albo do wszystkich postów o celu z tego okresu i wraca do katalogu w tym samym miejscu.
- Trasa karty mieści się w progu sondy (450 ms), a karta czyta tylko fakty.
- Właściciel akceptuje kartę na zrzutach obok prototypu.
