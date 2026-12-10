# Odpowiedzi odniesienia ze środowiska PR (faza 1, schemat V16)

- **Kiedy:** 2026-12-09, przebieg skończony o 15:32:44 UTC, odpowiedzi zapisane zaraz po nim.
- **PR i środowisko:** #211, `szczur-radar-pr-211`, kod commita `7967380` (API i strona wdrożone po zielonym CI, `/api/ready` 200). Schemat V16: kod API jest kodem `main` (faza 1 dodaje tylko sondę w testach).
- **Konto:** jednorazowy admin założony przez `create-user --role admin` po `railway ssh`, aktywowany losowym hasłem (`openssl rand`). Link aktywacyjny, hasło i ciasteczko tylko w zmiennych powłoki i plikach scratchpadu, nigdy na wyjściu ani w repozytorium.
- **Przebieg:** przed nim `GET /api/targets?period=30d&scope=all` → `scopeCounts` `{investment: 0, all: 0}`. `POST /api/admin/pipeline-runs` z `{"from":"2026-12-08","to":"2026-12-08"}` (D-1, oba źródła) → 202, przebieg `0cb4c867-4192-45a0-8710-eb9917eeef2f`: status `partial`, `attentionReasons` puste; fetched 345 (wykop 288 `succeeded`, reddit 57 `succeeded`), skipped 0, new 345; ok 253, failed 92, dead 0, błędy przetwarzania 0.
- **Wartości filtrów:** dzień 2026-12-08 (`from` = `to`); `q` trafiające `nvidia` (najczęstszy klucz katalogu, 12 postów), `q` nietrafiające `qqqxyz`; rodzaj `company` z kierunkiem `bearish`.
- **Skrót:** SHA-256 z `jq -c` ciała odpowiedzi (zwięzły JSON, kolejność kluczy zachowana); dla `/api/targets` po usunięciu `from` i `to` (`jq -c 'del(.from, .to)'`), bo okno kończy się wczoraj i przesuwa codziennie. Dwa kolejne zapisy dały identyczne skróty. Ciała odpowiedzi zostały lokalnie, poza repozytorium; ten plik nie zawiera treści postów, sekretów ani adresu konta.
- **Porównanie w fazach 2 i 3:** te same żądania i ten sam skrypt; skróty i liczby mają być identyczne.

## Odpowiedzi

| Żądanie | Status | SHA-256 (bez treści) | scopeCounts | total | pozycji |
| --- | ---: | --- | --- | ---: | ---: |
| `/api/posts?from=2026-12-08&to=2026-12-08&scope=investment` | 200 | `fc9c631f54227e46646dc304c97d4e965323a6defca0e49a0e2482dce409260e` | `{"investment":193,"all":253}` | 193 | 50 |
| `/api/posts?from=2026-12-08&to=2026-12-08&scope=all` | 200 | `d0f8375e0c92f3a50bbfc04f7ca1b7ec567f8061f31c9f134305d410f4ab5071` | `{"investment":193,"all":253}` | 253 | 50 |
| `/api/posts?from=2026-12-08&to=2026-12-08&scope=investment&q=nvidia` | 200 | `391683d9808fa489b1a9d5230a1595801724435536d2d8dddb002a633273b468` | `{"investment":13,"all":13}` | 13 | 13 |
| `/api/posts?from=2026-12-08&to=2026-12-08&scope=all&q=nvidia` | 200 | `84a8264a38a812b05ea358c79e7e293aad2f7b90ad1770f94707000a438d15d1` | `{"investment":13,"all":13}` | 13 | 13 |
| `/api/posts?from=2026-12-08&to=2026-12-08&scope=all&q=qqqxyz` | 200 | `b5a6f95ea24dfdf08c967c1609925523d21b3534f3cfc500a4ee3d8c10ddc3cf` | `{"investment":0,"all":0}` | 0 | 0 |
| `/api/posts?from=2026-12-08&to=2026-12-08&scope=investment&kind=company&direction=bearish` | 200 | `70cc3454d16b1ec130d7f3847d5a9ef83898ffd04ce6261fac7f91a4e60777ba` | `{"investment":31,"all":31}` | 31 | 31 |
| `/api/posts?from=2026-12-08&to=2026-12-08&scope=all&kind=company&direction=bearish` | 200 | `69a591882e6b22ec07eb157f171b0be56ce6bd35405eb0d0109cbf2e3619f255` | `{"investment":31,"all":31}` | 31 | 31 |
| `/api/targets?period=30d&scope=investment` | 200 | `5afc978c3ea280efe4fa285fb7ff123dd87c1fb27650c8eb2fb0fe98ebe8ac3d` | `{"investment":193,"all":253}` | 190 | 50 |
| `/api/targets?period=30d&scope=all` | 200 | `946795a3967b3b6790a1688237c0555bb12df080740e134b5bcda45eb1d4e7e4` | `{"investment":193,"all":253}` | 190 | 50 |
