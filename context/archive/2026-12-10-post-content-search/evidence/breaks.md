# Faza 1: testy czerwone na swoich złamaniach (2026-12-11)

Każde złamanie było edycją tylko w worktree, przy plikach fazy w stagingu; po przebiegu plik wracał przez `git checkout -- <plik>` (pusty diff sprawdzony).

## Wybór słowa do indeksu po samej długości

- Złamanie: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostFilter.java`, w `indexWord()` `int run = longestAlphanumericRun(word);` → `int run = word.length();`.
- Przebieg: `./mvnw -B test -Dtest=PostFilterTest` — czerwony: `Tests run: 10, Failures: 3`:
  - `theIndexWordHasTheLongestRunOfAtLeastThreeLettersOrDigits` („s&p ai” dałoby „s&p”),
  - `theIndexWordIsChosenByItsRunNotByItsLength`,
  - `theSearchPatternContainsTheIndexWordWithTheWildcardsAndTheEscapeEscaped`.
- Po odtworzeniu: zielony.

## Mapa składania bez wielkich liter

- Złamanie: `szczur-radar-api/src/main/resources/db/migration/V18__post_search_text.sql`, mapa `'ąćęłńóśźżĄĆĘŁŃÓŚŹŻ', 'acelnoszzacelnoszz'` → `'ąćęłńóśźż', 'acelnoszz'`.
- Pierwsza próba: `PostRepositoryIT.searchFoldIsTheMapOfTheRulesRegistry` (i `PostsApiIT`) zostały **zielone**. W bazie testowej (`en_US.utf8`) `lower()` sam zmienia polskie wielkie litery, więc mapa bez nich daje ten sam wynik. `COLLATE "C"` przy wywołaniu też nie pomaga: wstawiona funkcja SQL bierze kolację parametru, nie wywołania (sprawdzone w `postgres:18`: `lower('ĄŻ' COLLATE "C")` = `ĄŻ`, ale `sf('ĄŻ' COLLATE "C")` = `az`).
- Wzmocnienie: nowy `PostRepositoryIT.searchFoldFoldsThePolishCapitalsInTheLocaleC` tworzy bazę `LOCALE 'C'` (jak odtworzenie w `restore-check.sh`, `C.UTF-8`), zakłada w niej `search_fold` z tekstu V18, sprawdza, że `lower('ĄŻ')` zostawia `ĄŻ`, i porównuje `search_fold(searchFold.from)` z `searchFold.to` z `rules.json`.
- Przebieg ze złamaniem: `./mvnw -B verify -Dit.test=PostRepositoryIT` — czerwony: `Tests run: 21, Failures: 1`, `searchFoldFoldsThePolishCapitalsInTheLocaleC: expected "acelnoszzacelnoszz" but was "acelnoszzĄĆĘŁŃÓŚŹŻ"`.
- Po odtworzeniu: zielony (21/21).
