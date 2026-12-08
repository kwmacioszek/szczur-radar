# S-55: filtr listy postów po dacie publikacji — brief planu

> Pełny plan: `context/changes/publication-date-filter/plan.md`

## Co i dlaczego

Użytkownik zawęża listę postów do dnia albo zakresu dat publikacji (kalendarz warszawski), także razem z filtrem celu, rodzaju i stanowiska (FR-035, must-have). Dziś lista ma tylko filtry po ocenie i zakres postów, więc „co pisano 11 października” wymaga przewijania. Przegląd dnia (S-59) użyje tego samego filtra dla jednego dnia.

## Punkt wyjścia

Dziś `GET /api/posts` przyjmuje `q`, `kind`, `direction` i `scope`. Wszystkie warunki siedzą w jednym fragmencie SQL `FEED`, który dzielą strona i liczniki obu zakresów. W SPA filtr żyje w adresie (`feedFilter.ts`), a panel „Filtry” ma trzy pola i znaczniki nad listą. `posts.published_at` to czas publikacji ze źródła, a indeks `(stage, published_at)` już istnieje.

## Stan docelowy

W panelu „Filtry” są pola „Od” i „Do”, każde opcjonalne, a jeden dzień to Od = Do.
- „Filtruj” zapisuje `from`/`to` w adresie. Lista i obie liczby przełącznika „Inwestycyjne / Wszystkie” zawężają się do tych dni warszawskich.
- Nad listą stoi jeden znacznik („11.10–12.10.2026”, „11.10.2026”, „Od 11.10.2026”), który zdejmuje obie daty naraz.
- Odwrócony zakres daje błąd pod „Do” i nic nie zmienia.
- Bez filtra dat lista pokazuje wszystko, jak dziś.

## Kluczowe decyzje

| Decyzja | Wybór | Dlaczego | Źródło |
| --- | --- | --- | --- |
| Granice zakresu | Każde pole opcjonalne; samo „Od” = od tego dnia, samo „Do” = do tego dnia włącznie | Naturalne „od wtorku” bez wpisywania dzisiejszej daty; w API to dwa niezależne warunki | Plan (właściciel) |
| Odwrócony zakres | Błąd pola pod „Do”, „Filtruj” nic nie stosuje; API 400; odwrócona para z adresu pomijana | Użytkownik widzi pomyłkę; zgodne z regułą błędu pola i łagodnym czytaniem adresu | Plan (właściciel) |
| Limit | Bez limitu długości, przyszłe dni dozwolone (pusta lista) | „Lista nie ma ukrytego domyślnego okresu”; filtr tylko zawęża, więc nie jest droższy niż lista bez filtra | Plan (właściciel) |
| Dzień | Doba warszawska `[od 00:00, (do+1) 00:00)` liczona w kontrolerze z `PipelineRunService.ZONE` | Doba zmiany czasu liczy się poprawnie; `posts/` nie zna strefy | PRD FR-035, FR-001; plan |
| Parametry | `from`/`to` dokładnie `yyyy-MM-dd` (jawny format, bez sufiksu strefy); rok 0001–9999; błąd = `invalid_request` | Wzór zakresu przebiegu admina; ograniczenie roku chroni przed 500 (`LocalDate.MAX`, granica `timestamptz`) | Plan |
| Kontrakt | Bez zmian odpowiedzi, kodów błędów i `rules.json` | Parametry tylko w żądaniu, jak `q` | Plan |
| Jeden filtr | Klucz `'date'` w `FILTER_KEYS`, dwa klucze adresu | „Filtry: 2” dla celu i zakresu w projekcie; jeden znacznik zdejmuje oba | ui-design.md |
| Tekst znacznika | Styl `formatDate`, półpauza bez spacji, rok raz albo dwa razy przez przełom roku | Format zakresu dni z projektu, rozszerzony o przypadki, których prototyp nie pokazuje | ui-design.md; plan |

## Zakres

**W zakresie:**
- parametry `from`/`to` API z regułami 400 i warunek w `FEED`;
- testy integracyjne i krok `PrEnvScenariosIT`;
- model filtra w SPA, formatter, atrapa i jej strażnik;
- pola „Od”/„Do” z błędem i znacznik zakresu;
- katalog, E2E ze złamaniami, wzorce F-06;
- dokumentacja (`REPOSITORY_GUIDELINES.md`, `ui-design.md` do akceptacji, `deploy-plan.md`), kontrola PR env, galeria.

**Poza zakresem:**
- skróty okresu i wybór dnia strzałkami (S-59), limit zakresu, zamiana odwróconej pary;
- filtr po dacie oceny;
- echo dat w odpowiedzi;
- „Kolejność” (S-54) i szukanie w treści (S-56);
- nowy indeks i projekcja;
- wzorzec F-06 dla błędu w panelu.

## Architektura i podejście

SPA zapisuje dni w adresie i wysyła je do `GET /api/posts?from&to`. Kontroler sprawdza format, rok i kolejność, po czym zamienia dni na instanty w kalendarzu warszawskim. `PostFilter` niesie granice `publishedFrom`/`publishedBefore`, a `PostRepository` dopisuje dwa warunki `CAST(:x AS timestamptz) IS NULL OR …` do `FEED`, więc strona i `count(*) FILTER` obu zakresów liczą się po tym samym przedziale. W SPA jedna reguła (`isDay`, `dateRangeError`) służy czytaniu adresu i panelowi. Ta sama reguła jest w API i atrapie.

## Fazy w skrócie

| Faza | Co dostarcza | Główne ryzyko |
| --- | --- | --- |
| 1. API | `from`/`to` w `GET /api/posts`, reguły 400, testy granic dnia i scenariusz PR env | Granica doby liczona w UTC albo 500 przy skrajnym roku |
| 2. Model filtra w SPA i atrapa | Zakres w adresie jako jeden filtr, formatter znacznika, atrapa jak API | `sameFilter`/`compact` bez dat: lista się nie przeładowuje, krok przez stronę gubi zakres |
| 3. Panel, znaczniki i ekran | Pola „Od”/„Do” z błędem, znacznik, katalog, E2E, wzorce F-06 | Dane atrapy kończą się 12.10, więc E2E muszą brać dni 10–12.10 |
| 4. Domknięcie i weryfikacja | Dokumentacja, `ui-design.md` do akceptacji, kontrola PR env, galeria | PR env bez postów z dwóch dni: kontrola wymaga przebiegu D-2…D-1 |

**Warunki wstępne:** S-51 (done); issue #187; gałąź `feature/publication-date-filter` od świeżego `origin/main`.

**Szacowany nakład:** ~3–4 sesje w 4 fazach.

## Otwarte ryzyka i założenia

- **Wspólny panel.** S-54 i S-56 dzielą panel filtrów. S-57 (`target-catalog`) trwa równolegle i może zmieniać SQL listy (fragment `INVESTMENT`), więc przy merge'u trzeba uzgodnić kolejność i rozwiązać konflikt w `PostRepository`.
- **Pusty parametr.** Zachowanie `from=` (pusty ciąg) z `LocalDate` w konwersji Springa trzeba sprawdzić przy implementacji i przypiąć testem. Założenie: pusty ciąg to brak granicy.
- **Nowe formaty.** Teksty znacznika jednostronnego, jednego dnia i przez przełom roku oraz tekst błędu to nowe elementy projektu, które właściciel akceptuje na zrzutach.

## Kryteria sukcesu (skrót)

- Użytkownik zawęża listę do dnia albo zakresu polami „Od”/„Do”, także razem z innymi filtrami, i widzi jeden znacznik zakresu nad listą.
- Liczby przełącznika i stronicowanie zgadzają się z zakresem, a zakres przeżywa otwarcie posta i kroki między postami.
- CI (API, SPA, E2E, F-06) i kontrola PR env są zielone, a właściciel zaakceptował wygląd i edycję `ui-design.md`.
