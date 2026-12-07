# Dane z produkcji do progów S-60 (2026-12-03)

Dwa odczyty tylko do odczytu, wykonane przez agenta podczas `/10x-plan` za zgodą właściciela (procedura S-35 i S-36):

```sh
RAILWAY_PROJECT_ID=<project> railway ssh -s postgres -e production -- \
  "echo <base64 pliku SQL> | base64 -d | psql -U postgres -d railway --csv -v ON_ERROR_STOP=1"
```

Każdy plik SQL zaczyna się od `SET default_transaction_read_only = on;`.

## Co policzono

- **Cele:** elementy `assessments.output -> 'targets'` udanych prób z wywołaniem modelu (`status = 'ok'`, `result_source = 'model'`), których `anchor.quote` jest tekstem. Liczone na całej historii, per dzień warszawski i źródło.
- **Naruszenie:** znormalizowany `anchor.quote` równy znormalizowanemu `posts.channel`. Normalizacja:
  - białe znaki zwinięte do jednej spacji i przycięte;
  - małe litery;
  - zdjęte wiodące `#`;
  - zdjęte wiodące `r/` albo `/r/`.

  To przybliżenie w SQL reguły z planu. Kod użyje zbioru białych znaków §10 kontraktu i `Locale.ROOT`; dla kanałów ASCII wynik jest ten sam.
- **`viol_no_r`:** to samo bez zdejmowania `r/`. Na całej historii jest równe `viol`, więc forma `r/` nie wystąpiła ani razu.
- **`contains_channel`:** cele, które zawierają kanał, ale nie są mu równe. Tylko informacyjnie; nie są naruszeniem.

## Pliki (same liczby i formy anchorów równych kanałowi, bez treści postów)

- `prod-channel-target-2026-12-03.csv` (z `prod-channel-target-per-day.sql`), kolumny na dzień i źródło:
  - `ok_attempts` — udane próby modelu;
  - `posts_with_targets` — posty z celem;
  - `targets` — cele;
  - `viol` — naruszenia;
  - `viol_no_r` — naruszenia bez zdejmowania `r/`;
  - `posts_with_viol` — posty z naruszeniem;
  - `contains_channel` — patrz wyżej.

  Dzień 2026-12-03 jest niepełny (odczyt w trakcie dnia).
- `prod-channel-target-forms-2026-12-03.csv` (z `prod-channel-target-forms.sql`) ma trzy części:
  - `by_model` — cele i naruszenia per źródło, model i wersja promptu;
  - `channels` — per kanał;
  - `viol_forms` — każda forma naruszenia z rodzajem celu i kanałem.
- `rolling-windows.py` — kroczące okna 7 dni (do 2026-12-02) i symulacja progów z regułą „ściśle ponad”, minimum 500 i przejściem bez stanu (porównanie z oknem dnia poprzedniego).

## Wyniki

- **Model:** cała historia to jeden model, `openai/gpt-6-luna` z promptem `v2.5`.

| Źródło | Okna 7 dni | Cele w oknie | Udział w oknie | Cała historia (do 2026-12-02) |
|---|---:|---|---|---|
| Wykop (`gielda`) | 49 | 1395–5056 | 0,00–0,25 % (maks. okno 2026-11-11: 9 z 3636) | 32 z 21 463 (0,149 %) |
| Reddit | 26 | 1677–2859 | 0,23–0,58 % (maks. okno 2026-11-11: 14 z 2435) | 37 z 10 313 (0,359 %) |

- **Minimum 500 celów** nie blokuje żadnego okna.
- **Progi Wykop 1 % i Reddit 2 %:** na tej historii zero okien ponad progiem i zero przejść. Dla porównania Reddit przy 0,5 % przeszedłby próg 2026-11-10.
- **Formy naruszeń:**
  - Wykop: `gielda` 25, `Gielda` 5, `#gielda` 2 — wszystkie `macro_topic`;
  - Reddit, r/stocks: `stocks`/`Stocks` 35 (`asset` 20, `macro_topic` 12, `sector` 3);
  - Reddit, r/investing: `investing` 3 (`macro_topic`);
  - Reddit, r/ValueInvesting: 0.
- **Odniesienie z nagrań** (research, sekcja 3): tańsze modele na Wykopie robiły 1,6 % (deepseek-flash) i 2,7 % (gemini-flash-lite), czyli 10–18 razy więcej niż luna na produkcji.
