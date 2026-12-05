# S-53: podświetlone cytaty i sąsiednie posty w panelu — Plan Brief

> Full plan: `context/changes/reader-quote-highlighting/plan.md`
> Research: `context/changes/reader-quote-highlighting/research.md`

## What & Why

Użytkownik czyta ocenę posta w panelu z S-51, ale nie widzi, na których słowach posta model ją oparł. Musi też zamykać panel, żeby przejść do kolejnego posta.

S-53 (FR-009, doprecyzowanie v4) dodaje do panelu dwie rzeczy:

- **podświetlenie** w tytule i treści fragmentów, na których oparto ocenę, z polem wyboru, które je wyłącza;
- **przyciski „Poprzedni post” i „Następny post”** z licznikiem „N z M”.

## Starting Point

- Cytat oceny ma tylko pole i tekst, bez pozycji. Walidator D6 gwarantuje, że po normalizacji białych znaków występuje w polu.
- Panel renderuje tytuł i treść czystym tekstem.
- Panel zna tylko wiersze bieżącej strony listy: nie zna swojej pozycji ani liczby wszystkich postów.

## Desired End State

- **Podświetlenie:**
  - w panelu każdy cytat tezy i anchor celu jest podświetlony `mark` w treści albo tytule, z jednym wyglądem i bez zagnieżdżeń;
  - pole „Podświetl fragmenty, na których oparto ocenę” wyłącza podświetlenie, a tekst się nie przesuwa;
  - wybór trwa do odświeżenia strony.
- **Przejścia:**
  - „Następny post” i „Poprzedni post” idą po całej liście z bieżącym filtrem, także przez granicę strony;
  - fokus zostaje na przycisku, a czytnik słyszy „Post N z M: tytuł”;
  - „wstecz” i „Zamknij post” wracają do listy jak dziś.

## Key Decisions Made

| Decision | Choice | Why (1 sentence) | Source |
| --- | --- | --- | --- |
| Gdzie liczyć zakresy | czysta funkcja TS w SPA, bez zmian API | D6 da się odtworzyć 1:1 z mapą pozycji; zmierzone na 1366 z 1366 znalezionych cytatów | Research |
| Dopasowanie | jak D6: normalizacja §10, z wielkością liter, bez fallbacku | fallback psuje wybór wystąpień; 0 nieznalezionych w przyjętych ocenach | Research |
| Indeksy | jednostki UTF-16 | w polach z emoji 26 z 33 cytatów ma inne przesunięcia niż w code pointach | Research |
| Wystąpienie anchora | pierwsze w cytacie własnej tezy, inaczej pierwsze | trafia w tezę w 62 z 62 powtórzonych anchorów z tezami, a „zawsze pierwsze” chybia w 19 | Plan |
| Nakładanie | suma zakresów, jeden `mark` | projekt ma jeden wygląd dla obu rodzajów cytatów | Research |
| Renderowanie | odcinki przez `v-for`, bez `v-html` | treść użytkownika zostaje tekstem | Research |
| Granica strony | „Następny” na ostatnim wierszu wczytuje kolejną stronę | projekt: „po bieżącej liście”, licznik liczy całą listę | Plan |
| Adres przy kroku | `router.replace` | „wstecz” poniżej 900 px ma zamykać panel (`ui-design.md:577`) | Plan |
| Pamięć pola wyboru | stan w pamięci aplikacji do odświeżenia | wystarcza do czytania serii postów, bez nowego klucza w `localStorage` | Plan |
| Ocena bez cytatów | pole wyboru ukryte | żadnej martwej kontrolki | Plan |
| Fokus po kroku | zostaje na przycisku, `aria-live` ogłasza „Post N z M: tytuł”; na końcu listy fokus na tytule | można klikać serią, a czytnik słyszy zmianę | Plan |
| Post z linku spoza strony | bez licznika, przyciski wyłączone | API nie zwraca pozycji posta | Plan |
| Skróty klawiatury | nie | poza PRD (`ui-design.md:765`) | Plan |

## Scope

**In scope:**

- `src/whitespace.ts` (przeniesiony `WHITE_SPACE`) i `src/quoteRanges.ts` z testami (30 przypadków i wszystkie cytaty z kontraktu i atrapy);
- `PostInspector` z `mark` i polem wyboru, globalny styl `mark`;
- pozycja i kroki w `FeedView`, fokus i komunikat w `PostPanel`, licznik i przyciski w `PostPanelBar`;
- kitchen sink, E2E, wzorce zrzutów F-06, `REPOSITORY_GUIDELINES.md` i galeria do oceny.

**Out of scope:**

- offsety w API i zmiany kontraktu;
- fallback bez wielkości liter i markdownu;
- podświetlanie wszystkich wystąpień;
- podświetlenie w ocenie;
- `localStorage`;
- pozycja posta z linku spoza strony;
- skróty klawiatury;
- nowe tryby atrapy.

## Architecture / Approach

`highlights(title, body, output)` zwraca odcinki `{text, marked}` dla tytułu i treści, a `PostInspector` je rysuje.

`FeedView` zna stronę, liczbę wszystkich postów i wiersze. Liczy więc pozycję otwartego posta i przekazuje ją przez `RouterView` do `PostPanel`. Na zdarzenie `step` zmienia adres:

- w obrębie strony od razu;
- przez granicę strony w dwóch krokach: najpierw strona w trybie `page`, którym już dziś działa pager pod otwartym panelem, a po wczytaniu jej pierwszy albo ostatni post.

`PostPanel` pilnuje fokusu i komunikatu, a `PostPanelBar` rysuje licznik i przyciski.

## Phases at a Glance

| Phase | What it delivers | Key risk |
| --- | --- | --- |
| 1. Moduł zakresów cytatów | czysta funkcja z regułą D6, mapą UTF-16 i wyborem wystąpień; testy z tabeli i z danych | mapa pozycji po normalizacji i emoji |
| 2. Podświetlenie w panelu | `mark` w tytule i treści, pole wyboru, styl, kitchen sink, E2E, zrzuty | styl bez przesunięcia tekstu, zgodny z prototypem |
| 3. Poprzedni i następny post | licznik i przyciski, kroki przez granicę strony, fokus i `aria-live`, E2E, zrzuty, galeria | kolejność stanów przy granicy strony i fokus na wyłączanym przycisku |

**Prerequisites:** S-51 na `main` (jest: `7688e20`). Gałąź `feature/reader-quote-highlighting` istnieje; issue #185.
**Estimated effort:** ~2–3 sesje na 3 fazy. Faza 3 jest największa.

## Open Risks & Assumptions

- **Zapisany tekst to wejście modelu.** Gdyby mapper zmienił się między zapisem a ponowną oceną, cytat mógłby nie zostać znaleziony. Wtedy nie jest podświetlony, a nic się nie psuje.
- **Wzorzec `view-post`** zmienia się w fazach 2 i 3. Opis PR musi to wyjaśnić.
- **Przycisk zajęty przy granicy strony jest wyłączony**, więc traci fokus. Plan oddaje go ręcznie po wczytaniu; E2E to pilnuje.

## Success Criteria (Summary)

- Czytelnik widzi w panelu, na których słowach posta oparto ocenę, także w tytule, i może to wyłączyć.
- Czytelnik przechodzi po całej liście postów przyciskami panelu, bez zamykania go, także z klawiatury i czytnikiem ekranu.
- CI (Vitest, E2E, zrzuty z axe) jest zielone, a właściciel zaakceptował zrzuty obok prototypu.
