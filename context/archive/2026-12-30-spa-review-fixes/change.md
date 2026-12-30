---
change_id: spa-review-fixes
title: Poprawki SPA z przeglądu kodu: powiadomienia admina i „wczoraj” po zmianie czasu
status: archived
created: 2026-12-30
updated: 2026-12-30
archived_at: 2026-12-30T13:56:54Z
---

## Notes

Issue #235. Poprawki W-1 i W-2 z przeglądu kodu #224 (`context/changes/final-code-review/findings.md`, PR #234):

- W-1: `szczur-radar-web/src/notificationsStore.ts:65` — `markNotificationAsRead` i `markAllNotificationsAsRead` nie unieważniają trwającego `loadNotifications`; spóźniony GET przywraca stan sprzed oznaczenia (licznik nieprzeczytanych wraca do N).
- W-2: `szczur-radar-web/src/views/admin/AdminRunsView.vue:35` — `yesterday()` odejmuje stałe 24 h; w nocy po wiosennej zmianie czasu (np. 2026-03-30 00:30) formularz „Nowy przebieg” podpowiada przedwczoraj. Zamiennik: `warsawYesterday(new Date())` z `src/days.ts`.
