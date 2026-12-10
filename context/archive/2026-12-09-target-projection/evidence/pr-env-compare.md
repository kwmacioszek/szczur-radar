# Porównanie odpowiedzi środowiska PR z odniesieniem

Te same 9 żądań i ten sam skrypt co w `pr-env-before.md` (skrót SHA-256 z `jq -c` ciała; `/api/targets` bez `from` i `to`), w `szczur-radar-pr-211`, na danych przebiegu `0cb4c867` (2026-12-08). Treści odpowiedzi tylko lokalnie, poza repozytorium.

## Po fazie 2 (zapis faktów, migracja V17)

- **Kiedy:** 2026-12-09, po wdrożeniu commita `a13d6fa` (CI zielone we wszystkich zadaniach, w tym `railway config`; wdrożenia `szczur-radar-api` i `szczur-radar-web` `pass`).
- **API:** `GET /api/ready` → 200.
- **Migracja i backfill** (`railway ssh -s postgres`, tylko odczyt): najwyższa wersja Flyway 17; postów `assessed` z oceną `ok` bez faktów: 0; `investment` true/false: 193/60 (razem 253 = `scopeCounts.all` sprzed migracji, 193 = `scopeCounts.investment`); wierszy `post_targets`: 236.
- **Odpowiedzi:** wszystkie 9 identyczne z `pr-env-before.md` (skróty, `scopeCounts`, `total`, liczba pozycji); `diff` tabel pusty. Odczyty to jeszcze zapytania sprzed zmiany (faza 2 ich nie zmienia).

## Po fazie 3 (odczyt z faktów)

- **Kiedy:** 2026-12-09, po wdrożeniu commita `8f766b2` (CI zielone we wszystkich 14 zadaniach; status `szczur-radar - szczur-radar-api` dla `8f766b2` `success` o 16:28 UTC).
- **API:** `GET /api/ready` → 200.
- **Odpowiedzi:** wszystkie 9 identyczne z `pr-env-before.md` (skróty, `scopeCounts`, `total`, liczba pozycji); `diff` tabel pusty. Lista i katalog czytają już `posts.investment` i `post_targets`, a nie `assessments`.
