<!-- PLAN-REVIEW-REPORT -->
# Plan Review: Wyszukiwanie z warunkiem celu w progu sondy kosztu

- **Plan**: `context/changes/search-target-feed-cost/plan.md`
- **Mode**: Deep
- **Date**: 2026-12-16
- **Verdict**: REVISE (przed triage), SOUND po poprawkach
- **Findings**: 0 critical, 2 warnings, 1 observation

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | WARNING |
| Lean Execution | PASS |
| Architectural Fitness | PASS |
| Blind Spots | WARNING |
| Plan Completeness | WARNING |

## Grounding

Ścieżki ✓, symbole ✓, brief↔plan ✓, Progress↔fazy ✓

## Pomiar z przeglądu

Czwarta baza z danych sondy (commit `0bb1e748`, ten sam harness i metoda co w `evidence/explain/README.md`, zbudowana w klonie w katalogu tymczasowym). Mediana z 10 wykonań psql po 3 rozgrzewkach, w ms: plan niestandardowy / ogólny. „Dziś” to `SEARCH_TARGET_FEED` z JIT, E i G z `jit=off`. Każdy kształt zwrócił te same wiersze i liczniki (md5). Strona 1, zakres „Inwestycyjne”, od najnowszych.

| Trasa | Posty | Dziś | E | G |
| --- | ---: | ---: | ---: | ---: |
| `jest`, `company` + `bullish` (#217) | 3 602 | 349,5 / 202,7 | 215,0 / 183,8 | 90,6 / 181,7 |
| `nie`, `company` + `bullish` | 17 557 | 396,8 / 202,8 | 203,2 / 185,3 | 309,7 / 394,7 |
| `nie`, `company` | 34 571 | 256,2 / 416,2 | 368,4 / 325,3 | 298,6 / 395,6 |
| `nie`, `unknown` + `unclear` | 98 | 12,0 / 12,8 | 11,9 / 11,5 | 292,5 / 372,3 |
| `nie`, `macro_topic` + `bearish` | 1 771 | 18,8 / 48,4 | 21,9 / 24,3 | 334,4 / 374,6 |
| `nie`, `unknown` | 2 088 | 50,0 / 47,3 | 23,9 / 45,5 | 349,9 / 398,6 |
| `nie`, `macro_topic` | 8 247 | 393,4 / 90,7 | 75,4 / 94,2 | 319,4 / 375,9 |
| `nie`, `company`, tydzień dat („dziś” bez JIT) | 587 | 46,1 / 16,5 | 12,0 / 17,5 | 10,8 / 211,6 |
| `sie`, `company` | 14 245 | 245,6 / 403,9 | 349,3 / 310,5 | 330,3 / 212,7 |
| `the`, `company` | 9 384 | 208,0 / 361,3 | 331,1 / 302,7 | 201,7 / 249,6 |
| `jest`, `unknown` + `unclear` | 17 | 17,9 / 12,8 | 10,7 / 12,6 | 97,9 / 230,0 |
| `jest`, `macro_topic` + `bearish` | 333 | 17,6 / 16,4 | 44,0 / 21,6 | 91,9 / 178,1 |
| `jest`, `macro_topic` | 1 646 | 313,7 / 88,7 | 71,7 / 86,6 | 78,1 / 179,4 |
| 10 polskich słów, `company` + `bullish` | 1 351 | 712,3 / 283,4 | 296,2 / 293,1 | 900,1 / 589,9 |
| 10 polskich słów, `company` | 2 778 | 789,7 / 634,6 | 542,8 / 455,6 | 818,7 / 598,6 |
| 10 słów dwuliterowych, `company` | 3 070 | 900,0 / 692,3 | 598,8 / 490,5 | — |
| 7 słów `with this the and for of to`, `company` | 4 167 | 608,8 / 521,8 | 552,6 / 403,6 | 394,6 / 392,6 |
| 10 słów sondy, `q` = `ra` | 542 | 202,9 / 180,1 | 188,9 / 197,2 | — |
| 10 słów sondy, `q` = `a` | 1 774 | 844,5 / 632,9 | 425,8 / 416,0 | — |
| 10 słów sondy, częsty `target` | 378 | 513,9 / 105,4 | 136,5 / 113,2 | — |
| `nie`, `q` = `a` | 36 403 | 651,4 / 452,3 | 325,6 / 347,2 | — |

Bez warunku celu (`SEARCH_FEED_INDEXED`, obecny kod): `nie` 275,4 / 290,5 (bez JIT), 10 polskich słów 791,6 / 567,5 (z JIT).

Słowa: 10 polskich to `nie na do to ze od po za ja w`, 10 dwuliterowych to `na do to ze od po za ja o w`.

## Findings

### F1 — Reguła wyboru G spowalnia częste słowa i wąskie filtry

- **Severity**: ⚠️ WARNING
- **Impact**: 🔬 HIGH — architectural stakes; think carefully before deciding
- **Dimension**: Blind Spots
- **Location**: Implementation Approach (tabela reguły), Phase 2 §1
- **Detail**: Plan wybierał G dla każdego filtra z samym rodzajem lub kierunkiem (albo oboma), bo postów ze słowem miało być mniej niż postów celów. Mierzył to na `jest` (ok. 15 tys. postów). `nie` też ma słowo dla indeksu i występuje w ok. 74 tys. postów. W planie ogólnym G szuka wtedy celów osobno dla każdego posta ze słowem. Przy rodzaju i kierunku razem E nie przekroczyło 300 ms, a G doszło do 900 ms.
- **Fix A ⭐ Recommended**: G tylko, gdy podano dokładnie jeden z warunków (rodzaj albo kierunek) i nie ma dat; inaczej E.
  - Strength: usuwa pogorszenia dla pary warunków i dla dat; nowe trasy i #217 w progu.
  - Tradeoff: `zabka` z rodzajem i kierunkiem ok. 192 zamiast 6 ms, #217 ok. 215 zamiast 177 ms.
  - Confidence: HIGH — zmierzone w obu planach.
  - Blind spot: pojedynczy wąski rodzaj nadal zwalnia (`nie` + `unknown`: 50 → 399 ms), w progu.
- **Fix B**: tylko E i `jit=off`, bez G i bez reguły.
  - Strength: bez czwartego tekstu i nowej metody.
  - Tradeoff: dziesięć słów z samym `company` ma 451 ms, tuż ponad progiem.
  - Confidence: MEDIUM — o wyniku bramki decyduje 1 ms.
  - Blind spot: sonda przez JDBC dolicza odczyt postów strony.
- **Decision**: FIXED (Fix A)

### F2 — Plan obiecuje próg dla każdej trasy, a to nieprawda

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: End-State Alignment
- **Location**: Overview, Desired End State, Phase 1 §1
- **Detail**: Dziesięć polskich słów z `company` ma 543 ms w E i 819 ms w G, dziesięć słów dwuliterowych z `company` 599 ms. Przyczyną jest sprawdzanie wielu słów: te same polskie słowa bez warunku celu mają dziś 792 ms. Sonda tego nie widzi, bo jej dziesięć słów jest po angielsku (11 % postów).
- **Fix**: Zawęzić obietnicę do tras sondy, wpisać oba przypadki do „What We're NOT Doing”, dodać do bramki `nie` + `company` + `bullish` i `nie` + `company`, a koszt wielu częstych słów zgłosić jako osobne issue.
- **Decision**: FIXED

### F3 — Kryterium 3.1 nie wykryje nieaktualnych opisów

- **Severity**: OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Phase 3, kryterium 3.1
- **Detail**: README sondy nie zawiera „three texts” (pisze „the choice between the three”, wiersz 267), więc grep przechodził bez poprawki. Plan pomijał też komentarze w `PostRepositoryIT.java:513` i `:565`.
- **Fix**: Rozszerzyć grep o „between the three” i `PostRepositoryIT.java`, a komentarze dopisać do Phase 2 §4.
- **Decision**: FIXED
