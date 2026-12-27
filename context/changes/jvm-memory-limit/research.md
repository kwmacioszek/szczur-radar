---
date: 2026-12-20T12:50:01+01:00
researcher: Claude (Opus 5.5)
git_commit: 78fa566ea23df70e6af02ff5839f5bb26b284d82
branch: feature/jvm-memory-limit
repository: szczur-radar
topic: "Ograniczenie pamięci JVM w szczur-radar-api na podstawie pomiaru (#229)"
tags: [research, szczur-radar-api, Dockerfile, JVM, G1, SerialGC, railway, memory]
status: complete
last_updated: 2026-12-20
last_updated_by: Claude (Opus 5.5)
---

# Research: ograniczenie pamięci JVM w szczur-radar-api na podstawie pomiaru (#229)

**Date**: 2026-12-20T12:50:01+01:00
**Researcher**: Claude (Opus 5.5)
**Git Commit**: `78fa566e` (`main` z #228, wdrożony w produkcji jako `614995c0`)
**Branch**: `feature/jvm-memory-limit`
**Repository**: szczur-radar

## Research Question

Jak ograniczyć pamięć JVM w `szczur-radar-api`, żeby była przewidywalna i zabezpieczona przed skokami? Cel nie jest oszczędnościowy: API śpi przez większość doby, ok. 0,8 GiB·h/dobę, czyli ok. 0,35 USD/mies. (#229). Do ustalenia:

1. gdzie ustawić flagi: `ENTRYPOINT` w `Dockerfile` czy `JAVA_TOOL_OPTIONS`;
2. który GC: SerialGC czy G1 z oddawaniem pamięci, i jak to wpływa na czas przebiegu oraz start po uśpieniu;
3. jak zmierzyć stertę (`-Xlog:gc`, `jcmd` w obrazie JRE);
4. co zajmuje pamięć poza stertą i czy warto to ograniczać;
5. jaki limit ustawić i co przy dużej nocy (1000+ postów).

Zmiana ma dwa kroki: (a) log GC i pomiar przez kilka nocy w produkcji plus jeden przebieg w PR env, (b) limit ustalony z pomiaru. Gotowe, gdy limit wynika z pomiaru, noc w produkcji przechodzi bez OOM, pamięć API w spoczynku jest niższa niż 553 MB, a dowody leżą w folderze zmiany.

## Summary

- **Zajętości sterty nikt jeszcze nie zmierzył** (raport historii, sekcja „Historical Context”). W planach są tylko dwa pomiary flag (`PrintFlagsFinal`, 2026-10-06 i 2026-10-21). Nie ma logu GC, rozbicia RSS ani NMT, a w logach z ostatnich 7 dni nie ma `OutOfMemory` (RailQL, poniżej).
- **Produkcja pokazuje, że G1 bez ustawień nie oddaje pamięci.** Noc 18.12 (ciepły proces): pamięć kontenera rosła od 574 MiB o 00:30 do 698 MiB i stała tak do 02:30, już po przebiegu. Noc 16.12 (zimny start 00:31, 879 pobranych postów, 506 nowych): 869 MiB w pierwszych minutach, potem 780–790 MiB do uśpienia. JDK 25 dopasowuje rozmiar sterty G1 tylko w pauzach Remark i Full GC; `G1PeriodicGCInterval` domyślnie jest wyłączony (dokumentacja Oracle JDK 25 i eksperyment lokalny, punkt 2).
- **SerialGC nie pasuje do celu.** Lokalnie zatrzymał „wysoką wodę” (stara generacja w 99% śmieci po szczycie 300 MB), bo bez Full GC nie zwraca pamięci. Jego przewaga w pamięci natywnej to ok. 5 MB RSS w spoczynku przy tej samej stercie (lokalnie, arm64). Czas startu jest taki sam jak w G1.
- **Rekomendacja techniczna do planu:** zostać przy G1, ale nazwać go jawnie i ograniczyć: `-XX:+UseG1GC -Xmx<limit> -XX:G1PeriodicGCInterval=<ms> -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -Xlog:gc`. Lokalnie (arm64, bez nocnego obciążenia) `-Xmx512m` z tymi progami dało `44M->44M(68M)` i RSS ok. 280 MB.
- **Flagi powinny być w `ENTRYPOINT` (`Dockerfile`).** `JAVA_TOOL_OPTIONS` JVM czyta przed wierszem poleceń, a wygrywa ostatnia wartość. Zmienna nie nadpisze więc flagi ustawionej w `ENTRYPOINT`, a dwa różne GC kończą start błędem „Multiple garbage collectors selected” (eksperyment w kontenerze). Ponadto zmienna jest w `variables.ignore` (`.railway/railway.ts:331`), więc IaC jej nie ustawi: to ręczny krok w każdym środowisku.
- **`ENTRYPOINT` nie obejmuje `migrate` ani poleceń operatora.** Railway pre-deploy uruchamia `java -jar target/szczur-radar-api.jar migrate` (`.railway/railway.ts:118`), a CI robi to samo przez `--entrypoint java` (`.github/workflows/ci.yml:303-310`). To osobne, krótkie procesy. Polecenia operatora przez `railway ssh` to drugi JVM w tym samym kontenerze, z domyślnymi 25% limitu (ok. 477 MiB sterty max). Po ograniczeniu serwera jest dla niego więcej miejsca, nie mniej.
- **Pomiar:** `-Xlog:gc` pisze na stdout, czyli do logów Railway. Format to `przed->po(zajęte)`, a żywe dane najlepiej oddają linie Remark i okresowego GC. Railway trzyma logi przez **7 dni** (ostrzeżenie `W_RANGE_CLAMPED` w RailQL), więc linie GC trzeba eksportować do `evidence/` na bieżąco. Obraz JRE nie ma `jcmd` ani `jstat` (sprawdzone: `ls /opt/java/openjdk/bin`). Działa minimalny klient attach w perlu (`evidence/jattach.pl`), ale tylko lokalnie; na Railway nie jest sprawdzony.
- **Pamięć poza stertą to ok. 200–250 MB** (NMT lokalnie, arm64): metaspace ok. 80 MB, code cache 22–34 MB, symbole ok. 20 MB, CDS ok. 13 MB, stosy wątków 3–4 MB. Limity `MaxMetaspaceSize`, `ReservedCodeCacheSize` i `Xss` to rezerwacje albo sufity: nie obniżają RSS, a zbyt niskie wyłączają JIT albo rzucają OOM. Bufory direct są pomijalne: w zależnościach nie ma Netty, a kod nie woła `allocateDirect`.
- **Limit:** kod sugeruje, że noc trzyma na stercie najwyżej kilkadziesiąt MB danych przebiegu. To wniosek z kodu, nie pomiar: surowe bajty postów żyją przez cały przebieg (`RunSequence.java:105-108`, `SourcePost.java:27-29`), a w locie jest 4 równoległych wywołań LLM. Lokalnie żywe dane po GC to 45–110 MB, ale bez nocnego obciążenia. Wartość `-Xmx` musi wyjść z kroku (a).

## Detailed Findings

### 1. Gdzie flagi: `Dockerfile` czy `JAVA_TOOL_OPTIONS`

- **Stan obecny.** Jedyna flaga JVM w repozytorium to `-XX:MaxRAMPercentage=75` w `ENTRYPOINT` (`szczur-radar-api/Dockerfile:25`). Nie ma `Xmx`, `Xss`, `UseSerialGC`, `UseG1GC`, `Xlog`, NMT, `MaxMetaspaceSize`, `ReservedCodeCacheSize` ani `MaxDirectMemorySize` poza dokumentami w `context/` (przeszukano kod, IaC i CI).
- **Pierwszeństwo flag** (eksperyment w `eclipse-temurin:25-jre-noble`):
  - `-Xmx` wygrywa z `MaxRAMPercentage` niezależnie od kolejności;
  - `JAVA_TOOL_OPTIONS` jest czytane przed wierszem poleceń, a wygrywa ostatnia wartość: `JTO=-Xmx300m` i w wierszu `-Xmx512m` daje 512 MB;
  - `JTO=-Xmx300m` przy samym `MaxRAMPercentage=75` w wierszu daje 300 MB;
  - inny GC w `JTO` niż w wierszu kończy start błędem.
  Wniosek: przy flagach w `ENTRYPOINT` zmienna nadal może **dodać** flagę albo podać `-Xmx`, gdy `ENTRYPOINT` ma tylko `MaxRAMPercentage`. Nie może **zmienić** flagi, którą `ENTRYPOINT` już ustawia. Flagi „manageable” (`G1PeriodicGCInterval`, `Min/MaxHeapFreeRatio`) można zmieniać w działającym procesie przez `VM.set_flag` (sprawdzone lokalnie).
- **`JAVA_TOOL_OPTIONS` w IaC** jest w `variables.ignore` (`.railway/railway.ts:305-331`, decyzja S-14 w `context/archive/2026-10-18-safe-deploy-gate/plan.md:258-269`). IaC ani go nie ustawia, ani nie usuwa: wartość jest ręczna, osobna dla produkcji i każdego PR env, i nie przechodzi przez przegląd PR-a. JVM wypisuje „Picked up JAVA_TOOL_OPTIONS…” na stderr.
- **Zasięg `ENTRYPOINT`:**
  - serwer: produkcja, PR env, CI `api-container-smoke` („Run server”, `.github/workflows/ci.yml:311-317`);
  - **nie** pre-deploy `migrate`: Railway uruchamia go poleceniem `.railway/railway.ts:118`, które zastępuje `ENTRYPOINT`, a CI odtwarza to przez `--entrypoint java` (`ci.yml:303-310`);
  - **nie** polecenia operatora przez `railway ssh`, które startują własny `java -jar …` (`szczur-radar-api/README.md:186-189`).
- **CI bez limitu pamięci.** Kontener `api-container-smoke` startuje bez `--memory` i `--cpus` (`ci.yml:313-317`), więc dziś JVM liczy 75% pamięci runnera i wybiera GC z jego ergonomii. Jawne `-Xmx` i `-XX:+UseG1GC` dają w CI te same flagi co w Railway. Dodanie `--memory 2g --cpus 2` to osobny wybór dla planu.
- **Rekomendacja:** stałe flagi w `ENTRYPOINT`, czyli w kodzie i w przeglądzie, z jednym źródłem prawdy, jak w decyzji z 2026-10-04 (`context/archive/2026-10-04-api-docker-image/plan-brief.md:23`). Nie łączyć `MaxRAMPercentage` z `-Xmx`, bo `-Xmx` i tak wygrywa. `JAVA_TOOL_OPTIONS` zostaje na awaryjne dodanie flagi, której `ENTRYPOINT` nie ustawia.

### 2. GC: SerialGC czy G1 z oddawaniem pamięci

- **Ergonomia JDK 25** (Oracle GC Tuning Guide 25, „Ergonomics”; sprawdzone `PrintFlagsFinal` na linux/amd64):

  | Limity | Wybrany GC |
  | --- | --- |
  | 2 CPU / 2 GB | G1 (`MaxHeapSize` 1432 MiB, `InitialHeapSize` ok. 30 MiB, `ParallelGCThreads=2`, `ConcGCThreads=1`) |
  | 2 CPU / 1792 MB | G1 |
  | 2 CPU / 1791 MB | Serial |
  | 1 CPU / 2 GB | Serial |

  G1 jako domyślny w każdym środowisku to JEP 523, dostarczony w JDK 27, nie w 25. Wniosek: bez jawnego `-XX:+UseG1GC` zmniejszenie `API_LIMITS` poniżej 1792 MB albo do 1 CPU po cichu przełączy GC na Serial.
- **Oddawanie pamięci w G1 (JDK 25).**
  - G1 zmienia rozmiar sterty tylko w pauzach Remark i Full GC, według `MinHeapFreeRatio`/`MaxHeapFreeRatio` (domyślnie 40/70) (Oracle „Garbage-First Garbage Collector”, JDK 25).
  - `GCTimeRatio=12` sprawia, że sterta szybko rośnie od małego początkowego rozmiaru.
  - Test lokalny: 300 MB żywych danych, potem zwolnione. Domyślnie zajęte zostało 605 MB przy ok. 1 MB użytych. Z `-XX:G1PeriodicGCInterval=5000` przyszedł Remark `1M->1M(10M)`.
  - Okresowy GC (JEP 346, JDK 12) jest domyślnie wyłączony (`0`). Gdy przez zadany czas nie było GC, uruchamia cykl współbieżny.
  - W prawdziwej aplikacji sam okresowy GC zostawił `48M` użytych w `167–170M` zajętych (przez `MaxHeapFreeRatio=70`). Z `-Xmx512m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30` było `44M->44M(68M)` i RSS ok. 280 MB (lokalnie, arm64, po rozgrzaniu, bez przebiegu).
  - Oddawanie pamięci przez G1 przy młodych kolekcjach (JDK-8238687) weszło do JDK 26 i nie ma go w 25u. „Automatic Heap Sizing for G1” to szkic bez wydania.
- **Produkcja potwierdza „zapadkę”.** Noc 18.12 (`metric railway.memory.usage{service=szczur-radar-api} | sum | to MiB`, krok 300 s): 574 MiB do 00:30, potem 655 → 698 MiB do ok. 01:30 i 697,7–697,8 MiB do 02:30, choć przebieg skończył się wcześniej. Noc 16.12 (krok 120 s): 621 → 869 MiB tuż po zimnym starcie 00:31, potem 780–790 MiB aż do uśpienia ok. 01:43. Pamięć rośnie i nie spada, co zgadza się z G1 bez Remarku i bez okresowego GC. To wniosek: sterty samej nie zmierzono.
- **SerialGC (JDK 25)** nie ma okresowego GC. Starą generację zmniejsza tylko po Full GC. Test lokalny: po szczycie 300 MB `Tenured total 309348K, used 308376K` przez 20 s, same młode GC `309M->301M(311M)`. Wysoka woda nocy zostałaby więc w RSS do następnego Full GC, czyli wbrew celowi „mniej w spoczynku”.
- **Narzut natywny G1 vs Serial:**
  - NMT „GC”: G1 38–41 MB, Serial 1 MB. Ok. 32 MB z tego w G1 to stos znakowania, nietknięty: `Rss 0 kB` w `/proc/1/smaps`.
  - Przy tej samej, wstępnie dotkniętej stercie 256 MB: RSS G1 507 MB, Serial 502 MB (lokalnie, arm64).
  - Pod nocnym obciążeniem G1 dotknie więcej (remembered sets, znakowanie). Szacunek to kilka–kilkanaście MB, **niezmierzony**.
- **Czas startu** (lokalnie, arm64, 4 starty): G1 4,74–5,06 s, Serial 4,67–4,81 s, G1 z `-Xmx512m` 4,69–5,20 s. Różnica mieści się w rozrzucie. W produkcji starty 13–17.12 zajmowały 6,1–8,8 s (RailQL `logs{service=szczur-radar-api "Started SzczurRadarApiApplication"}`; dwa starty 14.12 przy wdrożeniu, 14,9 i 16,3 s, są poza zakresem typowego budzenia, `deploy-plan.md:1805`).
- **Czas przebiegu.** Przebieg czeka na I/O: wywołania LLM trwają sekundy, a pauzy GC milisekundy. Pula LLM ma `PIPELINE_LLM_CONCURRENCY` wątków, domyślnie 4 (`pipeline/assess/AssessmentPool.java:26-34`). Żaden z GC nie powinien więc zmienić czasu przebiegu w mierzalny sposób. To ocena, nie pomiar pod obciążeniem.
- **Czy okresowy GC zatrzyma usypianie?** W #229 ustalono, że usypianie blokował ruch sieciowy od sondy Railway, a ruch do Postgresa go nie blokuje. GC nie wysyła ruchu sieciowego, więc nie powinien blokować usypiania. To wniosek: kryterium usypiania Railway nie zostało tu sprawdzone w dokumentacji.
- **Opcjonalnie:** `-XX:TrimNativeHeapInterval=<ms>` (od JDK 22, tylko glibc) okresowo przycina areny malloc. Wpływu na tę aplikację nie zmierzono.

### 3. Jak zmierzyć stertę

- **`-Xlog:gc`** domyślnie pisze na stdout, a stdout trafia do logów Railway. Przykładowe linie z JDK 25:

  ```
  [0.156s][info][gc] GC(0) Pause Young (Normal) (G1 Evacuation Pause) 15M->2M(32M) 1.443ms
  [1.371s][info][gc] GC(15) Pause Remark 19M->19M(60M) 2.267ms
  [90.157s][info][gc] GC(50) Pause Young (Prepare Mixed) (G1 Periodic Collection) 102M->50M(170M) 29.451ms
  ```

  Odczyt `przed->po(zajęte)`:
  - po młodej kolekcji „po” zawiera jeszcze śmieci starej generacji, więc to górne oszacowanie;
  - żywe dane najlepiej oddają Remark i Full GC;
  - z okresowym GC Remark przychodzi też w ciszy.

  Podsumowanie przy wyjściu ma w JDK 25 tag `gc,exit` (`-Xlog:gc,gc+exit` albo `-Xlog:gc*`), a `gc+heap+exit` nic nie wypisuje. Czy Railway przy usypianiu kończy proces łagodnie (SIGTERM, więc podsumowanie się wypisze), **nie sprawdzono**.
- **Zapytanie RailQL** do zbierania linii: `logs{service=szczur-radar-api "Pause"}`. Retencja logów to 7 dni (ostrzeżenie `W_RANGE_CLAMPED`), metryk pamięci 90 dni. Dowody z logu GC trzeba zapisywać do `evidence/` przed upływem 7 dni.
- **`jcmd` i `jstat` nie ma w obrazie.** `ls /opt/java/openjdk/bin` w `eclipse-temurin:25-jre-noble` pokazuje `java jfr jrunscript jwebserver keytool rmiregistry`. `java --list-modules` nie ma `jdk.jcmd` ani `jdk.attach`. W obrazie nie ma też curl, wget, pythona ani nc. Potwierdza to założenie z `context/archive/2026-10-20-ops-docs-debt/plan.md:60`.
  - **Klient attach w perlu:** `evidence/jattach.pl`, 14 linii, protokół attach HotSpot v1; obraz ma tylko `perl-base`.
    - Lokalnie w prawdziwym obrazie zwrócił `VM.native_memory`, `GC.heap_info` i `VM.flags`, a `VM.set_flag G1PeriodicGCInterval 60000` zadziałało.
    - Musi działać jako uid JVM (999, `app`) albo root.
    - `railway ssh` działa jako root (`szczur-radar-api/README.md:274`). Czy HotSpot przyjmie root jako klienta attach, i czy da się tam wgrać plik, **nie sprawdzono na Railway**.
  - Lokalnie działa też sidecar JDK: `docker run --pid=container:<c> -u 999 eclipse-temurin:25-jdk-noble jcmd 1 …`.
- **NMT** (`-XX:NativeMemoryTracking=summary`): Oracle podaje spadek wydajności o 5–10%, a w tym teście sam narzut śledzenia wyniósł 7 MB. Wynik czyta `jcmd` albo, przy wyjściu, `-XX:+UnlockDiagnosticVMOptions -XX:+PrintNMTStatistics` (flaga diagnostyczna w 25). Lepiej użyć go w jednym przebiegu w PR env niż w produkcji.
- **Brak innej drogi bez restartu.** Aplikacja nie ma actuatora (brak startera w `pom.xml`), więc nie ma `/actuator/metrics`.

### 4. Pamięć poza stertą

Domyślne wartości sprawdzono `PrintFlagsFinal` (amd64), a zajętość NMT w prawdziwej aplikacji (arm64, po starcie i 3000 lekkich zapytaniach):

| Ustawienie | Domyślnie | Rezerwacja czy RSS | Zajęte w tej aplikacji |
| --- | --- | --- | --- |
| `ThreadStackSize` (`-Xss`) | 1024 KB (x64; aarch64 2048 KB) | rezerwacja, liczą się dotknięte strony | 34–40 wątków, ok. 3–4 MB |
| `ReservedCodeCacheSize` | 240 MB | rezerwacja, rośnie na żądanie | 22–34 MB, w nocy urośnie; za mało, to „CodeCache is full” i JIT wyłączony |
| `MaxMetaspaceSize` | bez limitu | tylko sufit | ok. 79–80 MB (ok. 20,5 tys. klas), class space 14–15 MB |
| `MaxDirectMemorySize` | 0 = ok. max sterty | na żądanie | NMT „Other” < 1 MB w spoczynku |

- Do tego symbole ok. 20 MB i CDS ok. 13 MB. **Razem poza stertą ok. 200–250 MB** (NMT zajęte minus sterta: 436 − 220 = 216 MB w przebiegu z domyślnym G1). Wniosek: limity z tej tabeli nie obniżą RSS. `MaxMetaspaceSize` mógłby co najwyżej zamienić wyciek klas w `OOM: Metaspace`.
- **Wątki aplikacji** (raport kodu, wszystkie platformowe; nie ma wątków wirtualnych, `@Async` ani `@Scheduled`):
  - `pipeline-llm-N`: stała liczba `PIPELINE_LLM_CONCURRENCY` (`AssessmentPool.java:26-34`, kolejka bez limitu);
  - `pipeline-run` (`PipelineRunService.java:136-137`);
  - `pipeline-watchdog` (`RunWatchdog.java:61-62`);
  - `operator-alerts` (`OperatorAlertQueue.java:160-161`, kolejka 20);
  - wątek sprzątania Spring Session JDBC, `cleanupCron` co minutę; nazwa wątku z pliku klasy, nie z działającego procesu;
  - wątki bibliotek: Tomcat tworzy wątki na żądanie (domyślnie do 200; brak `server.tomcat.*` w `application.properties`), Hikari (10 połączeń domyślnie) i klienty HTTP.
- **Klienty HTTP:**
  - JDK `HttpClient`: Wykop (`sources/wykop/WykopApiClient.java:102`), Reddit (`sources/reddit/RedditApiClient.java:89`), ntfy (`alerts/NtfyAlerts.java:70`), DeepSeek przez `RestClient` (`llm/deepseek/DeepSeekClient.java:78-81`);
  - OkHttp: OpenRouter, w produkcji przez openai-java, dwa klienty (`llm/openrouter/OpenRouterClient.java:119-128`), i Gemini.
  - W zależnościach nie ma Netty (sprawdzono `pom.xml` i `~/.m2`). Kod nie woła `allocateDirect`, więc direct memory to tylko bufory tymczasowe NIO/SSL i Tomcata. Pod obciążeniem nie sprawdzono.

### 5. Jaki limit i co przy dużej nocy

- **Co przebieg trzyma na stercie** (wniosek z kodu, niezmierzony):
  - **Pobieranie.** Strony Wykopu po 50 elementów, do 200 stron (`sources/wykop/WykopRepository.java:48,51`). Każde ciało strony to cały `String` (`sources/transport/HttpRetry.java:120`), a każdy element dnia jest trzymany jako drzewo `JsonNode` z `WykopItem` w `LinkedHashMap` (`WykopRepository.java:159,190`). Reddit: strony po 100, do 50 stron na subreddit (`RedditRepository.java:47,50`).
  - **Surowe bajty przez cały przebieg.** `SourcePost` niesie `byte[] raw` (`sources/SourcePost.java:27-29`). `RunSequence.range` trzyma `FetchedBatch` od pobrania do `summarize` (`pipeline/flow/RunSequence.java:105-108`). Surowe bajty wszystkich pobranych postów żyją więc przez cały krok oceny (49 min w nocy 18.12). Przy ok. 1000 postów po kilka KB to kilka MB.
  - **Ocena.** Jedno zadanie i jeden `Future` na post na cały przebieg (`ConcurrentAssessmentDispatcher.java:189-232`). W locie jest ok. `PIPELINE_LLM_CONCURRENCY` promptów i odpowiedzi; odpowiedź OpenRouter jest czytana w całości, „kilka KB” (`llm/openrouter/OpenRouterRawResponse.java:63-65`).
  - **Odczyt.** Katalog celów strumieniuje wiersze (fetch size 500, `posts/PostRepository.java:604-628`), ale `TargetTally` buduje cały agregat okresu w pamięci (`posts/TargetTally.java:65,349`). Okres to najwyżej 30 dni (`posts/TargetPeriod.java:21`). Lista i wyszukiwanie mają `LIMIT`, `size ≤ 100` (`config/PageLimits.java:13`).
- **Skala przy dużej nocy.** Dane przebiegu rosną liniowo z liczbą pobranych postów, po kilka KB na post, czyli przy 1000+ postów kilka–kilkanaście MB (wniosek). Liczba równoległych wywołań LLM nie zależy od liczby postów. Noc 16.12 (879 pobranych, zimny start) miała wyższy szczyt kontenera (869 MiB) niż noc 18.12 (498 postów, 698 MiB). To jednak pamięć zajęta przez G1 bez limitu, nie żywe dane: przy `MaxHeapSize` 1432 MiB i `GCTimeRatio=12` G1 rośnie chętnie.
- **Reguła „co najmniej 2× szczyt sterty po GC z nocy”.** Pod nią potrzebny jest szczyt z pomiaru. Lokalne 45–110 MB żywych danych bez przebiegu daje tylko dolne oszacowanie. Żeby zmierzyć dużą noc przed limitem, w PR env można uruchomić przebieg zakresu kilku dni przez `POST /api/admin/pipeline-runs`. Ile postów da taki przebieg i ile kosztują jego wywołania LLM, trzeba ustalić w planie.
- **Drugi JVM w tym samym kontenerze.** Polecenia operatora (`create-user`, `reset-password`) przez `railway ssh` liczą 25% tego samego cgroup, ok. 477 MiB sterty max, i uruchamiają się obok serwera. Jedyny zapis pamięci z produkcji w historii („0,54 z 2 GB”, `context/deployment/deploy-plan.md:662`) pochodzi właśnie z takiego startu. Ograniczenie serwera zwiększa zapas dla tego procesu.
- **Co przy OOM.** Dziś nic go nie obsługuje (brak `-XX:+ExitOnOutOfMemoryError`). `RunWatchdog` buduje alarm w `catch (Throwable)` i przy OOM może rzucić drugi raz (`context/foundation/roadmap.md:496`, odłożone). Czy przy OOM wyłączyć JVM, co przerwie przebieg i odda go do odzyskiwania przy starcie, i jak Railway restartuje wtedy API, to otwarte pytanie dla planu.

## Code References

- `szczur-radar-api/Dockerfile:22-25`: komentarz i `ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", …]`
- `.railway/railway.ts:55-57`: `limits()` i `API_LIMITS = limits(2, 2_000_000_000)`
- `.railway/railway.ts:100-104,118,121`: brak `start`, pre-deploy `migrate` zastępuje `ENTRYPOINT`, `sleepApplication: true, limitOverride: API_LIMITS`
- `.railway/railway.ts:305-331`: `variables.ignore` z `JAVA_TOOL_OPTIONS`
- `.github/workflows/ci.yml:303-310`: `migrate` przez `--entrypoint java` (jak Railway)
- `.github/workflows/ci.yml:311-317`: serwer bez `--memory` i `--cpus`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/assess/AssessmentPool.java:26-34`: pula LLM `PIPELINE_LLM_CONCURRENCY` (domyślnie 4), wątki platformowe
- `szczur-radar-api/src/main/java/pl/szczurradar/api/pipeline/flow/RunSequence.java:105-108`: `FetchedBatch` żyje do `summarize`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/sources/SourcePost.java:27-29`: `byte[] raw` w każdym poście
- `szczur-radar-api/src/main/java/pl/szczurradar/api/sources/transport/HttpRetry.java:120`: `BodyHandlers.ofString`, cała strona jako `String`
- `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/TargetTally.java:65,349`: agregat okresu w pamięci
- `szczur-radar-api/README.md:186-189,271-274`: `railway ssh` (root) i opis `ENTRYPOINT`
- `context/changes/jvm-memory-limit/evidence/jattach.pl`: klient attach HotSpot w perlu (sprawdzony lokalnie)

## Architecture Insights

- **Jeden obraz, jedno źródło flag.** Decyzja z 2026-10-04 to ten sam start lokalnie, w CI i w Railway, bez komendy startowej w IaC (`context/archive/2026-10-04-api-docker-image/plan-brief.md:23`, `.railway/railway.ts:100-104`). Flagi w `ENTRYPOINT` są z nią zgodne. `JAVA_TOOL_OPTIONS` jest wyjątkiem, celowo nieśledzonym przez IaC.
- **Pre-deploy i polecenia operatora to inne procesy.** Mają własne ustawienia pamięci (domyślne 25%) i zmiana `ENTRYPOINT` ich nie dotyczy. Plan nie powinien obiecywać, że `migrate` dostanie te same flagi.
- **Restart API przerywa przebieg.** Zmiana obrazu to wdrożenie, a zmiana zmiennej bez `--skip-deploys` też je wywołuje (`context/deployment/deploy-plan.md:99-101`). Obowiązuje strażnik wdrożeń i zakaz merge'u 00:30–01:30 UTC (`REPOSITORY_GUIDELINES.md`, Deployment; `deploy-plan.md:960`). Każdy krok (a) i (b) to osobne wdrożenie produkcji.

## Historical Context (from prior changes)

- `context/archive/2026-10-04-api-docker-image/research.md:73,101,121` i `plan-brief.md:23,28`: wybór `MaxRAMPercentage=75` w `ENTRYPOINT` („zmierz zamiast zgadywać”), dodatkowe flagi przez `JAVA_TOOL_OPTIONS`. **Obowiązuje.** Ta zmiana rozwija tamtą decyzję, nie zmienia jej.
- `context/archive/2026-10-04-api-docker-image/change.md:20` (2026-10-06, PR env): limit ok. 954 MiB, sterta ok. 716 MiB, SerialGC. **Historyczne.** Limit w produkcji to dziś 2 GB.
- Commit `002da672` (2026-10-12, PR #52): `API_LIMITS` 2 vCPU / 2 GB, wybór operatora z powodów kosztowych, bez uzasadnienia wydajnościowego. **Obowiązuje** (`.railway/railway.ts:57`).
- `context/deployment/deploy-plan.md:114-128` (tabela „Memory, build and cold start”, 2026-10-21). Werdykt dla każdego wiersza:
  - limit pamięci 1907 MiB, 2 CPU, max sterta 1432 MiB, G1: **nadal prawdziwe**;
  - rozmiar obrazu i czas budowania (2026-10-06): **niesprawdzone**;
  - start 7,9–8,3 s (2026-10-06): **nieaktualne**, w grudniu starty to 6,1–8,8 s (RailQL powyżej);
  - pierwsze zapytanie po uśpieniu ok. 9,6–10,5 s: **niesprawdzone** w tym badaniu.
- `context/archive/2026-10-20-ops-docs-debt/plan.md:60`: „obraz JRE bez `jcmd`”. **Potwierdzone** w tym badaniu.
- `context/foundation/roadmap.md:497` (odłożone): krótszy start przez `JAVA_TOOL_OPTIONS` (`TieredStopAtLevel=1`, `UseSerialGC`), Spring AOT i AOT cache JDK 25. To jedyna wcześniejsza wzmianka o SerialGC jako świadomej fladze. Badanie pokazało, że SerialGC nie skraca startu tej aplikacji (punkt 2). AOT cache skrócił lokalnie start z 4,20–4,29 s do 2,19–2,81 s bez zmiany RSS. Wymaga jednak rozpakowanego jara, treningu z bazą danych i przebudowy przy każdej aktualizacji Temurin (Spring Boot „AOT cache”, JEP 483/514/515). To osobna zmiana, poza tą.
- Issue #229: przyczyną braku usypiania od 17.12 był błąd wdrożenia „continuous healthcheck” po stronie Railway, naprawiony wdrożeniem `614995c0`. Pamięć w spoczynku po wdrożeniu `78fa566`: ok. 553 MB. Na koszt bardziej wpływa Postgres niż API.

## Related Research

- `context/archive/2026-10-04-api-docker-image/research.md`: obraz API i ergonomia JVM
- `context/archive/2026-10-17-post-mvp-pipeline-audit/research.md:102` (C13): nieaktualna tabela JVM
- `context/archive/2026-10-18-safe-deploy-gate/research.md:109,113`: `JAVA_TOOL_OPTIONS` poza IaC

## Open Questions

1. **Szczyt żywej sterty w nocy w produkcji.** Nieznany, mierzy go krok (a). Od niego zależy `-Xmx`.
2. **Wartości do ustalenia w planie:**
   - wstępny `-Xmx` na czas pomiaru: zostawić obecne 1432 MiB (sam log GC i jawny G1, bez zmiany zachowania) czy od razu zachowawczy limit, np. 768 MiB;
   - okres `G1PeriodicGCInterval`;
   - czy dodać `-XX:+ExitOnOutOfMemoryError`.
3. **Pomiar dużej nocy w PR env.** Jaki zakres dni da 1000+ postów, ile kosztują te wywołania LLM, i czy przebieg kilku dni w PR env jest dozwolony bez dodatkowej zgody (REPOSITORY_GUIDELINES dopuszcza prawdziwe wywołania w PR env).
4. **Usypianie i kończenie procesu.** Czy Railway kończy proces przy usypianiu łagodnie (wtedy przyjdzie podsumowanie `gc,exit`) i czy jego kryterium usypiania na pewno nie liczy aktywności CPU (np. okresowego GC). Nie sprawdzono w dokumentacji Railway.
5. **Attach na Railway.** Czy `evidence/jattach.pl` zadziała przez `railway ssh` (root) w produkcji albo w PR env. Do sprawdzenia w PR env, nie jest warunkiem: log GC wystarcza do kroku (b).
6. **Liczby z x86_64.** Lokalne pomiary RSS, NMT i startu pochodzą z arm64 (Apple silicon). Wartości bezwzględne na Railway będą inne.
7. **CI `api-container-smoke`.** Czy dodać `--memory 2g --cpus 2`, żeby CI startował z limitami Railway.
