---
change_id: target-projection
title: Target projection
status: archived
created: 2026-12-09
updated: 2026-12-10
archived_at: 2026-12-10T11:22:07Z
---

## Notes

<!-- Free-form notes for this change: links, ad-hoc context, decisions that don't belong in research/frame/plan. -->

- Issue: #210.
- 2026-12-09, faza 1, kryterium 1.4: przelicznik produkcja/sonda wyszedł 2,21 (plan: 3–5). Decyzja właściciela (wariant A): próg sondy w fazie 3 (kryterium 3.4) to 1000 ms / 2,21 ≈ 450 ms lokalnie zamiast 250 ms; miara 1 s na produkcji bez zmian. Szczegóły: `evidence/read-cost-before.md`, sekcja „Decyzja właściciela o przeliczniku”.
- 2026-12-09, `/10x-impl-review` F1 (decyzja właściciela: Fix A): uzupełnianie brakujących faktów przy starcie zapisuje każdy post osobnym poleceniem, bez transakcji wokół (plan, faza 2 §4, mówił „w osobnej transakcji”), więc post, którego fakty baza odrzuci, nie blokuje pozostałych. Szczegóły: `reviews/impl-review.md`.
