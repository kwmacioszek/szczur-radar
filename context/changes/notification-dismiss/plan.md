# notification-dismiss: usuwanie przeczytanych powiadomień admina — plan

Refs #239. Zmiana poza roadmapą.

## Overview

Admin może usunąć ze swojego dzwonka przeczytane powiadomienie. Usunięcie jest miękkie (`deleted_at`), więc rekord i unikalność `(recipient_id, kind, run_id)` zostają. Dzięki temu ponowne raportowanie przebiegu nie odtworzy powiadomienia i nie wyśle drugiego ntfy. Historia przebiegów, posty i logika pipeline'u zostają bez zmian.

## Current State Analysis

- `notifications` (`V9__create_notifications.sql`) ma `read_at`, ale nie ma kolumny usunięcia; ostatnia migracja to `V19__post_target_key.sql`.
- `NotificationRepository` (`szczur-radar-api/src/main/java/pl/szczurradar/api/notifications/NotificationRepository.java`) zapisuje wyłącznie pojedynczymi instrukcjami, które zwracają liczbę wierszy (`markRead`, `markAllRead`). Tworzenie powiadomień to `INSERT … ON CONFLICT (recipient_id, kind, run_id) DO NOTHING`, a `RunNotifications.notifyAdmins` zgłasza alert operatora tylko przy `created > 0`.
- `NotificationController` (`…/notifications/api/NotificationController.java`) udostępnia `GET` (10 najnowszych i licznik nieprzeczytanych), `POST /{id}/read` (404 `not_found` dla obcego lub nieistniejącego) oraz `POST /read`.
- `ErrorCode` (`…/config/ErrorCode.java`) ma kody domenowe dla stanów: `pipeline_busy` 409, `post_dead` 400. Lista kodów jest skopiowana do `szczur-radar-web/src/contract/rules.json`, a zgodność pilnują `SpaRulesTest` i `rules.test.ts`.
- Store SPA (`szczur-radar-web/src/notificationsStore.ts`) ma regułę z #235: oznaczenie zapamiętuje `generation`, woła `dropLoad()` przed żądaniem i po sukcesie zmienia listę lokalnie.
- `NotificationMenu.vue` renderuje każdą pozycję jako jeden `<a class="item">` z odnośnikiem do przebiegu albo `<span>` „Przebieg niedostępny”. Przycisku nie można zagnieździć w `<a>`.
- `dev/mock-api.js:1038-1054` obsługuje GET i oba POST-y powiadomień przez `readIds`, a DELETE nie ma.

## Desired End State

- `DELETE /api/admin/notifications/{id}` zwraca 204 dla własnego, przeczytanego powiadomienia, także przy powtórnym wywołaniu. Dla obcego lub nieistniejącego zwraca 404 `not_found`, a dla własnego nieprzeczytanego 409 `notification_unread`. Użytkownik bez roli admin dostaje 403.
- Lista i licznik pokazują tylko aktywne powiadomienia. Po usunięciu starsze aktywne uzupełniają listę do 10.
- W dzwonku każda przeczytana pozycja ma przycisk „Usuń”, dostępny także z klawiatury. Po sukcesie pozycja znika i lista jest czytana ponownie. Przy błędzie pojawia się komunikat, a pozycja zostaje.
- Spóźniony GET nie przywraca usuniętej pozycji.

### Key Discoveries:

- `NotificationRepository.java:52-56`: deduplikacja opiera się na unikalności. Miękkie usunięcie jej nie narusza, więc ponowne `runEnded` da `created = 0` i nie wywoła `alerts.raise`.
- `NotificationRepository.java:59-66`: `markRead` zachowuje pierwszą datę odczytu przez `COALESCE`. Ten sam wzorzec zapewni idempotentne `deleted_at`.
- `notificationsStore.ts:65-93` i `dropLoad`: to reguła z #235, której wymaga issue.
- `NotificationMenu.vue:150-170`: struktura `<li>` wymaga przebudowy, w której przycisk jest rodzeństwem odnośnika.
- `szczur-radar-web/CLAUDE.md`: zmiana wyglądu najpierw trafia do `context/foundation/ui-design.md`, a właściciel akceptuje ją na zrzutach.

## What We're NOT Doing

- Nie kasujemy przebiegów ani postów, nie usuwamy masowo, nie zmieniamy retencji i nie przebudowujemy systemu powiadomień.
- Nie ma cofania usunięcia ani widoku usuniętych.
- `POST /{id}/read` i `POST /read` zachowują dotychczasową semantykę: na usuniętym (przeczytanym) `read` zwraca 204, a pierwsza data odczytu zostaje.
- Nie dodajemy fizycznego `DELETE` wierszy ani indeksu częściowego, bo tabela jest mała, a indeks `ix_notifications_recipient_created` wystarcza.

## Implementation Approach

Kolejność: schemat → repozytorium → kontroler → klient i store SPA → UI. Usunięcie jest jedną instrukcją `UPDATE` z warunkami własności i stanu. Gdy zmieni 0 wierszy, osobny odczyt tylko rozpoznaje odpowiedź (409 albo 404), a samo usunięcie pozostaje atomowe. W SPA usunięcie stosuje tę samą regułę co oznaczanie, a po sukcesie dokłada ponowny odczyt, żeby uzupełnić listę.

## Critical Implementation Details

- **User experience spec**: przycisk „Usuń” jest w `<li>` obok odnośnika, nie w nim. Jego nazwa dostępna to „Usuń powiadomienie: <rodzaj przebiegu>, <data i godzina>” (`label('runKind', …)` i `formatDateTime`, nie `formatRelative`), a dla niedostępnego przebiegu „Usuń powiadomienie: <data i godzina>”. Jednocześnie trwa jedno usuwanie: kolejne „Usuń” w tym czasie nic nie robi (jak `markAll`). `AppButton` w stanie `busy` jest `disabled`, więc fokus trzeba przywrócić jawnie: po błędzie na „Usuń” tej samej pozycji, po sukcesie na pierwszy element następnej pozycji (odnośnik, a przy „Przebieg niedostępny” jej „Usuń”), a bez następnej na dzwonek, tak jak `focusToggle` po „Oznacz wszystkie”. Fokus przenosimy tylko wtedy, gdy panel jest otwarty, a fokus został w nim lub nigdzie (`document.body`).
- **State sequencing**: `dropLoad()` przed `await` na DELETE, lokalne usunięcie dopiero po sukcesie i tylko przy niezmienionym `generation`, a na końcu `loadNotifications()`. Odwrotna kolejność pozwoliłaby spóźnionemu GET przywrócić pozycję.

## Faza 1: API — miękkie usunięcie i DELETE

### Overview

Kolumna `deleted_at`, filtrowanie listy i licznika, nowy endpoint i kod błędu oraz testy integracyjne.

### Changes Required:

#### 1. Migracja

**File**: `szczur-radar-api/src/main/resources/db/migration/V20__notification_deleted_at.sql`

**Intent**: Dodaje znacznik miękkiego usunięcia. Ponieważ rekord zostaje, unikalność dalej chroni przed odtworzeniem powiadomienia.

**Contract**: `ALTER TABLE notifications ADD COLUMN deleted_at TIMESTAMPTZ NULL` + `CONSTRAINT ck_notifications_deleted_read CHECK (deleted_at IS NULL OR read_at IS NOT NULL)`; komentarz w stylu `V9` (po co, fix-forward). Bez zmian unikalności i indeksu.

#### 2. Encja i repozytorium

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/notifications/Notification.java`, `NotificationRepository.java`

**Intent**: Encja tylko czyta `deletedAt`. Lista i licznik biorą wyłącznie aktywne. Nowa instrukcja usuwa własne przeczytane, a druga rozpoznaje, czy własne istnieje.

**Contract**: pole `deletedAt` (`insertable = false, updatable = false`, `@Nullable`); `findLatest` → `findByRecipientIdAndDeletedAtIsNull(...)`; licznik → `countByRecipientIdAndReadAtIsNullAndDeletedAtIsNull` (starej nazwy używa też `JpaSchemaIT.java:282,291`); `int dismiss(UUID id, UUID recipientId)` = `UPDATE notifications SET deleted_at = COALESCE(deleted_at, now()) WHERE id = :id AND recipient_id = :recipientId AND read_at IS NOT NULL` (1 = usunięte teraz lub wcześniej); `boolean existsByIdAndRecipientId(UUID, UUID)`. Javadoc interfejsu wymienia usunięcie obok oznaczania.

#### 3. Kod błędu i kontrakt SPA

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/config/ErrorCode.java`, `szczur-radar-api/src/test/java/pl/szczurradar/api/config/ErrorCodeTest.java`, `szczur-radar-web/src/contract/rules.json`, `szczur-radar-web/src/api/client.ts`, `szczur-radar-web/src/contract/rules.test.ts`

**Intent**: Nowy kod domenowy dla konfliktu stanu, zgodnie z konwencją `pipeline_busy`.

**Contract**: `NOTIFICATION_UNREAD(HttpStatus.CONFLICT)` z javadokiem („an unread notification cannot be dismissed; read it first”); zaraz po `PIPELINE_BUSY`; `"notification_unread"` w tej samej kolejności w `errorCodes` (`rules.json`), w unii `ErrorCode` (`client.ts`) i w `ERROR_CODES` (`rules.test.ts`); `entry("notification_unread", 409)` w `ErrorCodeTest`.

#### 4. Endpoint

**File**: `szczur-radar-api/src/main/java/pl/szczurradar/api/notifications/api/NotificationController.java`, `szczur-radar-api/src/test/java/pl/szczurradar/api/contract/ContractRegistry.java`

**Intent**: `DELETE /{id}` usuwa własne przeczytane powiadomienie zalogowanego admina.

**Contract**: `@DeleteMapping("/{id}")` → `dismiss == 1` ⇒ 204; inaczej `existsByIdAndRecipientId` ⇒ 409 `notification_unread`, w przeciwnym razie 404 `not_found`. Nieprawidłowy UUID daje 400 `invalid_request`, jak dla `read`. Javadoc klasy i metody opisują semantykę oraz to, że usunięte nie wraca na listę. Trasa dostaje wpis `"DELETE /api/admin/notifications/{id}", "204 without a body"` w `ContractRegistry.NOT_READ_BY_SPA`, bo inaczej `ContractRoutesIT` jest czerwony (to dziesiąta, ostatnia para mieszcząca się w `Map.of`).

#### 5. Testy integracyjne

**File**: `szczur-radar-api/src/test/java/pl/szczurradar/api/notifications/api/NotificationsIT.java`, `szczur-radar-api/src/test/java/pl/szczurradar/api/MigrationsIT.java`, `szczur-radar-api/src/test/java/pl/szczurradar/api/JpaSchemaIT.java`

**Intent**: Pokrywają warunki „Gotowe, gdy” z #239 po stronie API.

**Contract**: nowe przypadki: (a) przeczytane własne → 204, powtórka → 204, `deleted_at` się nie zmienia; (b) obce → 404, a powiadomienie innego admina zostaje nietknięte; nieistniejące → 404; zły UUID → 400; (c) własne nieprzeczytane → 409 `{"detail":"notification_unread"}` i zostaje aktywne; (d) przy 12 powiadomieniach usunięcie jednego z 10 widocznych → lista ma 10, w tym jedno starsze, licznik nieprzeczytanych bez zmian; (e) po usunięciu ponowne `runNotifications.runEnded(run)` → nadal jeden wiersz, `deleted_at` ustawione, `alerts.raise` niewywołane drugi raz; (f) 403 dla użytkownika bez roli admin sprawdza już `AdminRoleIT`, który sam wylicza trasy. `MigrationsIT`: wersja `"20"` w `allMigrationsApplyOnEmptyDatabase` (`:38-39`), nazwa `ck_notifications_deleted_read` wśród więzów i odrzucenie `deleted_at` bez `read_at`. `JpaSchemaIT.aNotificationRoundTripsAndIsReadOnce`: nowa nazwa metody licznika i odczyt `deletedAt`.

### Success Criteria:

#### Automated Verification:

- `cd szczur-radar-api && ./mvnw -B verify` przechodzi (w tym NotificationsIT, JpaSchemaIT, SpaRulesTest)
- `cd szczur-radar-web && npm test -- src/contract` przechodzi z nowym kodem błędu

**Implementation Note**: faza bez kroków ręcznych (CHECK i unikalność sprawdza `MigrationsIT`); przejdź do fazy 2 po zielonych bramkach.

---

## Faza 2: SPA — klient, store i atrapa

### Overview

Wywołanie DELETE, logika usuwania w store z regułą z #235 i obsługa w `dev/mock-api.js`.

### Changes Required:

#### 1. Klient API

**File**: `szczur-radar-web/src/api/notifications.ts`

**Intent**: Wywołanie usunięcia i opis kontraktu.

**Contract**: `dismissNotification(id: string): Promise<void>` → `DELETE /api/admin/notifications/${encodeURIComponent(id)}`; JSDoc: 204 także przy ponowieniu, 404 `not_found`, 409 `notification_unread`. Test w `src/api/notifications.test.ts` według wzorca `markNotificationRead`.

#### 2. Store

**File**: `szczur-radar-web/src/notificationsStore.ts`

**Intent**: Usuwa pozycję po potwierdzeniu serwera, a spóźniony GET jej nie przywraca. Ponowny odczyt uzupełnia listę starszymi.

**Contract**: `dismissNotificationById(id: string): Promise<void>`: zapamiętuje `generation`, woła `dropLoad()`, `await dismissNotification(id)`; przy błędzie rzuca, a lista zostaje bez zmian. Po sukcesie, przy tym samym `generation`, usuwa pozycję z `notifications`, a licznik zostaje (usuwane są tylko przeczytane), potem `void loadNotifications()`. JSDoc przy `latestLoad` wymienia usunięcie obok oznaczenia.

#### 3. Testy store'a

**File**: `szczur-radar-web/src/notificationsStore.test.ts`

**Intent**: Pokrywają regułę z #235 dla usunięcia.

**Contract**: (a) GET wysłany przed DELETE, a odpowiadający po nim, nie przywraca pozycji; (b) odrzucony DELETE zostawia listę i licznik; (c) `resetNotifications` w trakcie DELETE: odpowiedź niczego nie zmienia; (d) po sukcesie następuje nowy odczyt i jego wynik uzupełnia listę.

#### 4. Atrapa API

**File**: `szczur-radar-web/dev/mock-api.js`

**Intent**: E2E i zrzuty mają DELETE z tą samą semantyką co API.

**Contract**: `deletedIds` (Set); lista z GET pomija usunięte; `DELETE /api/admin/notifications/<id>` sprawdza kolejno: zły UUID → 400, id w `deletedIds` → 204 (powtórka), nieznane lub `NOTIFICATIONS === 'none'` → 404 `not_found`, nieprzeczytane → 409 `notification_unread`, inaczej dodaje do `deletedIds` → 204. `POST …/{id}/read` na usuniętym nadal daje 204, jak w API. Nagłówek trybu `NOTIFICATIONS` opisuje DELETE.

### Success Criteria:

#### Automated Verification:

- `cd szczur-radar-web && npm test` przechodzi
- `cd szczur-radar-web && npm run build` przechodzi (typy)

**Implementation Note**: faza bez kroków ręcznych; przejdź do fazy 3 po zielonych bramkach.

---

## Faza 3: UI dzwonka, E2E i dokumentacja

### Overview

Najpierw zapis w `ui-design.md`, potem przycisk „Usuń” w `NotificationMenu` z obsługą błędu i fokusu, kitchen sink, wzorce wizualne i test E2E.

### Changes Required:

#### 1. Projekt

**File**: `context/foundation/ui-design.md` (akapit „Powiadomienia” `:485`, tabele `:385` i `:594`)

**Intent**: Zmiana wyglądu jest zapisana przed pikselami, zgodnie z regułą SPA.

**Contract**: opis komponentu „Powiadomienia” (sekcja z akapitem o dzwonku): przeczytana pozycja ma przycisk „Usuń” obok, z nazwą dostępną wskazującą pozycję; po usunięciu fokus na następną pozycję albo na dzwonek, po błędzie z powrotem na „Usuń”; komunikat błędu „Nie udało się usunąć powiadomienia.”. Wiersz `:385` nie mówi już „zachowanie bez zmian”, tylko wymienia usuwanie przeczytanych. Wiersz `notifications` w tabeli przepływów i stanów: dochodzi „klik „Usuń”: pozycja znika”.

#### 2. Komponenty

**File**: `szczur-radar-web/src/components/NotificationMenu.vue`, `NotificationBell.vue`

**Intent**: Menu dostaje przycisk i stan błędu z propsów, a dzwonek woła store i zarządza fokusem.

**Contract**: `NotificationMenu`: prop `dismissing?: string | null` (id usuwanego, przycisk w stanie busy), prop `dismissFailed?: boolean`, emit `dismiss: [notification]`; w `<li>` odnośnik i `AppButton` „Usuń” jako rodzeństwo, tylko przy `item.readAt`; `StatusMessage tone="error"` „Nie udało się usunąć powiadomienia.”; tylko tokeny (`styleContract.test.ts`). Expose: metody fokusu pierwszego elementu pozycji o indeksie, „Usuń” danej pozycji i dzwonka. `NotificationBell`: `dismiss(notification)` wraca od razu, gdy trwa inne usuwanie; nowa próba zeruje `dismissFailed`; potem `dismissNotificationById`, przy błędzie `dismissFailed = true`. Fokus według reguł z „Critical Implementation Details”.

#### 3. Testy komponentów i kitchen sink

**File**: `szczur-radar-web/src/components/NotificationBell.test.ts` (testuje też menu; osobnego `NotificationMenu.test.ts` nie ma), `src/views/KitchenSinkView.vue`, `visual/__screenshots__/{light-375,dark-375}/kitchen-sink-dzwoneczek.png`

**Intent**: Pokrywają widoczność przycisku, emit, błąd i fokus, a w kitchen sinku pokazują przycisk przy pozycjach przeczytanych.

**Contract**: przycisk tylko przy przeczytanych; Enter lub Spacja na nim emituje `dismiss`; błąd pokazuje komunikat, a pozycja zostaje; nazwa dostępna z rodzajem i datą; drugie „Usuń” w trakcie pierwszego nie wysyła żądania; fokus po sukcesie (następna z odnośnikiem, następna bez odnośnika, brak następnej), po błędzie i gdy admin przeszedł gdzie indziej. Kitchen sink: przycisk pojawi się w próbce `open-list`, a dla błędu usuwania dochodzi nowa próbka z `dismissFailed`. Wzorce aktualizuje `npm run visual:update`; zmienia się tylko sekcja „Dzwoneczek”, bo żaden widok nie ma wzorca z otwartym dzwonkiem. Opis PR mówi, które wzorce się zmieniły i dlaczego.

#### 4. E2E

**File**: `szczur-radar-web/e2e/admin.spec.ts`

**Intent**: Pełny przepływ w przeglądarce na atrapie.

**Contract**: nowy test „przeczytane powiadomienie usuwa się z dzwonka i nie wraca po przeładowaniu”: otwórz dzwonek, z klawiatury (Tab do „Usuń” przy przeczytanej pozycji, Enter) usuń, sprawdź, że pozycja zniknęła, a licznik się nie zmienił, przeładuj stronę, sprawdź, że jej nie ma.

#### 5. Dokumentacja

**File**: `szczur-radar-api/README.md`, `context/deployment/deploy-plan.md`

**Intent**: Lista tras i kodów błędów oraz opis zmiany są aktualne.

**Contract**: README `:316` dostaje `DELETE /api/admin/notifications/{id}` (204 także ponownie, 404, 409), a `:317` kod `notification_unread` (409). W `deploy-plan.md` sekcja zmiany z wynikiem sprawdzenia w PR env i statusem prawdziwym także po merge'u („delivered by PR #N; production verification and closure in issue #239”).

### Success Criteria:

#### Automated Verification:

- `cd szczur-radar-web && npm test` przechodzi (w tym `styleContract.test.ts`)
- `cd szczur-radar-web && npm run build` przechodzi
- `cd szczur-radar-web && npm run e2e` przechodzi
- `cd szczur-radar-web && npm run visual:docker` przechodzi z zaktualizowanymi wzorcami
- Agent na `/admin` w PR env (`playwright-cli`): nieprzeczytane nie ma „Usuń”; po oznaczeniu i usunięciu pozycja nie wraca po przeładowaniu, licznik poprawny

#### Manual Verification:

- Zrzuty dzwonka z przyciskiem „Usuń” (oba motywy, 375 px; stany default, hover, focus-visible, error) zaakceptowane przez właściciela

**Implementation Note**: sprawdzenie w PR env robi agent, gdy PR env jest zielony; przebieg jest w „PR env” poniżej. Właścicielowi zostaje akceptacja zrzutów.

---

## Testing Strategy

### Unit Tests:

- Store: spóźniony GET, błąd DELETE, reset w trakcie, uzupełnienie po ponownym odczycie.
- Komponenty: widoczność przycisku, klawiatura, błąd, fokus.
- Klient API: metoda i ścieżka DELETE.

### Integration Tests:

- NotificationsIT: własność, stan (409), idempotencja, odczyt po DELETE z uzupełnieniem, deduplikacja bez drugiego alertu, 403 dla użytkownika.
- E2E na `dev/mock-api.js`: usunięcie z klawiatury i przeładowanie.

### PR env (agent, nigdy na produkcji):

1. Załóż jednorazowe konto admina `agent-notification-dismiss@example.com` i zaloguj je według reguły z `lessons.md` („W PR env agent sam zakłada jednorazowe konto admina”): link, hasło i ciasteczko tylko w zmiennych powłoki lub pliku w scratchpadzie, usuniętym po kontroli.
2. Przygotuj dane: `railway ssh -s postgres -e szczur-radar-pr-<N> -- psql …` wstawia dwa zakończone przebiegi `failed` i po jednym powiadomieniu `run_attention` dla tego konta.
3. Na `/admin` otwórz dzwonek: nieprzeczytane pozycje nie mają „Usuń”. Otwórz jedną (oznacza się jako przeczytana) i wróć do dzwonka.
4. Usuń ją z klawiatury, przeładuj stronę i sprawdź, że nie wraca, a licznik pokazuje 1 nieprzeczytane.

## Performance Considerations

Brak istotnych: tabela jest mała, lista ma limit 10, a filtr `deleted_at IS NULL` działa na istniejącym indeksie według odbiorcy.

## Migration Notes

`V20` dodaje kolumnę z wartością NULL, więc istniejące wiersze są aktywne. Migracja wchodzi przez pre-deploy (`migrate`) razem z merge'em. Wycofanie odbywa się fix-forward. Stary kod API nie zna kolumny, więc działa na nowym schemacie, tylko nie filtruje usuniętych.

## References

- Issue: #239
- Reguła spóźnionego GET: `context/archive/2026-12-30-spa-review-fixes/plan.md` (#235)
- Wzorzec idempotentnego zapisu: `szczur-radar-api/src/main/java/pl/szczurradar/api/notifications/NotificationRepository.java:59-66`
- Store: `szczur-radar-web/src/notificationsStore.ts:65-93`
- Menu: `szczur-radar-web/src/components/NotificationMenu.vue:150-170`
- Atrapa: `szczur-radar-web/dev/mock-api.js:1038-1054`

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: API — miękkie usunięcie i DELETE

#### Automated

- [x] 1.1 `cd szczur-radar-api && ./mvnw -B verify` przechodzi (w tym NotificationsIT, JpaSchemaIT, SpaRulesTest) — ce176035
- [x] 1.2 `cd szczur-radar-web && npm test -- src/contract` przechodzi z nowym kodem błędu — ce176035

### Phase 2: SPA — klient, store i atrapa

#### Automated

- [x] 2.1 `cd szczur-radar-web && npm test` przechodzi — 89f2552d
- [x] 2.2 `cd szczur-radar-web && npm run build` przechodzi (typy) — 89f2552d

### Phase 3: UI dzwonka, E2E i dokumentacja

#### Automated

- [x] 3.1 `cd szczur-radar-web && npm test` przechodzi (w tym `styleContract.test.ts`) — ed031b14
- [x] 3.2 `cd szczur-radar-web && npm run build` przechodzi — ed031b14
- [x] 3.3 `cd szczur-radar-web && npm run e2e` przechodzi — ed031b14
- [x] 3.4 `cd szczur-radar-web && npm run visual:docker` przechodzi z zaktualizowanymi wzorcami — ed031b14
- [x] 3.6 Agent na `/admin` w PR env (`playwright-cli`): nieprzeczytane nie ma „Usuń”; po oznaczeniu i usunięciu pozycja nie wraca po przeładowaniu, licznik poprawny — 5d1b5ca8

#### Manual

- [x] 3.5 Zrzuty dzwonka z przyciskiem „Usuń” (oba motywy, 375 px; stany default, hover, focus-visible, error) zaakceptowane przez właściciela — 5b2c051d
