# spa-review-fixes: powiadomienia admina i „wczoraj” po zmianie czasu — plan

Issue #235. Źródło: W-1 i W-2 w `context/changes/final-code-review/findings.md` (PR #234). Plan napisany bez wywiadu `/10x-plan` (właściciel 2026-12-30: poprawki z przeglądu robią subagenci według krótkich planów).

## Overview

Dwie niezależne poprawki w widokach admina: oznaczenie powiadomień jako przeczytanych nie może być cofane przez starszy odczyt listy, a formularz „Nowy przebieg” ma podpowiadać wczorajszą datę warszawską także po wiosennej zmianie czasu.

## Current State Analysis

- `szczur-radar-web/src/notificationsStore.ts`: `loadNotifications` numeruje odczyty (`latestLoad`) i odrzuca odpowiedź, gdy `current !== latestLoad`; `resetNotifications` zwiększa `latestLoad` i `generation`. `markNotificationAsRead` / `markAllNotificationsAsRead` (`:65-83`) sprawdzają tylko `generation`, nie ruszają `latestLoad` ani `loading`. GET wysłany przed POST, który odpowie po nim, nadpisuje listę stanem sprzed oznaczenia.
- `refreshNotifications` nie czyta, gdy `loading` jest ustawione; `loading` zeruje `finally` danego odczytu tylko wtedy, gdy nadal jest bieżący.
- `szczur-radar-web/src/views/admin/AdminRunsView.vue:35-38`: własne `yesterday()` = `Date.now() - 24 h`, sformatowane w `Europe/Warsaw`; używane w `from`/`to` (`:52-53`). `src/days.ts:38` ma `warsawYesterday(now: Date)` przesuwające o dzień kalendarzowy.
- Testy: `src/notificationsStore.test.ts`, `src/views/admin/AdminRunsView.test.ts`, `src/days.test.ts`.

## Desired End State

- Odpowiedź odczytu listy wysłanego przed udanym oznaczeniem (jednego lub wszystkich) nie zmienia listy ani licznika; pierwszy odczyt po oznaczeniu pokazuje stan serwera.
- „Nowy przebieg” podpowiada w „Od” i „Do” wczorajszą datę warszawską dla każdej godziny, także 2026-03-30 00:30 CEST (→ 2026-03-29).

## What We're NOT Doing

- Bez zmian w API, kontrakcie (`src/contract/`), wyglądzie i tekstach widoków.
- Nie przebudowujemy magazynu powiadomień ani częstotliwości odczytów dzwonka.
- Nie poprawiamy innych miejsc liczących dni, jeśli już używają `src/days.ts`.

## Phase 1: Poprawki i testy

### Changes Required:

#### 1. Oznaczenie unieważnia starsze odczyty

**File**: `szczur-radar-web/src/notificationsStore.ts`

**Intent**: `markNotificationAsRead` i `markAllNotificationsAsRead` unieważniają odczyt listy trwający w chwili oznaczenia, tak jak `resetNotifications`, żeby jego spóźniona odpowiedź nie przywróciła stanu sprzed oznaczenia.

**Contract**: przed `await` na POST obie funkcje zwiększają `latestLoad` i zerują `loading` (kolejny `refreshNotifications` może wtedy przeczytać listę od nowa). Jeśli POST się nie powiedzie, lista zostaje jak była (dotychczasowy kontrakt „Throws when the server refuses; the list stays as it was”). Komentarze JSDoc przy `latestLoad` i funkcjach oznaczania mówią, że oznaczenie też unieważnia wcześniejsze odczyty.

#### 2. Testy magazynu

**File**: `szczur-radar-web/src/notificationsStore.test.ts`

**Intent**: wyścig GET/POST z przeglądu jako test, dla obu funkcji oznaczania.

**Contract**: odczyt listy rozpoczęty przed oznaczeniem (odpowiedź wstrzymana), oznaczenie kończy się sukcesem, potem przychodzi stara odpowiedź z `unread: N` i `readAt: null` → licznik i pozycje zostają po oznaczeniu. Każdy test pada bez zmiany z punktu 1.

#### 3. „Wczoraj” w formularzu przebiegu

**File**: `szczur-radar-web/src/views/admin/AdminRunsView.vue`

**Intent**: domyślne „Od”/„Do” liczone dniem kalendarzowym zamiast odjęcia 24 h.

**Contract**: własne `yesterday()` usunięte; `from`/`to` startują z `warsawYesterday(new Date())` z `src/days.ts`.

#### 4. Test widoku

**File**: `szczur-radar-web/src/views/admin/AdminRunsView.test.ts`

**Intent**: przypadek z przeglądu jako test.

**Contract**: zegar ustawiony na `2026-03-29T22:30:00Z` (2026-03-30 00:30 CEST) → pola „Od” i „Do” mają `2026-03-29`. Test pada ze starym `yesterday()`.

### Success Criteria:

#### Automated Verification:

- Nowe testy magazynu i widoku przechodzą, a ze starym kodem padają.
- `cd szczur-radar-web && npm test` przechodzi.
- `cd szczur-radar-web && npm run build` przechodzi.

#### Manual Verification:

- Na produkcji po wdrożeniu: „Oznacz wszystkie jako przeczytane” na `/admin` zeruje licznik dzwonka i licznik nie wraca po kolejnym odczycie.

## Testing Strategy

Testy jednostkowe Vitest z kontrolowanym zegarem i wstrzymaną odpowiedzią `fetchNotifications`; E2E i zrzuty bez zmian (wygląd się nie zmienia).

## References

- Issue #235, przegląd #224, PR #234
- `szczur-radar-web/src/notificationsStore.ts:25-93`, `szczur-radar-web/src/views/admin/AdminRunsView.vue:35-53`, `szczur-radar-web/src/days.ts:38`

## Progress

### Phase 1: Poprawki i testy

#### Automated

- [x] 1.1 Nowe testy magazynu i widoku przechodzą, a ze starym kodem padają — 61c6c48c
- [x] 1.2 `npm test` przechodzi — 61c6c48c
- [x] 1.3 `npm run build` przechodzi — 61c6c48c

#### Manual

- [ ] 1.4 Na produkcji „Oznacz wszystkie jako przeczytane” zeruje licznik dzwonka i licznik nie wraca
