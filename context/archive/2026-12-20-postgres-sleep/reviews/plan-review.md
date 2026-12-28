<!-- PLAN-REVIEW-REPORT -->
# Plan Review: Usypianie produkcyjnego Postgresa razem z API

- **Plan**: context/changes/postgres-sleep/plan.md
- **Mode**: Deep
- **Date**: 2026-12-21
- **Verdict**: REVISE (po poprawkach: SOUND)
- **Findings**: 1 critical, 4 warnings, 2 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | PASS |
| Lean Execution | PASS |
| Architectural Fitness | WARNING |
| Blind Spots | FAIL |
| Plan Completeness | WARNING |

## Grounding
12/12 paths ✓, 5/5 symbols ✓, brief↔plan ✓

## Findings

### F1 — Trigger nie ponawia „połączono, brak odpowiedzi”; limit 3 min jest zły

- **Severity**: ❌ CRITICAL
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Blind Spots
- **Location**: Key Discoveries; Faza 2 § 1 Contract
- **Detail**: Każde żądanie triggera ma `--max-time` = `TRIGGER_REQUEST_TIMEOUT` 60 s (`trigger.sh:35, :162`), a 000 po nawiązanym połączeniu kończy trigger od razu (`trigger.sh:276-279`). Plan zakładał 502 i ponawianie przez 3 min. Jeśli proxy Railway trzyma połączenie, aż API otworzy port, zimny start API plus budzenie bazy powyżej ok. 50 s psuje noc.
- **Fix A ⭐ Recommended**: faza 1 mierzy zachowanie połączenia triggera do API, którego port otwiera się późno; faza 2 dopisuje warunek „zimny start API + najdłuższe budzenie < 60 s”.
- **Fix B**: dłuższy timeout dla `POST /daily` w `trigger.sh`, z testem.
- **Decision**: FIXED (Fix A)

### F2 — Budżet Hikari: niepełna lista ograniczeń i dwa testy IT

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Architectural Fitness
- **Location**: Faza 2 § 1
- **Detail**:
  - Nieudana inicjalizacja zostawia pulę jako null, więc każde `getConnection()` czeka cały budżet od nowa.
  - Start API traci budżet dwa razy (`PipelineStartupRecovery.java:111-117, :144`).
  - Jedna próba może przekroczyć budżet o `connectTimeout` 10 s, bo pgjdbc ignoruje `loginTimeout`.
  - Przy dużym budżecie wdrożenie przekracza domyślny healthcheck 300 s.
  - `HealthIT.java:60-65` i `DeploySafetyIT.java:216-221` startują bez bazy i czekałyby po 2× budżet.
- **Fix**: wzór limitu (2 × budżet + 10 s < 300 s), nadpisanie `initialization-fail-timeout=1` w tych dwóch IT, wiersz w runbooku o skutkach nieudanego budzenia.
- **Decision**: FIXED

### F3 — Brak kontroli stałego diffu po apply

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: Critical Implementation Details; Faza 1 Success Criteria
- **Detail**: Zdanie „każdy push restartuje bazę PR env” opisuje stały diff (`lessons.md` „Nowy bucket w Railway IaC…”). Żadne kryterium nie sprawdzało, że kolejny plan nie ma już zmiany Postgresa.
- **Fix**: nowe kryterium 1.4 (kolejny plan PR env bez zmiany Postgresa) i poprawione zdanie.
- **Decision**: FIXED

### F4 — PR env nie ma PIPELINE_TRIGGER_TOKEN

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 1 (trigger); Faza 3 § 1
- **Detail**: Według `railway.ts:167-172` PR env dostaje token tylko do weryfikacji crona. Bez niego trigger kończy się `config_error`.
- **Fix**: token na API w konfiguracji PR env od fazy 1 (`--stdin`, nigdy nie wypisywany), usuwany w kroku 3.6.
- **Decision**: FIXED

### F5 — Kolejność wyłączenia na produkcji: kolejny merge włącza usypianie z powrotem

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Blind Spots
- **Location**: Faza 3 § 2; Faza 4 § 1
- **Detail**: Wyłączenie w panelu przy zadeklarowanym `true` cofa następny merge (`null → true`: apply włącza usypianie i restartuje bazę). Usunięcie deklaracji to wolna droga przez PR.
- **Fix**: faza 3 ćwiczy kolejność awaryjną (najpierw panel i redeploy, potem PR); runbook zakazuje innych merge'ów, dopóki PR usuwający deklarację nie trafi do `main`.
- **Decision**: FIXED

### F6 — Test IT z fazy 2 jest za mało określony

- **Severity**: OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 2 § 1 (test)
- **Detail**: `docker pause` sprawdza jedną trzymaną próbę, a nie pętlę ponowień Hikari. Nie ma IT dla `migrate`.
- **Fix**: przypadek odrzucanych połączeń, `@MockitoBean OperatorAlertQueue`, kontekst komendy wzorem `LinkCommandIT`.
- **Decision**: FIXED

### F7 — „Każdy klient ≥ 2×”, a tabela fazy 1 ma czterech klientów

- **Severity**: OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: End-State Alignment
- **Location**: Desired End State; Faza 1 § 2
- **Detail**: Research §2 ma ośmiu klientów; w tabeli brakowało `/api/ready`, `/api/deploy-safety`, przeglądarki i CLI operatora.
- **Fix**: tabela obejmuje wszystkich klientów; przeglądarka ma jawną akceptację bez budżetu.
- **Decision**: FIXED
