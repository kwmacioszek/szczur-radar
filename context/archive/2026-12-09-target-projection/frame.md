# Frame Brief: projekcja celów po weryfikacji produkcji S-57

> Etap ustalania ram przed /10x-plan. Ten dokument rejestruje, co jest *faktycznie*
> przedmiotem problemu, oddzielone od tego, co początkowo założono.

## Zgłoszona obserwacja

Produkcja, 2026-12-09 (issue #189, runbook S-57) i 2026-12-04 (issue #184, runbook S-52):

- `GET /api/targets?period=30d` trwa 804–815 ms w przeglądarce (pierwsza próba 1255 ms); domyślne 7 dni: 180 ms.
- Część bazy to ok. 459 ms: `TARGET_STANCES` 329,5 ms (21 867 wierszy celów) i `PERIOD_COUNTS` 129,2 ms. Pozostałe ok. 350 ms leży poza `Execution Time`.
- Okno 30 dni: 14 471 ocenionych postów, 7583 klucze celów; w bazie 24 326 ocenionych postów, ok. 480 dziennie.
- Pomiar syntetyczny sprzed merge'a (20 tys. postów, 270 dziennie): okno 7776 postów, 18 144 wiersze, 401 kluczy; 72,1 + 27,5 ms w bazie, całe żądanie 224,5 ms.
- Lista postów przy 22 634 ocenionych postach: domyślne żądanie 227 ms SQL, z filtrem celu `q` 648 ms SQL.

## Początkowe ujęcie (zachowane)

- **Podana przez użytkownika przyczyna lub podejście**: koszt bierze się z liczenia przy każdym żądaniu „najnowszej oceny `ok`” i rozpakowywania celów z JSON, bez indeksu i stanu zapisanego. Lekarstwem jest projekcja z odłożonej pozycji roadmapy (`roadmap.md:483`): kolumna `latest_ok_assessment_id` w `posts` albo tabela `post_targets` z indeksem `pg_trgm`.
- **Proponowany przez użytkownika kierunek**: zrobić projekcję teraz, jako osobną zmianę `target-projection` (decyzja z #189, 2026-12-09).
- **Zawężenie przed delegowaniem**: główna obawa „nie jestem pewien” (kierował się wynikiem runbooka); miara „dziś znośnie, martwi wzrost”; zakres „także S-58 i S-59”.
- **Kierunek dopisany przez właściciela po badaniu** (odpowiedź na pytanie zawężające, dosłownie): „Nie można tego zliczyć po poprawnym nocnym przebiegu i tylko zwracać zapisaną w bazie danych informację? Bo rozumiem, że teraz jest zliczane na bieżąco. A gdyby to było w ramach każdego przebiegu — nocnego czy też uruchomionego ręcznie, i na końcu by przeliczał i wtedy by odpowiedź była bardzo szybka. Czy się mylę?”
- **Drugi kierunek dopisany przez właściciela** (w trakcie weryfikacji, dosłownie): „pytanie czy na przykład na bazie nie można utworzyć optymalnego zapytania lub procedury, żeby zwracał w miarę szybko odpowiedź? Może to pomoże zmniejszyć czas”

## Mapa wymiarów

Obserwacja może pochodzić z każdego z tych wymiarów:

1. **Odczyt oceny w bazie przy każdym żądaniu** — `LATEST_OK` szuka najnowszej oceny `ok` dla każdego posta i czyta cały `output`, `jsonb_array_elements` rozpakowuje cele. ← początkowe ujęcie
2. **Praca poza bazą, rosnąca z wierszami** — katalog czyta strumieniem wszystkie wiersze celów okna, grupuje je w Javie i sortuje nazwy, niezależnie od strony, kolejności i `q`.
3. **Co rośnie i wobec jakiej miary** — okno katalogu jest ograniczone, zliczanie listy obejmuje wszystkie ocenione posty; próg 300 ms nie jest wymaganiem.
4. **Czy „projekcja” to jeden mechanizm** — pozycja roadmapy powstała dla filtra listy; liczniki potrzebują faktów o poście, katalog i filtr faktów o celu.
5. **Model pomiaru i środowisko** (dopisany w kontroli krzyżowej) — produkcja płaci w bazie ok. 2,5 raza więcej na post niż pomiar: szersze wiersze ocen, 1 vCPU, zimna pamięć podręczna, JIT Postgresa.

## Badanie hipotez

| Hipoteza | Dowody | Werdykt |
| --- | --- | --- |
| 1. Odczyt w bazie dominuje, a projekcja z roadmapy usuwa większość czasu (początkowe ujęcie) | Baza to 56–57 % żądania (#189); przy zerowym czasie bazy zostaje ok. 350 ms. Wewnątrz bazy mechanizm się potwierdza: w planie syntetycznym skan `posts` 10 %, sonda najnowszej oceny 37 %, rozpakowanie 52 % (`targets-cost.md:38–51`). Kolumna `latest_ok_assessment_id` zostawia sondę na post, czytanie `output` i rozpakowanie. `post_targets` nie dotyka `PERIOD_COUNTS` ani `FEED_COUNTS`, bo liczą posty „z celami lub bez” (`PostRepository.java:268–270`). | SŁABE |
| 2. Istotna część czasu jest poza bazą i rośnie z wierszami | 43 % czasu na produkcji i 42–59 % w pomiarze leży poza `Execution Time`, prawie liniowo z wierszami (`targets-cost.md:20–25, 73–78`). Do SQL trafia tylko okres i zakres (`TargetCatalog.java:54`); `q`, kolejność i strona działają na całym wyniku (`TargetTally.java:101–113`). Nie ma pamięci podręcznej. Kosztu na klucz nikt nie zmierzył: 401 kluczy w pomiarze wobec 7583. | SILNE |
| 3. Zła miara i nie to żądanie rośnie | PRD: „nie ma sztywnego wymogu czasu odpowiedzi… kilkusekundowe ładowanie… jest akceptowalne” (`prd.md:327`). „Próg 300 ms to decyzja tego planu” (S-52 `plan-brief.md:80`). `FEED_COUNTS` obejmuje wszystkie ocenione posty przy każdym żądaniu (`PostRepository.java:142–146, 204`). Katalog 30 dni jest płaski od 20 do 100 tys. postów (`targets-cost.md:22, 75`). Danych nikt nie usuwa (`prd.md:328`). | SILNE, z zastrzeżeniem: katalog 30 dni to dziś najwolniejsza trasa |
| 4. „Projekcja” to nie jeden mechanizm | Pozycja roadmapy i F6 opisują zliczanie listy z rzadkim filtrem (`roadmap.md:483`, S-04 `impl-review.md:103–117`) i wymieniają `PostRepository.findMatching`, którego już nie ma. Oba warianty trzymają rozłączne fakty. Klucz celu istnieje tylko w Javie (`AnchorText.java:11–12, 36–40`); S-57 odmówił kopii w SQL (S-57 `research.md:100–104`). Przeciw: zapis oceny ma jedną ścieżkę (`PostTransitions.java:93–112`, wołaną z `ConcurrentAssessmentDispatcher.java:312`), a ocena `ok` jest niezmienna (`PostTransitions.java:74–75`). | SILNE, poza zapisem |
| 5. Pomiar nie przypomina produkcji, a czas dokłada środowisko | Zmierzone na produkcji (niżej, „Weryfikacja na produkcji”). JIT działa tylko w planie literałowym i dokłada do 90 ms w jednym zapytaniu; w planie ogólnym nie działa wcale. Wszystkie bufory są z pamięci, bez odczytów z dysku. Wiersz oceny ma ok. 1,5 kB, a nie szacowane 3,8 kB (`deploy-plan.md:292`). 97 % postów ma jedną próbę oceny. Różnicę 2,5 raza na post zostaje tłumaczyć procesor (1 vCPU, `.railway/railway.ts:56`), czego nie da się zmierzyć wprost. Generator pomiaru ma 401 kluczy wobec 7583 (`FeedScopeCostProbe.java:194`). | SŁABE jako przyczyna: środowisko nie kryje taniej dźwigni |

## Sygnały zawężające

- Miara: właściciel dwa razy odpowiedział „nie jestem pewien”; raz „dziś znośnie, martwi wzrost”. Miara nie jest ustalona.
- Zakres obejmuje kartę celu (S-58) i przegląd dnia (S-59).
- Pytanie właściciela po badaniu trafia w wymiar 2: liczenie przy każdym żądaniu, a nie brak tabeli celów.
- Szacunek wzrostu (wnioskowanie, liniowo, 480 postów dziennie): domyślna lista 300 ms ok. 21.12.2026 i 1 s ok. maja 2027; lista z `q` 1 s ok. końca grudnia 2026 i 3 s ok. maja 2027; katalog 30 dni stały przy stałej liczbie postów dziennie, ok. 1,6 s przy podwojonej; przegląd jednego dnia ok. 27 ms.
- Niezależny agent, bez podanej hipotezy, wskazał to samo źródło (czytanie najnowszej oceny każdego posta przy każdym żądaniu) i czynniki środowiska z wymiaru 5. Nic nie przeczy przeformułowaniu.

### Weryfikacja na produkcji (2026-12-09, ok. 10:55 UTC, tylko do odczytu)

Wybrana przez właściciela przed planem. Tunel `railway connect postgres --tunnel-only`, jedna transakcja `BEGIN READ ONLY … ROLLBACK`, żaden przebieg nie był w toku. Zapytania to stałe `PostRepository` z runbooków S-52 i S-57; każde `EXPLAIN (ANALYZE, BUFFERS)` trzy razy, podany zakres wyników. Przełączniki `SET LOCAL jit`, `enable_memoize` i `plan_cache_mode` działały tylko w tej transakcji.

| Zapytanie (24 326 ocenionych postów; okno 30 dni: 14 471 postów, 21 867 wierszy celów) | Literały, JIT włączony | Literały, JIT wyłączony | Plan ogólny (parametry jak z API) |
| --- | ---: | ---: | ---: |
| `TARGET_STANCES`, 30 dni | 417–424 ms | 327–357 ms | 347–372 ms |
| `PERIOD_COUNTS`, 30 dni | 105–134 ms | 107–117 ms | 114–158 ms |
| `TARGET_STANCES` + `PERIOD_COUNTS`, 7 dni (4011 wierszy celów) | 52–81 + 23–28 ms | — | 56–74 ms (same cele) |
| `FEED_COUNTS` bez filtra | 180–219 ms | 198–239 ms | 184–205 ms |
| `FEED_COUNTS` + `FEED_PAGE`, `q` = `%orlen%` | — | — | 276–387 + 202–255 ms |

- **Ustawienia i rozmiary.** PostgreSQL 18.6, `jit = on`, `jit_above_cost = 100000`, `shared_buffers` 128 MB; cała baza ma 114 MB. `assessments`: 36 MB + 13 MB TOAST, `output` średnio 596 B (37 % skompresowane pglz). 25 378 prób na 24 326 postów.
- **JIT.** Plan literałowy (koszt 122 394) kompiluje 22 funkcje bez inliningu i optymalizacji. Plan ogólny ma koszt 247 i JIT nie rusza, a czas wychodzi taki sam jak przy wyłączonym JIT.
- **Rozkład `TARGET_STANCES`, 30 dni (327 ms).** Skan `posts` 13 ms; sonda najnowszej oceny ok. 72 ms; filtr zakresu czytający `output` ok. 43 ms; rozpakowanie celów 71–91 ms; reszta to węzeł Memoize.
- **Memoize.** Planista buforuje wynik rozpakowania po całym `output`: 892 trafienia na 11 051 wywołań (8 %), 2395 wyrzuceń. Przy `enable_memoize = off` to samo zapytanie trwa 231–252 ms zamiast 300–380 ms.
- **Czasy tras po stronie serwera** (logi HTTP usługi web, 10:12–10:13 UTC; przypisanie do okresu po kolejności i rozmiarze odpowiedzi to wnioskowanie): `/api/targets` 30 dni 664–850 ms (pierwsze 1191), 7 dni 144 i 281 ms; `/api/posts` 573 ms (domyślna) i 456 ms (z `q`), po jednej próbce.
- **Poza bazą.** Przy 30 dniach zostaje ok. 200–350 ms, przy 7 dniach ok. 60–100 ms. Podziału tej części nikt nie zmierzył.

### Ustalenia właściciela po rozmowie (2026-12-09)

- **Miara: ok. 1 s czasu serwera na trasę ekranu, na rozgrzanym API, na produkcji, także przy ok. 200 tys. ocenionych postów** (ok. grudnia 2027 przy 480 dziennie). Budzenie API po uśpieniu jest poza miarą i poza tą zmianą: API zasypia przy bezczynności (`.railway/railway.ts:121`), a pierwsze żądanie po obudzeniu czekało 8,1–10,5 s (`deploy-plan.md:1804`, środowisko PR, 2026-10-26).
- **Zakres: jedna zmiana, przed S-58.** Karta celu czyta proporcje i wypowiedzi jednego celu z okresu (`roadmap.md:392`), a przegląd dnia (S-59) jeden dzień, ok. 480 postów.
- **Gotowe agregaty zostają na stole.** Dosłownie: „kurczę, nie chciałbym całkowicie z nich teraz rezygnować. Może to ustalić już na /10x-plan z fable?” Decyzja należy do planu.

## Konwencja między systemami

Wiedza ogólna, niezweryfikowana w tym projekcie: dane ładowane paczkami i często czytane dostają agregaty liczone przy ładowaniu, a wyszukiwanie po dowolnym tekście dostaje indeks na wierszach. W tym projekcie są fakty zapisywane przy zapisie (`posts.language`, `posts.channel`, liczniki przebiegu), ale miary nocne są celowo „computed again from the data each night, no stored state” (`REPOSITORY_GUIDELINES.md`, sekcja `alerts`). Zapisany wynik odczytu byłby pierwszym takim stanem w `posts/`.

## Przeformułowany (lub potwierdzony) opis problemu

> **Rzeczywisty problem, wokół którego należy planować, to**: pod jedną nazwą są dwa problemy o różnym kształcie — (A) agregaty całego zbioru liczone od zera przy każdym żądaniu, choć zmieniają się tylko wtedy, gdy przebieg zapisuje ocenę albo zmienia się dzień warszawski, oraz (B) wybiórcze czytanie po celu bez struktury do wyszukiwania — a obserwacja 0,8 s należy do (A), podczas gdy projekcja z roadmapy jest lekarstwem na (B).

- **(A)** to liczniki zakresów listy bez filtra, liczniki i wiersze katalogu dla trzech okresów oraz liczby dnia w S-59. Koszt leży w bazie i poza nią, więc sama zmiana źródła danych w bazie zostawia połowę czasu.
- **(B)** to filtr listy po `q`, rodzaju i kierunku, który rośnie bez granicy i najszybciej, oraz posty i wypowiedzi jednego celu w S-58 (dopasowanie po kluczu to wnioskowanie).
- Kierunek „zapisać zamiast liczyć” przetrwał. Nie przetrwało traktowanie projekcji jako jednego mechanizmu ani oczekiwanie, że sprowadzi katalog 30 dni pod 300 ms.

Fakty, z którymi zmierzy się pomysł „przelicz na końcu przebiegu” (bez wyboru rozwiązania):

- Ocena jest zapisywana i widoczna na liście po każdym poście, w jego własnej transakcji (`PostTransitions.java:93–112`), więc w trakcie przebiegu lista wyprzedza liczby zapisane na jego końcu.
- Przebieg przerwany przez deploy nie ma własnego końca, a jego ocenione posty zostają.
- Okresy katalogu kończą się wczoraj według kalendarza warszawskiego (`TargetPeriod.java`), więc zmieniają się o północy, przed nocnym przebiegiem.
- Liczników z filtrem nie da się przeliczyć z góry dla każdej wartości `q`.

## Pewność

**WYSOKA co do diagnozy** (po weryfikacji na produkcji; przed nią ŚREDNIA). Źródło jest zweryfikowane w kodzie, potwierdzone przez niezależnego agenta, zbieżne z pytaniami właściciela, a pomiar wykluczył tanie wyjaśnienie środowiskowe. Miara była otwarta do rozmowy z 2026-12-09 i jest ustalona (wyżej): wobec niej katalog 30 dni jest dziś na granicy (664–850 ms, raz 1191 ms), lista z filtrem celu dochodzi do niej ok. przełomu roku, a domyślna lista ok. maja 2027. Otwarte zostają:

- **Czas odczytu z zapisanych faktów.** Nikt go nie zmierzył, a od niego zależy, czy przy mierze 1 s potrzebne są gotowe agregaty.
- **Podział części poza bazą.** Wymaga profilu aplikacji na danych o kształcie produkcji.
- **Trasa listy.** Dwie próbki z logów, po jednej na wariant, więc terminy dla listy to szacunek.

## Co zmienia się dla /10x-plan

Plan nie zaczyna od wyboru między `latest_ok_assessment_id` a `post_targets`. Miara i zakres są ustalone: ok. 1 s na trasę i jedna zmiana przed S-58, obejmująca (A) i (B). Plan rozstrzyga, co zapisywać i czy potrzebne są gotowe agregaty, na podstawie pomiaru na danych o kształcie produkcji w skali ok. 200 tys. postów, a nie z dotychczasowego generatora.

Na stole są trzy kierunki, wszystkie zgodne z diagnozą; wybór należy do planu: projekcja z roadmapy, przeliczanie przy przebiegu (pierwsze pytanie właściciela) i lepsze zapytanie w bazie (drugie pytanie). Zmierzone fakty, które je różnicują:

- Sam kształt zapytania ma zapas: węzeł Memoize to ok. 1/4 czasu `TARGET_STANCES`, a `PERIOD_COUNTS` powtarza przejście po tych samych postach.
- Podłoga liczenia na bieżąco przy 30 dniach to sonda, czytanie `output` i rozpakowanie: 231–252 ms w bazie (zmierzone bez Memoize), rosnące z liczbą postów okna.
- Część poza bazą znika tylko wtedy, gdy do Javy nie trafiają wszystkie wiersze okna.
- Pamięć w procesie API ginie przy każdym uśpieniu (`.railway/railway.ts:121`), więc wynik trzymany tylko w niej nie przyspiesza pierwszego wejścia wizyty.
- Klucz celu liczy tylko Java (`AnchorText.java:11–40`), więc zapisanie go dla ok. 25 tys. istniejących ocen i po każdej zmianie reguły klucza wymaga przeliczenia w Javie. Grupowanie celów jest dziś w `TargetTally`, pod testami mutacyjnymi.
- Kierunki nie wykluczają się: agregaty można liczyć z zapisanych faktów o celach i postach zamiast z JSON ocen.

W rozmowie agent wskazał fakty zapisywane przy każdej ocenie jako rdzeń zmiany, a gotowe agregaty jako stopień nad nimi, potrzebny dopiero wtedy, gdy odczyt z zapisanych faktów nie zmieści się w mierze. To opinia, nie ustalenie: właściciel potwierdził miarę i zakres, a agregatów nie chce z góry wykluczać.

## Odniesienia

- Pliki źródłowe: `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java:117–287`, `posts/TargetCatalog.java:48–68`, `posts/TargetTally.java:54–113`, `posts/TargetPeriod.java`, `text/AnchorText.java:11–40`, `pipeline/state/PostTransitions.java:74–112`, `.railway/railway.ts:56, 121`.
- Dowody: `context/archive/2026-12-07-target-catalog/evidence/targets-cost.md`, `context/archive/2026-12-02-investment-posts-by-default/evidence/feed-scope-cost.md`, `context/archive/2026-10-12-filter-by-assessment/reviews/impl-review.md` (F6), `context/deployment/deploy-plan.md` (sekcje S-52 i S-57), issue #184 i #189.
- Wymagania i miara: `context/foundation/prd.md:327–328`, `context/foundation/roadmap.md:390–413, 483`, `context/deployment/deploy-plan.md:1804` (czas budzenia API).
- Ustawienia JIT: dokumentacja PostgreSQL 18 (`jit` domyślnie `on`, `jit_above_cost` 100 000, `jit_inline_above_cost` 500 000), potwierdzone na produkcji.
- Surowe wyniki weryfikacji (plany, generator zapytań) są tylko w katalogu roboczym sesji, nie w repozytorium; nie zawierają treści postów ani sekretów.
- Powiązane badania: brak `research.md` w tej zmianie.
- Zadania badawcze: czterej agenci hipotez (wymiary 1–4) i jeden niezależny agent kontroli krzyżowej; narzędzie TaskCreate nie było dostępne w tej sesji.
