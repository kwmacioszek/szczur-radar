# Złamania testów (S-57)

Każdy wpis to celowe złamanie kodu produkcyjnego tylko w drzewie roboczym, uruchomienie testu, który ma go pilnować, i bezwarunkowe odtworzenie pliku przez `git checkout -- <plik>` (drzewo robocze równe wersji w stagingu, nic z tego nie trafiło do commita).

## Faza 1 — reguła różnych koszyków (kryterium 1.6)

- **Złamanie:** `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetTally.java`, `Stance.merge`: `return first == next ? first : OTHER;` → `return next;` (koszyk drugiego celu posta o tym samym kluczu nadpisuje pierwszy).
- **Polecenie:** `cd szczur-radar-api && ./mvnw -B test -Dtest=TargetTallyTest`
- **Wynik na złamanym kodzie:** czerwony, kod wyjścia 1:
  `Tests run: 41, Failures: 3, Errors: 0` — `TargetTallyTest.twoTargetsOfAPostInDifferentStancesAreOther:75` (asercje w :77 i :78, obie kolejności celów).
- **Odtworzenie:** `git checkout -- szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetTally.java`, potem `git diff --quiet` na tym pliku: bez różnic.
- Testy mutacyjne niezależnie zabijają mutanty `Stance.merge` (`./mvnw -B -Pmutation test`, 2026-12-07: wszystkie 43 mutanty `TargetTally*` zabite).

## Faza 2 — opis paska proporcji liczbami

- **Złamanie:** `szczur-radar-web/src/components/ProportionBar.vue`: w `aria-label` liczba spadkowych zastąpiona liczbą pozostałych (`${props.bearish}` → `${props.other}`).
- **Polecenie:** `cd szczur-radar-web && npx vitest run src/components/ProportionBar.test.ts`
- **Wynik na złamanym kodzie:** czerwony, kod wyjścia 1, `Failed Tests 4`: „is an image described by the target and its three counts” i trzy przypadki „writes each count in its Polish form”.
- **Odtworzenie:** `git checkout -- szczur-radar-web/src/components/ProportionBar.vue`, potem `git diff --quiet` na tym pliku: bez różnic.

## Faza 3 — przejście z nazwy celu do jego postów (kryterium 3.5)

- **Pierwsza próba (nieważna):** usunięcie `q: key` z odnośnika zostawiło nieużywany parametr `key`, więc `vue-tsc` zatrzymał budowę i serwer testów nie wystartował (`Process from config.webServer was not able to start. Exit code: 2`). Czerwień z niewłaściwego powodu, nie liczona.
- **Złamanie:** `szczur-radar-web/src/views/TargetsView.vue`, `postsOf`: `query: { q: key, … }` → `query: { r: key, … }` (odnośnik bez `q`; kod się kompiluje).
- **Polecenie:** `cd szczur-radar-web && npx playwright test e2e/targets.spec.ts`
- **Wynik na złamanym kodzie:** czerwony, kod wyjścia 1, `2 failed, 9 passed`: „klik nazwy celu prowadzi do jego postów ze znacznikiem „Cel”” (`targets.spec.ts:140`) i „klik nazwy celu w zakresie „Wszystkie” zostawia zakres” (`targets.spec.ts:160`).
- **Odtworzenie:** `git checkout -- szczur-radar-web/src/views/TargetsView.vue`, potem `git diff --quiet` na tym pliku: bez różnic.
