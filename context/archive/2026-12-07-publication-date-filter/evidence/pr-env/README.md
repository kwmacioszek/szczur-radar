# S-55: kontrola w PR env (kryterium 4.4)

- **Środowisko:** `szczur-radar-pr-208`, strona `https://szczur-radar-web-szczur-radar-pr-208.up.railway.app`, wdrożony commit d8588f1 (fazy 1–3). CI na tym commicie było zielone, w tym `railway config`.
- **Data kontroli:** 2026-12-07, agent, Chromium przez `playwright-cli` (sesja `s55`).

## 1. Konto

Jednorazowe konto `agent-publication-date-filter@example.com` (`--role admin`) założone przez `railway ssh … create-user`.
- Aktywacja: `204`; logowanie: `200`.
- Link, token, hasło i ciasteczko były tylko w zmiennych powłoki i w plikach w scratchpadzie, usuniętych po kontroli.

## 2. Dane

Przed kontrolą `GET /api/posts?scope=all` dawał `scopeCounts.all = 0`, więc agent uruchomił przebieg `POST /api/admin/pipeline-runs` dla dni D-2…D-1 (2026-12-05…2026-12-06, oba źródła).

- **Przebieg:** `93f51293-7a5a-4c4e-be3a-d1e6cf026d50`, `range`, status `partial`.
- **Źródła:** `wykop` succeeded (290), `reddit` succeeded (69).
- **Liczby:** `fetched` 359, `newPosts` 359, `assessedOk` 274, `assessedFailed` 85, `dead` 0, `skipped` 0, `needsAttention` false.

Podział API po dniach warszawskich (`scopeCounts` investment / all):

| Zapytanie | investment | all |
| --- | --- | --- |
| bez filtra | 203 | 274 |
| `from=to=2026-12-05` | 129 | 172 |
| `from=to=2026-12-06` | 74 | 102 |
| `from=2026-12-07` | 0 | 0 |
| `to=2026-12-04` | 0 | 0 |

Dni dzielą listę bez reszty: 172 + 102 = 274. Posty są z dwóch dni warszawskich.

## 3. Jeden dzień w panelu (1280 px)

„Filtry”, potem Od = Do = 2026-12-05 i „Filtruj”:
- adres `/posts?from=2026-12-05&to=2026-12-05`;
- znacznik „Usuń filtr: 5.12.2026”;
- jedyny nagłówek dnia na stronie: „Sobota, 5 grudnia”;
- przełącznik „Inwestycyjne 129” / „Wszystkie 172” (bez filtra 203 / 274).

## 4. Odwrócona para i zdjęcie znacznika

Od = 2026-12-06, Do = 2026-12-05, „Filtruj”:
- pole „Do” ma `aria-invalid="true"` i opis „„Do” nie może być wcześniej niż „Od”.”;
- fokus jest na „Do”;
- adres bez zmian: `/posts?from=2026-12-05&to=2026-12-05`.

Po Esc „Usuń filtr: 5.12.2026” daje adres `/posts` i liczby 203 / 274, jak bez filtra.

Pozostałe sprawdzone adresy:
- `/posts?from=2026-12-06`: znacznik „Od 6.12.2026”, 74 / 102;
- `/posts?to=2026-12-05`: znacznik „Do 5.12.2026”, 129 / 172;
- `/posts?from=2026-12-07&to=2026-12-07`: znacznik „7.12.2026”, 0 / 0, pusty stan „Brak postów dla tych filtrów” z „Wyczyść filtry”.

## 5. 375 px z otwartym panelem

`/posts?from=2026-12-05&to=2026-12-06`, otwarte „Filtry”, znacznik „5.12–6.12.2026”. Wynik jest taki sam w jasnym i ciemnym motywie:
- `scrollWidth` 375;
- prawa krawędź panelu 363 px;
- prawa krawędź pól „Od” i „Do” 346 px.

## Wynik

Wszystkie kroki 1–5 kryterium 4.4 zgodne. Zrzuty (dzień, odwrócona para, samo „Od”, pusty dzień, panel przy 375 px jasny i ciemny) są w galerii dla właściciela (kryterium 4.5), poza repozytorium.
