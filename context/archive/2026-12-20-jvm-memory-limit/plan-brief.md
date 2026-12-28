# Ograniczenie pamięci JVM w szczur-radar-api — Plan Brief

> Full plan: `context/changes/jvm-memory-limit/plan.md`
> Research: `context/changes/jvm-memory-limit/research.md`

## What & Why

Produkcyjne API uruchamia JVM z `-XX:MaxRAMPercentage=75`, czyli z maksymalną stertą 1432 MiB. G1 raz zajętej pamięci nie oddaje: w spoczynku kontener zajmuje ok. 553–650 MB, w nocy do 870 MB. Zmiana ustawia limit sterty i oddawanie pamięci, z wartością ustaloną z pomiaru. Cel to przewidywalna pamięć i zabezpieczenie przed skokami, nie oszczędność (#229).

## Starting Point

`ENTRYPOINT` w `szczur-radar-api/Dockerfile:25` ma jedną flagę. G1 wybiera ergonomia (2 vCPU / 2 GB). Zajętości sterty nikt nie zmierzył, obraz JRE nie ma `jcmd`, a logi Railway są trzymane 7 dni. `JAVA_TOOL_OPTIONS` nie jest ustawione i IaC go ignoruje.

## Desired End State

API startuje z jawnym G1, `-Xmx` z pomiaru, okresowym GC i niższymi progami wolnej sterty, wyjściem przy OOM i stałym logiem GC. CI sprawdza, że te flagi dochodzą do JVM przy limitach Railway. W PR env pamięć po zimnym starcie jest poniżej 527 MiB (553 MB), a API zasypia; to sprawdzenie startu, nie dowód efektu. Po merge'u runbook potwierdza noc bez OOM, spadek pamięci ok. 15 min po końcu nocnego przebiegu (przed zmianą stała płasko na 698–790 MiB) i spoczynek w produkcji, a #229 zostaje zamknięte.

## Key Decisions Made

| Decision | Choice | Why (1 sentence) | Source |
| --- | --- | --- | --- |
| Miejsce flag | `ENTRYPOINT` w `Dockerfile` | `JAVA_TOOL_OPTIONS` nie zmieni flagi z wiersza poleceń, a IaC go nie śledzi. | Research |
| GC | G1 jawnie, nie SerialGC | Serial nie oddaje pamięci po szczycie, a oszczędza tylko ok. 5 MB. | Research |
| Oddawanie pamięci | `G1PeriodicGCInterval=60000`, `Min/MaxHeapFreeRatio=10/30` | G1 w JDK 25 zmienia rozmiar sterty tylko w pauzach Remark i Full GC. | Research |
| Pomiar produkcji | `JAVA_TOOL_OPTIONS=-Xlog:gc,gc+init` ustawione ręcznie przed merge'em | Prawdziwe noce przy jednym PR-ze, bez zmiany zachowania JVM. | Plan |
| Duża noc (1000+ postów) | Bez przebiegu w PR env | Decyzja właściciela; zapas daje reguła z dolną granicą. | Plan |
| Reguła limitu | `N = max(384, ceil(2 × najwyższe „po” / 128) × 128)` MiB | Reguła właściciela w dokładnej postaci, z dolną granicą na start i katalog 30 dni. | Plan |
| OOM | `-XX:+ExitOnOutOfMemoryError` | Bez na wpół zepsutego JVM: restart, odzyskiwanie przebiegu, jasny sygnał. | Plan |
| Weryfikacja produkcji | Runbook w `deploy-plan.md` i #229 | Lekcja: żadnych kroków po merge'u w Progress. | Plan (lessons) |

## Scope

**In scope:**
- log GC w produkcji, pomiar co najmniej 3 nocy i sesji dziennej, wyliczenie `-Xmx` (dowody w `evidence/`);
- flagi w `ENTRYPOINT`;
- straż w CI `api-container-smoke` z limitami Railway;
- weryfikacja w PR env: start, flagi, spoczynek, usypianie;
- dokumentacja: `deploy-plan.md` (tabela, sekcja z runbookiem), README API, `REPOSITORY_GUIDELINES.md`, `infrastructure.md`, odłożony punkt roadmapy.

**Out of scope:**
- przebieg w PR env, także dużej nocy;
- limity metaspace, code cache, `Xss`, direct memory i `TrimNativeHeapInterval`;
- zmiana `API_LIMITS`;
- flagi dla `migrate` i poleceń operatora;
- AOT cache i skrócenie startu;
- pamięć Postgresa;
- zrzut sterty przy OOM.

## Architecture / Approach

Kolejność wynika z danych: pomiar, potem limit, potem weryfikacja. Faza 1 włącza log ręczną zmienną w produkcji i przez kilka nocy zbiera linie GC do repozytorium. Wyliczony `N` wchodzi w fazie 2 do `ENTRYPOINT`, a CI sprawdza linie `gc+init` startu (`Using G1`, `Heap Max Capacity`, `Periodic GC Interval`). Faza 3 potwierdza to samo w Railway PR env i opisuje runbook po merge'u. Ta sama flaga logu w zmiennej i w obrazie nie dubluje linii, więc zmienną usuwa się dopiero po merge'u.

## Phases at a Glance

| Phase | What it delivers | Key risk |
| --- | --- | --- |
| 1. Pomiar sterty w produkcji | Linie GC z co najmniej 3 nocy i sesji dziennej, wyliczony `N` | Restart w złym oknie przerwie przebieg; 7 dni retencji logów |
| 2. Flagi JVM w obrazie i straż w CI | `ENTRYPOINT` z flagami, smoke z limitami sprawdzający flagi | Za niski `N` przy niezmierzonej ścieżce; łagodzi to reguła z zapasem, a OOM kończy proces zamiast go psuć |
| 3. Weryfikacja w PR env i dokumentacja | Dowody z PR env, tabela, sekcja z runbookiem | Baza PR env mniejsza niż produkcyjna |

**Prerequisites:** operator ustawia `JAVA_TOOL_OPTIONS` w produkcji w bezpiecznym oknie (poza 00:30–01:30 i 02:00 UTC, bez przebiegu `RUNNING`), a właściciel loguje się w oknie agenta do sesji dziennej.
**Estimated effort:** co najmniej 3 doby kalendarzowe czekania na noce, potem ok. 1–2 sesje na fazy 2–3.

## Open Risks & Assumptions

- Duża noc (1000+ postów) nie jest zmierzona. Zapas opiera się na regule (2×, co najmniej 384 MiB) i na wniosku z kodu, że dane przebiegu rosną o kilka KB na post.
- Bez okresowego GC na produkcji wartości „po” z młodych kolekcji zawyżają żywe dane. Limit wyjdzie więc raczej za wysoki niż za niski.
- Restart po OOM zakłada domyślną politykę Railway „przy błędzie”, bo API nie ma ustawionej własnej.
- Okresowy GC nie powinien wstrzymywać usypiania, bo usypianie zależy od ruchu wychodzącego. Potwierdza to kryterium 3.3 w PR env.
- Nowe PR envy mogą skopiować `JAVA_TOOL_OPTIONS` z produkcji. To nieszkodliwe, bo zmienna dodaje tylko log.

## Success Criteria (Summary)

- `-Xmx` wynika z zapisanego pomiaru nocy produkcji, a CI pilnuje, że flagi dochodzą do JVM.
- W PR env (po zimnym starcie) i po merge'u w produkcji pamięć API w spoczynku jest poniżej 527 MiB (553 MB), a API zasypia.
- Po pierwszej nocy po merge'u pamięć kontenera wyraźnie spada po końcu przebiegu, przed uśpieniem (runbook, krok 5).
- Pierwsza noc po merge'u kończy się bez OOM; potwierdzenie i zamknięcie w #229.
