# notification-dismiss: usuwanie przeczytanych powiadomień admina — Plan Brief

> Full plan: `context/changes/notification-dismiss/plan.md`

## What & Why

Admin może uprzątnąć ze swojego dzwonka przeczytane powiadomienia. Historia przebiegów i mechanizm powiadamiania zostają nietknięte (#239). To uzupełnia cykl życia `Notification`: utworzenie przez pipeline, odczyt, oznaczenie jako przeczytane, usunięcie z własnej listy.

## Starting Point

Tabela `notifications` (V9) ma tylko `read_at`. API ma listę 10 najnowszych z licznikiem oraz oznaczanie pojedynczo i wszystkich. Deduplikację zapewnia unikalność `(recipient_id, kind, run_id)` z `ON CONFLICT DO NOTHING`, a alert ntfy idzie tylko przy nowo utworzonych. Store SPA ma regułę z #235: oznaczenie unieważnia trwający odczyt listy.

## Desired End State

Przy przeczytanej pozycji w dzwonku jest przycisk „Usuń”, dostępny także z klawiatury. Po usunięciu pozycja znika, starsze uzupełniają listę, a po przeładowaniu usunięta nie wraca. Ponowne raportowanie tego samego przebiegu jej nie odtwarza i nie wysyła drugiego ntfy.

## Key Decisions Made

| Decision | Choice | Why (1 sentence) | Source |
| --- | --- | --- | --- |
| Sposób usunięcia | Soft delete: `deleted_at` + `CHECK (deleted_at IS NULL OR read_at IS NOT NULL)` | Rekord trzyma unikalność, więc deduplikacja i ntfy działają bez zmian. | Issue #239 |
| Odpowiedzi DELETE | 204 (też ponownie), 404 obce/nieistniejące | Idempotencja i brak ujawniania cudzych ID, jak przy `read`. | Issue #239 |
| Nieprzeczytane | Nowy kod `notification_unread` 409 | Konflikt stanu, jak `pipeline_busy`; SPA rozróżnia go od 400. | Plan (D1) |
| `read` na usuniętym | Bez zmian (204) | Issue każe zachować semantykę pozostałych operacji. | Plan (D2) |
| Umiejscowienie w UI | Przycisk „Usuń” obok odnośnika w `<li>`, tylko przy przeczytanych | Przycisku nie wolno zagnieździć w `<a>`; nieprzeczytanych nie da się usunąć. | Plan (D3) |
| Fokus i błąd | Fokus na następną pozycję albo dzwonek; przy błędzie komunikat, pozycja zostaje, a fokus wraca na „Usuń”; jedno usuwanie naraz | Klawiatura nie traci miejsca; issue wymaga, żeby błąd nie gubił pozycji. | Plan (D4) |
| Spóźniony GET | `dropLoad()` przed DELETE, lokalne usunięcie po sukcesie, potem ponowny odczyt | Ta sama reguła co #235 plus uzupełnienie listy. | Issue #239 / #235 |

## Scope

**In scope:**
- Migracja `V20`, encja, repozytorium, `DELETE /api/admin/notifications/{id}`, kod błędu w `ErrorCode` i `rules.json`
- Klient, store, atrapa `dev/mock-api.js`, `NotificationMenu`/`NotificationBell`, kitchen sink, wzorce wizualne
- `ui-design.md` (opis komponentu i przepływ `notifications`), README API, sekcja w `deploy-plan.md`
- NotificationsIT, testy store'a i komponentów, E2E w `admin.spec.ts`

**Out of scope:**
- Kasowanie przebiegów i postów, masowe usuwanie, retencja, przebudowa powiadomień
- Cofanie usunięcia, widok usuniętych, fizyczny DELETE wierszy

## Architecture / Approach

Jeden atomowy `UPDATE … SET deleted_at = COALESCE(deleted_at, now()) WHERE id AND recipient AND read_at IS NOT NULL`. Gdy zmieni 0 wierszy, osobny odczyt rozpoznaje tylko odpowiedź: własne nieprzeczytane daje 409, inne przypadki 404. Lista i licznik filtrują `deleted_at IS NULL`. SPA: menu (propsy i emit) → dzwonek (fokus, błąd) → store (reguła #235 i ponowny odczyt) → klient.

## Phases at a Glance

| Phase | What it delivers | Key risk |
| --- | --- | --- |
| 1. API | Kolumna, endpoint, kod błędu, IT własności, stanu, odczytu po DELETE i deduplikacji | Nowy kod i trasa są przypięte w kilku testach kontraktu (`ErrorCodeTest`, `rules.test.ts`, `ContractRegistry`) |
| 2. SPA: klient, store, atrapa | `dismissNotificationById` z regułą #235, DELETE w atrapie | Kolejność `dropLoad` → DELETE → usunięcie lokalne → odczyt |
| 3. UI, E2E, dokumentacja | Przycisk „Usuń”, fokus, błąd, zrzuty, E2E, `ui-design.md` | Nowe wzorce wizualne wymagają akceptacji właściciela |

**Prerequisites:** #235 na `main` (jest, `ab6581a2`); Docker do `./mvnw verify` i `visual:docker`.
**Estimated effort:** ~2 sesje w 3 fazach.

## Open Risks & Assumptions

- Zmiana wyglądu dzwonka przelicza wzorce `visual/` sekcji „Dzwoneczek” kitchen sinka; właściciel akceptuje zrzuty.
- W PR env agent sam zakłada jednorazowe konto admina i wstawia do bazy przebiegi z powiadomieniami.
- Stare API (przy wycofaniu) działa na nowym schemacie, ale pokazałoby usunięte; wycofanie odbywa się fix-forward.

## Success Criteria (Summary)

- Admin usuwa własne przeczytane powiadomienie. Po przeładowaniu go nie ma, a licznik jest poprawny.
- Cudzego ani nieprzeczytanego nie da się usunąć. Ponowny DELETE i ponowny raport przebiegu niczego nie zmieniają.
- Bramki zielone, sprawdzenie na `/admin` w PR env przez agenta.
