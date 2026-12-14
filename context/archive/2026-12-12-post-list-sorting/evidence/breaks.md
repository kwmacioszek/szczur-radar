# Złamania tekstów „od najstarszych” (faza 1, kryterium 1.5)

2026-12-13, `/10x-goal-implement`, lokalnie (Postgres 18 z Testcontainers na OrbStack). Każde złamanie było edycją tylko w worktree `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java`, po której plik wrócił do wersji ze stagingu (`git checkout --`).

## 1. Jedna kolumna `DESC`

Zmiana: `FEED_IDS_OLDEST` = `… ORDER BY p.published_at ASC, p.id DESC …` (remis przez `id` w złą stronę).

- `./mvnw -B test -Dtest=PostRepositoryQueriesTest` — czerwony: `theFeedsPageWithoutATargetConditionOldestFirstIsTheSameTextAscending`, `eachPageOldestFirstDiffersFromItsTextNewestFirstOnlyInTheOrder` (2 z 7).
- `./mvnw -B verify -Dtest=NONE -Dit.test='PostRepositoryIT#aFeedPageOldest*'` — czerwony: `aFeedPageOldestFirstIsTheReverseWithTiesByTheSmallestIdAndTheSameCounts` (remis publikacji daje zły porządek pozycji).

## 2. Końcowy `ORDER BY` z `DESC`

Zmiana: `PAGE_END_OLDEST` i `SEARCH_PAGE_END_OLDEST` = `… ORDER BY page.published_at DESC, page.id DESC` (identyfikatory strony dobre, dociągnięte posty w złej kolejności).

- `PostRepositoryQueriesTest` — czerwony (3 z 7).
- `PostRepositoryIT` — czerwony: `eachSearchTextGivesThePageAndTheCountsOfThePostsWithEveryWord` (pętla po `PostOrder`, trzy teksty wyszukiwania) i `aFeedPageOldestFirstIsTheReverseWithTiesByTheSmallestIdAndTheSameCounts` (2 z 22).
- `PostsApiIT#oldestFirst*` — czerwony: `oldestFirstIsTheReverseOfTheDefaultOrderOnEveryPageWithTheSameCounts`.

Po obu złamaniach `git diff --quiet` na pliku: czysto.
