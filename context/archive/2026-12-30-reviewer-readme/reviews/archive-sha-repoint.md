# Przepięcie SHA przed archiwizacją

## 2026-12-30

- Gałąź docelowa: `origin/main` @ `2f108a1a` (odświeżona `git fetch` przed diagnozą).
- Commit integrujący: `2f108a1a` „reviewer-readme: README dla osoby oceniającej projekt (#237)” — squash-merge PR https://github.com/kwmacioszek/szczur-radar/pull/237 (baza `main`).
- Dowód: lista commitów PR #237 to dokładnie `419c8584`, `8c865882`, `28b4ef9f`; `git diff 28b4ef9f 2f108a1a` pusty (identyczne drzewo); `2f108a1a` jest przodkiem `origin/main`. Żaden z trzech commitów gałęzi nie jest w historii `main`.
- Decyzja: właściciel wybrał „Zaktualizuj i archiwizuj”.

| Wiersz | Stary sufiks | Nowy SHA |
|---|---|---|
| 1.1 | 419c8584 | 2f108a1a |
| 1.2 | 419c8584 | 2f108a1a |
| 1.3 | 419c8584 | 2f108a1a |
| 2.1 | 8c865882 | 2f108a1a |
| 2.2 | 8c865882 | 2f108a1a |
| 2.3 | 8c865882 | 2f108a1a |
| 2.4 | 8c865882 | 2f108a1a |
| 3.1 | 28b4ef9f | 2f108a1a |

Razem: 8 wierszy.
