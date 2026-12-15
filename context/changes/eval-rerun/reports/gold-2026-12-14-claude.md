# Raport zestawu wzorcowego — 2026-12-14

- Prompt: `v2.5`, kontrakt: `V2`
- Wzorzec: 120 postów (112 bez „trudnych”), dni 2026-10-01, 2026-10-02
- Ceny: 2026-10-04 (OpenRouter catalog https://openrouter.ai/api/v1/models (openai/gpt-6-luna, openai/gpt-6-luna:batch, google/gemini-3.1-flash-lite, deepseek/deepseek-v4.1-flash; read 2026-10-05); OpenAI flex processing: tokens at Batch API rates https://platform.openai.com/docs/guides/flex-processing; DeepSeek pricing https://api-docs.deepseek.com/quick_start/pricing (deepseek-flash; off-peak = half of peak; peak 01-04 and 06-10 UTC Mon-Fri); OpenRouter catalog: meta/muse-ember-1.1:free, google/gemini-4-hydrogen, anthropic/claude-haiku-5.5, deepseek/deepseek-v4.1-flash; read 2026-12-10)
- Wzorzec uzupełniony 2026-10-05 według §6.3/§6.5a o cele, które pominięto przy oznaczaniu: kandydatów wskazały co najmniej dwa modele, każdą decyzję (dodać / odrzucić / alias) podjął użytkownik (`implementation-notes.md`, N13); aliasy: `gold/aliases.json`
- Model domyślny w `models.json`: `luna`

## Jakość

| Miara | Próg | `luna` (preferred) | `deepseek-flash` (fallback) | `gemini-flash-lite` (reference) | `luna-low` (candidate) | `muse-ember-free` (candidate) | `haiku-5.5` (candidate) | `deepseek-v4.1-flash` (candidate) | `deepseek-flash-1214` (candidate) | `anthropic-haiku-5.5` (candidate) | `anthropic-sonnet-5.5` (candidate) | `anthropic-opus-5.5` (candidate) | `anthropic-fable-5.2` (candidate) |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| zgodność z kontraktem | ≥ 95.0 % | ✅ 98.3 % (118/120) | ❌ 85.8 % (103/120) | ✅ 100.0 % (120/120) | ✅ 98.3 % (118/120) | ✅ 100.0 % (120/120) | ✅ 99.2 % (119/120) | ❌ 90.8 % (109/120) | ❌ 94.2 % (113/120) | ✅ 100.0 % (120/120) | ✅ 100.0 % (120/120) | ✅ 100.0 % (120/120) | ✅ 100.0 % (120/120) |
| trafność (binarna) | ≥ 80.0 % | ✅ 90.8 % (89/98) | ❌ 68.4 % (67/98) | ✅ 93.9 % (92/98) | ✅ 89.8 % (88/98) | ✅ 88.8 % (87/98) | ✅ 88.8 % (87/98) | ✅ 83.7 % (82/98) | ❌ 79.6 % (78/98) | ✅ 90.8 % (89/98) | ✅ 89.8 % (88/98) | ✅ 85.7 % (84/98) | ✅ 86.7 % (85/98) |
| recall celów | ≥ 80.0 % | ✅ 97.3 % (107/110) | ❌ 73.6 % (81/110) | ✅ 93.6 % (103/110) | ✅ 92.7 % (102/110) | ✅ 96.4 % (106/110) | ✅ 84.5 % (93/110) | ✅ 84.5 % (93/110) | ✅ 83.6 % (92/110) | ✅ 86.4 % (95/110) | ✅ 93.6 % (103/110) | ✅ 95.5 % (105/110) | ✅ 94.5 % (104/110) |
| precision celów | ≥ 70.0 % | ✅ 78.7 % (107/136) | ✅ 89.0 % (81/91) | ✅ 81.7 % (103/126) | ✅ 78.5 % (102/130) | ✅ 82.8 % (106/128) | ✅ 79.5 % (93/117) | ✅ 83.0 % (93/112) | ✅ 86.8 % (92/106) | ✅ 81.2 % (95/117) | ✅ 84.4 % (103/122) | ✅ 80.2 % (105/131) | ✅ 83.9 % (104/124) |
| kierunek celów | ≥ 70.0 % | ❌ 69.3 % (52/75) | ❌ 54.7 % (41/75) | ❌ 65.3 % (49/75) | ❌ 64.0 % (48/75) | ❌ 64.0 % (48/75) | ❌ 56.0 % (42/75) | ❌ 65.3 % (49/75) | ❌ 64.0 % (48/75) | ❌ 61.3 % (46/75) | ❌ 65.3 % (49/75) | ❌ 69.3 % (52/75) | ✅ 72.0 % (54/75) |
| dominujący kierunek posta | ≥ 75.0 % | ❌ 74.4 % (32/43) | ❌ 69.8 % (30/43) | ✅ 79.1 % (34/43) | ❌ 67.4 % (29/43) | ❌ 74.4 % (32/43) | ❌ 69.8 % (30/43) | ✅ 76.7 % (33/43) | ✅ 81.4 % (35/43) | ❌ 74.4 % (32/43) | ✅ 79.1 % (34/43) | ✅ 79.1 % (34/43) | ✅ 83.7 % (36/43) |
| sprzeczne kierunki | ≤ 10.0 % | ✅ 9.8 % (6/61) | ✅ 4.9 % (3/61) | ❌ 13.1 % (8/61) | ❌ 11.5 % (7/61) | ❌ 13.1 % (8/61) | ✅ 9.8 % (6/61) | ✅ 9.8 % (6/61) | ✅ 4.9 % (3/61) | ✅ 8.2 % (5/61) | ✅ 9.8 % (6/61) | ✅ 6.6 % (4/61) | ✅ 6.6 % (4/61) |
| **Wszystkie progi** | | ❌ nie (2) | ❌ nie (5) | ❌ nie (2) | ❌ nie (3) | ❌ nie (3) | ❌ nie (2) | ❌ nie (2) | ❌ nie (3) | ❌ nie (2) | ❌ nie (1) | ❌ nie (1) | ✅ tak |

### Miary celów bez 9 celów z §6.5a

§6.5a (slang ruchu rynku → cel „rynek”) powstał po oznaczeniu tych samych postów (przegląd fazy 5, F4); poniżej te same miary po usunięciu tych celów ze wzorca: 2026-10-01-005 „krach”, 2026-10-01-014 „dzien kibla”, 2026-10-01-023 „pompa”, 2026-10-01-024 „KRACHU”, 2026-10-01-034 „Nic nie rośnie”, 2026-10-02-005 „spadki”, 2026-10-02-041 „jebło”, 2026-10-02-043 „Pompujemy”, 2026-10-02-057 „bessa”.

| Miara | `luna` z §6.5a | bez | `deepseek-flash` z §6.5a | bez | `gemini-flash-lite` z §6.5a | bez | `luna-low` z §6.5a | bez | `muse-ember-free` z §6.5a | bez | `haiku-5.5` z §6.5a | bez | `deepseek-v4.1-flash` z §6.5a | bez | `deepseek-flash-1214` z §6.5a | bez | `anthropic-haiku-5.5` z §6.5a | bez | `anthropic-sonnet-5.5` z §6.5a | bez | `anthropic-opus-5.5` z §6.5a | bez | `anthropic-fable-5.2` z §6.5a | bez |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| recall celów | ✅ 97.3 % (107/110) | ✅ 98.0 % (99/101) | ❌ 73.6 % (81/110) | ❌ 73.3 % (74/101) | ✅ 93.6 % (103/110) | ✅ 94.1 % (95/101) | ✅ 92.7 % (102/110) | ✅ 92.1 % (93/101) | ✅ 96.4 % (106/110) | ✅ 97.0 % (98/101) | ✅ 84.5 % (93/110) | ✅ 85.1 % (86/101) | ✅ 84.5 % (93/110) | ✅ 83.2 % (84/101) | ✅ 83.6 % (92/110) | ✅ 83.2 % (84/101) | ✅ 86.4 % (95/110) | ✅ 86.1 % (87/101) | ✅ 93.6 % (103/110) | ✅ 94.1 % (95/101) | ✅ 95.5 % (105/110) | ✅ 95.0 % (96/101) | ✅ 94.5 % (104/110) | ✅ 94.1 % (95/101) |
| precision celów | ✅ 78.7 % (107/136) | ✅ 72.8 % (99/136) | ✅ 89.0 % (81/91) | ✅ 81.3 % (74/91) | ✅ 81.7 % (103/126) | ✅ 75.4 % (95/126) | ✅ 78.5 % (102/130) | ✅ 71.5 % (93/130) | ✅ 82.8 % (106/128) | ✅ 76.6 % (98/128) | ✅ 79.5 % (93/117) | ✅ 73.5 % (86/117) | ✅ 83.0 % (93/112) | ✅ 75.0 % (84/112) | ✅ 86.8 % (92/106) | ✅ 79.2 % (84/106) | ✅ 81.2 % (95/117) | ✅ 74.4 % (87/117) | ✅ 84.4 % (103/122) | ✅ 77.9 % (95/122) | ✅ 80.2 % (105/131) | ✅ 73.3 % (96/131) | ✅ 83.9 % (104/124) | ✅ 76.6 % (95/124) |
| kierunek celów | ❌ 69.3 % (52/75) | ❌ 66.7 % (44/66) | ❌ 54.7 % (41/75) | ❌ 53.0 % (35/66) | ❌ 65.3 % (49/75) | ❌ 63.6 % (42/66) | ❌ 64.0 % (48/75) | ❌ 59.1 % (39/66) | ❌ 64.0 % (48/75) | ❌ 63.6 % (42/66) | ❌ 56.0 % (42/75) | ❌ 54.5 % (36/66) | ❌ 65.3 % (49/75) | ❌ 62.1 % (41/66) | ❌ 64.0 % (48/75) | ❌ 60.6 % (40/66) | ❌ 61.3 % (46/75) | ❌ 60.6 % (40/66) | ❌ 65.3 % (49/75) | ❌ 63.6 % (42/66) | ❌ 69.3 % (52/75) | ❌ 66.7 % (44/66) | ✅ 72.0 % (54/75) | ❌ 69.7 % (46/66) |
| dominujący kierunek posta | ❌ 74.4 % (32/43) | ❌ 65.0 % (26/40) | ❌ 69.8 % (30/43) | ❌ 65.0 % (26/40) | ✅ 79.1 % (34/43) | ❌ 72.5 % (29/40) | ❌ 67.4 % (29/43) | ❌ 57.5 % (23/40) | ❌ 74.4 % (32/43) | ❌ 70.0 % (28/40) | ❌ 69.8 % (30/43) | ❌ 62.5 % (25/40) | ✅ 76.7 % (33/43) | ❌ 70.0 % (28/40) | ✅ 81.4 % (35/43) | ❌ 72.5 % (29/40) | ❌ 74.4 % (32/43) | ❌ 67.5 % (27/40) | ✅ 79.1 % (34/43) | ❌ 72.5 % (29/40) | ✅ 79.1 % (34/43) | ❌ 72.5 % (29/40) | ✅ 83.7 % (36/43) | ✅ 77.5 % (31/40) |
| sprzeczne kierunki | ✅ 9.8 % (6/61) | ❌ 11.5 % (6/52) | ✅ 4.9 % (3/61) | ✅ 3.8 % (2/52) | ❌ 13.1 % (8/61) | ❌ 15.4 % (8/52) | ❌ 11.5 % (7/61) | ❌ 13.5 % (7/52) | ❌ 13.1 % (8/61) | ❌ 13.5 % (7/52) | ✅ 9.8 % (6/61) | ✅ 9.6 % (5/52) | ✅ 9.8 % (6/61) | ✅ 9.6 % (5/52) | ✅ 4.9 % (3/61) | ✅ 5.8 % (3/52) | ✅ 8.2 % (5/61) | ✅ 7.7 % (4/52) | ✅ 9.8 % (6/61) | ❌ 11.5 % (6/52) | ✅ 6.6 % (4/61) | ✅ 7.7 % (4/52) | ✅ 6.6 % (4/61) | ✅ 5.8 % (3/52) |

## Naruszenia kontraktu (wg klasy)

| Klasa | `luna` | `deepseek-flash` | `gemini-flash-lite` | `luna-low` | `muse-ember-free` | `haiku-5.5` | `deepseek-v4.1-flash` | `deepseek-flash-1214` | `anthropic-haiku-5.5` | `anthropic-sonnet-5.5` | `anthropic-opus-5.5` | `anthropic-fable-5.2` |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| `provider_error` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `timeout` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `invalid_structured_output` | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 |
| `schema_violation` | 0 | 17 | 0 | 0 | 0 | 0 | 0 | 5 | 0 | 0 | 0 | 0 |
| `invalid_reference` | 0 | 0 | 0 | 0 | 0 | 0 | 8 | 0 | 0 | 0 | 0 | 0 |
| `fabricated_evidence` | 2 | 0 | 0 | 2 | 0 | 1 | 2 | 1 | 0 | 0 | 0 | 0 |
| `domain_invariant_violation` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 |

## Zużycie, czas i koszt

### `luna` — openrouter openai/gpt-6-luna, tier default

- Tokeny: wejście 404370 (z cache 385800), wyjście 96065; na post średnio 3369 / 800
- Mediana czasu: 4665 ms; ponowienia transportowe: 0 (w 0 wywołaniach)
- Koszt (USD) przy cenach kanału — za 120 postów / na post / na 12000 postów miesięcznie:
  - `openai`: $0.0537 / $0.0004 / **$5.3748**
  - `openai/flex`: $0.0269 / $0.0002 / **$2.6874**
  - `openrouter`: $0.0537 / $0.0004 / **$5.3748**
  - faktyczny kanał każdego wywołania: $0.0537 / $0.0004 / **$5.3748**

### `deepseek-flash` — deepseek deepseek-v4-flash, tier default

- Tokeny: wejście 443881 (z cache 416000), wyjście 23291; na post średnio 3699 / 194
- Mediana czasu: 1577 ms; ponowienia transportowe: 0 (w 0 wywołaniach)
- Koszt (USD) przy cenach kanału — za 120 postów / na post / na 12000 postów miesięcznie:
  - `off_peak`: $0.0194 / $0.0002 / **$1.9405**
  - `peak`: $0.0388 / $0.0003 / **$3.8810**
  - faktyczny kanał każdego wywołania: $0.0388 / $0.0003 / **$3.8810**

### `gemini-flash-lite` — gemini gemini-3.1-flash-lite, tier default

- Tokeny: wejście 350456 (z cache 3200), wyjście 36336; na post średnio 2920 / 302
- Mediana czasu: 1694 ms; ponowienia transportowe: 0 (w 0 wywołaniach)
- Koszt (USD) przy cenach kanału — za 120 postów / na post / na 12000 postów miesięcznie:
  - `gemini`: $0.1414 / $0.0012 / **$14.1398**
  - faktyczny kanał każdego wywołania: $0.1414 / $0.0012 / **$14.1398**

### `luna-low` — openrouter openai/gpt-6-luna, tier default

- Tokeny: wejście 404370 (z cache 379370), wyjście 54496; na post średnio 3369 / 454
- Mediana czasu: 6369 ms; ponowienia transportowe: 0 (w 0 wywołaniach)
- Koszt (USD) przy cenach kanału — za 120 postów / na post / na 12000 postów miesięcznie:
  - `openrouter`: $0.0335 / $0.0003 / **$3.3542**
  - faktyczny kanał każdego wywołania: $0.0335 / $0.0003 / **$3.3542**

### `muse-ember-free` — openrouter meta/muse-ember-1.1:free, tier default

- Tokeny: wejście 364057 (z cache 337540), wyjście 627349; na post średnio 3033 / 5227
- Mediana czasu: 13970 ms; ponowienia transportowe: 0 (w 0 wywołaniach)
- Koszt (USD) przy cenach kanału — za 120 postów / na post / na 12000 postów miesięcznie:
  - `openrouter`: $0.0000 / $0.0000 / **$0.0000**
  - faktyczny kanał każdego wywołania: $0.0000 / $0.0000 / **$0.0000**

### `haiku-5.5` — openrouter anthropic/claude-haiku-5.5, tier default

- Tokeny: wejście 732131 (z cache 0), wyjście 136516; na post średnio 6101 / 1137
- Mediana czasu: 5402 ms; ponowienia transportowe: 0 (w 0 wywołaniach)
- Koszt (USD) przy cenach kanału — za 120 postów / na post / na 12000 postów miesięcznie:
  - `openrouter`: $0.1415 / $0.0012 / **$14.1471**
  - faktyczny kanał każdego wywołania: $0.1415 / $0.0012 / **$14.1471**

### `deepseek-v4.1-flash` — openrouter deepseek/deepseek-v4.1-flash, tier default

- Tokeny: wejście 400756 (z cache 303402), wyjście 343578; na post średnio 3339 / 2863
- Mediana czasu: 9157 ms; ponowienia transportowe: 0 (w 0 wywołaniach)
- Koszt (USD) przy cenach kanału — za 120 postów / na post / na 12000 postów miesięcznie:
  - `openrouter`: $0.1773 / $0.0015 / **$17.7328**
  - faktyczny kanał każdego wywołania: $0.1773 / $0.0015 / **$17.7328**

### `deepseek-flash-1214` — deepseek deepseek-flash, tier default

- Tokeny: wejście 443881 (z cache 412416), wyjście 22842; na post średnio 3699 / 190
- Mediana czasu: 929 ms; ponowienia transportowe: 0 (w 0 wywołaniach)
- Koszt (USD) przy cenach kanału — za 120 postów / na post / na 12000 postów miesięcznie:
  - `off_peak`: $0.0197 / $0.0002 / **$1.9662**
  - `peak`: $0.0393 / $0.0003 / **$3.9324**
  - faktyczny kanał każdego wywołania: $0.0197 / $0.0002 / **$1.9662**

### `anthropic-haiku-5.5` — openrouter claude-haiku-5-5, tier default

- Tokeny: wejście 732131 (z cache 698649), wyjście 138150; na post średnio 6101 / 1151
- Mediana czasu: 5458 ms; ponowienia transportowe: 0 (w 0 wywołaniach)
- Koszt (USD) przy cenach kanału — za 120 postów / na post / na 12000 postów miesięcznie:
  - `openrouter`: $0.0794 / $0.0007 / **$7.9410**
  - faktyczny kanał każdego wywołania: $0.0794 / $0.0007 / **$7.9410**

### `anthropic-sonnet-5.5` — openrouter claude-sonnet-5-5, tier default

- Tokeny: wejście 732131 (z cache 698649), wyjście 64609; na post średnio 6101 / 538
- Mediana czasu: 3972 ms; ponowienia transportowe: 0 (w 0 wywołaniach)
- Koszt (USD) przy cenach kanału — za 120 postów / na post / na 12000 postów miesięcznie:
  - `openrouter`: $0.7829 / $0.0065 / **$78.2919**
  - faktyczny kanał każdego wywołania: $0.7829 / $0.0065 / **$78.2919**

### `anthropic-opus-5.5` — openrouter claude-opus-5-5, tier default

- Tokeny: wejście 732131 (z cache 698649), wyjście 68076; na post średnio 6101 / 567
- Mediana czasu: 5386 ms; ponowienia transportowe: 0 (w 0 wywołaniach)
- Koszt (USD) przy cenach kanału — za 120 postów / na post / na 12000 postów miesięcznie:
  - `openrouter`: $1.6352 / $0.0136 / **$163.5178**
  - faktyczny kanał każdego wywołania: $1.6352 / $0.0136 / **$163.5178**

### `anthropic-fable-5.2` — openrouter claude-fable-5-2, tier default

- Tokeny: wejście 732131 (z cache 698649), wyjście 112359; na post średnio 6101 / 936
- Mediana czasu: 8064 ms; ponowienia transportowe: 0 (w 0 wywołaniach)
- Koszt (USD) przy cenach kanału — za 120 postów / na post / na 12000 postów miesięcznie:
  - `openrouter`: $4.9019 / $0.0408 / **$490.1946**
  - faktyczny kanał każdego wywołania: $4.9019 / $0.0408 / **$490.1946**

## Konfiguracje bez kompletu bieżących nagrań

- `gemini-4-hydrogen`: 10/120 nagrań; brakuje: gielda-2026-10-01-010, gielda-2026-10-01-011, gielda-2026-10-01-012, gielda-2026-10-01-013, gielda-2026-10-01-014, gielda-2026-10-01-015, gielda-2026-10-01-016, gielda-2026-10-01-017, gielda-2026-10-01-018, gielda-2026-10-01-019, gielda-2026-10-01-020, gielda-2026-10-01-021, gielda-2026-10-01-022, gielda-2026-10-01-023, gielda-2026-10-01-024, gielda-2026-10-01-025, gielda-2026-10-01-026, gielda-2026-10-01-027, gielda-2026-10-01-028, gielda-2026-10-01-029 … (+90)

## Definicje miar

Każdy oznaczony post się liczy; post bez poprawnej odpowiedzi (`failed` albo brak nagrania) nie ma trafności ani celów — jest błędem wszędzie, gdzie się liczy, i nie znika z mianownika. Posty „trudne” liczą się tylko do zgodności z kontraktem. Cele są parowane 1:1 przez `AnchorMatcher` (normalizacja białych znaków i wielkości liter, początkowe `#` pomijane, całe słowa).

| Miara | Licznik / mianownik |
|---|---|
| zgodność z kontraktem | poprawne odpowiedzi / wszystkie posty |
| trafność (binarna) | trafność modelu = wzorcowej / posty z trafnością wzorcową inną niż `unclear` (`unclear` modelu = błąd) |
| recall celów | dopasowane cele wzorca / cele wzorca |
| precision celów | dopasowane cele modelu / cele modelu (0, gdy model nie zwrócił żadnego) |
| kierunek celów | cele wzorca z kierunkiem innym niż `not_expressed`, których dopasowany cel modelu ma ten sam kierunek / wszystkie takie cele — **niedopasowany cel wzorca = błąd** (decyzja z przeglądu fazy 5, F7); `unclear` i `not_expressed` liczą się jako ta sama odpowiedź („brak użytecznego kierunku”, decyzja 2026-10-05) |
| dominujący kierunek posta | posty, w których przewaga bullish/bearish modelu = wzorcowej / posty z przewagą we wzorcu |
| sprzeczne kierunki | cele wzorca bullish/bearish, których dopasowany cel modelu ma kierunek przeciwny / cele wzorca bullish/bearish (niedopasowany = nie sprzeczny) |

Koszt: tokeny wejścia nieobecne w cache × cena wejścia + tokeny z cache × cena cache + tokeny wyjścia × cena wyjścia; ceny za 1M tokenów z `models.json`.
