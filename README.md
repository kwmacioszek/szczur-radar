# Szczur Radar

Szczur Radar codziennie pobiera posty o inwestowaniu z Wykopu (#gielda) i Reddita (r/stocks, r/ValueInvesting,
r/investing) i każe modelowi językowemu opisać je według zamkniętego kontraktu: czego dotyczy post, jakie stanowisko
autor zajmuje wobec każdej spółki lub tematu i jakie tezy przedstawia, każdą z dosłownym cytatem. Zaproszeni
użytkownicy czytają te oceny w aplikacji webowej: przegląd dnia, listę postów, katalog celów i kartę każdego celu.
Aplikacja niczego nie rekomenduje i nie rozpoznaje spółek. Pokazuje, co autorzy napisali i na czym oparto ocenę.

Projekt powstał na kursie 10xDevs. Wymagania są w [`context/foundation/prd.md`](context/foundation/prd.md), a stan
prac w [`context/foundation/roadmap.md`](context/foundation/roadmap.md).

## Jak wygląda

Zrzuty pochodzą z aplikacji uruchomionej lokalnie na atrapie API, z danymi demonstracyjnymi, nie z produkcji
(przepis: [`docs/visuals/readme/README.md`](docs/visuals/readme/README.md)).

| Motyw jasny | Motyw ciemny |
| --- | --- |
| **Przegląd dnia**: liczby dnia i najczęściej omawiane cele | |
| ![Przegląd dnia, motyw jasny](docs/visuals/readme/overview-light.png) | ![Przegląd dnia, motyw ciemny](docs/visuals/readme/overview-dark.png) |
| **Lista postów z panelem posta**: ocena z podświetlonymi cytatami | |
| ![Lista postów z panelem posta, motyw jasny](docs/visuals/readme/post-light.png) | ![Lista postów z panelem posta, motyw ciemny](docs/visuals/readme/post-dark.png) |
| **Katalog celów**: cele z ostatnich 30 dni i proporcje stanowisk | |
| ![Katalog celów, motyw jasny](docs/visuals/readme/targets-light.png) | ![Katalog celów, motyw ciemny](docs/visuals/readme/targets-dark.png) |
| **Karta celu**: wypowiedzi o jednym celu | |
| ![Karta celu, motyw jasny](docs/visuals/readme/target-light.png) | ![Karta celu, motyw ciemny](docs/visuals/readme/target-dark.png) |
| **Panel admina**: przebiegi, dni bez danych, jakość ocen, nieudane posty | |
| ![Panel admina, motyw jasny](docs/visuals/readme/admin-light.png) | ![Panel admina, motyw ciemny](docs/visuals/readme/admin-dark.png) |

## Architektura

```mermaid
flowchart LR
  user(["Przeglądarka"])
  subgraph railway["Railway (europe-west4)"]
    web["szczur-radar-web<br/>Caddy + SPA Vue 3"]
    api["szczur-radar-api<br/>Spring Boot, Java 25"]
    db[("Postgres")]
    trigger["cron pipeline-trigger<br/>00:30 UTC"]
    backup["cron db-backup<br/>02:00 UTC"]
    bucket[("bucket db-backups")]
  end
  wykop["Wykop API"]
  reddit["Reddit przez Arctic Shift"]
  llm["dostawca LLM<br/>Gemini / DeepSeek / OpenRouter"]
  ntfy["ntfy<br/>zdarzenia operatora"]
  hc["healthchecks.io<br/>meldunki cronów"]

  user -->|"HTTPS"| web
  web -->|"/api/* (REST)"| api
  api --> db
  trigger -->|"przebieg dzienny"| api
  api -->|"pobranie postów"| wykop
  api -->|"pobranie postów"| reddit
  api -->|"ocena posta"| llm
  api --> ntfy
  backup -->|"pg_dump"| db
  backup --> bucket
  trigger -.-> hc
  backup -.-> hc
```

- **SPA** (`szczur-radar-web/`) rozmawia tylko z REST API. Przeglądarka nie łączy się z bazą ani z LLM.
- **API** (`szczur-radar-api/`) pobiera posty, ocenia je w przebiegu (pipeline z watchdogiem i ponowieniami) i
  udostępnia wyniki. Opis modułów, pipeline'u i komend operatora: [`szczur-radar-api/README.md`](szczur-radar-api/README.md).
- **Nowe źródło** zmienia tylko pobieranie i mapowanie na wspólny model:
  [`szczur-radar-api/src/main/java/pl/szczurradar/api/sources/CLAUDE.md`](szczur-radar-api/src/main/java/pl/szczurradar/api/sources/CLAUDE.md).
- **Infrastruktura jako kod**: [`.railway/railway.ts`](.railway/railway.ts). Wybór platformy:
  [`context/foundation/infrastructure.md`](context/foundation/infrastructure.md). Wdrożenia, runbooki i kopie bazy:
  [`context/deployment/deploy-plan.md`](context/deployment/deploy-plan.md). Crony i alarmy:
  [`tools/pipeline-trigger/`](tools/pipeline-trigger/README.md), [`tools/db-backup/`](tools/db-backup/README.md),
  [`tools/healthchecks/`](tools/healthchecks/README.md), [`tools/deploy-gate/`](tools/deploy-gate/README.md).

Roadmapa kamieni milowych:

![Roadmapa Szczur Radar](docs/visuals/roadmap.svg)

## Jak projekt był prowadzony

Projekt powstał w pięciu kamieniach milowych, każdy zamknięty wydaniem:

| Kamień | Wydanie | Wynik |
| --- | --- | --- |
| M-1 | [v0.1](https://github.com/kwmacioszek/szczur-radar/releases/tag/v0.1) | MVP: ocenione posty z Wykopu dla zaproszonych osób |
| M-2 | [v0.2](https://github.com/kwmacioszek/szczur-radar/releases/tag/v0.2) | utwardzenie: alarmy poza aplikacją, samonaprawa przebiegów, bezpieczne wdrożenia, kontrola kopii bazy |
| M-3 | [v0.3](https://github.com/kwmacioszek/szczur-radar/releases/tag/v0.3) | Reddit jako drugie źródło na wspólnym rdzeniu |
| M-4 | [v0.4](https://github.com/kwmacioszek/szczur-radar/releases/tag/v0.4) | weryfikacja i regresja: scenariusze w CI, testy niezależne od kolejności, PIT |
| M-5 | [v0.5](https://github.com/kwmacioszek/szczur-radar/releases/tag/v0.5) | nowy interfejs według projektu UI/UX, motyw jasny i ciemny, E2E w Playwright |

Cały ślad planowania jest w [`context/`](context/):

- [`context/foundation/`](context/foundation/): PRD, roadmapa z historią kamieni, projekt UI, wybór stosu i
  infrastruktury oraz [`lessons.md`](context/foundation/lessons.md), czyli reguły wyciągnięte z błędów, które
  czyta każde kolejne planowanie i implementacja.
- [`context/archive/`](context/archive/): każda zakończona zmiana jako osobny folder z planem, postępem faz
  (z SHA commitów) i przeglądami.
- Każda zmiana przechodzi ten sam łańcuch: `/10x-new` → (`/10x-frame`, `/10x-research`) → `/10x-plan` →
  `/10x-implement` → `/10x-impl-review` → `/10x-archive`. Jedna zmiana to jedna gałąź, jeden PR i jedno issue.
- Zasady pracy agentów: [`REPOSITORY_GUIDELINES.md`](REPOSITORY_GUIDELINES.md) i pliki `CLAUDE.md` w katalogach,
  które opisują lokalne reguły.

## Jak jest sprawdzany

- **Testy jednostkowe i integracyjne API**: JUnit, a testy `*IT` na prawdziwym Postgresie w Testcontainers
  ([`szczur-radar-api/README.md`, sekcja „Testy”](szczur-radar-api/README.md#testy)).
- **Scenariusze całego przebiegu w CI**: [`PrEnvScenariosIT`](szczur-radar-api/src/test/java/pl/szczurradar/api/scenario/PrEnvScenariosIT.java)
  odtwarza na pełnym API z atrapami źródeł i LLM kontrole, które wcześniej robiło się ręcznie w środowisku PR.
- **Testy mutacyjne**: PIT na rdzeniu przy każdym PR, z rejestrem świadomie zaakceptowanych mutantów
  ([`szczur-radar-api/README.md`, sekcja „Testy mutacyjne”](szczur-radar-api/README.md#testy-mutacyjne-pit-s-45)).
- **SPA**: Vitest, E2E w Playwright na zbudowanej aplikacji z atrapą API
  ([`szczur-radar-web/e2e/`](szczur-radar-web/e2e/)), zrzuty porównawcze widoków w obu motywach i kontrola
  dostępności axe (WCAG A/AA) ([`szczur-radar-web/visual/`](szczur-radar-web/visual/)).
- **CI**: [`.github/workflows/ci.yml`](.github/workflows/ci.yml) uruchamia to wszystko przy każdym PR, a do tego
  smoke testy obu obrazów Dockera, testy skryptów z `tools/` oraz plan i wdrożenie konfiguracji Railway przez
  bramkę, która wstrzymuje wdrożenie, dopóki przebieg pipeline'u czeka albo trwa.
- **Weryfikacja produkcji** po każdym merge'u jest zapisywana w issue zmiany, a issue zamyka się dopiero po niej.

## Jak go zobaczyć

- **Instancja z kontem demo**: adres i dane logowania są w formularzu oddania projektu. Nie ma ich w repozytorium.
- **Lokalnie, sam interfejs**: SPA na atrapie API, bez bazy i klucza LLM. Przepis jest w nagłówku
  [`szczur-radar-web/dev/mock-api.js`](szczur-radar-web/dev/mock-api.js) i w
  [`docs/visuals/readme/README.md`](docs/visuals/readme/README.md).
- **Lokalnie, cały stos** (Postgres, API, SPA na macOS): [`docs/local-development.md`](docs/local-development.md).

## Znane ograniczenia

- Reddit nie dostarcza postów od 17.12.2026: Arctic Shift, przez który je pobieramy, nie ma nowych postów, a od
  22.12 odpowiada błędami HTTP 500 i 301. Każdy nocny przebieg kończy się więc wynikiem częściowym
  ([#233](https://github.com/kwmacioszek/szczur-radar/issues/233)). Wykop działa bez zmian.
- Wyszukiwanie postów z wieloma częstymi słowami przekracza próg sondy kosztu zapytań
  ([#219](https://github.com/kwmacioszek/szczur-radar/issues/219)).
- Wyszukiwanie i filtr cytatu porównują tekst bez normalizacji Unicode (NFC). Post, w którym „ą” jest zapisane
  jako „a” ze znakiem łączącym (tekst wklejony z macOS albo z PDF), nie trafia do wyników wyszukiwania słowa
  zapisanego zwykłymi literami. Pomiar na produkcji z 30.12.2026: dotyczy 1 posta na 29 802 i żadnego z 43 090
  cytatów, więc bez migracji ([M-1 w przeglądzie kodu](context/archive/2026-12-30-final-code-review/findings.md),
  [#224](https://github.com/kwmacioszek/szczur-radar/issues/224)).
