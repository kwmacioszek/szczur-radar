# api-review-fixes: apiSecurity zamyka /internal/** — plan

Issue #236. Źródło: C-1 w `context/changes/final-code-review/findings.md` (PR #234).

## Overview

Łańcuch zapasowy `apiSecurity` ma odmawiać każdego żądania do `/internal/**`, żeby trasy crona nie zależały wyłącznie od `securityMatcher` łańcucha `internalSecurity`.

## Current State Analysis

- `SecurityConfig.internalSecurity` (`@Order(1)`, `szczur-radar-api/src/main/java/pl/szczurradar/api/config/SecurityConfig.java:71-92`): `securityMatcher("/internal/**")`, `anyRequest().hasAuthority(PipelineTriggerTokenFilter.AUTHORITY)`.
- `SecurityConfig.apiSecurity` (`@Order(2)`, `:95-108`): kolejno `dispatcherTypeMatchers(ERROR).permitAll()`, trasy publiczne, `/api/admin/**` → ADMIN, `anyRequest().authenticated()`. Brak reguły dla `/internal/**`.
- Testy w pobliżu: `pipeline/api/InternalPipelineRunIT.java`, `pipeline/api/InternalPipelineRunWithoutTokenIT.java`, `auth/AuthorizationCompletenessIT.java` (każda trasa wymaga sesji; `/internal/**` jest tam wyjątkiem z innym poświadczeniem), `internal/PipelineTriggerTokenFilterTest.java`.
- Pułapka testu: przez HTTP z pełnym kontekstem sesja użytkownika na `/internal/**` już dziś dostaje odmowę od `internalSecurity`, więc taki test przejdzie także bez poprawki. Test musi sprawdzać sam łańcuch `apiSecurity` (np. bean `apiSecurity` z kontekstu: `SecurityFilterChain.matches` i decyzja jego `AuthorizationManager` dla `/internal/...` z uwierzytelnionym użytkownikiem) albo inaczej wykazać, że bez nowej reguły pada.

## Desired End State

`apiSecurity` odpowiada odmową (403 przez `JsonAccessDeniedHandler`) na każde żądanie do `/internal/**`, także od zalogowanego użytkownika i admina. Zachowanie `internalSecurity` i cron z tokenem bez zmian.

## What We're NOT Doing

- Nie zmieniamy `internalSecurity`, `PipelineTriggerTokenFilter` ani tras kontrolera.
- Nie zmieniamy ustawień dopasowania ścieżek Spring MVC.
- Bez zmian w SPA, kontrakcie API i migracjach.

## Phase 1: Reguła denyAll i test

### Changes Required:

#### 1. `SecurityConfig.apiSecurity`

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/config/SecurityConfig.java`

**Intent**: łańcuch zapasowy zamyka `/internal/**`, zanim dojdzie do `anyRequest().authenticated()`.

**Contract**: `.requestMatchers("/internal/**").denyAll()` w `authorizeHttpRequests` łańcucha `apiSecurity`, po `dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()` (strony błędów zostają widoczne) i przed `anyRequest()`. Krótki komentarz: obrona w głąb, `internalSecurity` łapie te ścieżki pierwszy.

#### 2. Test łańcucha zapasowego

**File**: nowy test w `szczur-radar-api/src/test/java/pl/szczurradar/api/config/` (nazwa według konwencji, np. `ApiSecurityInternalPathsIT`).

**Intent**: wykazać, że `apiSecurity` sam z siebie odmawia `/internal/**` uwierzytelnionemu użytkownikowi (i adminowi), niezależnie od `internalSecurity`.

**Contract**: test pada po usunięciu reguły z punktu 1 (sprawdzone ręcznie przez chwilowe usunięcie linii). Wzorzec kontekstu jak w istniejących `*IT` (`@SpringBootTest`, `TestcontainersConfiguration`), jeśli test potrzebuje pełnej aplikacji.

### Success Criteria:

#### Automated Verification:

- Nowy test przechodzi, a po chwilowym usunięciu reguły `denyAll` pada.
- `cd szczur-radar-api && ./mvnw -B verify` przechodzi (wszystkie testy, PIT bez spadku progu).

#### Manual Verification:

- Na produkcji po wdrożeniu dzienny przebieg z crona startuje z tokenem (log `pipeline-trigger`, nowy przebieg na `/admin/runs`).

## Testing Strategy

Jeden test łańcucha `apiSecurity`; istniejące `InternalPipelineRunIT` i `InternalPipelineRunWithoutTokenIT` pilnują, że `internalSecurity` działa bez zmian.

## References

- Issue #236, przegląd #224, PR #234
- `szczur-radar-api/src/main/java/pl/szczurradar/api/config/SecurityConfig.java:71-108`

## Progress

### Phase 1: Reguła denyAll i test

#### Automated

- [x] 1.1 Nowy test przechodzi, a po chwilowym usunięciu reguły `denyAll` pada — 8f47be6e
- [x] 1.2 `./mvnw -B verify` przechodzi — 8f47be6e

#### Manual

- [ ] 1.3 Na produkcji dzienny przebieg z crona startuje z tokenem
