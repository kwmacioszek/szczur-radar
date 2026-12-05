<!-- PLAN-REVIEW-REPORT -->
# Plan Review: S-60 — miara „kanał jako cel”

- **Plan**: context/changes/channel-as-target-quality/plan.md
- **Mode**: Deep
- **Date**: 2026-12-03
- **Verdict**: SOUND
- **Findings**: 0 critical, 1 warning, 1 observation

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | PASS |
| Lean Execution | PASS |
| Architectural Fitness | PASS |
| Blind Spots | PASS |
| Plan Completeness | WARNING |

## Grounding
12/12 paths ✓, 9/9 symbols ✓, brief↔plan ✓

Kod potwierdza:

- `Whitespace.normalize` zwraca `""` dla pustego tekstu, nie `null`.
- Anchor jest wymagany: `quote` to tekst 1–100 znaków, pole tylko `title`/`body`, a D6 wymaga dosłownego fragmentu.
- `posts.channel` jest `NOT NULL` z `CHECK <> ''` (`V13`).
- Trasa admina czyta język osobnym wywołaniem z `try/catch`; `open-in-view=false`.
- PIT `posts.AssessmentQuality*` nie obejmuje nowych rekordów ani `text/AnchorText`, zgodnie z S-36.
- Dane zasiewane w `NightSummaryIT` i `InternalPipelineRunIT` nie mają celów, więc ich dokładne asercje tekstu przetrwają.
- Innej normalizacji anchora w kodzie nie ma.

## Findings

### F1 — Reguła „rejestracja źródła” i `SourceTest` pominięte

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 1 §2, Faza 2 §6
- **Detail**: Czwarty próg w `Source` zmienia to, co musi zadeklarować każde nowe źródło. Plan nie aktualizował:
  - Hard Rule „Registering the source” w `REPOSITORY_GUIDELINES.md`;
  - kroku 1 „Adding a source” w `sources/CLAUDE.md:34-41`;
  - `SourceTest:16-26`, który przypina progi.
- **Fix**:
  - `SourceTest` w Fazie 1 §2;
  - Hard Rule i `sources/CLAUDE.md` w Fazie 2 §6;
  - grep `channelTargetThresholdPercent` w kryterium 2.4.
- **Decision**: FIXED (Fix in plan)

### F2 — Gotowość zrzutu i stopka karty opisane nieściśle

- **Severity**: 🔍 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Faza 3 §4 i §5
- **Detail**:
  - `visual/targets.ts:326-335` czeka na dwa obrazki „Tezy w innym języku…”, a plan nie wymieniał tego pliku.
  - Stopka to szablon `{minAttempts}`/`{minTheses}`, nie literał.
- **Fix**:
  - `visual/targets.ts` z warunkiem gotowości dla trzeciej miary w Fazie 3 §5;
  - stopka z `{minTargets}` w Fazie 3 §4.
- **Decision**: FIXED (Fix in plan)
