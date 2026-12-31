<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: usuwanie przeczytanych powiadomień admina

- **Plan**: context/changes/notification-dismiss/plan.md
- **Scope**: Full plan (3 z 3 faz; faza 3 z otwartym wierszem ręcznym 3.5)
- **Reviewed phases**: 1, 2, 3
- **Date**: 2026-12-31
- **Verdict**: NEEDS ATTENTION
- **Findings**: 0 critical, 2 warnings, 4 observations

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | WARNING |
| Success Criteria | PASS |

## Success criteria

Uruchomione podczas przeglądu na `09479127`:

- 1.1 `./mvnw -B verify`: PASS (1479 testów jednostkowych, 520 IT)
- 1.2 `npm test -- src/contract`: PASS (596)
- 2.1, 3.1 `npm test`: PASS (2107)
- 2.2, 3.2 `npm run build`: PASS
- 3.3 `npm run e2e`: PASS (169)
- 3.4 `npm run visual:docker`: PASS (168, 60 pominiętych)
- 3.6 PR env: nie powtarzane; wynik z implementacji jest w `context/deployment/deploy-plan.md`
- Dodatkowo `design-check app`: PASS (73 pary); CI PR #242: 13 z 13 zielonych
- 3.5 (ręczne): oczekuje na akceptację zrzutów przez właściciela

## Findings

### F1 — Komunikat o nieudanym usunięciu poza widokiem

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/components/NotificationMenu.vue:180
- **Detail**: Komunikat stoi na górze przewijanego panelu (`max-height: 70vh`), a „Usuń” mają zwykle starsze pozycje na dole. Po błędzie fokus wraca na przycisk i widok zostaje na dole. Potwierdzone w Chromium przy 10 pozycjach i DELETE 500: komunikat jest w całości ponad panelem przy 375×667 (-37..-14 px, panel od 180 px) i przy 1280×900 (19..41 px, panel od 72 px). Widać tylko, że znak pracy zniknął. Czytnik ekranu powinien komunikat odczytać (`role="alert"`, niesprawdzone).
- **Fix A ⭐ Recommended**: Przykleić komunikat do góry panelu (`position: sticky`) i dodać test E2E z nieudanym DELETE na długiej liście.
  - Strength: Mała zmiana w CSS; zgodna z `ui-design.md` („nad listą stoi komunikat”).
  - Tradeoff: Komunikat zasłania część listy; zaznaczony przycisk nie może się pod nim schować (`scroll-padding-top`).
  - Confidence: MED — mechanizm jest prosty, ale wygląd trzeba sprawdzić na zrzutach w obu motywach.
  - Blind spot: Zachowanie w Safari.
- **Fix B**: Pokazać komunikat w wierszu, którego usunięcie się nie udało.
  - Strength: Błąd stoi dokładnie tam, gdzie patrzy admin.
  - Tradeoff: Zmienia `ui-design.md`, props `dismissFailed` (id zamiast boolean), kitchen sink i wzorce.
  - Confidence: MED — większa zmiana, wymaga ponownej akceptacji wyglądu.
  - Blind spot: Układ wiersza przy 375 px z długim znacznikiem stanu.
- **Decision**: FIXED (Fix A) — komunikat przyklejony do góry panelu, a „Usuń” po błędzie wysuwa się spod niego (`scrollIntoView` z `scroll-margin-top`); `ui-design.md` uzupełnione. Test E2E z trybem atrapy `NOTIFICATIONS: 'dismiss-error'`; sprawdzone też w Chromium przy 375×667 i 1280×900.

### F2 — Odczyt po usunięciu cofa równoległe oznaczenie jako przeczytane

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/notificationsStore.ts:107
- **Detail**: Oznaczanie odrzuca trwający odczyt tylko przed swoim żądaniem. Usunięcie po sukcesie zawsze wysyła nowy GET. Gdy w tym czasie trwa „Oznacz wszystkie”, GET może mieć stan sprzed oznaczenia i odpowiedzieć po nim. Potwierdzone w Chromium z opóźnionymi odpowiedziami: licznik 2 → 0 → 2, choć serwer ma 0 nieprzeczytanych. Stan naprawia dopiero kolejny odczyt (na stronach admina do 60 s). Przy pojedynczym oznaczeniu licznik może też spaść dwa razy (z czytania kodu). Luka istniała wcześniej przy odczycie co 60 s; ta zmiana dodaje nowy, częstszy wyzwalacz. Pokrewne: gdy usunięcie B odrzuci odczyt uzupełniający po A i samo się nie uda, lista zostaje o jedną pozycję krótsza do następnego odczytu.
- **Fix**: W `notificationsStore.ts` po odpowiedzi serwera ponownie odrzucić trwający odczyt i, jeśli jakiś został odrzucony, zacząć nowy (także po błędzie); licznik zmniejszać tylko wtedy, gdy pozycja na liście jest jeszcze nieprzeczytana. Po teście na każdy przeplot.
  - Strength: Domyka regułę z #235 w jednym miejscu dla oznaczania i usuwania.
  - Tradeoff: Zmienia też istniejące oznaczanie, więc wykracza poza samo usuwanie.
  - Confidence: HIGH — przeplot odtworzony, store ma już testy tego rodzaju.
  - Blind spot: Oznaczenie pozycji spoza 10 widocznych nie zmniejszy licznika lokalnie; dziś UI na to nie pozwala.
- **Decision**: FIXED — `change()` w `notificationsStore.ts`: wspólna reguła dla oznaczania i usuwania; odczyt, który się z nimi pokrywa, jest zastępowany nowym, także po błędzie. Trzy nowe testy store'a i jeden zmieniony (odrzucony odczyt jest ponawiany od razu, a nie przy następnym odświeżeniu). Powtórzone odtworzenie: licznik 2 → 0 i zostaje 0.

### F3 — Fokus po usunięciu może trafić na inną pozycję

- **Severity**: 👁️ OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/components/NotificationBell.vue:91
- **Detail**: Indeks jest liczony przed `await`. Jeśli odczyt co 60 s skończy się w trakcie DELETE i doda nowe powiadomienie na górze, fokus trafi o jedną pozycję za wysoko. Z czytania kodu, nieodtworzone.
- **Fix**: Zapamiętać id następnej pozycji zamiast indeksu i dodać test ze zmianą listy w trakcie DELETE.
- **Decision**: FIXED — fokus według id następnej pozycji, z testem.

### F4 — Komunikat o błędzie zostaje po zamknięciu panelu

- **Severity**: 👁️ OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: szczur-radar-web/src/components/NotificationBell.vue:42
- **Detail**: `dismissFailed` zeruje dopiero następne usuwanie, więc po ponownym otwarciu dzwonka stary błąd nadal tam stoi. Tak samo działa istniejące `markAllFailed`.
- **Fix**: Zerować obie flagi przy zamknięciu panelu (`watch(open)`), z testem.
- **Decision**: FIXED — zamknięcie panelu zeruje oba komunikaty; błąd, który przyjdzie po zamknięciu, widać przy następnym otwarciu. Z testem.

### F5 — Hover i fokus „Usuń” bez wzorca wizualnego

- **Severity**: 👁️ OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Pattern Consistency
- **Location**: szczur-radar-web/visual/targets.ts:779
- **Detail**: `visual/CLAUDE.md` wymaga wpisu w `STATES` dla nowego stanu hover lub focus. `.dismiss` ma własny hover (krawędź, ciemniejszy tekst), a wpisu nie ma, więc CI nie zauważy zmiany jego wyglądu.
- **Fix**: Dodać wpisy hover i focus dla „Usuń” w sekcji „Dzwoneczek” i wygenerować wzorce przez `npm run visual:update`.
- **Decision**: FIXED — wpisy `state-dzwoneczek-usun-hover` i `state-dzwoneczek-usun-focus` w `STATES`, cztery nowe wzorce (375 px, oba motywy).

### F6 — Spacja na „Usuń” bez testu

- **Severity**: 👁️ OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: szczur-radar-web/src/components/NotificationBell.test.ts
- **Detail**: Plan wymagał testu „Enter lub Spacja”. E2E sprawdza Enter, a test komponentu tylko to, że jest to natywny `<button>`. Ryzyko jest małe.
- **Fix**: Użyć Spacji w teście E2E dla F1 (nieudane usunięcie) albo dodać krótki krok w `e2e/admin.spec.ts`.
- **Decision**: FIXED — test E2E z F1 używa Spacji.
