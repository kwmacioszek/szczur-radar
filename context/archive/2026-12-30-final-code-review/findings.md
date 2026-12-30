# Ustalenia przeglądu kodu (#224)

Narzędzie: `/code-review high <ścieżka>`, każdy obszar osobno, model Opus 5.5 (bez `--include-nits` i `--include-pre-existing`).

Decyzja przy każdym ustaleniu: **poprawka** (osobna zmiana przed 2027-01-03), **README** (znane ograniczenia) albo **Parked**.

## 1. `szczur-radar-api/src/main/java/pl/szczurradar/api/posts`

Przegląd 2026-12-30: brak istotnych ustaleń.

## 2. `szczur-radar-api/src/main/java/pl/szczurradar/api/config` (bezpieczeństwo tras)

Przegląd 2026-12-30: jedno ustalenie, poziom `nit` (obrona w głąb, dziś niewykorzystywalne).

### C-1. `apiSecurity` nie zamyka `/internal/**` (`SecurityConfig.java:108`)

- **Stan:** trasy crona chroni tylko `securityMatcher("/internal/**")` łańcucha `internalSecurity` (`@Order(1)`, rola z tokenu wyzwalacza). Łańcuch zapasowy `apiSecurity` (`@Order(2)`) nie ma reguły dla `/internal/**` i kończy się na `anyRequest().authenticated()`.
- **Scenariusz:** jeśli kiedyś matcher łańcucha wewnętrznego minie ścieżkę, którą Spring MVC nadal skieruje do `InternalPipelineRunController` (np. po zmianie ustawień dopasowania ścieżek), zwykły zalogowany użytkownik wywoła `POST /internal/pipeline-runs/daily` bez tokenu.
- **Poprawka:** `.requestMatchers("/internal/**").denyAll()` w `apiSecurity` przed `anyRequest()` i test, że sesja użytkownika dostaje 403 na `/internal/**`.
- **Propozycja:** poprawka (jedna linia i test). Jeśli nie zdążymy przed zamrożeniem, to `## Parked`.
- **Decyzja (2026-12-30):** poprawka, osobna zmiana w API.

## 3. Migracje V17–V19

Przegląd 2026-12-30: jedno ustalenie, poziom `important`.

### M-1. Wyszukiwanie i filtr cytatu bez normalizacji Unicode (`V18__post_search_text.sql:23`, V17 `quote_lower`)

- **Stan:** `search_fold` robi tylko `lower()` i `translate()` złożonych liter ą ć ę ł ń ó ś ź ż, bez `normalize(…, 'NFC')`. Tytułu, treści ani słów z `PostFilter.searchWords()` nie normalizuje też nikt po stronie Javy (`Normalizer` mają tylko `AnchorText` i `LanguageEvidence`). Ta sama luka jest w `quote_lower` z V17, porównywanym z `lower(:pattern)`. V19 (`target_key`) już normalizuje do NFC, więc trzy reguły tekstu są niespójne.
- **Scenariusz:** post wklejony z macOS albo z PDF ma rozłożone „zażółć” (`z` + U+0307 itd.). `search_text` zachowuje znaki łączące, a wpisane „zażółć” daje po złożeniu `zazolc`: `strpos` = 0, posta nie ma w wynikach. To samo dotyczy `?quote=giełda` przy rozłożonej kotwicy.
- **Poprawka:** nowa migracja (V20) dodaje `pg_catalog.normalize(value, 'NFC')` w `search_fold` i w `quote_lower`, a za nią idą `rules.json` i `SpaRulesTest` (jak przy `target_key()`). Uwaga: przeliczenie kolumny generowanej przepisuje `posts` pod ACCESS EXCLUSIVE (sekundy przy ok. 25 000 postów, jak V18).
- **Pomiar 2026-12-30 (produkcja, transakcja `READ ONLY`):** 29 802 posty, z nich 2215 ma znaki z zakresu U+0300–U+036F, ale prawie wszystkie to emotikony Wykopu typu ( ͡° ͜ʖ ͡°) (U+0361 w 2204 postach, U+035C w 1938, U+032F w 273). NFC zmienia tekst **jednego** posta (7 × U+0328, rozłożone „ą”/„ę”); tylko dla niego `search_fold` przed NFC i po NFC daje inny wynik. Cytaty kotwic (`post_targets.quote`, 43 090): 0 rozłożonych i 0 różnic po NFC.
- **Decyzja (2026-12-30):** znane ograniczenie w README, bez migracji V20. Jeden post na prawie 30 000 nie uzasadnia przepisania `posts` pod ACCESS EXCLUSIVE tuż przed zamrożeniem.

## 4. `szczur-radar-web/src`

Przegląd 2026-12-30: dwa ustalenia, poziom `important`. Oba dotyczą tylko widoków admina.

### W-1. Odczyt listy powiadomień cofa „przeczytane” (`notificationsStore.ts:65`)

- **Stan:** `markNotificationAsRead` i `markAllNotificationsAsRead` po POST poprawiają listę, ale nie unieważniają trwającego `loadNotifications` (nie zwiększają `latestLoad`).
- **Scenariusz:** na `/admin` 60-sekundowy odczyt dzwonka wysyła GET, a zaraz potem admin klika „Oznacz wszystkie jako przeczytane”. POST wraca (204), licznik spada do 0. Wolniejszy GET przychodzi później z `current === latestLoad` i przywraca stan sprzed oznaczenia: N nieprzeczytanych i `readAt = null`. Licznik kłamie do następnego odczytu (10–60 s lub dłużej).
- **Poprawka:** w obu funkcjach oznaczania zwiększyć `latestLoad` (i wyczyścić `loading`) przed czekaniem na POST albo po udanym POST wywołać `loadNotifications()`. Do tego test jednostkowy z GET, który odpowiada po POST.
- **Propozycja:** poprawka.
- **Decyzja (2026-12-30):** poprawka, wspólna zmiana w SPA (W-1 + W-2).

### W-2. „Nowy przebieg” po wiosennej zmianie czasu podpowiada przedwczoraj (`views/admin/AdminRunsView.vue:35`)

- **Stan:** `yesterday()` odejmuje od teraz stałe 24 h i dopiero potem bierze datę warszawską. Dzień przed wiosenną zmianą czasu ma 23 h.
- **Scenariusz:** 2026-03-30 00:30 CEST minus 24 h to 2026-03-28 23:30 CET, więc formularz domyślnie podpowiada 2026-03-28. Admin klika „Uruchom” i 2026-03-29 nie zostaje pobrany. Jesienna zmiana (dzień 25 h) daje poprawny dzień.
- **Poprawka:** zastąpić własne `yesterday()` istniejącym `warsawYesterday(new Date())` z `src/days.ts` (przesuwa o dzień kalendarzowy). Do tego test z zegarem ustawionym na 2026-03-30 00:30.
- **Propozycja:** poprawka (zmiana w jednym miejscu, ta sama zmiana co W-1).
- **Decyzja (2026-12-30):** poprawka, wspólna zmiana w SPA (W-1 + W-2).

## Podsumowanie

| ID | Obszar | Poziom | Decyzja |
|----|--------|--------|---------|
| C-1 | `SecurityConfig` – `apiSecurity` nie zamyka `/internal/**` | nit | poprawka (zmiana w API) |
| M-1 | V17/V18 – wyszukiwanie i cytat bez NFC | important | znane ograniczenie w README (1 post na 29 802) |
| W-1 | `notificationsStore` – GET cofa oznaczenie przeczytanych | important | poprawka (zmiana w SPA) |
| W-2 | `AdminRunsView` – „wczoraj” po wiosennej zmianie czasu | important | poprawka (zmiana w SPA) |

Podział zatwierdzony przez właściciela 2026-12-30: jedna zmiana w SPA (W-1 + W-2), jedna w API (C-1), M-1 jako wpis w README.
