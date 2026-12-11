# Produkcja: odczyt `READ ONLY`, 2026-12-10 (uruchomił właściciel; same liczby, bez treści)

- PostgreSQL 18.7 (Debian, x86_64); lokalizacja `c | en_US.utf8 | en_US.utf8`, UTF8.
- Rozszerzenia dostępne, niezainstalowane: `pg_trgm` 1.6, `unaccent` 1.1. Rola `postgres`: superuser, `CREATE` w bazie.
- `shared_buffers` 128 MB, `work_mem` 4 MB, `maintenance_work_mem` 64 MB, `max_wal_size` 1 GB, `jit` on.
- Baza 137 MB; `posts` 38 MB z indeksami, 30 MB sterta z TOAST.

| Źródło | Posty | Z tytułem | `body` średnio | p50 / p75 / p90 / p99 | maks. | Znaki razem |
| --- | ---: | ---: | ---: | --- | ---: | ---: |
| reddit | 2 693 | 2 693 | 1 416 | 883 / 1 645 / 2 795 / 8 928 | 36 595 | 3 990 143 |
| wykop | 22 314 | 306 | 133 | 70 / 123 / 230 / 1 388 | 16 766 | 2 997 772 |

Posty na dzień (3–9.12.2026), Wykop + Reddit: 22, 502, 225, 141, 487, 346, 575.

Jedno przejście `ILIKE '%xiaomiq%'` po tytule i treści (25 007 wierszy, bez trafień): **117 ms** (`Seq Scan`, wszystko z bufora).
