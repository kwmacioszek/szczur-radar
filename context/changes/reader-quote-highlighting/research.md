---
date: 2026-12-02T22:07:05Z
researcher: Claude (Opus 5.5) z podagentami (Haiku 5.5 — lokalizowanie SPA i projektu; Sonnet 5.5 — analiza API, pomiar)
git_commit: 7688e20d09500007c6580dd9e22a90ecd9652a8c
branch: feature/reader-quote-highlighting
repository: szczur-radar
topic: "S-53: zamiana cytatu i anchora oceny (pole + tekst) na zakresy znaków w tytule i treści posta do podświetlenia w panelu"
tags: [research, s-53, reader-quote-highlighting, contract-v2, whitespace, PostInspector, PostAssessment]
status: complete
last_updated: 2026-12-02
last_updated_by: Claude (Opus 5.5)
---

# Research: podświetlenie cytatów oceny w panelu posta (S-53)

**Date**: 2026-12-02T22:07:05Z
**Researcher**: Claude (Opus 5.5) z podagentami (Haiku 5.5, Sonnet 5.5)
**Git Commit**: 7688e20d09500007c6580dd9e22a90ecd9652a8c
**Branch**: feature/reader-quote-highlighting
**Repository**: szczur-radar

## Research Question

S-53 M-5 (issue #185). Jak wiarygodnie zamienić cytat i anchor z oceny (pole + tekst, bez pozycji) na zakresy znaków w zapisanym tytule i treści posta, żeby je podświetlić w panelu posta? Zbadaj:

1. jak API i model normalizują białe znaki (`contract-v2.md` §10, `text/Whitespace`, `rules.json`) i jak walidator D1–D15 sprawdza, że cytat występuje w polu — czy tę samą regułę da się odtworzyć w SPA z mapą pozycji po normalizacji z powrotem na oryginał;
2. powtórzenia cytatu w treści, nachodzące na siebie anchor i cytat, cytat z tytułu, cel bez twierdzeń;
3. jak treść jest dziś renderowana w panelu z S-51 (bezpieczeństwo: bez `v-html` na treści użytkownika);
4. na fixtures i nagraniach — jaki odsetek cytatów i anchorów znajduje się dokładnie, po normalizacji, a jaki wcale.

Wynik: rekomendacja algorytmu z przypadkami brzegowymi jako tabela testowa.

## Summary

- **Reguła da się odtworzyć w SPA 1:1, bez nowych danych z API.**
  - Walidator D6 to dokładnie `Whitespace.normalize(pole).contains(Whitespace.normalize(cytat))` (`szczur-radar-api/src/main/java/pl/szczurradar/api/agents/assessor/validation/rules/QuoteIsFragmentRule.java:28-29`). Porównanie uwzględnia wielkość liter i nie zwraca pozycji.
  - Normalizacja to jedno przejście bez mapy pozycji (`szczur-radar-api/src/main/java/pl/szczurradar/api/text/Whitespace.java:36-53`).
  - Zbiór białych znaków jest już w SPA jako `WHITE_SPACE` (`szczur-radar-web/src/feedFilter.ts:24`). `rules.test.ts:62-73` trzyma go równego `rules.json`, a `SpaRulesTest.java:130-136` trzyma `rules.json` równego serwerowi.
  - Wszystkie elementy zbioru leżą w BMP, więc normalizacja po jednostkach UTF-16 w JS daje ten sam wynik co normalizacja po code pointach w Javie.
- **Tekst w panelu to dokładnie tekst, który widział model** — z jednym wyjątkiem: usuniętym U+0000.
  - Mappery przekazują tekst bez zmian (`WykopMapper.java:83-86`, `RedditMapper.java:77-80`). `posts.title`/`body` zapisuje się raz i nie zmienia (`Post.java:152-153`, `PostStore.java:98-119`).
  - API pokazuje tylko ostatnią poprawną ocenę (`PostController.java:94,105` → `findLatestOk`). Taka ocena przeszła D5–D7, więc każdy jej cytat ma co najmniej jedno wystąpienie w polu po normalizacji.
- **Pomiar na fixtures** (skrypt i wynik w `evidence/`): 1368 cytatów (691 anchorów, 677 cytatów tez).
  - 1360 (99,4%) występuje dosłownie w polu.
  - 6 (0,4%) dopiero po normalizacji. W 5 przypadkach model napisał spację tam, gdzie post ma twardą spację; w 1 cytat ma spację na końcu.
  - 2 (0,1%) nie występują wcale. Oba pochodzą z odpowiedzi `reddit-1xgnw3d`, którą walidator odrzuca jako `fabricated_evidence` (`fixtures/llm/scenario-days/README.md:67`), więc produkcja by ich nie pokazała.
  - Prototyp mapy pozycji odtworzył poprawny zakres oryginału dla wszystkich 1366 znalezionych cytatów, bez błędów (`evidence/out.txt:162`).
- **Powtórzenia dotyczą anchorów, nie cytatów tez.**
  - 75 z 690 znalezionych anchorów (10,9%) występuje w polu więcej niż raz. Wśród cytatów tez takich powtórzeń jest 0 z 677.
  - 62 z tych 75 anchorów ma tezy. W 43 przypadkach pierwsze wystąpienie leży w cytacie jednej z tych tez. W pozostałych 19 leży tam inne wystąpienie (`evidence/out.txt:187`).
  - Reguła „wystąpienie wewnątrz cytatu własnej tezy, inaczej pierwsze” wskazuje więc w tej próbce miejsce zgodne z tezą dla 62 z 62 anchorów z tezami. Pozostałe 13 anchorów bez tez dostaje pierwsze wystąpienie.
- **Nakładanie się jest częste i zwykle polega na zagnieżdżeniu.** Przy pierwszych wystąpieniach jest 543 nakładających się par:
  - 530 to anchor wewnątrz cytatu tezy;
  - 5 to anchor identyczny z cytatem;
  - 5 to cytat wewnątrz cytatu;
  - 2 to częściowe nakładanie cytatów;
  - 1 to anchor w anchorze.

  Projekt ma jeden wygląd `mark` dla obu rodzajów (`context/foundation/ui-design.md:458`), więc wystarczy suma zakresów: rozłączne odcinki i jeden poziom `mark`, bez zagnieżdżeń.
- **Renderowanie jest dziś bezpieczne i takie powinno zostać.**
  - Tytuł to `{{ title }}` w `h2` (`PostInspector.vue:88`), a treść to `{{ post.body }}` w `p` z `white-space: pre-wrap` (`PostInspector.vue:101,187-196`).
  - Jedyne `v-html` w `src` to sprite ikon (`IconSprite.vue:8`).
  - Podświetlenie powinno renderować listę odcinków przez `v-for` z interpolacją tekstu i elementem `mark`, bez `v-html`.

**Rekomendacja:** czysty moduł TS w SPA (np. `src/quoteRanges.ts`), który:

1. normalizuje pole z mapą indeksów UTF-16;
2. szuka cytatu tak jak D6, z uwzględnieniem wielkości liter;
3. dla cytatu tezy bierze pierwsze wystąpienie, a dla anchora — pierwsze wystąpienie wewnątrz cytatów jego tez, inaczej pierwsze;
4. łączy zakresy pola w sumę i zwraca odcinki `{text, marked}`;
5. cytat nieznaleziony pomija bez błędu.

Szczegóły i tabela testów: sekcja 5.

## Detailed Findings

### 1. Normalizacja białych znaków i reguła D5–D7

- **Kontrakt §10** (`context/foundation/llm-assessment/contract-v2.md:289-309`):
  - każdy znak ze zbioru zamienia się na spację, ciągi spacji na jedną spację, a końce są obcinane;
  - nic poza tym się nie zmienia: wielkość liter, markdown, cudzysłowy i NFC zostają, U+200B nie jest białym znakiem;
  - cytat po normalizacji ma ≥1 znak i jest ciągłym podciągiem pola po normalizacji.
- **Java:**
  - `Whitespace.isWhitespace` (`text/Whitespace.java:17-30`) to dokładnie zbiór §10;
  - `normalize` (`:36-53`) idzie po code pointach z flagą `pendingSpace`, więc białe znaki na początku i na końcu znikają, a w środku ciąg daje jedną spację;
  - nie powstaje żadna mapa pozycji.
- **Walidator:** kolejność reguł cytatu to D5 → D7 → D6 (`validation/ContractV2Rules.java:22-39`).
  - `QuotedText.all` bierze najpierw anchory celów, potem cytaty tez (`validation/rules/QuotedText.java:18-27`). Obie grupy są więc sprawdzane tą samą regułą.
  - D5: dokument istnieje, a pole nie jest `null` (`QuoteReferenceRule.java:20-26`).
  - D7: cytat po normalizacji nie jest pusty (`QuoteNotEmptyRule.java:24-30`).
  - D6: `String.contains` na znormalizowanych napisach (`QuoteIsFragmentRule.java:24-32`).
  - Pozycja i liczba wystąpień nie są nigdzie zapisywane.
- **Tylko poprawny wynik trafia do widoku:**
  - `Assessor.evaluate` zwraca `AssessmentResult.ok` wyłącznie przy `validation.valid()` (`agents/assessor/Assessor.java:96-105`);
  - wynik odsiewu to `ok` z pustymi celami i tezami (`Prefilter.java:41-44`);
  - `GET /api/posts` i `GET /api/posts/{id}` biorą `findLatestOk` (`posts/api/PostController.java:94,105`);
  - wniosek: dla oceny w panelu każdy cytat spełnia D5–D7 wobec wejścia modelu.
- **SPA:**
  - `WHITE_SPACE` (`szczur-radar-web/src/feedFilter.ts:22-25`) to klasa znaków regex równa zbiorowi §10;
  - dziś służy tylko do obcinania końców filtra tekstu (`feedFilter.ts:25-38`);
  - zgodność pilnują `rules.test.ts:62-73` (skan 0..0xFFFF, z asercją, że każdy element ≤ 0xFFFF) i `SpaRulesTest.java:130-136`;
  - w SPA nie ma funkcji zwijającej wnętrze ani kodu, który szuka pozycji cytatu (grep `indexOf`/`highlight`/`mark` w `szczur-radar-web/src` — jedyne trafienie `indexOf` w `FeedView.vue:228` nie dotyczy cytatów).
- **UTF-16 a code pointy.** Java normalizuje po code pointach, JS po jednostkach UTF-16. Połówki par zastępczych nie należą do zbioru, a cały zbiór leży w BMP, więc oba sposoby dają ten sam napis. `indexOf` w JS na poprawnych napisach nie zaczyna dopasowania w środku pary. Zakresy trzeba jednak liczyć w jednostkach UTF-16, bo w polach z emoji przesunięcia się różnią:
  - 26 z 33 cytatów w polach z emoji ma inny start lub długość niż w code pointach;
  - przykład: anchor `ACN` w `gielda-2026-10-01-016` to UTF-16 121–124, a code pointy 119–122 (`evidence/out.txt:164-207`);
  - żaden cytat nie zaczyna się ani nie kończy w środku pary.

### 2. Czy zapisany tekst to wejście modelu

- **Mapper:**
  - `textOrNull` usuwa U+0000 i daje `null`, gdy po normalizacji nic nie zostaje; inaczej zwraca tekst bez zmian (`sources/wykop/WykopMapper.java:83-86`, `sources/reddit/RedditMapper.java:77-80`);
  - nie ma tu obcinania, dekodowania encji, usuwania markdownu ani skracania.
- **Ten sam tekst trafia do bazy i do modelu:**
  - `SourcePost` powstaje z tego samego `input.item()` (`WykopPosts.java:49-53`, `RedditPosts.java:49-53`), a konstruktor `Post` stosuje tylko `Nul.removed` (`posts/Post.java:152-153`);
  - wejście modelu jest odbudowywane z surowego payloadu tym samym mapperem (`pipeline/assess/AssessmentInputs.java:32-38`), a do modelu idzie jako JSON (`AssessmentPrompt.java:58-60`).
- **Tekst nie zmienia się po zapisie:**
  - `PostStore.store` pomija klucze już zapisane (`pipeline/step/PostStore.java:98-119`);
  - `UPDATE posts` w `PostTransitions` dotyka tylko etapu, prób i błędów (`pipeline/state/PostTransitions.java:44,74,97,152,195`);
  - przywrócenie martwego posta ocenia ten sam tekst (`:185-200`).
- **Luki teoretyczne:**
  - zmiana mappera między zapisem a ponowną oceną dałaby inne wejście niż kolumny — dziś oba idą tym samym kodem;
  - ręczny SQL nie był sprawdzany;
  - jedyna różnica wobec źródła to usunięty U+0000; cytat z U+0000 i tak nie przeszedłby D6.
- **Odpowiedź API.** `GET /api/posts/{id}` → `PostItem` (`title`, `body` jak w bazie, `assessment.output` jako zapisane wyjście modelu, `PostController.java:146-169`). Typy SPA: `Quote = {document, field, quote}` (`szczur-radar-web/src/api/posts.ts:44-53`), `PostItem` (`:96-115`). Brak offsetów.

### 3. Renderowanie panelu dziś (S-51)

- **Tytuł:**
  - `<h2 :id="titleId" class="reading-title" tabindex="-1">{{ title }}</h2>` (`szczur-radar-web/src/components/PostInspector.vue:88`);
  - `title = postTitle(post)` (`:31`), więc post bez tytułu ma tytuł syntetyczny „{Typ} użytkownika {autor}”;
  - cytat z `field = title` wymaga niepustego `post.title` (D5), więc tytuł syntetyczny nigdy nie jest celem podświetlenia;
  - `h2` nazywa dialog (`aria-labelledby`); `mark` w środku nie zmienia nazwy, bo nazwa to tekst.
- **Treść:** `<p v-if="post.body" class="body">{{ post.body }}</p>` (`:101`) z `white-space: pre-wrap; overflow-wrap: anywhere` (`:187-196`). Nie ma podziału na akapity ani markdownu. `mark` obejmujący łamanie linii działa w `pre-wrap` bez zmian.
- **Ocena:**
  - anchor to nagłówek celu `{{ group.target.anchor.quote }}` (`PostAssessment.vue:60`);
  - cytat tezy to `<blockquote class="evidence">` (`:69`);
  - tezy są przypisane do celu przez `claim.target_ids.includes(target.id)` (`:27-34`); znacznik „podstawa stanowiska” pochodzi ze `stance.claim_ids` (`:46`).
- **Bezpieczeństwo:**
  - jedyne `v-html` w `szczur-radar-web/src` to `IconSprite.vue:8` (stały sprite z repozytorium); `innerHTML` występuje tylko w testach, w sprzątaniu;
  - użyty grep: `v-html|innerHTML|dangerouslySetInnerHTML|marked|markdown` w `szczur-radar-web/src`;
  - podświetlenie przez odcinki renderowane interpolacją zachowuje tę własność.
- **Projekt** (`context/foundation/ui-design.md`):
  - `:458` — „Cytat w treści”: element `mark`, tło `--highlight`, kreska `--warning`. Podświetlone jest każde miejsce, na które wskazuje ocena: cytat tezy i miejsce celu, także celu bez twierdzeń; cytat z tytułu podświetla tytuł. Pole wyboru „Podświetl fragmenty, na których oparto ocenę” wyłącza podświetlenie, „tekst się wtedy nie przesuwa”.
  - `:577` — kontrakt E2E `post`: po odznaczeniu pola w treści nie ma elementów `mark`; przyciski „Poprzedni post” i „Następny post”.
  - Prototyp `context/foundation/ui-design/prototypes/screens/post.html:238-246` ma `mark` w `h2` i w treści oraz natywny `<input type="checkbox">`.
- **Token** `--highlight`: `szczur-radar-web/src/style.css:51` (jasny), `:158` (ciemny).
- **Testy:**
  - E2E `e2e/post.spec.ts` nie ma jeszcze przypadków `mark`, „Podświetl”, „Poprzedni” ani „Następny”;
  - kitchen sink `KitchenSinkView.vue:504,638-648,1153-1156` — próbki cytatów mają tylko `field: 'body'`, bez cytatu z tytułu.

### 4. Pomiar na fixtures i nagraniach

- **Skrypt:** `context/changes/reader-quote-highlighting/evidence/quotes.py`, uruchamiany `python3 -I quotes.py` z tego katalogu. Wyciąga dane atrapy przez `extract_mock.js` z `szczur-radar-web/dev/mock-api.js`. Wynik: `evidence/out.txt`. Ponowne uruchomienie dało plik identyczny.
- **Wejścia:**
  - `fixtures/llm/recordings/{deepseek-flash,gemini-flash-lite,luna,luna-low}/*.json` (prompt v2.5) z tekstem z `fixtures/assessor/gold/posts.json`;
  - `fixtures/llm/scenario-days/*.json` z tekstem odbudowanym regułą mapperów z `fixtures/wykop/search-{entries,links}-page.json` i `fixtures/reddit/search-posts-*.json`;
  - `szczur-radar-web/src/contract/{post,posts-page}.json` i atrapa feedu w `dev/mock-api.js`.
- **Zakres:**
  - pominięte: 7 nieudanych nagrań w `recordings/` (5 deepseek-flash, 2 luna-low);
  - policzone: 515 ocen `ok`, w tym 2 odpowiedzi scenariuszy, które walidator odrzuca (`reddit-1xgrbst` — `schema_violation`, `reddit-1xgnw3d` — `fabricated_evidence`; `PrEnvScenariosIT.java:138`, `scenario-days/README.md:73`).

| Zbiór | Anchory | dosłownie | tylko po normalizacji | brak | Cytaty tez | dosłownie | tylko po normalizacji | brak |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| nagrania deepseek-flash (115 ok) | 126 | 126 | 0 | 0 | 137 | 134 | 3 | 0 |
| nagrania gemini-flash-lite (120) | 149 | 149 | 0 | 0 | 122 | 120 | 2 | 0 |
| nagrania luna (120) | 161 | 161 | 0 | 0 | 170 | 170 | 0 | 0 |
| nagrania luna-low (118 ok) | 142 | 142 | 0 | 0 | 142 | 142 | 0 | 0 |
| scenariusze Reddit (20, w tym 2 odrzucone) | 76 | 75 | 0 | 1 | 66 | 64 | 1 | 1 |
| scenariusze Wykop, wpisy (9) | 10 | 10 | 0 | 0 | 12 | 12 | 0 | 0 |
| scenariusze Wykop, znaleziska (4) | 10 | 10 | 0 | 0 | 9 | 9 | 0 | 0 |
| kontrakt SPA (4) | 6 | 6 | 0 | 0 | 6 | 6 | 0 | 0 |
| atrapa feedu (5) | 11 | 11 | 0 | 0 | 13 | 13 | 0 | 0 |
| **razem** | **691** | **690 (99,9%)** | **0** | **1 (0,1%)** | **677** | **670 (99,0%)** | **6 (0,9%)** | **1 (0,1%)** |

(`evidence/out.txt:6-28`)

- **Tylko po normalizacji (6):**
  - w 5 cytatach tez model napisał U+0020 tam, gdzie post ma U+00A0, np. `deepseek-flash/gielda-2026-10-02-009` „czas dokupić, gorzej już nie będzie prawda?” i `gemini-flash-lite/gielda-2026-10-02-033`;
  - 1 cytat tezy kończy się spacją, a w poście po tym miejscu stoi `\n\n` (`scenario-days/reddit-1xgn59l`, c3);
  - w tej próbce nie było cytatu, w którym spacja zastępuje łamanie linii w środku, ani podwójnych spacji — tabela testów pokrywa to syntetycznie.
- **Brak (2), oba w odrzuconym `reddit-1xgnw3d`:**
  - anchor „SPY”: post ma tylko `spy` w adresie URL, więc różni się wielkość liter;
  - cytat „Technical analysis (TA) uses historical price movements”: post ma `**Technical analysis (TA)** uses…`, a model usunął markdown.

  Wśród odpowiedzi, które walidator przyjmuje, nieznalezionych cytatów jest 0.
- **Pola:**
  - wszystkie 1368 cytatów ma `document = item`;
  - anchory: 49 w tytule, 642 w treści; cytaty tez: 19 w tytule, 658 w treści;
  - cytat z tytułu to więc realny przypadek (głównie Reddit i znaleziska Wykopu), a nie przypadek brzegowy.
- **Cele bez tez:**
  - 78 z 691 celów nie ma żadnej tezy w `target_ids` (691 − 613, `evidence/out.txt:41`). To ta sama definicja co grupowanie w `PostAssessment.vue:27-34`;
  - 311 z 691 celów ma puste `stance.claim_ids`; to szersza definicja, którą zawiera pierwsza.
- **Powtórzenia:**
  - cytaty tez: 0 z 677;
  - anchory: 75 z 690 znalezionych, np. „USD” 6 razy w `luna/gielda-2026-10-02-056`, „banks” 4 razy w `reddit-1xgriwj`, „micrus” na pozycjach 20 i 215, z cytatami tez 39–139 i 162–222 (`evidence/out.txt:187-207`);
  - z tych 75 anchorów: 13 bez tez; 43 z pierwszym wystąpieniem w cytacie własnej tezy; 19 z pierwszym wystąpieniem poza nim, ale z innym wystąpieniem w środku.
- **Anchor a cytat jego tezy:**
  - dla 544 z 613 anchorów z tezami tekst anchora występuje w cytacie którejś z jego tez;
  - wśród anchorów występujących raz i mających tezy pojedyncze wystąpienie leży w cytacie własnej tezy dla 481, a poza nim dla 70.

  Anchor nie musi więc leżeć w cytacie — to preferencja przy wyborze, nie warunek.
- **Nakładanie** (pierwsze wystąpienia, jedno pole, jedna ocena): 543 pary:
  - 530 anchor wewnątrz cytatu tezy;
  - 5 anchor identyczny z cytatem (np. „Pompujemy”, „Nic nie rośnie”);
  - 5 cytat wewnątrz cytatu;
  - 2 częściowe nakładanie cytatów (np. `deepseek-flash/gielda-2026-10-01-039`, `luna-low/gielda-2026-10-01-027`);
  - 1 anchor w anchorze („PL” w „PLTR”, w odrzuconym `reddit-1xgrbst`);
  - 0 identycznych par anchorów.
- **Wyszukiwanie bez rozróżniania wielkości liter jako zapasowe:**
  - ratuje 1 z 2 nieznalezionych cytatów („SPY”, i to wewnątrz URL-a);
  - dodaje wystąpienia 25 anchorom (np. „W” z 1 do 8);
  - zmienia pierwsze wystąpienie 5 cytatom;
  - odrzucone: szukanie ma uwzględniać wielkość liter, tak jak D6.
- **Prototyp mapy pozycji:** 1366 z 1366 znalezionych cytatów. Wycinek oryginału po normalizacji jest równy znormalizowanemu cytatowi i nie ma białych znaków na końcach (`evidence/out.txt:162`). Prototyp liczy w code pointach; wersja w JS musi liczyć w UTF-16 (sekcja 1).

### 5. Rekomendowany algorytm i tabela testów

**Moduł:** czysta funkcja TS w SPA, np. `src/quoteRanges.ts`, testowana Vitestem bez DOM. `WHITE_SPACE` przenieść z `feedFilter.ts` do wspólnego modułu (np. `src/whitespace.ts`). `rules.test.ts` dalej pilnuje zbioru, a `feedFilter` importuje go stamtąd.

```
normalizeWithMap(text) -> { norm, map }
  // jedno przejście po jednostkach UTF-16 jak Whitespace.normalize:
  // znak ze zbioru → flaga pending; inny znak: jeśli pending i norm niepusty → ' ' z map = indeks pierwszego
  // białego znaku ciągu; potem znak z map = jego indeks. Końce obcięte z definicji.

occurrences(norm, q) -> number[]          // indexOf od i+1 (także nakładające się)

toRange(map, at, q) -> [map[at], map[at + q.length - 1] + 1)   // q zaczyna się i kończy znakiem niebiałym

highlights(post, output) -> { title: Segment[], body: Segment[] }
  dla każdego pola (title, body), gdy pole != null:
    1. cytaty tez z document == item i tym polem: q = normalize(quote); q == '' → pomiń;
       pierwsze wystąpienie → zakres; brak → pomiń (bez błędu).
    2. anchory z document == item i tym polem: wystąpienia q;
       preferowane = pierwsze, którego zakres mieści się w zakresie cytatu tezy z target.id w target_ids
       (tylko tezy z tego samego pola); inaczej pierwsze; brak → pomiń.
    3. suma zakresów (sortuj, scal nakładające się i stykające) → Segment[] = {text, marked}
       pokrywające całe pole (konkatenacja == pole).
```

**Renderowanie:** w `PostInspector` dla tytułu i treści `v-for` po odcinkach, każdy jako `<mark v-if="seg.marked && on">{{ seg.text }}</mark>` albo zwykły tekst. Bez `v-html`.

- Po wyłączeniu podświetlenia nie ma żadnego `mark` (kontrakt E2E), a tekst jest ten sam.
- „Tekst się nie przesuwa” wymaga stylu `mark` bez wpływu na wymiary: tło plus kreska przez `box-shadow` lub `text-decoration`, bez `padding` i `border`. To szczegół planu i zrzutów F-06.

**Tabela testów** (wejście → oczekiwany wynik; „F:” = przypadek z fixtures):

| # | Przypadek | Pole | Cytat | Oczekiwanie |
|---:|---|---|---|---|
| 1 | dokładne trafienie | `"Kupuję XTB dziś"` | anchor `XTB` | zakres [7,10) |
| 2 | twarda spacja w polu (F: `gielda-2026-10-02-009`) | `"czas dokupić"` | tezy `czas dokupić` | zakres obejmuje U+00A0, [0,12) |
| 3 | spacja na końcu cytatu, `\n\n` w polu (F: `reddit-1xgn59l`) | `"…„dość”?\n\nDalej"` | `…„dość”? ` | zakres kończy się na `?`, bez łamania linii |
| 4 | cytat w poprzek łamania linii | `"ropa\ntanieje"` | `ropa tanieje` | jeden zakres [0,12) z `\n` w środku; `pre-wrap` łamie linię w `mark` |
| 5 | ciąg mieszanych białych znaków | `"a \n\t　b"` | `a b` | [0,6) |
| 6 | białe znaki na początku pola | `"  \nabc def"` | `abc` | [3,6) (mapa przesunięta o obcięty początek) |
| 7 | znak spoza zbioru (U+200B) | `"ab​c"` | `abc` | brak — zgodnie z D6 |
| 8 | wielkość liter (F: „SPY” vs `spy`) | `"spy to rynek"` | anchor `SPY` | brak, bez fallbacku |
| 9 | usunięty markdown (F: `reddit-1xgnw3d`) | `"**TA** uses"` | `TA uses` | brak; pozostałe podświetlenia bez zmian |
| 10 | cytat z samych białych znaków / pusty | dowolne | `" \n"` | pominięty (D7) |
| 11 | pole `null` | `title: null` | `field: title` | pominięty (D5); tytuł syntetyczny bez `mark` |
| 12 | dokument inny niż `item` | — | `document: parent_post` | pominięty |
| 13 | cytat z tytułu (49 anchorów, 19 cytatów tez w F) | `title: "Orlen ogłasza buyback"` | `field: title` | `mark` w `h2`; nazwa dialogu (tekst) bez zmian |
| 14 | powtórzony cytat tezy | `"x… A … A"` | `A` | pierwsze wystąpienie (w F: 0 przypadków; obronnie) |
| 15 | powtórzony anchor, pierwsze w cytacie tezy (F: 43) | `"PKO… PKO dobre"` z cytatem tezy na pierwszym | `PKO` | pierwsze |
| 16 | powtórzony anchor, tylko drugie w cytacie tezy (F: „micrus” [20,215], cytaty 39–139 / 162–222) | jak F | `micrus` | wystąpienie 215 |
| 17 | powtórzony anchor bez tez (F: 13) | `"USD … USD"` | `USD` | pierwsze |
| 18 | anchor wewnątrz cytatu tezy (F: 530) | `"Dla Orlenu to dobra wiadomość"` | anchor `Orlenu`, teza całe zdanie | jeden `mark` na całe zdanie (suma) |
| 19 | anchor identyczny z cytatem (F: 5) | `"Pompujemy"` | oba `Pompujemy` | jeden `mark` |
| 20 | częściowe nakładanie cytatów (F: 2) | `"A B C D"` | `A B C`, `C D` | jeden `mark` na `A B C D` |
| 21 | cytaty stykające się | `"AB"` | `A`, `B` | jeden `mark` `AB` (scalanie stykających się) |
| 22 | anchor w anchorze (F: „PL” w „PLTR”) | `"PLTR i PL"` | `PLTR`, `PL` | `PL` — pierwsze wystąpienie, leży w `PLTR` → suma; drugie `PL` niepodświetlone |
| 23 | nakładające się wystąpienia | `"aaa"` | `aa` | wystąpienia 0 i 1; wybrane 0 |
| 24 | emoji przed cytatem (F: `gielda-2026-10-01-016`) | `"🌅 ACN"` | `ACN` | zakres w UTF-16 [3,6), wycinek `ACN` |
| 25 | emoji na końcu cytatu (F: „— 🌅”) | `"x — 🌅 y"` | `— 🌅` | koniec zakresu obejmuje obie jednostki pary |
| 26 | cel bez tez (F: 78 z 691) | `"…Enel-Med…"` | anchor bez tez | `mark` na anchorze (projekt `ui-design.md:458`) |
| 27 | odsiew / brak oceny / `not_investment_related` | — | `targets = []`, `claims = []` | brak `mark`; odcinki = całe pole |
| 28 | przełącznik wyłączony | dowolne z `mark` | — | 0 elementów `mark`; `textContent` identyczny jak z podświetleniem |
| 29 | konkatenacja odcinków | każde pole z F | — | `segments.map(t).join('') === pole` |
| 30 | zgodność zbioru | U+0085, U+2028, U+3000, U+202F | — | traktowane jak spacja; zbiór = `rules.json` (już pilnuje `rules.test.ts`) |

Przypadki 2, 3, 16, 24 i 25 warto wziąć dosłownie z fixtures (tekst z `fixtures/assessor/gold/posts.json` i `scenario-days`). Dodatkowo dobrze mieć test kontraktowy, który przepuszcza każdy cytat z `src/contract/*.json` i atrapy przez `highlights` i oczekuje, że każdy zostanie znaleziony.

**Rozważone i odrzucone:**

- **Offsety liczone w API:**
  - zaleta: jedna implementacja reguły w Javie, obok D6;
  - wady: zmiana kontraktu (`post.json`, `samples.ts`, typ TS, `ContractRegistry`, `ContractVariantsTest`); offsety musiałyby być w UTF-16, a nie w code pointach, jak liczy `Whitespace`; kłóci się z ustaleniem roadmapy i PRD „bez nowych danych” (`prd.md:128`).

  Nie ma wymagania, którego SPA by nie spełniło.
- **Bez rozróżniania wielkości liter i markdownu:** psuje wybór wystąpień (sekcja 4).
- **Podświetlanie każdego wystąpienia anchora:** sprzeczne z „miejscem, w którym cel pada” w projekcie, a przy „USD” ×6 zalewa treść. Zostaje jako opcja dla planu.

## Code References

- `szczur-radar-api/src/main/java/pl/szczurradar/api/text/Whitespace.java:17-30,36-53` — zbiór §10 i normalizacja bez mapy pozycji
- `szczur-radar-api/src/main/java/pl/szczurradar/api/agents/assessor/validation/rules/QuoteIsFragmentRule.java:24-32` — D6: `normalize(pole).contains(normalize(cytat))`
- `.../validation/rules/QuotedText.java:18-27` — anchory i cytaty tez sprawdzane tą samą regułą
- `.../validation/rules/QuoteReferenceRule.java:20-26`, `QuoteNotEmptyRule.java:24-30` — D5, D7
- `.../agents/assessor/Assessor.java:96-105` — `ok` tylko po walidacji
- `.../posts/api/PostController.java:94,105,146-169` — `findLatestOk`, `PostItem`
- `.../sources/wykop/WykopMapper.java:83-86`, `.../sources/reddit/RedditMapper.java:77-80` — tekst bez zmian (poza U+0000)
- `.../pipeline/assess/AssessmentInputs.java:32-38` — wejście modelu z surowego payloadu tym samym mapperem
- `.../pipeline/step/PostStore.java:98-119`, `.../posts/Post.java:152-153` — tekst zapisany raz
- `szczur-radar-web/src/feedFilter.ts:22-25` — `WHITE_SPACE`
- `szczur-radar-web/src/contract/rules.test.ts:62-73`, `szczur-radar-api/src/test/java/pl/szczurradar/api/contract/SpaRulesTest.java:130-136` — zgodność zbioru
- `szczur-radar-web/src/components/PostInspector.vue:31,88,101,187-196` — tytuł i treść w panelu
- `szczur-radar-web/src/components/PostAssessment.vue:27-34,46,60,69` — grupowanie tez po `target_ids`, anchor i cytat w ocenie
- `szczur-radar-web/src/components/IconSprite.vue:8` — jedyne `v-html` w `src`
- `szczur-radar-web/src/api/posts.ts:44-53,96-115` — `Quote`, `PostItem`
- `szczur-radar-web/src/style.css:51,158` — `--highlight`
- `context/foundation/ui-design.md:458,577` — komponent „Cytat w treści”, kontrakt E2E `post`
- `context/foundation/ui-design/prototypes/screens/post.html:238-246` — `mark` w tytule i treści, pole wyboru
- `context/changes/reader-quote-highlighting/evidence/quotes.py`, `out.txt` — pomiar

## Architecture Insights

- Kontrakt V2 celowo nie ma offsetów. Cytat jest identyfikowany przez pole i tekst, a gwarancją jest D6.
  - Podświetlenie w SPA to ta sama reguła z mapą pozycji. Dzięki temu w każdej ocenie pokazywanej w panelu każdy cytat ma wystąpienie (poza zmianą mappera, sekcja 2).
- Zasady repo, które obowiązują tu wprost:
  - reguła kopiowana między API a SPA żyje w `rules.json` (`REPOSITORY_GUIDELINES.md`, „rules.json … the registry of every rule copied between the API and the SPA”). Zbiór białych znaków już tam jest; nowa kopia (zwijanie) korzysta z tego samego zbioru, więc nie potrzebuje nowego wpisu;
  - nowy komponent lub wariant trafia do kitchen sink;
  - zmiana wyglądu aktualizuje zrzuty F-06;
  - nowy przepływ dostaje test E2E (`e2e/post.spec.ts`).
- Podświetlenie dotyczy `PostInspector`, a nie `PostAssessment`. Ocena dalej pokazuje cytaty jako tekst.

## Historical Context (from prior changes)

- `context/changes/post-m4-ui-readiness-audit/research.md:47,157-159` — „zapisany tekst to dokładnie wejście modelu” (`WykopPosts.java:49-51`, `RedditPosts.java:49-53`, `AssessmentInputs.java:32-38`). **Werdykt: potwierdzone** (sekcja 2), z dopowiedzeniem: wejście modelu jest odbudowywane z surowego payloadu tym samym mapperem, a nie czytane z kolumn, i nie ma w nim U+0000.
- Ten sam audyt, `:156` — „brak offsetu cytatu (`web/api/posts.ts:50-54`)”. **Werdykt: potwierdzone** (dziś `posts.ts:44-53`).
- Ten sam audyt, `:159` — otwarte: wybór wystąpienia, nakładanie, mapowanie po normalizacji. **Werdykt: rozstrzygnięte tym badaniem jako rekomendacja**, decyzja w planie.
- `context/foundation/roadmap.md` S-53 „Risk” — ryzyko leży w mapowaniu pozycji. **Werdykt: częściowo.** Mapowanie jest proste i sprawdzone na 1366 cytatach. Realne ryzyko to wybór wystąpienia anchora (75 z 690) i indeksy UTF-16 w polach z emoji.

## Related Research

- `context/changes/post-m4-ui-readiness-audit/research.md` (sekcje 2 i 4)

## Open Questions

Decyzje dla `/10x-plan` (owner: team, zgodnie z roadmapą):

1. **Wystąpienie anchora.** Rekomendacja: pierwsze wewnątrz cytatu własnej tezy, inaczej pierwsze. W próbce daje miejsce zgodne z tezą dla 62 z 62 powtórzonych anchorów z tezami. Alternatywy: zawsze pierwsze (19 z 62 trafia poza tezę) albo wszystkie wystąpienia.
2. **Pole wyboru, gdy ocena nie ma cytatów** (odsiew, brak oceny, `not_investment_related`): ukryć czy pokazać nieaktywne? Projekt nie rozstrzyga.
3. **Pamięć stanu przełącznika:** tylko na czas panelu, przez poprzedni i następny post, czy w `localStorage`. Projekt i PRD nie rozstrzygają.
4. **Styl `mark` bez przesunięcia tekstu** (kreska `--warning` bez `border`) — do ustalenia na zrzutach F-06 przy przełączaniu.
5. **Poza zakresem tego badania:** przejścia „Poprzedni post” i „Następny post” (skąd panel zna bieżącą listę i stronę, granice stron). To druga połowa S-53 i wymaga osobnego rozpoznania w planie.
