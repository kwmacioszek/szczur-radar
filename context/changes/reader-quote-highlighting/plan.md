# S-53: podświetlone cytaty w panelu posta i przejście do sąsiednich postów — plan implementacji

## Overview

Panel posta z S-51 dostaje dwie rzeczy z FR-009 (doprecyzowanie v4) i projektu `post`:

1. **Podświetlenie.** W tytule i treści posta podświetlone są fragmenty, na których oparto ocenę: anchory celów i cytaty tez. Pole wyboru „Podświetl fragmenty, na których oparto ocenę” je wyłącza.
2. **Przejścia.** Przyciski „Poprzedni post” i „Następny post” z licznikiem „N z M” przechodzą po bieżącej liście, także przez granicę strony.

Całość dzieje się w SPA. API, kontrakt i baza się nie zmieniają.

## Current State Analysis

- **Cytat nie ma pozycji.** Ma tylko pole i tekst (`szczur-radar-web/src/api/posts.ts:44-53`).
  - Gwarancją jest walidator D6: `Whitespace.normalize(pole).contains(Whitespace.normalize(cytat))`, z uwzględnieniem wielkości liter (`szczur-radar-api/.../validation/rules/QuoteIsFragmentRule.java:28-29`).
  - API pokazuje tylko ocenę `ok` (`PostController.java:94,105` → `findLatestOk`).
  - Zapisany tytuł i treść to dokładnie wejście modelu, poza usuniętym U+0000 (`research.md`, sekcja 2).
- **Zbiór białych znaków §10 jest już w SPA** jako `WHITE_SPACE` (`src/feedFilter.ts:25`).
  - Importuje go tylko `src/contract/rules.test.ts:41,63`, który trzyma go równym `rules.json`.
  - Atrapa ma własną kopię napisu (`dev/mock-api.js:780`).
- **Pomiar na 1368 cytatach z fixtures** (`research.md`, sekcja 4):
  - 99,4% występuje dosłownie, a 0,4% dopiero po normalizacji (twarda spacja, spacja na końcu);
  - 0 nieznalezionych w odpowiedziach, które walidator przyjmuje;
  - powtarzają się tylko anchory: 75 z 690;
  - 543 pary zakresów nakłada się, z czego 530 to anchor w cytacie tezy;
  - cytaty z tytułu to 49 anchorów i 19 cytatów tez;
  - w polach z emoji przesunięcia w UTF-16 różnią się od przesunięć w code pointach.
- **Panel dziś:**
  - `PostInspector.vue:88` renderuje tytuł jako `{{ title }}` w `h2`, a `:101` treść jako `{{ post.body }}` w `p` z `white-space: pre-wrap`;
  - jedyne `v-html` w `src` to `IconSprite.vue:8`.
- **Skąd panel bierze post:**
  - `PostPanel.vue` dostaje od `FeedView` tylko wiersze strony na ekranie (`items`, `FeedView.vue:72,351`);
  - post znaleziony w `items` pokazuje bez żądania, inny czyta z `GET /api/posts/{id}` (`PostPanel.vue:65-79`);
  - `open()` przy każdej zmianie id przenosi fokus na tytuł (`:76-78`);
  - panel nie montuje się od nowa przy zmianie id, bo ta sama trasa daje ten sam komponent; `PostInspector` ma `:key="post.id"`.
- **Pozycja posta w liście:**
  - panel nie zna dziś strony, liczby wszystkich postów ani swojej pozycji;
  - lista jest posortowana `published_at DESC, id DESC` (`PostRepository.java:19-22`) i ma 50 pozycji na stronę (`FEED_PAGE_SIZE`, `api/posts.ts:21`);
  - liczba stron wynika z `shown.result.total` (`FeedView.vue:60`).
- **Zmiana strony w `FeedView`:**
  - gdy lista jest na ekranie, zmiana `?page=` wczytuje stronę w trybie `page`: lista zostaje, a przycisk pagera jest zajęty (`FeedView.vue:245-271`);
  - przy otwartym panelu po wczytaniu nic się nie przewija i nic nie przejmuje fokusu (`panelOpen()`, `:77-84,146,154`).
- **Przejście z posta do posta:** zmiana `/posts/A` → `/posts/B` nie przewija listy i nie czyta ponownie powiadomień ani świeżości danych (`router/scroll.ts:10-13`, `router/screens.ts:13-18`).
- **Zamykanie:** `close()` cofa historię, gdy poprzedni wpis to ta sama lista, a inaczej robi `replace` (`PostPanel.vue:125-138`).
- **Pasek** `PostPanelBar.vue` ma metadane posta i przycisk „Zamknij post”. Ikony `i-chevron-left` i `i-chevron-right` są już w `iconNames.ts:11-12`.
- **`AppButton` z `busy`** jest wyłączony (`AppButton.vue:41`), więc w trakcie pracy traci fokus.
- **Projekt** (`context/foundation/ui-design.md`):
  - `:31` „Przyciski „poprzedni” i „następny” przechodzą po bieżącej liście bez zamykania panelu.”;
  - `:458` komponent „Cytat w treści”;
  - `:466` pasek z „4 z 128”, przyciskami poprzedni, następny i zamknij;
  - `:577` kontrakt E2E `post`;
  - `:765` skróty klawiatury są poza PRD;
  - prototyp `prototypes/screens/post.html:226-245`: licznik i przyciski w `.panel-nav`, pole wyboru pod treścią, `mark` w `h2` i treści;
  - styl `mark` w `prototypes/prototype.css:1148-1157`: tło `--highlight`, poszerzenie cieniem, kreska `--warning` jako `inset` cień, `box-decoration-break: clone`; komentarz mówi, że tekst się nie przesuwa.
- **Atrapa:**
  - `dev/mock-api.js` ma 120 postów, czyli 3 strony po 50 w kolejności id;
  - posty n%6 = 1 i 5 mają cytaty z tytułu (`:418,450`), a n%6 = 1 ma przy tym `body: null` (`:388`);
  - n%6 = 4 to odsiew: ocena `ok` z pustymi celami i tezami, `resultSource: 'prefilter'` (`:440,482`);
  - anchory celów są zawsze w `body` (`:395`);
  - tryby `loading-next` i `error-next` (`:29-30`) zawieszają albo psują każdą stronę poza pierwszą.
- **Testy dziś:**
  - `e2e/post.spec.ts:103` „Tab z ostatniego elementu panelu wraca na pierwszy” zakłada, że „Zamknij post” jest pierwszą kontrolką;
  - `visual/targets.ts:236-253` (`view-post`) otwiera post 0, czyli pierwszy wiersz;
  - kitchen sink, sekcja „Panel boczny” (`KitchenSinkView.vue:638-660,1147-1160`), ma tylko cytaty z `field: 'body'` (`:504`).

## Desired End State

- **Podświetlenie:**
  - w otwartym panelu każdy cytat tezy i każdy anchor celu (także celu bez tez) znaleziony regułą D6 jest podświetlony elementem `mark` w treści albo w tytule;
  - nakładające się i stykające się zakresy dają jeden `mark`;
  - powtórzony anchor podświetla się w wystąpieniu leżącym w cytacie jednej z jego tez, a gdy takiego nie ma — w pierwszym;
  - cytat, którego nie da się znaleźć, nie jest podświetlony i nie psuje reszty.
- **Pole wyboru „Podświetl fragmenty, na których oparto ocenę”:**
  - stoi pod treścią posta i jest domyślnie zaznaczone;
  - po odznaczeniu w panelu nie ma żadnego `mark`, a tekst jest ten sam i się nie przesuwa;
  - wybór trwa przy przejściach i przy ponownym otwarciu panelu, aż do odświeżenia strony;
  - gdy ocena nie ma czego podświetlić (odsiew, brak oceny, żaden cytat nie znaleziony), pola nie ma.
- **Pasek panelu:** licznik „N z M” (pozycja w całej liście z bieżącym filtrem), „Poprzedni post”, „Następny post”, „Zamknij post”.
- **„Następny post”:**
  - pokazuje treść i adres następnego (starszego) posta listy, a wiersz listy dostaje `aria-current`;
  - na ostatnim wierszu strony wczytuje następną stronę: lista pod panelem przechodzi na nią, `?page=` jest w adresie, a panel pokazuje jej pierwszy post;
  - „Poprzedni post” działa symetrycznie;
  - przyciski są wyłączone tylko na końcach całej listy;
  - adres zmienia `replace`, więc „wstecz” i „Zamknij post” zamykają panel jak dziś;
  - po kroku przez granicę strony te dwa wyjścia się różnią:
    - „Zamknij post” wraca na stronę bieżącego posta (`close()` robi `replace` na listę z jego `?page=`);
    - „wstecz” wraca na listę, z której otwarto panel, z jej stroną.
- **Fokus i komunikaty:**
  - fokus zostaje na naciśniętym przycisku;
  - region `aria-live` ogłasza „Post N z M: tytuł”;
  - gdy przycisk po kroku jest wyłączony (koniec listy), fokus idzie na tytuł posta;
  - błąd wczytania sąsiedniej strony to komunikat w panelu, a panel zostaje na bieżącym poście.
- **Post otwarty z linku spoza wczytanej strony:** bez licznika, przyciski wyłączone. Gdy lista dojdzie i post jest na jej stronie, licznik i przyciski się pojawiają.
- **Weryfikacja:** pilnują tego testy Vitest (moduł zakresów, komponenty), E2E (`e2e/post.spec.ts`) i wzorce zrzutów F-06. Właściciel ocenia zrzuty obok prototypu.

### Key Discoveries:

- D6 to `contains` na znormalizowanych napisach bez pozycji, więc SPA odtwarza regułę 1:1 z mapą indeksów. Zbiór białych znaków leży w BMP, więc wystarczają jednostki UTF-16 (`research.md`, sekcja 1).
- Projekt daje oba rodzaje cytatów w jednym wyglądzie `mark` (`ui-design.md:458`), więc wystarczy suma zakresów, bez zagnieżdżeń.
- Zmiana `?page=` przy otwartym panelu już dziś wczytuje stronę, nie zdejmując listy i nie zabierając fokusu (`FeedView.vue:146,154,264-268`). Przejście przez granicę strony może wejść tą ścieżką, bez nowego żądania i bez nowego trybu atrapy.
- `AppButton` z `busy` jest `disabled` (`AppButton.vue:41`), więc po przejściu przez granicę strony fokus trzeba oddać przyciskowi ręcznie.
- Kontrakt E2E wymaga braku `mark` po odznaczeniu pola (`ui-design.md:577`). Prototyp gasi `mark` klasą (`.marks-off mark`), a my renderujemy wtedy zwykły tekst. Wynik wygląda tak samo i spełnia kontrakt.

## What We're NOT Doing

- Offsety cytatów w API, nowe pola kontraktu i migracje. Odrzucone w badaniu: niepotrzebna zmiana kontraktu, a `Whitespace` liczy w code pointach (`research.md`, „Rozważone i odrzucone”).
- Wyszukiwanie cytatów bez wielkości liter i z usuwaniem markdownu. Psuje wybór wystąpień, a D6 też uwzględnia wielkość liter.
- Podświetlanie każdego wystąpienia anchora.
- Podświetlanie w ocenie (`PostAssessment`). Cytaty zostają tam tekstem.
- Skróty klawiatury w panelu (`ui-design.md:765`: poza PRD, wymaga decyzji właściciela).
- Zapamiętanie wyboru pola w `localStorage`. Stan trwa do odświeżenia strony.
- Pozycja i sąsiedzi posta otwartego z linku spoza wczytanej strony. API nie zwraca pozycji posta, a dodanie jej to zmiana API.
- Przejścia „Poprzedni” i „Następny” poza ekranem postów (karta celu S-58 ma własne „Poprzedni cel” i „Następny cel”).
- Zmiany w atrapie i nowe tryby. Wystarczają `data`, `loading-next` i `error-next`.

## Implementation Approach

- **Podświetlenie** to czysta funkcja nad polem i oceną. Jest testowana bez DOM według tabeli z badania, a renderowana w `PostInspector` jako lista odcinków `{text, marked}` przez `v-for` z interpolacją.
- **Stan pola** żyje w małym module poza komponentem, jak `notificationsStore`, więc przetrwa przemontowanie `PostInspector` (`:key`) i zamknięcie panelu.
- **Przejściami rządzi `FeedView`**, bo to on ma stronę, liczbę wszystkich postów i wiersze:
  - przekazuje panelowi pozycję posta;
  - na zdarzenie „poprzedni” albo „następny” zmienia adres przez `replace`, w obrębie strony od razu, a przez granicę strony w dwóch krokach (strona, potem post);
  - panel tylko pokazuje licznik i przyciski, ogłasza zmianę i pilnuje fokusu.
- Kolejność faz: najpierw moduł z testami, potem podświetlenie w widoku, na końcu nawigacja. Każda faza kończy się zielonymi testami i zrzutami. Wzorzec `view-post` zmienia się w fazie 2 i w fazie 3.

## Critical Implementation Details

- **Kolejność stanów przy przejściu przez granicę strony.**
  1. `FeedView` zapamiętuje zamiar (pierwszy albo ostatni post strony docelowej) i robi `replace` na ten sam post z `?page=` sąsiedniej strony. Istniejący watcher wczytuje ją w trybie `page`.
  2. Dopiero po udanym wczytaniu i po `nextTick` robi drugi `replace` na pierwszy albo ostatni post nowej strony. Warunek: zamiar nadal jest aktualny, czyli adres to wciąż ten post i ta strona. `nextTick` jest po to, żeby `PostPanel` miał już nowe `items`, bo inaczej `open()` pobierze post z API ze szkieletem.
  3. Inna nawigacja w międzyczasie (zamknięcie, inny wiersz, pager, filtr) unieważnia zamiar.
  4. Dopóki trwa krok (`stepping !== null`), `FeedView` ignoruje kolejne `step`, a oba przyciski paska są wyłączone. Zajęty jest tylko naciśnięty.
  5. Krok w obrębie strony buduje adres sąsiada ze strony na ekranie (`shown.page`) i filtra, a nie z `route.query`. W trakcie kroku przez granicę adres ma już stronę docelową.
  6. Nieudane wczytanie wywołane krokiem nie ustawia `failed`: `shown` i lista pod panelem zostają, a pozycja się nie zmienia. `FeedView` ustawia `stepError` i przywraca adres przez `replace` na stronę z `shown.page`. Watcher nic wtedy nie wczytuje, bo ta strona jest już na ekranie (warunek jak gałąź `FeedView.vue:257`, ale bez przenoszenia fokusu, gdy panel jest otwarty). Fokus wraca na naciśnięty przycisk. Wychodzi jedno żądanie: to, które zawiodło.
- **Fokus po kroku.**
  - `PostPanel.open()` nie może przenosić fokusu na tytuł, gdy zmianę id wywołał krok z paska. Wtedy fokus wraca na naciśnięty przycisk po wyrenderowaniu, bo przy granicy strony był wyłączony jako zajęty.
  - Gdy ten przycisk jest po kroku wyłączony (koniec listy), fokus idzie na tytuł.
  - Otwarcie posta z wiersza, z linku i „wstecz” zachowuje dzisiejsze zachowanie.
- **Komunikat `aria-live`.**
  - Region jest w dokumencie od otwarcia panelu i jest pusty; wypełnia go dopiero krok.
  - Dzięki temu otwarcie nie ogłasza niczego podwójnie (tytuł i tak nazywa dialog i dostaje fokus).

## Faza 1: Moduł zakresów cytatów

### Overview

Czysta funkcja zamienia ocenę i pole posta na odcinki tekstu do podświetlenia, z regułą D6 i mapą pozycji. Testy według tabeli z badania i na wszystkich cytatach z plików kontraktu i atrapy.

### Changes Required:

#### 1. Wspólny zbiór białych znaków

**File**: `szczur-radar-web/src/whitespace.ts` (nowy), `src/feedFilter.ts`, `src/contract/rules.test.ts`

**Intent**: `WHITE_SPACE` przechodzi do własnego modułu, bo korzystają z niego teraz filtr i podświetlenie. Zbiór się nie zmienia; `rules.test.ts` pilnuje go dalej, importując z nowego miejsca.

**Contract**: `export const WHITE_SPACE: string` (ta sama klasa znaków regex, równa `rules.json`) i `normalizeWhitespace(text: string): string` (jak `Whitespace.normalize`: każdy znak ze zbioru → spacja, ciągi → jedna spacja, końce obcięte). `feedFilter.ts` importuje `WHITE_SPACE` i nie eksportuje go dalej.

#### 2. Moduł zakresów

**File**: `szczur-radar-web/src/quoteRanges.ts` (nowy)

**Intent**: Dla tytułu i treści posta zwraca odcinki pokrywające całe pole, oznaczone jako podświetlone albo nie. Odtwarza D5–D7 z mapą pozycji w jednostkach UTF-16. Wybór wystąpień, scalanie i pomijanie nieznalezionych działa jak w algorytmie `research.md`, sekcja 5.

**Contract**:

```ts
export interface Segment { text: string; marked: boolean }
export interface PostHighlights { title: Segment[]; body: Segment[]; any: boolean }
export function highlights(title: string | null, body: string | null, output: AssessmentOutput | null): PostHighlights
```

Reguły:

- **Które cytaty:** biorę tylko cytaty z `document === 'item'`. Pole `null` → brak odcinków dla tego pola. Cytat pusty po normalizacji jest pomijany.
- **Wyszukiwanie** w znormalizowanym polu, z uwzględnieniem wielkości liter.
- **Cytat tezy** → pierwsze wystąpienie.
- **Anchor celu:**
  - pierwsze wystąpienie, którego zakres mieści się w zakresie cytatu tezy z `target.id` w `target_ids`, w tym samym polu;
  - inaczej pierwsze wystąpienie;
  - dotyczy to także celu bez tez.
- **Zakresy** w indeksach UTF-16 oryginału. Zakres zaczyna się i kończy znakiem niebiałym.
- **Scalanie:** zakresy nakładające się i stykające się dają jeden.
- **Odcinki:** konkatenacja `text` odcinków równa się polu.
- **`any`:** `true`, gdy którykolwiek odcinek jest `marked`.

Funkcja nie rzuca na żadnym wejściu.

#### 3. Testy modułu

**File**: `szczur-radar-web/src/quoteRanges.test.ts` (nowy)

**Intent**: Pokrywa tabelę 30 przypadków z `research.md` (sekcja 5). Przypadki 2, 3, 16, 24 i 25 biorą tekst dosłownie z fixtures (`szczur-radar-api/src/test/resources/fixtures/assessor/gold/posts.json`, `fixtures/llm/scenario-days/`), przepisany do testu jako stała z odnośnikiem do źródła.

Osobny test przepuszcza przez `highlights` każdy cytat z `src/contract/post.json`, `src/contract/posts-page.json` i z odpowiedzi atrapy dla 120 postów feedu (przez `installMock` z `src/contract/mockApi.ts`) i oczekuje, że każdy zostanie znaleziony. Dzięki temu atrapa i kontrakt nie rozjadą się z regułą.

**Contract**: przypadki z tabeli, każdy jako osobny `it` albo wiersz `it.each`, nazwany po ryzyku. Test atrapy liczy cytaty i wymaga liczby większej od zera, żeby nie przeszedł na pustym zbiorze.

### Success Criteria:

#### Automated Verification:

- Testy modułu i zbioru przechodzą: `cd szczur-radar-web && npx vitest run src/quoteRanges.test.ts src/contract/rules.test.ts src/feedFilter.test.ts`
- Cały Vitest i typy: `cd szczur-radar-web && npm test && npm run build`
- Każdy cytat z `post.json`, `posts-page.json` i 120 postów atrapy jest znaleziony (test z punktu 3, czerwony po celowym zepsuciu jednego cytatu w kopii danych w teście — sprawdzone raz przy implementacji)
- `WHITE_SPACE` ma jedną definicję w `src`: `grep -rn "const WHITE_SPACE =" szczur-radar-web/src | wc -l` daje 1 (bez `const` grep łapie też `EDGE_WHITE_SPACE`), w `src/whitespace.ts`

**Implementation Note**: Po zielonej weryfikacji automatycznej przejdź do fazy 2. Faza nie ma kryteriów ręcznych.

---

## Faza 2: Podświetlenie w panelu

### Overview

`PostInspector` rysuje tytuł i treść z odcinków z `mark`. Pod treścią stoi pole wyboru, a jego stan trwa do odświeżenia strony. Wygląd `mark` pochodzi z projektu. Do tego kitchen sink, E2E i wzorce zrzutów.

### Changes Required:

#### 1. Stan pola wyboru

**File**: `szczur-radar-web/src/quoteHighlight.ts` (nowy, albo eksport w `quoteRanges.ts`, jeśli implementujący uzna to za prostsze)

**Intent**: Jeden reaktywny stan „podświetlenie włączone” na czas działania aplikacji. Przetrwa przemontowanie `PostInspector` (`:key="post.id"`), przejścia i zamknięcie panelu. Odświeżenie strony przywraca włączenie.

**Contract**: eksport `ref<boolean>` (domyślnie `true`) albo para getter/setter. Bez `localStorage`.

#### 2. Tytuł i treść z odcinków

**File**: `szczur-radar-web/src/components/PostInspector.vue`

**Intent**:

- **Tytuł i treść:** renderowane z `highlights(post.title, post.body, post.assessment?.output ?? null)` przez `v-for` po odcinkach. Odcinek `marked` przy włączonym podświetleniu to `<mark>{{ text }}</mark>`, inny to sam tekst. Bez `v-html`.
- **Tytuł syntetyczny** (post bez tytułu, `postTitle`) pozostaje zwykłym tekstem.
- **Pole wyboru** „Podświetl fragmenty, na których oparto ocenę” stoi pod treścią (prototyp `post.html:244`) i tylko przy `highlights.any`. Używa globalnego stylu pól wyboru (`style.css:388`), bez własnego.
- **Wygląd:** `h2` dalej nazywa dialog, bo nazwą jest tekst; `pre-wrap` treści bez zmian.

**Contract**: props bez zmian (`post`, `headingId`). Nowe elementy: `mark` w `h2.reading-title` i `p.body`; `label` z `input type="checkbox"` o nazwie dokładnie „Podświetl fragmenty, na których oparto ocenę”. Plik zostaje na liście `CLEANED` (`styleContract.test.ts:158`), czyli tylko tokeny.

#### 3. Styl `mark`

**File**: `szczur-radar-web/src/style.css`

**Intent**: Globalna reguła „Cytat w treści” według `prototype.css:1148-1157`:

- tło `--highlight` i zaokrąglenie `--radius-sm`;
- poszerzenie poziome cieniem, kreska `--warning` jako `inset` cień od dołu;
- `box-decoration-break: clone`, kolor tekstu dziedziczony;
- bez `padding`, `margin` i `border`, żeby włączenie i wyłączenie nie przesuwało tekstu.

Para kontrastu `--text`/`--text-h` na `--highlight` już jest (S-46).

**Contract**: selektor `mark`. Literały kolorów są zakazane; przesunięcia cienia w `em` są dozwolone (właściwość nie jest skanowana).

#### 4. Kitchen sink

**File**: `szczur-radar-web/src/views/KitchenSinkView.vue`

**Intent**: Sekcja „Panel boczny” ma próbkę z cytatem z tytułu i z powtórzonym anchorem. Helper `quote()` (`:504`) dostaje parametr pola. Istniejąca próbka odsiewu pokazuje panel bez pola wyboru.

**Contract**: nowe warianty w `panelSamples` (`:638-660`); nazwy nagłówków sekcji bez zmian, chyba że dochodzi nowa sekcja — wtedy jej wzorzec powstaje sam (`visual/baselines.spec.ts`).

#### 5. Testy E2E podświetlenia

**File**: `szczur-radar-web/e2e/post.spec.ts`

**Intent**: Testy nazwane po ryzyku, na atrapie, lokatory po rolach i tekstach:

- panel posta z oceną ma `mark` w treści, a post 5 (cytat z tytułu) ma `mark` w nagłówku dialogu;
- odznaczenie „Podświetl fragmenty, na których oparto ocenę” zostawia w dialogu 0 elementów `mark`, z tym samym tekstem treści;
- wybór trwa po zamknięciu i otwarciu innego posta;
- post 1 (treść `null`, cytat tylko z tytułu) ma `mark` tylko w nagłówku dialogu;
- post 4 (odsiew, ocena bez celów i tez) nie ma pola wyboru ani `mark`.

**Contract**: nowe `test(...)` w istniejącym pliku; bez nowych trybów atrapy.

#### 6. Wzorce zrzutów

**File**: `szczur-radar-web/visual/__screenshots__/**` (przez `npm run visual:update`)

**Intent**: `view-post` (4 projekty) i zrzuty kitchen sinku sekcji „Panel boczny” zmieniają się o `mark` i pole wyboru. Opis PR wymienia te grupy i powód.

**Contract**: żadnego nowego celu w `visual/targets.ts`, chyba że implementujący doda stan z odznaczonym polem. Wtedy wpis w `STATES` i jego wzorzec.

### Success Criteria:

#### Automated Verification:

- Vitest i typy: `cd szczur-radar-web && npm test && npm run build`
- Kontrakt stylu: `npx vitest run src/styleContract.test.ts` (PostInspector i KitchenSinkView na `CLEANED` bez literałów)
- E2E: `cd szczur-radar-web && npm run e2e` (nowe testy podświetlenia i dotychczasowe zielone)
- Zrzuty i dostępność: `npm run visual:docker` zielone po `npm run visual:update`; axe bez naruszeń w `view-post` i kitchen sinku
- Brak `v-html` na treści użytkownika: `grep -rn "v-html" szczur-radar-web/src` daje tylko `IconSprite.vue`
- Kopie projektu w aplikacji zgodne: `node tools/design-check/design-check.mjs app`

**Implementation Note**: Po zielonej weryfikacji automatycznej przejdź do fazy 3. Faza nie ma kryteriów ręcznych: zrzuty całego panelu ocenia właściciel raz, w galerii fazy 3.

---

## Faza 3: Poprzedni i następny post

### Overview

`FeedView` przekazuje panelowi pozycję posta w liście i obsługuje kroki, także przez granicę strony. Pasek panelu dostaje licznik, dwa przyciski i komunikat dla czytnika. Na koniec E2E, zrzuty, dokumentacja i galeria do oceny właściciela.

### Changes Required:

#### 1. Pozycja i kroki w liście

**File**: `szczur-radar-web/src/views/FeedView.vue`

**Intent**:

- **Pozycja:** `FeedView` liczy pozycję otwartego posta na stronie na ekranie:
  - numer w całej liście to `shown.page * FEED_PAGE_SIZE + index + 1`, a liczba wszystkich to `shown.result.total`;
  - `hasPrevious` jest prawdą, gdy post nie jest pierwszy na stronie albo strona nie jest pierwsza;
  - `hasNext` jest prawdą, gdy post nie jest ostatni na stronie albo jest strona dalej.
  - Przekazuje ją przez `RouterView` obok `items`, a `null`, gdy posta nie ma na stronie na ekranie.
- **Krok w obrębie strony:** `router.replace` na sąsiedni post z tym samym zapytaniem.
- **Krok przez granicę strony:** dwa kroki opisane w „Critical Implementation Details”, przez istniejący watcher i `load` w trybie `page`, bez nowego żądania poza wczytaniem strony.
- **Stan w trakcie:** panel dostaje, który przycisk jest zajęty, oraz błąd wczytania strony.
- **W trakcie kroku** kolejne `step` są ignorowane, a krok w obrębie strony liczy sąsiada z `shown.page` (punkty 4–5 w „Critical Implementation Details”).
- **Po błędzie** (punkt 6 w „Critical Implementation Details”):
  - lista pod panelem zostaje (bez `failed`), adres wraca na stronę i post sprzed kroku (`replace`) i nic nie jest wczytywane ponownie;
  - panel pokazuje komunikat i zostaje na bieżącym poście, a fokus wraca na naciśnięty przycisk, żeby można było ponowić krok.
- **Testy wyścigów** w `src/views/FeedView.test.ts`:
  - drugi `step` w trakcie kroku przez granicę nie zmienia adresu;
  - zamknięcie panelu w trakcie kroku unieważnia zamiar;
  - błąd kroku zostawia listę i `shown.page`, wysyła jedno żądanie i przywraca adres.

**Contract**: props trasy `post` rozszerzone o `position: { number: number; total: number; hasPrevious: boolean; hasNext: boolean } | null`, `stepping: 'previous' | 'next' | null` i `stepError: 'previous' | 'next' | null`. Zdarzenie `step: [direction: 'previous' | 'next']` z panelu.

`PostPanel` przyjmuje i przekazuje te props z wartościami domyślnymi (`null`), żeby trasa bez rodzica działała jak dziś.

#### 2. Panel: fokus, komunikat, przekazanie do paska

**File**: `szczur-radar-web/src/views/PostPanel.vue`

**Intent**:

- przekazuje pozycję, stan kroku i błąd do paska, a zdarzenia paska do `FeedView` (`step`);
- przy zmianie id z kroku nie przenosi fokusu na tytuł, tylko oddaje go naciśniętemu przyciskowi (albo tytułowi, gdy przycisk jest teraz wyłączony);
- inne otwarcia zachowują dzisiejsze zachowanie;
- po kroku wypełnia region `aria-live` tekstem „Post N z M: tytuł”.

Dzisiejsza zasada „lista, która przyjdzie później, nie zmienia źródła posta” (`:3-6`) zostaje. Pozycja jest jednak reaktywna, więc po dojściu listy licznik i przyciski się pojawiają.

**Contract**: nowe props jak w punkcie 1 i emit `step`. Region `role="status"` jest stale w dokumencie, pusty do pierwszego kroku.

#### 3. Pasek panelu

**File**: `szczur-radar-web/src/components/PostPanelBar.vue`

**Intent**:

- według prototypu (`post.html:229-234`): metadane, a dalej grupa z licznikiem „N z M” i przyciskami `AppButton` icon-only „Poprzedni post” (`i-chevron-left`), „Następny post” (`i-chevron-right`) i „Zamknij post”;
- przyciski są wyłączone bez pozycji, na końcu listy i w trakcie kroku; zajęty (`busy`) jest ten, którego krok wczytuje stronę;
- komunikat błędu kroku to `StatusMessage` w tonie błędu („Nie udało się wczytać następnej strony listy.” albo „…poprzedniej…”);
- poniżej 900 px układ mieści się w szerokości ekranu (375 i 320 px);
- bez pozycji nie ma licznika, a przyciski są wyłączone.

**Contract**: props `post`, `position`, `stepping`, `stepError`; emity `close`, `previous`, `next`. Ekspozycja elementów przycisków dla fokusu, np. `defineExpose({ focusStep(direction) })`. Plik zostaje na `CLEANED`.

#### 4. Kitchen sink

**File**: `szczur-radar-web/src/views/KitchenSinkView.vue`

**Intent**: Sekcja „Panel boczny” pokazuje pasek w wariantach: środek listy, pierwszy post (wyłączony „Poprzedni”), ostatni (wyłączony „Następny”), bez pozycji, w trakcie kroku i z błędem kroku.

**Contract**: warianty w danych sekcji; wzorce sekcji zmieniają się przez `npm run visual:update`.

#### 5. Testy E2E przejść

**File**: `szczur-radar-web/e2e/post.spec.ts`

**Intent**: Testy nazwane po ryzyku:

- **Krok w obrębie strony:** „Następny post” na poście 0 pokazuje post 1 (nazwa dialogu, adres `/posts/…01` z tym samym zapytaniem, wiersz z `aria-current`, licznik „2 z 120”), a fokus zostaje na przycisku.
- **Kolejne kroki:** drugi Enter przechodzi dalej.
- **Komunikat:** region statusu mówi „Post 2 z 120: …”.
- **Pierwszy post listy:** „Poprzedni post” jest wyłączony.
- **Granica strony:** post 49 → „Następny post” → post 50, adres z `page=1`, a lista pod panelem pokazuje stronę 2. Z filtrem `direction=bullish` krok przechodzi przez granicę strony filtra.
- **Koniec listy:** po kroku na ostatni post 119 przycisk jest wyłączony, a fokus jest na tytule.
- **`loading-next`:** przycisk jest zajęty, panel zostaje na poście 49.
- **`loading-next`:** w trakcie kroku „Poprzedni post” też jest wyłączony.
- **`error-next`:** komunikat błędu, panel na poście 49, adres bez `page=1`, lista pod panelem bez komunikatu błędu, a fokus na „Następny post”.
- **„Zamknij post” po krokach:** wraca do listy z tym samym filtrem i stroną, z fokusem na wierszu ostatnio oglądanego posta.
- **Poniżej 900 px:** „wstecz” przeglądarki po krokach zamyka panel. Po kroku przez granicę strony lista wraca na stronę, z której otwarto panel, bez `page=1` w adresie.
- **Link spoza strony** (post 70 bez `page`): bez licznika, oba przyciski wyłączone.
- **Test Tab** (`:103`) poprawiony na nową pierwszą kontrolkę paska.

**Contract**: bez nowych trybów atrapy (`data`, `loading-next`, `error-next`).

#### 6. Wzorce zrzutów i dokumentacja

**File**: `szczur-radar-web/visual/__screenshots__/**`, `REPOSITORY_GUIDELINES.md`

**Intent**:

- **Zrzuty:** `view-post` (4 projekty) i „Panel boczny” zmieniają się o pasek.
- **Dokumentacja:** opis komponentów w `REPOSITORY_GUIDELINES.md` (sekcja UI):
  - `PostInspector`: podświetlenie i pole wyboru;
  - `PostPanelBar`: licznik i przejścia;
  - `quoteRanges`: reguła D6 w SPA, z przypomnieniem, że zmiana reguły §10 zmienia ją razem z `rules.json`.

**Contract**: opis PR wymienia zmienione grupy wzorców i powód.

#### 7. Galeria do oceny właściciela

**File**: zrzuty w scratchpadzie; galeria jako prywatny artifact (`memory: ui-decisions-by-pictures`)

**Intent**: Agent robi zrzuty panelu w PR env albo lokalnie na atrapie (`playwright-cli`) i układa je obok prototypu `post`:

- z podświetleniem i bez;
- cytat z tytułu;
- pierwszy i ostatni post;
- krok w trakcie i błąd;
- jasny i ciemny motyw, przy 1280 i 375 px.

Właściciel ocenia obrazy. Stany spoza wzorców F-06 (ładowanie, błąd, wyłączone, bez pozycji) są tam pokazane albo opisane jako N/A z powodem.

**Contract**: link do galerii w opisie PR i w komentarzu w issue #185.

### Success Criteria:

#### Automated Verification:

- Vitest i typy: `cd szczur-radar-web && npm test && npm run build`
- E2E: `cd szczur-radar-web && npm run e2e` (nowe testy przejść, poprawiony test Tab i wszystkie dotychczasowe)
- Zrzuty i dostępność: `npm run visual:docker` zielone po `npm run visual:update`; axe bez naruszeń
- Kopie projektu w aplikacji zgodne: `node tools/design-check/design-check.mjs app`
- CI PR zielone (`gh pr checks <PR> --watch`), w tym `web-e2e` z krokiem wizualnym i kontener weba
- Galeria zrzutów opublikowana, a jej link jest w opisie PR i w komentarzu w issue #185 (`gh issue view 185 --comments | grep -c <link>` ≥ 1)

#### Manual Verification:

- Właściciel akceptuje wygląd panelu na zrzutach z galerii obok prototypu `post` (podświetlenie, pole wyboru, pasek z licznikiem i przyciskami, oba motywy, 375 px)

**Implementation Note**: Po zielonej weryfikacji automatycznej zatrzymaj się na ocenę zrzutów przez właściciela. Merge do `main` robi tylko człowiek.

---

## Testing Strategy

### Unit Tests:

- **`quoteRanges`** — 30 przypadków z `research.md`:
  - normalizacja: NBSP, `\n\n`, łamanie linii, ciągi mieszane, początek pola, U+200B, wielkość liter, markdown, pusty cytat, pole `null`, inny dokument;
  - wystąpienia: tytuł, powtórzenia, anchor w tezie, identyczne, częściowe i stykające się zakresy, anchor w anchorze, nakładające się wystąpienia;
  - UTF-16 i emoji, cel bez tez, odsiew;
  - suma odcinków równa polu, zgodność zbioru.
- **Zgodność z danymi:** każdy cytat z `post.json`, `posts-page.json` i atrapy jest znaleziony.
- **`FeedView`** (`src/views/FeedView.test.ts`): wyścigi kroku przez granicę strony (drugi krok, zamknięcie w trakcie, błąd), opisane w fazie 3, punkt 1.
- **Komponenty** (`@vue/test-utils`, jeśli implementujący uzna je za tańsze od E2E dla danego przypadku):
  - `PostPanelBar`: wyłączone przyciski, `busy`, licznik, emity;
  - `PostInspector`: brak pola przy `any === false`.

### Integration Tests:

- **E2E** `e2e/post.spec.ts`:
  - podświetlenie, w tym cytat z tytułu i odznaczenie pola;
  - przejścia: w obrębie strony, przez granicę, z filtrem, na końcach listy, `loading-next`, `error-next`;
  - zamknięcie, „wstecz” poniżej 900 px, link spoza strony, Tab.
- **Zrzuty F-06:** `view-post` i kitchen sink, w obu motywach, przy 375 i 1280 px, z axe.

### Manual Testing Steps:

1. Właściciel otwiera galerię i porównuje panel z prototypem `post`.

## Performance Considerations

- `highlights` działa liniowo względem długości pola na cytat. Posty mają do kilku tysięcy znaków i kilkanaście cytatów, więc liczenie w `computed` na otwarcie posta wystarczy.
- Przejście w obrębie strony nie wysyła żądania, a przez granicę wysyła jedno, takie samo jak pager.

## Migration Notes

Nie dotyczy: bez zmian API, bazy i kontraktu. Web i API wdrażają się niezależnie, a stare API daje te same dane.

## References

- Badanie: `context/changes/reader-quote-highlighting/research.md` (algorytm i tabela testów: sekcja 5; pomiar: `evidence/`)
- Projekt: `context/foundation/ui-design.md:31,458,466,523,577,765`; prototyp `context/foundation/ui-design/prototypes/screens/post.html:226-245`; styl `prototypes/prototype.css:1148-1168`
- Roadmapa: `context/foundation/roadmap.md`, S-53; issue #185
- Wzorce w kodzie:
  - `szczur-radar-web/src/views/PostPanel.vue:65-138` (otwarcie, fokus, zamknięcie);
  - `src/views/FeedView.vue:72,245-271,334,351` (wiersze dla panelu, watcher strony, link wiersza);
  - `src/components/PostPanelBar.vue`, `src/components/AppButton.vue:21-42`;
  - `src/notificationsStore.ts` (stan modułu na czas aplikacji);
  - `src/contract/mockApi.ts:48` (`installMock` w Vitest).
- Poprzednia zmiana: `context/archive/2026-11-24-stream-and-inspector/plan.md` (panel, historia, testy panelu)

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: Moduł zakresów cytatów

#### Automated

- [x] 1.1 Testy modułu i zbioru przechodzą — 8a34545
- [x] 1.2 Cały Vitest i typy — 8a34545
- [x] 1.3 Każdy cytat z post.json, posts-page.json i 120 postów atrapy jest znaleziony — 8a34545
- [x] 1.4 WHITE_SPACE ma jedną definicję w src — 8a34545

### Phase 2: Podświetlenie w panelu

#### Automated

- [x] 2.1 Vitest i typy — dfca89d
- [x] 2.2 Kontrakt stylu — dfca89d
- [x] 2.3 E2E — dfca89d
- [x] 2.4 Zrzuty i dostępność — dfca89d
- [x] 2.5 Brak v-html na treści użytkownika — dfca89d
- [x] 2.6 Kopie projektu w aplikacji zgodne — dfca89d

### Phase 3: Poprzedni i następny post

#### Automated

- [x] 3.1 Vitest i typy — a05dc81
- [x] 3.2 E2E — a05dc81
- [x] 3.3 Zrzuty i dostępność — a05dc81
- [x] 3.4 Kopie projektu w aplikacji zgodne — a05dc81
- [x] 3.5 CI PR zielone — a05dc81
- [x] 3.6 Galeria zrzutów opublikowana, link w opisie PR i w issue #185 — a05dc81

#### Manual

- [x] 3.7 Właściciel akceptuje wygląd panelu na zrzutach z galerii obok prototypu post — 7716e23
