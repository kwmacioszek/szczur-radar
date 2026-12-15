<!-- PLAN-REVIEW-REPORT -->
# Plan Review: Karta celu z proporcjami stanowisk (S-58)

- **Plan**: context/changes/target-card-stance-shares/plan.md
- **Mode**: Deep
- **Date**: 2026-12-10
- **Verdict**: REVISE
- **Findings**: 0 critical, 7 warnings, 1 observation

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| End-State Alignment | PASS |
| Lean Execution | WARNING |
| Architectural Fitness | WARNING |
| Blind Spots | WARNING |
| Plan Completeness | WARNING |

## Grounding
29/29 paths ✓, 8/8 symbols ✓, brief↔plan ✓ (one inconsistency → F8); Progress↔Phase 6/6 phases, 31/31 criteria ✓

## Findings

### F4 — Cała faza 2 (V18 + uzupełnianie) tylko dla słowa „(ostrożnie)”

- **Severity**: ⚠️ WARNING
- **Impact**: 🔬 HIGH — architectural stakes; think carefully before deciding
- **Dimension**: Lean Execution
- **Location**: Phase 2; Key Decisions („(ostrożnie)”)
- **Detail**: FR-038 nie wymaga „(ostrożnie)”; wymaga go zaakceptowany projekt (`ui-design.md:453`, `target.html:254`). Dla etykiety przy ≤20 wypowiedziach plan dodawał migrację V18 z wypełnieniem, zmianę `PROJECT`, `completeHedged` przy starcie, `V18BackfillIT`, odtwarzanie w sondzie, okno deployu z `NULL` i runbook. Fakty mają `ordinal`, a `PostController` czyta `findLatestOk` dla każdej strony listy.
- **Fix A ⭐ Recommended**: hedged w czasie żądania — `findLatestOk` dla ≤20 pokazanych postów, `targets[ordinal-1].stance.assertiveness`
  - Strength: Odpada faza 2, F7 i połowa F2; wzorzec istnieje w `PostController`.
  - Tradeoff: Karta czyta JSON 20 ocen wbrew zdaniu w Risk S-58 roadmapy; S-59 powtórzy ten odczyt.
  - Confidence: MED — koszt 20 wierszy JSON pomijalny, niezmierzony sondą.
  - Blind spot: Spójność faktów i JSON (dwie instrukcje) → rozwiązane izolacją `REPEATABLE READ`.
- **Fix B**: Zostawić V18 jak w planie
  - Strength: Karta czyta tylko fakty; S-59 ma hedged gotowe.
  - Tradeoff: Pełna faza i okno deployu (F7).
  - Confidence: HIGH — wzorzec `projectMissing` działa.
  - Blind spot: F7.
- **Decision**: FIXED (Fix A) — faza 2 usunięta, fazy 3–6 → 2–5; `TARGET_STANCES` + `ordinal`, `published_at`; `TargetCatalog.card` w `REPEATABLE READ` z `findLatestOk`; czysta `TargetTally.stances` pod PIT; sekcja S-58 w `deploy-plan.md` i doprecyzowanie Risk S-58 w `roadmap.md` w fazie dokumentów; plan-brief uzgodniony.

### F1 — `author` w TargetStatement musi być @Nullable, brakuje wariantu

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Phase 2 (dawniej 3) §3 Contract, §4 warianty
- **Detail**: Kontrakt pisze `String author`, a `posts.author` jest `TEXT NULL` (V3:92), `Post.java:84` i `PostItem` mają `@Nullable`. `ContractVariantsTest:31-32` wymaga pliku z `null` i bez albo `KNOWN_GAPS`. `channel` jest `NOT NULL` (V13:12-13).
- **Fix**: `@Nullable String author` i wariant „author null” w `target-card.json` (post bez autora w seedzie `TargetCardApiIT`) oraz w próbce.
- **Decision**: FIXED

### F2 — Sonda nie dopuszcza trasy bez „przed” i odtwarza tylko V17

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Phase 2 (dawniej 3) §5
- **Detail**: `BEFORE_MS` to `Map.ofEntries` z 12 trasami; `measure()` sprawdza równość kluczy (`ReadCostProbe.java:233-234`), a `ms(BEFORE_MS.get(name))` (`:1174`) rozpakowuje `null` do `double` (NPE). Plan nie nazywa zmiany typu. (Część o odtwarzaniu V18 odpadła z F4.)
- **Fix**: nazwać typ wartości „przed” (np. `OptionalDouble` albo znacznik → „—” w raporcie), klucze dalej równe nazwom tras.
- **Decision**: FIXED (OptionalDouble, „—” w raporcie)

### F3 — Tally nie ma danych per post; nazwa nowej klasy poza globem PIT

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Architectural Fitness
- **Location**: Phase 2 (dawniej 3) §1; Key Discoveries
- **Detail**: `Targets` (`TargetTally.java:161-173`) trzyma tylko `Map<UUID, Stance>` ze scalonym koszykiem. Plan był niespójny: Key Discoveries filtruje klucz w Javie przed tally, faza każe streamować wszystko do tally i potem `card(key)`, przez co katalog trzymałby dane karty dla ~21 tys. celów / ~7 tys. kluczy. `TargetCardTally` nie pasuje do globu PIT `posts.TargetTally*` (`pom.xml:267`). (Po F4 przykład w planie to już zagnieżdżony `TargetTally.Card`.)
- **Fix**: karta buduje tally tylko z wierszy klucza (statyczne `TargetTally.card(key, Stream<TargetStance>, limit)` albo filtr przed `add`), `Targets` katalogu bez zmian; rekordy karty zagnieżdżone w `TargetTally`.
  - Strength: Katalog nie płaci za dane karty; jedna prywatna reguła `Stance.of`/`merge`.
  - Tradeoff: Dwie ścieżki wejścia do tally.
  - Confidence: HIGH — kształt `Targets` i glob PIT sprawdzone.
  - Blind spot: None significant.
- **Decision**: FIXED — statyczne `TargetTally.card(key, Stream<TargetStance>, limit)` z filtrem klucza, `Targets` bez zmian, rekordy zagnieżdżone pod globem PIT.

### F5 — Faza 1 nie zostawi `ScopeSwitch` bez stylu przy liczbie

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Phase 1 §1–2, kryterium 1.3
- **Detail**: `.scope-count` (--text-muted, tabular-nums, --accent przy `aria-pressed`) nie ma odpowiednika w `OptionGroup` (brak liczby, slotu, reguły). Reguła liczby zostawiona w `ScopeSwitch` łamie grep 1.3. `ScopeSwitch` wyłącza też opcje przy `counts === null`; `ScopeSwitch.test.ts:22,53` łapie `.scope-count`.
- **Fix**: styl liczby (z akcentem przy `aria-pressed`) w `OptionGroup` jako część opcji z liczbą; wyłączanie przy `counts` null w `ScopeSwitch` przez `disabled`; testy liczby po tekście/roli.
- **Decision**: FIXED

### F6 — Nowej trasy `target` w `withinOneScreen` nie pilnuje żaden test

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Completeness
- **Location**: Phase 4 (dawniej 5) §1, kryterium 4.4
- **Detail**: Nie ma `screens.test.ts`; `withinOneScreen` sprawdzają pośrednio `NotificationBell.test.ts:435,461` i `AppShell.test.ts:241,252`, a `scroll.test.ts` ekran postów. Plan nie wskazuje plików.
- **Fix**: w 4.1/4.4 wpisać `NotificationBell.test.ts` i `AppShell.test.ts` z przypadkami katalog ↔ karta i krok karty (bez ponownego odczytu) oraz `scroll.test.ts` z katalogiem ↔ kartą.
- **Decision**: FIXED

### F7 — Wiersze z `hedged = NULL` mogą przeżyć start nowej instancji

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: dawna Phase 2 §3, §5
- **Detail**: Dotyczyło kolumny `hedged` z V18 (uzupełnienie tylko przy starcie, stara instancja pisze `NULL` po starcie nowej).
- **Fix**: sprawdzanie po zakończeniu starej instancji; `NULL > 0` → restart API.
- **Decision**: DISMISSED — nieaktualne po F4 (Fix A): bez kolumny i migracji.

### F8 — „Wszystkie posty o …” może pokazać też mniej postów; brak testu klucza z „/”

- **Severity**: OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Blind Spots
- **Location**: plan-brief „Open Risks”; Phase 4/5
- **Detail**: Brief mówi „więcej postów niż M”, a plan (Key Discoveries) przyznaje, że `LIKE` nie jest nadzbiorem (NFC, spacje) — lista może mieć też mniej. Brief obiecuje test klucza z „/” w adresie SPA, ale żadna faza go nie wymienia (jest tylko test klienta API).
- **Fix**: poprawić zdanie w briefie; dodać do `TargetsView.test.ts` (albo `index.test.ts`) przypadek `/targets/usd%2Fpln` → param `usd/pln` → zapytanie z `key=usd%2Fpln`.
- **Decision**: FIXED (test w `TargetPanel.test.ts`, brief poprawiony)
