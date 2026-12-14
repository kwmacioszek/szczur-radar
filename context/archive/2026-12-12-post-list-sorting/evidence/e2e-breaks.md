# Złamania testów E2E porządku (faza 3, kryterium 3.4)

2026-12-13, `/10x-goal-implement`, lokalnie: `npx playwright test e2e/feed.spec.ts -g 'kolejno|od najstarszych'` (build produkcyjny, `vite preview`, atrapa `dev/mock-api.js`). Każde złamanie było edycją tylko w worktree; po każdym plik wrócił do wersji ze stagingu (`git checkout --`, „restored”).

Nowe testy:

1. `kolejność „od najstarszych” trafia do adresu i odwraca listę, a jej znacznik wraca do najnowszych`
2. `kolejność zostaje po przeładowaniu obok innego filtra, a „Wyczyść filtry” zdejmuje obie`
3. `przy kolejności od najstarszych „Następny post” przechodzi przez granicę strony w tym porządku`
4. `ręczny link z nieznaną kolejnością pokazuje listę od najnowszych bez znacznika`
5. `stronicowanie od najstarszych mówi o czasie: „Nowsze” prowadzi dalej, a „Starsze” wraca`
6. `na najwęższym ekranie › otwarty panel z kolejnością przy 320 px nie przewija się w poziomie`

| Złamanie | Edycja | Czerwone testy |
| --- | --- | --- |
| Porządek spoza `sameFilter` | `src/feedFilter.ts`: `a.order === b.order` → `true` | 1 |
| `fetchPosts` bez `order` | `src/api/posts.ts`: bez `params.set('order', …)` | 1, 2, 3, 5 |
| Znacznik bez porządku | `src/components/FilterChips.vue`: znaczniki bez klucza `order` | 1, 2, 6 |
| Łagodny odczyt bez filtra wartości | `src/feedFilter.ts`: `order` z adresu bez sprawdzenia, że to `oldest` | 4 |
| Stronicowanie ze słowami `'time'` przy `oldest` | `src/views/FeedView.vue`: `:labels="'time'"` | 5 |

Każdy nowy test jest czerwony na co najmniej jednym złamaniu, a każde złamanie zmienia na czerwony co najmniej jeden nowy test.

## Wyjście

```
## 1. porządek spoza sameFilter (src/feedFilter.ts)
  1) [chromium] › e2e/feed.spec.ts:414:1 › kolejność „od najstarszych” trafia do adresu i odwraca listę, a jej znacznik wraca do najnowszych 
    Error: expect(locator).toHaveText(expected) failed
    test-results/feed-kolejność-„od-najstar-1034d-acznik-wraca-do-najnowszych-chromium/test-failed-1.png
  1 failed
  5 passed (11.6s)
restored
## 2. fetchPosts bez order (src/api/posts.ts)
  1) [chromium] › e2e/feed.spec.ts:507:1 › stronicowanie od najstarszych mówi o czasie: „Nowsze” prowadzi dalej, a „Starsze” wraca 
    test-results/feed-stronicowanie-od-najs-942a5-dzi-dalej-a-„Starsze”-wraca-chromium/test-failed-1.png
  2) [chromium] › e2e/feed.spec.ts:446:1 › kolejność zostaje po przeładowaniu obok innego filtra, a „Wyczyść filtry” zdejmuje obie 
    Error: expect(locator).toHaveText(expected) failed
    test-results/feed-kolejność-zostaje-po--29708-czyść-filtry”-zdejmuje-obie-chromium/test-failed-1.png
  3) [chromium] › e2e/feed.spec.ts:476:1 › przy kolejności od najstarszych „Następny post” przechodzi przez granicę strony w tym porządku 
    Error: expect(locator).toBeVisible() failed
    test-results/feed-przy-kolejności-od-na-2f4de-anicę-strony-w-tym-porządku-chromium/test-failed-1.png
  4) [chromium] › e2e/feed.spec.ts:414:1 › kolejność „od najstarszych” trafia do adresu i odwraca listę, a jej znacznik wraca do najnowszych 
    Error: expect(locator).toHaveText(expected) failed
    test-results/feed-kolejność-„od-najstar-1034d-acznik-wraca-do-najnowszych-chromium/test-failed-1.png
  4 failed
restored
## 3. znacznik bez porządku (src/components/FilterChips.vue)
  1) [chromium] › e2e/feed.spec.ts:446:1 › kolejność zostaje po przeładowaniu obok innego filtra, a „Wyczyść filtry” zdejmuje obie 
    Error: expect(locator).toHaveText(expected) failed
    test-results/feed-kolejność-zostaje-po--29708-czyść-filtry”-zdejmuje-obie-chromium/test-failed-1.png
  2) [chromium] › e2e/feed.spec.ts:414:1 › kolejność „od najstarszych” trafia do adresu i odwraca listę, a jej znacznik wraca do najnowszych 
    Error: expect(locator).toHaveText(expected) failed
    test-results/feed-kolejność-„od-najstar-1034d-acznik-wraca-do-najnowszych-chromium/test-failed-1.png
  3) [chromium] › e2e/feed.spec.ts:605:3 › na najwęższym ekranie › otwarty panel z kolejnością przy 320 px nie przewija się w poziomie 
    Error: expect(locator).toHaveText(expected) failed
    test-results/feed-na-najwęższym-ekranie-b2cb2-nie-przewija-się-w-poziomie-chromium/test-failed-1.png
  3 failed
  3 passed (11.9s)
restored
## 4. łagodny odczyt bez filtra wartości (src/feedFilter.ts)
  1) [chromium] › e2e/feed.spec.ts:496:1 › ręczny link z nieznaną kolejnością pokazuje listę od najnowszych bez znacznika 
    Error: expect(locator).toBeVisible() failed
    test-results/feed-ręczny-link-z-nieznan-6ffab-d-najnowszych-bez-znacznika-chromium/test-failed-1.png
  1 failed
  5 passed (10.9s)
restored
## 5. stronicowanie ze słowami 'time' przy oldest (src/views/FeedView.vue)
  1) [chromium] › e2e/feed.spec.ts:507:1 › stronicowanie od najstarszych mówi o czasie: „Nowsze” prowadzi dalej, a „Starsze” wraca 
    Error: expect(locator).toBeDisabled() failed
    test-results/feed-stronicowanie-od-najs-942a5-dzi-dalej-a-„Starsze”-wraca-chromium/test-failed-1.png
  1 failed
  5 passed (11.5s)
restored
```
