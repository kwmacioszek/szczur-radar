# S-60: miara „kanał jako cel” — Plan Brief

> Full plan: `context/changes/channel-as-target-quality/plan.md`
> Research: `context/changes/channel-as-target-quality/research.md`

## What & Why

Operator ma widzieć, osobno dla każdego źródła, jaki udział celów oceny to sam kanał posta (`#gielda` na Wykopie, `stocks` na r/stocks). Ma też dostać sygnał, gdy ten udział przejdzie próg. Kontrakt mówi, że tagi kanału „nigdy nie są celem” (§6.4), ale pilnuje tego tylko prompt. Tańszy model robi takie cele 10–18 razy częściej i zanieczyściłby widoki agregujące po celu (FR-037–FR-039).

## Starting Point

Dwie miary jakości (S-35: nieudane próby, S-36: tezy w innym języku) mają wspólny wzór:

- okno 7 dni warszawskich;
- próg per `Source`;
- przejście liczone bez zapisanego stanu;
- linie w podsumowaniu nocy;
- jeden `ASSESSMENT_QUALITY` na noc;
- karta w części „Jakość ocen”.

Cele leżą w JSONB `assessments.output`. Normalizacji anchora z FR-011a nie ma jeszcze w kodzie.

## Desired End State

- **Noc:** każde źródło ma linię `channel 7d (…): channel as target X.X% of N targets; threshold T%` po liniach języka.
- **Alarm:** przejście progu dołącza do jedynego nocnego `ASSESSMENT_QUALITY`.
- **Panel:** trasa admina zwraca `channel` per źródło, a karta źródła pokazuje trzecią miarę „Kanał jako cel”.
- **Odporność:** błąd odczytu celów kosztuje tylko linie i kartę tej miary.

## Key Decisions Made

| Decyzja | Wybór | Dlaczego | Źródło |
|---|---|---|---|
| Mianownik | cele z udanych prób modelu | brzmienie FR-033 v4 („udział celów”); ten sam typ jednostki co tezy w S-36 | Research → Plan (właściciel) |
| Minimum | 500 celów w oknie | jak `MIN_THESES`; na produkcji żadne okno nie miało mniej niż 1395 celów | Plan (właściciel) |
| Progi | Wykop 1 %, Reddit 2 % | produkcja: Wykop maks. 0,25 %, Reddit maks. 0,58 %; zero przejść na historii; Wykop łapie model jak deepseek (1,6 %) | Plan (właściciel), odczyt produkcji 2026-12-03 |
| Dane do progów | odczyt produkcji tylko do odczytu podczas planu | progi na danych, jak w S-35 i S-36, a nie na 6 zdarzeniach z nagrań | Plan (właściciel) |
| Normalizacja | §10 białe znaki, `Locale.ROOT`, bez wiodącego `#` (FR-011a) w `text/AnchorText` | jedna definicja, z której skorzysta S-57; bez zależności od locale bazy | Research |
| Prefiks `r/` | zdejmowany tylko w porównaniu z kanałem, z dopiskiem w PRD | łapie `r/stocks` na kanale `stocks`; FR-011a zostaje bez zmian | Plan (właściciel) |
| Gdzie liczyć | Java nad strumieniem SQL, osobna transakcja | wzór S-36: izolacja błędu, test z tabelą przypadków | Research |
| Alarm | część tego samego `ASSESSMENT_QUALITY` | kolejka zrzuca drugi taki sam event dla przebiegu w ciągu 10 min | Research |
| Kanał = nazwa aktywa (r/Bitcoin) | ryzyko w runbooku, bez kodu | dziś teoretyczne; sprzeczność §6.4 i §6.3 kontraktu | Research |

## Scope

**In scope:**
- `text/AnchorText` (normalizacja FR-011a i predykat kanału) z tabelą przypadków;
- próg `channelTargetThresholdPercent` w `Source`;
- zapytanie celów, okno i przejście w `AssessmentQuality` (PIT zielony);
- linie nocy, część alarmu, opis `AlertEvent`, fixture i test crona, scenariusz H `PrEnvScenariosIT`;
- pole `channel` i `minTargets` w trasie admina, kontrakt (nowy plik `channel-unavailable`), typy TS, tryb atrapy `nochannel`, karta, Vitest, E2E, zrzuty;
- dokumentacja: `pipeline/CLAUDE.md`, `REPOSITORY_GUIDELINES.md`, sekcja S-60 w `deploy-plan.md`, dopisek w PRD.

**Out of scope:**
- migracja, tabela, zapisany stan, nowy event, `AttentionReason`;
- reguła walidatora odrzucająca taki cel;
- grupowanie katalogu celów (S-57);
- składanie diakrytyków i zdejmowanie interpunkcji;
- zmiany projektu UI;
- ponowne nagranie scenariuszy;
- `text/` w profilu PIT.

## Architecture / Approach

Ten sam przepływ co miara języka:

1. Natywne SQL strumieniuje `(source, channel, anchor.quote)` celów udanych prób modelu w oknie.
2. `AssessmentQuality.channels` liczy naruszenia przez `AnchorText.namesChannel`.
3. Wynik przechodzi przez wspólne `status` i `crossed`.

Odbiorcy wyniku:

- `NightSummary` czyta kanał po języku we własnej transakcji `measureRead`; `Night.qualityAlert()` dokłada przejścia kanału po przejściach języka;
- trasa admina czyta kanał osobno, z `null` przy błędzie, a SPA rysuje trzecią miarę istniejącą funkcją `measure(...)`.

## Phases at a Glance

| Faza | Co daje | Główne ryzyko |
|---|---|---|
| 1. Miara w API | `AnchorText`, próg, zapytanie, okno i przejście z testami | żywe mutanty PIT w `AssessmentQuality*` |
| 2. Noc i alarm | linie `channel 7d`, alarm, cron, scenariusz H, dokumentacja | rozjazd fixture crona z IT; limit bajtów ntfy |
| 3. Część „Jakość ocen” | trasa, kontrakt, atrapa, karta, E2E, zrzuty | strażnicy kontraktu (warianty, tryby atrapy) i zrzuty bazowe |
| 4. Weryfikacja w PR env | CI, trasa, noc i zrzut w PR env; akceptacja właściciela | zmienne testowe crona zostawione w PR env |

**Prerequisites:** S-50 na `main` (jest); gałąź `feature/channel-as-target-quality` od świeżego `origin/main`; issue #192.
**Estimated effort:** około 3–4 sesji w 4 fazach.

## Open Risks & Assumptions

- **Reddit to głównie `stocks` na r/stocks** (35 z 38 naruszeń, w tym 20 jako `asset`). Gdy „stocks” jest zwykłym słowem, część może być fałszywie dodatnia. Próg 2 % ma nad tym 3,5-krotny zapas.
- **Próg Reddita na 2 % łapie tylko duży wzrost.** Model 3 razy gorszy od luny przejdzie niezauważony. Tańsze modele na Reddicie nie były mierzone.
- **Wykop czyta dziś tylko tag `gielda`.** Nowy tag lub subreddit nazwany jak aktywo zmieni sens miary dla tego źródła (runbook).
- **Pierwsza noc** nie zgłosi przejścia źródła, które było już ponad progiem wcześniej. Na produkcji żadne nie jest.

## Success Criteria (Summary)

- Noc na produkcji ma linie `channel 7d` dla Wykopa i Reddita poniżej progu, a karta „Jakość ocen” ma trzecią miarę.
- Model, który robi cele z kanału na poziomie tańszych modeli (≥1,6 % na Wykopie), daje jeden `ASSESSMENT_QUALITY` z częścią kanału.
- Błąd odczytu celów nie gasi podsumowania nocy ani pozostałych miar.
