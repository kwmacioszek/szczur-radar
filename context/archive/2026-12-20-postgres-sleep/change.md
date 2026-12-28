---
change_id: postgres-sleep
title: Postgres sleep
status: archived
created: 2026-12-20
updated: 2026-12-28
archived_at: 2026-12-28T11:57:10Z
---

## Notes

<!-- Free-form notes for this change: links, ad-hoc context, decisions that don't belong in research/frame/plan. -->

### Decyzja: no-go (2026-12-28, właściciel)

Zmiana zamknięta po fazie 1. Fazy 2–4 nie były realizowane. Deklaracja `sleepApplication` Postgresa i akapit w README API zostały wycofane; na `main` trafiają tylko plan, pomiar i ta decyzja.

Co pokazał pomiar (`evidence/wake-measurements.md`):

- usypianie i budzenie działają: baza śpi razem z API, budzenie trwa 0,7–1,2 s;
- wbrew założeniu planu (wiersz 1.5) baza zasypia także przy obudzonym API, co ok. 5 min, a ruch w sieci prywatnej jej nie podtrzymuje;
- pierwsza próba połączenia do śpiącej bazy zawsze się nie udaje (`57P03` albo „connection refused”): `migrate` padł, start API przeżył tylko przypadkiem, CLI ma tę samą jedną próbę;
- trigger, kopia zapasowa, `/api/ready` i przeglądarka przeżyły budzenie (żądanie z przeglądarki: `200` po 14 s).

Dlaczego no-go:

- zysk to ok. 2–2,5 USD/mies. zapasu w ramach 5 USD wliczonych w Hobby, nie niższy rachunek (#229);
- usypianie co 5 min przy obudzonym API grozi uśpieniem bazy w trakcie nocnego przebiegu i wolnymi żądaniami użytkowników;
- wymagałoby budżetów czekania w trzech klientach, próby generalnej i runbooka, a Railway nazywa usypianie baz „best effort”;
- termin kursu (2027-01-10) i zmiana spoza roadmapy.

Kiedy wrócić: gdy zużycie zbliży się do 5 USD/mies. Wtedy punktem wyjścia jest ten pomiar, a faza 2 zaczyna od budżetu `initialization-fail-timeout` dla startu API, `migrate` i CLI.
