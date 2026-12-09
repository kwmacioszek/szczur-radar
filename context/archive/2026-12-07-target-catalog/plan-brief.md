# Katalog celów (S-57) — Plan Brief

> Full plan: `context/changes/target-catalog/plan.md`
> Research: `context/changes/target-catalog/research.md`

## What & Why

Użytkownik ma zobaczyć, o jakich celach (spółkach, aktywach, tematach) pisano w wybranym okresie: ile postów wspomina każdy cel i jak rozkładają się stanowiska autorów (wzrostowe, spadkowe, pozostałe). Stąd przechodzi do postów celu (FR-037, FR-038). Liczenie powstaje w API, bo tę samą agregację wezmą karta celu (S-58) i przegląd dnia (S-59).

## Starting Point

API ma regułę „najnowsza ocena `ok`” i regułę zakresu (`PostRepository.FEED`, `INVESTMENT`), strumień celów z miary S-60 i jedną normalizację tekstu celu `AnchorText.normalize`. SPA ma przełącznik zakresu, tabelę, stronicowanie i stany widoków. Nie ma trasy katalogu, paska proporcji, grupy opcji ani ekranu „Cele”.

## Desired End State

W nawigacji jest „Cele”. Ekran pokazuje tabelę celów z okresu „Wczoraj / 7 dni / 30 dni” (domyślnie 7 dni, zakończone na wczoraj). Każdy wiersz ma nazwę z rodzajem, liczbę postów, trzy koszyki i pasek udziału.

Użytkownik szuka celu po nazwie, zmienia kolejność (liczba postów albo nazwa), zakres postów i stronę. Wszystko to jest w adresie. Klik nazwy prowadzi do listy postów z filtrem `q`. „#orlen” i „Orlen” są jedną pozycją, a „Orlenu” osobną.

## Key Decisions Made

| Decision | Choice | Why (1 sentence) | Source |
| --- | --- | --- | --- |
| Gdzie grupować | SQL rozwija cele, Java grupuje przez `AnchorText.normalize` | Jedna definicja normalizacji, niezależna od locale bazy, jak w S-36 i S-60 | Research |
| „#orlen” vs „Orlen” | Jedna pozycja; odmiany osobno | Tak mówi PRD v4 (`prd.md:140`); linię Risk roadmapy trzeba poprawić | Research |
| Koszyki | `bullish` → wzrostowe, `bearish` → spadkowe, reszta → pozostałe; `hedged` bez wpływu | Definicja z `ui-design.md:456` | Research |
| Okresy | „Wczoraj”, „7 dni”, „30 dni” zakończone na D-1, domyślnie 7 dni, bez progu | Przebieg nocny zbiera D-2…D-1, więc „Dziś” byłoby prawie zawsze puste | Plan (właściciel) |
| Przełącznik zakresu | Zostaje jak w projekcie; liczby to posty okresu w obu zakresach | FR-007 v4; przez D15 tabela jest taka sama w obu zakresach | Plan (właściciel) |
| Kolejność | „liczba postów” (domyślnie) i „nazwa”; remis po nazwie | Mały koszt, cel można znaleźć bez wpisywania | Plan (właściciel) |
| Przejście do postów | `/posts?q=<klucz>` z istniejącym filtrem „zawiera” | Ten sam mechanizm co „Wszystkie posty o …” z karty celu; lista bywa większa niż liczba w katalogu | Plan (właściciel) |
| Dwa cele posta o tym samym kluczu | Post liczy się raz; różne koszyki → pozostałe | Posty = suma koszyków w każdym wierszu, jak w prototypie | Plan (właściciel) |
| Nazwa i rodzaj wiersza | Najczęstsza oryginalna forma i najczęstszy rodzaj, z remisami | Klucz jest małymi literami, a prototyp pokazuje „Orlen” | Plan |
| Indeks i projekcja | Bez nowego indeksu i migracji; pomiar 20 tys./100 tys. z progiem 300 ms | Wystarczą indeksy okresu i najnowszej oceny | Research |

## Scope

**In scope:**
- `GET /api/targets` z kontraktem, `rules.json` (`targetPeriod`, `targetOrder`), typami TS, próbką i mockiem.
- `TargetTally` (pod PIT) i `TargetCatalog` do ponownego użycia w S-58 i S-59.
- Scenariusz w `PrEnvScenariosIT` i pomiar kosztu.
- Komponenty `ProportionBar` i `OptionGroup` na kitchen sinku.
- Ekran `/targets`, pozycja „Cele”, testy E2E i wzorce F-06.
- Poprawki `ui-design.md`, roadmapy, `REPOSITORY_GUIDELINES.md` i `deploy-plan.md`.

**Out of scope:**
- Karta celu (S-58), przegląd dnia (S-59).
- Scalanie odmian i nazw spółek, trend.
- Dokładny filtr listy po kluczu.
- Normalizacja w SQL, indeksy JSONB, projekcja `post_targets`.
- Kolejność po udziałach, próg postów.
- Zmiana dat postów w mocku.

## Architecture / Approach

`TargetController` zamienia okres na dni warszawskie (`to` = wczoraj). `TargetCatalog` w jednej transakcji tylko do odczytu:
1. czyta strumień `(post, quote, kind, direction)` z `PostRepository`: wspólny LATERAL najnowszej oceny `ok`, warunek okresu na `published_at`, reguła `INVESTMENT`;
2. przepuszcza go przez `TargetTally` (klucz, para post–klucz, koszyki, nazwa, rodzaj);
3. dolicza posty okresu w obu zakresach jednym zliczaniem;
4. filtruje po nazwie, sortuje i dzieli na strony czystą metodą `TargetTally` (pod PIT).

Ekran `TargetsView` idzie wzorcem `FeedView`: stan w adresie, odrzucanie spóźnionych odpowiedzi, stany i fokus nagłówka.

## Phases at a Glance

| Phase | What it delivers | Key risk |
| --- | --- | --- |
| 1. API, kontrakt i koszt | Trasa z regułami, kontrakt po obu stronach, mock, scenariusz, pomiar | Wydzielenie LATERAL z `FEED` nie może zmienić tekstu zapytań feedu |
| 2. Komponenty | `ProportionBar` i `OptionGroup` z wzorcami | Kolory pasków muszą przejść kontrast w obu motywach |
| 3. Ekran „Cele” | Route, nawigacja, widok, E2E, wzorce | Nowa pozycja w pasku zmienia wzorce wszystkich widoków |
| 4. Domknięcie | Dokumenty, PR env, galeria | Świeży PR env wymaga przebiegu (koszt LLM) |

**Prerequisites:** S-52 (zakres postów, `ScopeSwitch`) i S-60 (`AnchorText`) zmergowane; gałąź `feature/target-catalog` od świeżego `origin/main`; issue #189.
**Estimated effort:** ~3–4 sesje w 4 fazach. Faza 1 jest największa.

## Open Risks & Assumptions

- Wolumen produkcji jest nieznany (szacunek ~270 postów dziennie sprzed Reddita). Pomiar w fazie 1 i `EXPLAIN` po merge'u to sprawdzą.
- Mock ma dane tylko w „30 dni”, więc domyślny widok w testach to pusty katalog. To świadome, a wzorzec z danymi to `/targets?period=30d`.
- Link `?q=<klucz>` może pokazać więcej postów niż kolumna „Posty”. Właściciel to zaakceptował.
- Edycje `ui-design.md` („Wczoraj”, kolejności, przejście, „Grupa opcji”) wymagają akceptacji właściciela na zrzutach.

## Success Criteria (Summary)

- Użytkownik otwiera „Cele” i widzi cele z liczbami, w których Posty = Wzrostowe + Spadkowe + Pozostałe, a „#orlen” i „Orlen” to jeden wiersz.
- Zmiana okresu, zakresu, nazwy, kolejności i strony działa i zostaje w adresie, a nazwa celu prowadzi do jego postów.
- CI jest zielone, a w PR env liczba postów celu zgadza się z postami tego klucza z prawdziwego przebiegu.
