---
change_id: api-review-fixes
title: Poprawka API z przeglądu kodu: apiSecurity zamyka /internal/**
status: archived
created: 2026-12-30
updated: 2026-12-30
archived_at: 2026-12-30T13:56:54Z
---

## Notes

Issue #236. Poprawka C-1 z przeglądu kodu #224 (`context/changes/final-code-review/findings.md`, PR #234): łańcuch zapasowy `apiSecurity` (`SecurityConfig.java:108`) nie ma reguły dla `/internal/**` i kończy się na `anyRequest().authenticated()`. Obrona w głąb; dziś niewykorzystywalne, bo `internalSecurity` (`@Order(1)`) łapie te ścieżki pierwszy.

Plan napisany bez wywiadu `/10x-plan` (właściciel 2026-12-30: poprawki z przeglądu robią subagenci według krótkich planów).
