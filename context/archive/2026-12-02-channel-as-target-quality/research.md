---
date: 2026-12-02T23:04:17+0100
researcher: kwmacioszek (Claude Opus 5.5)
git_commit: 7688e20
branch: feature/channel-as-target-quality
repository: kwmacioszek/szczur-radar
topic: "S-60: trzecia miara jakości „kanał jako cel” we wzorze S-35 i S-36"
tags: [research, s-60, m-5, assessment-quality, night-summary, admin-quality, anchor, channel, thresholds, pit, scenarios]
status: complete
last_updated: 2026-12-02
last_updated_by: kwmacioszek (Claude Opus 5.5)
---

# Research: S-60 — miara „kanał jako cel”

**Date**: 2026-12-02T23:04:17+0100
**Researcher**: kwmacioszek (Claude Opus 5.5)
**Git Commit**: 7688e20 (`main` po S-51, PR #204)
**Branch**: feature/channel-as-target-quality
**Repository**: kwmacioszek/szczur-radar

Ścieżki skrócone:

- `api/` = `szczur-radar-api/src/main/java/pl/szczurradar/api/`
- `web/` = `szczur-radar-web/src/`
- `fx/` = `szczur-radar-api/src/test/resources/fixtures/`
- `S35/` = `context/archive/2026-11-11-per-source-failure-quality/`
- `S36/` = `context/archive/2026-11-12-statement-language-quality/`
- `S50/` = `context/archive/2026-11-24-admin-panel-components/`

Badanie przeprowadziło czterech podagentów tylko do odczytu: dwóch lokalizujących na Haiku 5.5 (kod, wcześniejsze decyzje) i dwóch analitycznych na Sonnet 5.5 (porównanie anchora z kanałem, pomiar bazowy). Kotwice rozstrzygające sprawdziłem sam: `contract-v2.md:221`, `prd.md:140`, `prd.md:282`, `Source.java:18,25`, `AssessmentQuality.java:57-63,170`, `WykopPosts.java:24`, `InternalPipelineRunController.java:112-130`, `pom.xml:264`.

## Research Question

Jak dodać trzecią miarę jakości „kanał jako cel” w tym samym wzorze co S-35 i S-36? Miara liczy udział celów, których anchor równa się kanałowi posta (`posts.channel`). Pytania szczegółowe:

1. **Wzór obecnych miar.**
   - `posts/AssessmentQuality` i `pipeline/NightSummary`: okno 7 dni warszawskich, minimum, próg per `Source`, `ASSESSMENT_QUALITY` raz za przekroczenie, osobna transakcja linii języka.
   - Część „Jakość ocen” panelu admina (S-50) i jej kontrakt.
2. **Porównanie anchora z kanałem:** `#` przy tagu Wykopu, wielkość liter, `r/` przy subreddicie (`contract-v2.md` §6.4).
3. **Pomiar bazowy na nagraniach:** jaki mianownik (cele czy posty) i jakie progi per źródło.
4. **Styki z PIT** (`AcceptedMutants`) i z `PrEnvScenariosIT`.

Wynik: propozycja mianownika i progów z liczbami, jako decyzja właściciela.

## Summary

- **Wzór da się powtórzyć bez nowego mechanizmu.** Miara języka S-36 ma dokładnie potrzebny kształt:
  - natywne SQL strumieniuje wiersze z `assessments.output` (JSONB);
  - Java liczy udział;
  - odczyt idzie we własnej transakcji tylko do odczytu, a błąd daje jedną linię `unavailable`;
  - przejście wynika z porównania okna dzisiejszego z oknem poprzedniej nocy, bez zapisanego stanu;
  - jeden `ASSESSMENT_QUALITY` na noc niesie wszystkie przejścia.

  „Kanał jako cel” to trzeci odczyt tego samego kształtu. Wiersze to `(source, channel, anchor.quote)` celów z udanych prób modelu (Szczegóły, sekcja 1).
- **Cele nie są tabelą.** Leżą w `assessments.output -> 'targets'[] -> 'anchor' ->> 'quote'`, a anchor jest obiektem `(document, field, quote)` (`api/agents/assessor/contract/Anchor.java`). Porównujemy więc `anchor.quote`.
- **Normalizacji anchora nie ma dziś w kodzie.**
  - FR-033 v4 każe porównywać „po tej samej normalizacji co w FR-011a” (`prd.md:282`). Ta normalizacja istnieje tylko jako tekst PRD: „bez rozróżniania wielkości liter i bez wiodącego `#`” (`prd.md:140`, dla S-57, który jeszcze nie powstał).
  - S-60 wprowadzi pierwszą wspólną funkcję. Proponowane miejsce to `text/`, obok `Whitespace` i `LanguageEvidence`, żeby S-57 jej użył (Szczegóły, sekcja 2).
- **Pomiar bazowy na nagraniach (powtórzony 2026-12-02, identyczny z audytem):**
  - 6 naruszeń na 674 cele, wszystkie od tańszych modeli: deepseek-flash 2/126, gemini-flash-lite 4/149;
  - model produkcyjny (luna) 0/399 (Wykop 0/323, Reddit 0/76);
  - wszystkie 6 to `#gielda` albo `gielda` na kanale `gielda`.
- **Wolumen produkcji z danych S-35/S-36 (do 2026-11-11), w oknie 7 dni:**
  - Wykop około 3050 postów, czyli około 3700–4600 celów (słabe okna około 1400);
  - Reddit około 500 postów, czyli około 1900–3200 celów (szacunek).
- **Propozycja (do decyzji właściciela, z liczbami w sekcji 3):**
  - mianownik: **cele** z udanych prób modelu, zgodnie z brzmieniem FR-033 v4 („udział celów”);
  - minimum: **500 celów** w oknie, jak 500 tez w S-36;
  - progi: **Wykop 1 %, Reddit 2 %**, jako stała przy `Source` (np. `channelTargetThresholdPercent()`), porównanie ściśle większe jak w `AssessmentQuality.java:170`;
  - warunek: przed zamrożeniem progów jeden odczyt produkcji tylko do odczytu (jak w S-35 na 35 dniach i w S-36 na 30 oknach) — rzeczywisty udział i liczba celów na historii.
- **PIT:**
  - `pl.szczurradar.api.posts.AssessmentQuality*` jest na liście klas mutowanych (`szczur-radar-api/pom.xml:264`), więc nowy kod miary wchodzi do PIT sam;
  - `NightSummary` i pakiet `text/` są poza listą;
  - `AcceptedMutants` nie ma dziś żadnego wpisu `AssessmentQuality`.
- **Scenariusze:** `PrEnvScenariosIT` nie sprawdza dziś żadnej linii jakości ani `ASSESSMENT_QUALITY`. Jedyny scenariusz nocy (`PrEnvScenariosIT.java:483-510`) sprawdza linie `fetched`. Javadoc klasy (`:86-89`) mówi, że `ASSESSMENT_QUALITY` nie da się tam wywołać, bo oceniacz stempluje czas zegarem JVM.

## Detailed Findings

### 1. Wzór obecnych miar (S-35, S-36, S-50)

**Obliczenie — `api/posts/AssessmentQuality.java`**

- **Stałe:** `WINDOW_DAYS = 7` (`:57`), `MIN_ATTEMPTS = 100` (`:60`), `MIN_THESES = 500` (`:63`), `PREVIOUS_NIGHT = 24h` (`:66`).
- **Okno:**
  - `windowFrom(to) = to − 6` (`:75-77`);
  - zapytanie biegnie po `[startOf(from), startOf(to+1))` w strefie wywołującego (`:80-84`), czyli `PipelineRunService.ZONE`;
  - miara języka ma własne `languageWindow` z `@Transactional(readOnly = true)` (`:111-114`).
- **Reguła progu:** `status(whole, part, thresholdPercent, minimum)` (`:166-171`).
  - Poniżej minimum wynik to `NOT_ENOUGH_DATA`.
  - Inaczej `part * 100 > thresholdPercent * whole` daje `ABOVE_THRESHOLD`. To arytmetyka całkowita: równość progu nie alarmuje (`:170`).
- **Przejście bez stanu** (`:237-253`): źródło przechodzi próg, gdy dziś jest `ABOVE_THRESHOLD`, a w oknie poprzedniej nocy nie było (albo go brak).
  - Okno poprzedniej nocy kończy się na `min(startOf(noc), now − 24h)` (`:256-260`).
  - Odcięcie `now − 24h` chroni przed próbami admina zapisanymi w D−1 po wczorajszym podsumowaniu (`S35/plan.md:29`).
  - Każda miara ma własną metodę przejścia: `crossed` (`:99-104`) i `languageCrossed` (`:126-131`).
- **Miara języka:**
  - SQL: `AssessmentRepository.findStatementsWith` (`api/posts/AssessmentRepository.java:107-117`) — `jsonb_array_elements(CASE WHEN jsonb_typeof(a.output -> 'claims') = 'array' …)` z filtrami `status = 'ok'`, `result_source = 'model'`, oknem `assessed_at` i `STATEMENTS_FETCH_SIZE = 500` (`:103`);
  - liczenie w Javie: `languages(...)` (`AssessmentQuality.java:203-221`) przez `text/LanguageEvidence`;
  - strumień trzeba zamknąć (`:137-141`).
- **Rekordy:** `QualityWindow`, `LanguageWindow`, `SourceQuality`, `SourceLanguage`, `QualityCrossing`, `LanguageCrossing`, `QualityStatus` (`ok` / `above_threshold` / `not_enough_data`), `PostStatement`, wszystkie w `api/posts/`.

**Progi — `api/sources/Source.java`**

- `WYKOP(5, Language.PL, 2)` (`:18`) i `REDDIT(25, Language.EN, 30)` (`:25`).
- Akcesory: `failureThresholdPercent()` (`:46-48`) i `otherLanguageThresholdPercent()` (`:65-67`). Ich javadoc zapisuje dane produkcyjne, na których oparto progi.

**Podsumowanie nocy — `api/pipeline/NightSummary.java`**

- `of(runIds)` (`:179-187`) czyta `quality(date, now)` i `language(date, now)`, a potem składa noc.
- Każda miara ma własny odczyt w `TransactionTemplate measureRead` tylko do odczytu (pole `:153`, utworzenie `:167`).
  - `quality()` to `:195-208`, `language()` to `:219-232`.
  - Błąd `RuntimeException` daje log `ERROR` i rekord z `unavailable` = prosta nazwa klasy wyjątku.
  - Osobna transakcja wynika z przeglądu planu S-36 (`S36/plan.md:76`, `S36/reviews/plan-review.md:32`): błąd zapytania unieważnia całą transakcję Postgresa.
- Kolejność linii w `text()` (`:353-395`): najpierw wszystkie linie `quality 7d`, potem linie `language 7d`. Przy błędzie jest jedna linia `<miara> 7d (…): unavailable (<klasa>)` (`:422-429`).
- `qualityAlert()` (`:408-420`): pusty, gdy nic nie przeszło; inaczej przejścia jakości, potem języka, złączone `; `, z dopiskiem `/admin`.
- **Kompaktowy konstruktor `Night`** (`:328-334`) wymusza zasadę: `unavailable` oznacza brak źródeł i brak przejść.

**Alarm — jeden na noc**

- `InternalPipelineRunController.nightlySummary` (`api/pipeline/api/InternalPipelineRunController.java:112-130`) wysyła `NIGHT_SUMMARY`, a potem co najwyżej jeden `ASSESSMENT_QUALITY` z `night.qualityAlert()`.
- Jeden alarm na noc dla obu miar wynika z deduplikacji `OperatorAlertQueue`: ten sam event i przebieg w ciągu 10 min wypada (`S36/research.md:43`, `api/alerts/OperatorAlertQueue.java:56`).
- Trzecia miara musi więc dołączyć do tego samego `qualityAlert()`, a nie wysyłać własnego eventu.
- Opis `AlertEvent.ASSESSMENT_QUALITY` (`api/alerts/AlertEvent.java:30-32`) wymienia dziś tylko dwie miary. Trzeba go zmienić.

**Panel admina „Jakość ocen” (S-50)**

- **Trasa:** `GET /api/admin/assessment-quality` w `api/posts/api/AssessmentQualityController.java:51-56`.
  - Język czyta się osobno, w `try/catch` z `null` przy błędzie (`:59-71`).
  - Rekordy: `QualityView(from, to, windowDays, minAttempts, minTheses, sources)` (`:84-101`), `SourceQualityView(…, language @Nullable)` (`:111-124`), `LanguageView(theses, otherLanguage, thresholdPercent, status)` (`:132-144`).
- **Kontrakt:**
  - pliki `web/contract/assessment-quality.json`, `assessment-quality-few-attempts.json` i `assessment-quality-language-unavailable.json`;
  - próbki w `web/contract/samples.ts:907,946,975`, w mapie pod `:1019-1021`;
  - wpis `SHAPES` w `szczur-radar-api/src/test/java/pl/szczurradar/api/contract/ContractRegistry.java:98-100`;
  - typy TS w `web/api/quality.ts`.
- **Widok:** `web/views/admin/AdminQualityView.vue` (h2 „Jakość ocen (7 dni)” w `:163`). Karta źródła pokazuje każdą miarę jako wartość z opisem „N z M prób · próg P%” (`S50/plan.md:52`, `:408-415`).
- **Atrapa:** `szczur-radar-web/dev/mock-api.js`, tryb `QUALITY` (`data`, `few`, `nolang`, `none`, `error`; `web/contract/mockModes.ts:15`), dane `:524-545`, trasa `:682-683`.
- **Testy SPA:**
  - Vitest: `web/contract/mockApi.test.ts:206-220,637,952-974` i `web/views/admin/AdminQualityView.test.ts`;
  - E2E: `szczur-radar-web/e2e/admin.spec.ts:168-202` (`QUALITY_CASES`) i `e2e/states.spec.ts:132-153`;
  - zrzuty: `szczur-radar-web/visual/targets.ts:312-317,327-332`.
- **`rules.json`:** ma tylko enum `qualityStatus` (`web/contract/rules.json:35`). Nowa miara go nie zmienia, jeśli używa `QualityStatus`.
- **S-60 jest jawnie poza S-50** (`S50/plan-brief.md:52`, `S50/plan.md:85`). Projekt zostawia próg i mianownik wycinkowi: `ui-design.md:729` („prototyp jej nie rysuje”), roadmapa `:416-427`.

**Wniosek dla planu (wniosek, nie fakt).** Nowe pole `channel` w `SourceQualityView`, nullable jak `language`, wymaga kilku rzeczy naraz:

- wariantu `null` i nie-`null` w plikach kontraktu (reguła `ContractVariantsTest`);
- próbki i typu TS;
- wartości trybu atrapy (np. `QUALITY: 'nochannel'`) w `MODE_VALUES` i w `MOCK_MODE_VALUES`;
- nowych bazowych zrzutów `admin-quality` (`npm run visual:update`).

### 2. Porównanie anchora z kanałem

**Reguła kontraktu** (`context/foundation/llm-assessment/contract-v2.md:221`, §6.4):

> **Tagi kanału** — wartości `item.channels` oraz tagi tematyczne bez nazwy spółki lub aktywa (`#gielda`, `#gieldowegownowpisy`, `#finanse`, `#inwestowanie`), w tym tagi nastroju (`#krachsmieciuchindex`) — **nigdy nie są celem**.

- Reguła nie ma wyjątku „chyba że post jest o tym”.
- Prompt powtarza ją w `szczur-radar-api/src/main/resources/assessor/system-prompt.md:21`.
- Żadna reguła walidatora D1–D15 jej nie sprawdza (`api/agents/assessor/validation/RuleId.java`). Pilnuje jej tylko prompt.

**Co trzyma `posts.channel`:**

- **Wykop:** zawsze stała `gielda`, bez `#`, małymi literami (`api/sources/wykop/WykopPosts.java:24`, przekazana w `:49-50`; backfill w `V13__posts_channel.sql`). Kod nie czyta innego tagu Wykopu.
- **Reddit:** nazwa subredditu w pisowni payloadu Arctic Shift, bez `r/` (`api/sources/reddit/RedditPosts.java:50-52`, `RedditMapper.java:56`).
  - Konfiguracja zdejmuje `r/` z nazwy i deduplikuje bez rozróżniania wielkości liter (`RedditConfiguration.java:39,62,67`).
  - Wielkość liter w payloadzie może więc różnić się od konfiguracji. Fixtures mają tylko `stocks`, `inwestowanie` i `u_uzytkownik12`.
- **Model widzi** `item.channels = [posts.channel]` (`api/agents/assessor/contract/Item.java`).
- **Pułapka nazewnicza:** `assessments.channel` (V3) to trasa dostawcy LLM, nie kanał posta. Nie łączyć po nim.

**Normalizacja dziś:**

- Anchor nie ma żadnej. `anchor.quote` to surowy tekst modelu: walidator tylko sprawdza fragment przez `Whitespace.normalize(...).contains(...)`, niczego nie przepisuje.
- Filtr listy szuka podciągu bez wielkości liter (`ILIKE '%…%'`, `api/posts/PostRepository.java:139-141`) i nie zdejmuje `#`.
- Przeszukanie repo nie znalazło innej funkcji normalizującej anchor.
- Skrypt audytu (`context/changes/post-m4-ui-readiness-audit/evidence/channel_as_target.py:4-6`) robi kolejno: `strip`, `lower`, zdjęcie wszystkich wiodących `#`, zdjęcie `^/?r/`, `strip`. Potem porównuje całe napisy.

**Proponowany predykat (do planu):** jedna czysta funkcja w `text/`, stosowana do obu stron. Cel jest naruszeniem, gdy `norm(anchor.quote).equals(norm(post.channel))`. Kroki:

1. `Whitespace.normalize` — zbiór §10 kontraktu, nie `String.strip` ani SQL `btrim`, który przycina tylko spację.
2. `toLowerCase(Locale.ROOT)`.
3. Zdjęcie wiodących `#`.
4. Zdjęcie jednego wiodącego `r/` albo `/r/`. **Tego kroku FR-011a nie ma** — decyzja właściciela, niżej.
5. Ponowne `Whitespace.normalize`, żeby `# gielda` dało `gielda`.

Porównanie to równość całych napisów, nigdy `contains` czy `startsWith`. Bez składania znaków diakrytycznych: `giełda` to słowo „giełda”, czyli możliwy cel rynkowy, a nie kanał `gielda`. Odmiany (`giełdzie`) nie są naruszeniami. W nagraniach to cele `macro_topic`.

**Przypadki brzegowe:**

| Anchor | Kanał | Werdykt |
|---|---|---|
| `#gielda`, `gielda`, `#Gielda` | `gielda` | naruszenie (jedyny przypadek spotkany w nagraniach) |
| `r/stocks`, `/r/stocks`, `R/Stocks` | `stocks` | naruszenie tylko z krokiem 4 |
| `stocks`, `Stocks` | `stocks` | naruszenie; może być fałszywie dodatnie, gdy „stocks” to zwykłe słowo w roli `macro_topic` — 0 takich na 76 celach Reddita |
| `giełda`, `giełdzie` | `gielda` | nie (bez składania diakrytyków) |
| `value investing` | `ValueInvesting` | nie (spacja w środku zostaje) |
| `#gielda.` | `gielda` | nie (interpunkcja zostaje; niepewne, jak często modele ją dopisują) |
| `Bitcoin` | `Bitcoin` (hipotetyczny r/Bitcoin) | naruszenie według §6.4, ale §6.3 mówi, że każde nazwane aktywo jest celem; dziś teoretyczne |

**SQL czy Java:** Java nad strumieniem z SQL, jak S-36.

- Zapytanie natywne zwraca `(p.source, p.channel, t -> 'anchor' ->> 'quote')` dla każdego celu prób `ok` / `model` w oknie, ze strażnikiem `jsonb_typeof(a.output -> 'targets') = 'array'`.
- Powody:
  - zbiór białych znaków §10;
  - jedna definicja dzielona z S-57;
  - test jednostkowy z tabelą przypadków;
  - brak zależności od locale bazy (produkcja `en_US.utf8`, `context/deployment/deploy-plan.md`, sekcja `filter-by-assessment`);
  - ta sama izolacja błędu co język.
- `toLowerCase()` zawsze z `Locale.ROOT`.

### 3. Pomiar bazowy, mianownik i progi

**Powtórzony skrypt audytu.** Polecenie: `python3 context/changes/post-m4-ui-readiness-audit/evidence/channel_as_target.py szczur-radar-api/src/test/resources/fixtures` (2026-12-02). Wynik jest co do jednego celu identyczny z audytem (`post-m4-ui-readiness-audit/research.md:262-270`).

**Rozszerzony pomiar** (skrypt `ext.py` w scratchpadzie sesji, nie w repo). Oznaczenia:

- „posty” = udane oceny;
- „z celem” = posty z co najmniej jednym celem;
- (a) = naruszenia / cele;
- (b) = posty z naruszeniem / posty z celem.

| Zbiór | posty | z celem | cele | cele/post | naruszenia | (a) | (b) |
|---|---:|---:|---:|---:|---:|---:|---:|
| Wykop deepseek-flash | 115 | 91 | 126 | 1,10 | 2 | 1,59 % | 2,20 % |
| Wykop gemini-flash-lite | 120 | 107 | 149 | 1,24 | 4 | 2,68 % | 3,74 % |
| tańsze razem (Wykop) | 235 | 198 | 275 | 1,17 | 6 | 2,18 % | 3,03 % |
| Wykop luna (nagrania + scenariusze) | 133 | 108 | 181 | 1,36 | 0 | 0 % | 0 % |
| Wykop luna-low | 118 | 98 | 142 | 1,20 | 0 | 0 % | 0 % |
| Reddit luna (14 × `inwestowanie`, 6 × `stocks`) | 20 | 14 | 76 | 3,80 | 0 | 0 % | 0 % |
| **razem** | **506** | **418** | **674** | 1,33 | **6** | 0,89 % | 1,44 % |

- Każdy post z naruszeniem ma dokładnie jeden taki cel, więc (a) i (b) różnią się tylko mianownikiem.
- Wszystkie nagrania Wykopu są z kanału `gielda`, z 2026-10-01 i 2026-10-02.
- Reddit ma tylko lunę, 20 postów i 2 z subredditów; `ValueInvesting` i `investing` nie występują.

**Przedziały ufności (Clopper-Pearson, jednostronne 95 %):**

- luna, cała rodzina: 0/399 → górna granica 0,75 %;
- Reddit luna: 0/76 → górna granica 3,87 %, czyli prawie nic nie wiadomo;
- tańsze razem: 6/275 → 0,95–4,26 %.

**Wolumen produkcji.** Celów na produkcji nikt nie liczył. Szacunek pochodzi z postów i tez:

- źródła: `S36/evidence/prod-statement-language-2026-11-12.csv`, `S35/evidence/README.md`, `context/deployment/deploy-plan.md:2381-2390,2437-2443`;
- dane kończą się 2026-11-11.

| Źródło | Posty na 7 dni | Cele na post | Cele na 7 dni |
|---|---|---|---|
| Wykop (ostatnie okna) | około 3050 | 1,2–1,5 (nagrania 1,34; tezy na post 1,32 na produkcji i 1,42 w nagraniach) | **około 3700–4600** |
| Wykop (słabe okna, od 1054 postów) | około 1050 | 1,3 | około 1400 |
| Reddit (okna 483–570) | około 500 | 3,8–6,5 (6,5 to 3,8 × 5,69/3,30; na produkcji jest 1,7 raza więcej tez na post niż w nagraniach) | **około 1900–3200** |

**Mianownik.**

- **Cele (propozycja).**
  - FR-033 v4 mówi wprost „udział celów, których `anchor` równa się kanałowi” (`prd.md:282`).
  - Wzór S-36 liczy jednostki oceny (tezy), nie posty.
  - Na Reddicie (3,8–6,5 celu na post) jedno naruszenie na post rozcieńcza się w mianowniku.
  - Rekompensuje to próg 2 % i wolumen, który i tak przekracza minimum kilkukrotnie.
- **Posty z celem (alternatywa).**
  - Daje około 1,4 raza wyższy udział na Wykopie.
  - Liczba w mianowniku jest 5–7 razy mniejsza na Reddicie (około 470–550 na 7 dni), więc Reddit byłby blisko minimum 500.
  - Odchodzi od brzmienia PRD.

**Minimum: 500 celów.** Ta sama liczba co `MIN_THESES` (`AssessmentQuality.java:63`). Przy szacowanym wolumenie prawie nigdy nie blokuje. Obsługuje tydzień po wdrożeniu i bardzo słabe okna. S-35 i S-36 nie zapisały wyprowadzenia swoich minimów poza szumem małych nocy (`S35/evidence/README.md`, `S36/plan-brief.md:27`).

**Progi — arytmetyka.** Rachunek przy realnym wolumenie (skrypt `b2.py`, dokładny rozkład dwumianowy):

- reguła `naruszenia × 100 > próg × cele`;
- p = prawdziwy udział modelu dobrego, q = udział jak u tańszych modeli.

| Próg | N celów | Alarm od | p = 0,3 % | p = 0,5 % | p = 1 % | q = 1,6 % (deepseek) | q = 2,2 % (tańsze razem) | q = 2,7 % (gemini) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 % | 500 | 6 | 0,44 % | 4,2 % | 38 % | 81 % | 96 % | 99,3 % |
| 1 % | 1400 | 15 | 0,003 % | 0,56 % | 43 % | 96 % | 99,9 % | 100 % |
| 1 % | 4000 | 41 | ≈ 0 | 0,002 % | 46 % | 99,9 % | 100 % | 100 % |
| 2 % | 500 | 11 | ≈ 0 | 0,006 % | 1,3 % | 18 % | 54 % | 79 % |
| 2 % | 2000 | 41 | ≈ 0 | ≈ 0 | 0,002 % | 6,9 % | 70 % | 97 % |
| 2 % | 4000 | 81 | ≈ 0 | ≈ 0 | ≈ 0 | 2,2 % | 79 % | 99,7 % |

Czytanie tabeli:

- **Wykop, 1 %, N ≈ 4000:**
  - model jak deepseek (1,6 %) przechodzi próg prawie na pewno, a model z prawdziwym udziałem 0,5 % nie przechodzi;
  - przy słabym oknie (N ≈ 1400) fałszywy alarm przy p = 0,5 % to 0,56 % na noc;
  - przy 2 % Wykop przegapiłby model jak deepseek (2–7 %).
- **Reddit, 2 %, N ≈ 2000:**
  - fałszywy alarm przy p = 1 % to 0,002 %;
  - rzeczywistego udziału nikt nie zna (górna granica 3,9 %), więc 1 % na Reddicie byłby zgadywaniem;
  - przypadek „stocks” jako zwykłego słowa przemawia za zapasem.
- **Wspólne ograniczenie:** miara łapie model, który robi ten błąd systematycznie, w skali tańszych modeli albo gorzej. Pojedynczej pomyłki nie łapie.
- **Progi 3 % i 5 %** nie zauważyłyby żadnego z zachowań tańszych modeli.

**Mała próbka zdarzeń.** Udział tańszych modeli opiera się na 6 trafieniach. S-35 i S-36 ustalały progi na danych produkcyjnych:

- S-35: 35 dni, zero fałszywych alarmów, incydent z 2026-10-09 złapany w oknie 2026-10-13 (19,0 % ze 147 prób; `S35/plan-brief.md:25`, `S35/evidence/README.md:37,42`);
- S-36: 30 okien Wykopu i 11 okien Reddita (`S36/plan-brief.md:28`).

Dla S-60 brakuje odpowiednika. Zapytanie tylko do odczytu po `output -> 'targets'` z historii produkcji, per Warsaw dzień i źródło (cele, naruszenia po predykacie z sekcji 2), dałoby:

- prawdziwy udział luny;
- liczbę celów w oknach;
- sprawdzenie, czy propozycja 1 % / 2 % nie alarmowałaby wstecz.

### 4. Styki z PIT i scenariuszami

**PIT:**

- Profil `mutation` mutuje `pl.szczurradar.api.posts.AssessmentQuality*` (`szczur-radar-api/pom.xml:264`). Nowe metody miary (status, przejście, liczenie) wejdą do PIT bez zmiany profilu.
- Baza S-45 ma 56 z 56 zabitych mutantów `AssessmentQuality` i 0 wpisów w `AcceptedMutants` (`context/archive/2026-11-13-core-mutation-testing/mutation-baseline.md:257,310`).
- Nowy kod musi mieć testy zachowania w `AssessmentQualityTest` (przypadki brzegowe progu, minimum i przejścia). Inaczej `SurvivingMutantsTest` będzie czerwony.
- `pipeline/NightSummary` i pakiet `text/` są poza listą (`pom.xml:255-265`), więc funkcja normalizacji w `text/` nie byłaby mutowana. Czy dopisać ją do profilu, decyduje plan. Uwaga: `LanguageEvidence` też jest poza listą.
- `mutation/MutantRegistryTest.java:136-145` używa prawdziwego mutanta `AssessmentQuality.status` jako fixture'a. Zmiana sygnatury `status` może go dotknąć.

**`PrEnvScenariosIT`:**

- Jedyny scenariusz nocy (`theCronsNightEndsWithItsSummaryInTheTopic`, `:483-510`) sprawdza linie `wykop: fetched …` i `reddit: fetched …` oraz wysłanie `NIGHT_SUMMARY`.
- S-35 i S-36 nie dodały scenariuszy. Ich weryfikacja w PR env była ręczna (`S35/plan.md:238-247`, `S36/plan.md:363-365`).
- Reguła S-31 (`context/deployment/deploy-plan.md:2519`) każe zamieniać kroki weryfikacji PR env w scenariusze, gdy atrapy da się odtworzyć.
- Dla S-60 da się sprawdzić linię `channel 7d` w tekście nocy, jak linie `fetched`. W scenariuszach jest 33 posty i 96 celów, więc linia będzie `fewer than 500`, chyba że minimum będzie niższe.
- `ASSESSMENT_QUALITY` scenariusz nie wywoła (`PrEnvScenariosIT.java:86-89`).
- Ponowne nagranie nie jest potrzebne: miara nie zmienia kontraktu, źródła ani mapera.

**Inne styki tekstu nocy:**

- `tools/pipeline-trigger/fixtures/api/nightly-summary.json` (linie `quality 7d` i `language 7d`, przypięte w `InternalPipelineRunIT`) i asercje w `tools/pipeline-trigger/test.sh:371-380`. Nowa linia zmienia fixture i asercję razem.
- Testy przypinające format: `pipeline/NightSummaryTest.java` i `NightSummaryIT.java`.

## Code References

- `api/posts/AssessmentQuality.java:57-66` — stałe okna i minimów
- `api/posts/AssessmentQuality.java:99-131` — `crossed` / `languageCrossed`, okna przejścia
- `api/posts/AssessmentQuality.java:166-171` — reguła progu, ściśle większe
- `api/posts/AssessmentQuality.java:203-221` — liczenie miary języka w Javie
- `api/posts/AssessmentQuality.java:237-260` — reguła przejścia i odcięcie `now − 24h`
- `api/posts/AssessmentRepository.java:96-117` — strumień tez z JSONB (wzór dla celów)
- `api/sources/Source.java:18,25,46-67` — progi per źródło
- `api/pipeline/NightSummary.java:153-232` — osobne odczyty miar, `unavailable`
- `api/pipeline/NightSummary.java:328-334,353-429` — inwarianty `Night`, kolejność linii
- `api/pipeline/NightSummary.java:408-420` — treść `ASSESSMENT_QUALITY`
- `api/pipeline/api/InternalPipelineRunController.java:112-130` — jeden `NIGHT_SUMMARY` i co najwyżej jeden `ASSESSMENT_QUALITY` na noc
- `api/alerts/AlertEvent.java:30-32` — opis eventu (dwie miary)
- `api/posts/api/AssessmentQualityController.java:51-144` — trasa admina, `language` nullable
- `api/agents/assessor/contract/Target.java:11`, `Anchor.java` — cel i anchor `(document, field, quote)`
- `api/sources/wykop/WykopPosts.java:24` — `TAG = "gielda"`
- `api/sources/reddit/RedditPosts.java:50-52`, `RedditMapper.java:56`, `RedditConfiguration.java:39,62,67` — kanał Reddita
- `api/posts/PostRepository.java:139-141` — filtr po celu (`ILIKE`, bez normalizacji)
- `context/foundation/llm-assessment/contract-v2.md:221` — §6.4
- `szczur-radar-api/src/main/resources/assessor/system-prompt.md:21` — reguła w prompcie
- `szczur-radar-api/pom.xml:255-276` — klasy PIT
- `szczur-radar-api/src/test/java/pl/szczurradar/api/scenario/PrEnvScenariosIT.java:86-89,483-510`
- `szczur-radar-web/src/contract/assessment-quality*.json`, `samples.ts:907-1021`, `api/quality.ts`, `views/admin/AdminQualityView.vue`, `dev/mock-api.js:524-545,682-683`
- `tools/pipeline-trigger/fixtures/api/nightly-summary.json`, `tools/pipeline-trigger/test.sh:371-380`

## Architecture Insights

- **Miary jakości to odczyty bez stanu.** Każda noc liczy okno dzisiejsze i okno poprzedniej nocy od nowa. Brak tabeli i brak `AttentionReason` (`S35/plan.md:50`). Trzecia miara nie potrzebuje migracji ani klasyfikacji w `tools/db-backup/tables.sh`.
- **Każda miara z JSONB ma własną transakcję tylko do odczytu i własną linię `unavailable`.** Błąd jednej nie gasi pozostałych. Ta sama izolacja jest w trasie admina (`language: null`).
- **Jeden kanał alarmu na noc.** Nowa miara rozszerza `qualityAlert()` i opis `AlertEvent`, nie dokłada eventu.
- **Zasady per źródło żyją przy `Source`.** Nowy próg to trzecie pole konstruktora enumu z javadokiem danych, na których go oparto.
- **Reguły tekstu w `text/`.** `Whitespace` i `LanguageEvidence` są tam dzielone przez `agents`, `llm` i `sources`. Normalizacja anchora pasuje tam samo, i S-57 jej użyje.

## Historical Context (from prior changes)

- `S35/plan.md:15,29,62,105` — mianownik „próby z wywołaniem modelu”, okno przejścia, reguła progu, `MIN_ATTEMPTS`.
- `S35/plan-brief.md:25,28` — progi z 35 dni produkcji, „jeden alarm na epizod, bez zapisanego stanu”.
- `S35/evidence/README.md` — okna Wykopu 1076–3258 prób, Reddita 201–678.
- `S36/plan.md:56,74-77,191,194-196,304-306` — język posta, dowód innego języka, osobna transakcja, `MIN_THESES`, `languageCrossed`, `language` nullable.
- `S36/plan-brief.md:27-28,74` — minimum 500 „przy 2 % i małym oknie kilka tez dawałoby alarm”; okna produkcji Wykop 0,09–0,86 %, Reddit 14,01–20,76 %.
- `S50/plan.md:52,85,408-415`, `S50/plan-brief.md:52` — karta miary w „Jakość ocen”, S-60 poza zakresem.
- `context/changes/post-m4-ui-readiness-audit/research.md:255-290,351-358` — pomiar R-39 i decyzja właściciela Q-20 (2026-11-15): mierzyć na produkcji jak język tez.
- `context/foundation/prd.md:140,278-282` — normalizacja FR-011a (S-57) i FR-033 z doprecyzowaniem v4.
- `context/archive/2026-11-13-core-mutation-testing/mutation-baseline.md:257,310` — `AssessmentQuality` 56/56, bez wpisów w rejestrze.

## Related Research

- `context/changes/post-m4-ui-readiness-audit/research.md` (sekcja 4, R-39)
- `context/archive/2026-11-12-statement-language-quality/research.md`
- `context/archive/2026-10-30-reddit-quality-and-cost/` (S-28, punkt odniesienia jakości Reddita)

## Open Questions

Decyzje właściciela przed `/10x-plan` (moje rekomendacje):

1. **Mianownik:** cele (rekomendacja, brzmienie FR-033 v4) czy posty z celem?
2. **Minimum:** 500 celów w oknie (rekomendacja, jak `MIN_THESES`)?
3. **Progi:** Wykop 1 %, Reddit 2 % (rekomendacja), czy ostrożnie 2 % / 2 % (mniej szumu, ale Wykop nie łapie modelu jak deepseek)?
4. **Odczyt produkcji przed zamrożeniem progów:** jedno zapytanie tylko do odczytu po historii `assessments.output -> 'targets'`, jak w S-35 i S-36 (rekomendacja: tak, jako pierwszy krok planu, z wynikiem w `evidence/`). Bez niego progi stoją na 6 zdarzeniach z nagrań.
5. **`r/` w normalizacji:** FR-033 v4 mówi „ta sama normalizacja co w FR-011a”, a FR-011a (`prd.md:140`) nie zdejmuje `r/`. Rekomendacja: zdejmować `r/` i `/r/` tylko w porównaniu z kanałem, z dopiskiem w PRD. Inaczej anchor `r/stocks` na kanale `stocks` nie byłby naruszeniem.
6. **Kanał będący nazwą aktywa** (np. przyszły r/Bitcoin): §6.4 kontra §6.3 kontraktu. Dziś teoretyczne, bo Wykop czyta tylko `gielda`. Do zapisania jako ryzyko, nie do rozstrzygania w kodzie.

Luki techniczne dla planu (nie decyzje produktowe):

- Produkcyjna wartość `REDDIT_SUBREDDITS` nie jest sprawdzona. Wytyczne podają `stocks,ValueInvesting,investing` jako przykład.
- Liczba celów na post dla Reddita na produkcji to szacunek (3,8–6,5). Rozstrzyga ją punkt 4.
- Czy dopisać funkcję normalizacji z `text/` do profilu PIT.
