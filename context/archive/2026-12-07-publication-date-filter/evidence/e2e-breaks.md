# S-55: złamania nowych testów E2E (faza 3)

Każde złamanie było edycją tylko w drzewie roboczym (pliki fazy w stagingu) i zostało przywrócone przez `git checkout -- <plik>`.

Polecenie: `npx playwright test -c playwright.config.ts e2e/feed.spec.ts` (18 testów; przy B5 z `-g "320 px"`).

| Złamanie | Edycja | Czerwone testy |
| --- | --- | --- |
| B1: `fetchPosts` nie wysyła `from` | `src/api/posts.ts:219` wycięte | „zakres dat trafia do adresu, zawęża listę i stoi jako jeden znacznik” (1 failed / 17 passed) |
| B2: `fetchPosts` nie wysyła `to` | `src/api/posts.ts:220` wycięte | „zakres dat trafia do adresu…”, „znacznik zakresu zdejmuje obie daty, a reszta filtra zostaje”, „samo „Do” zawęża listę do tego dnia” (3 failed / 15 passed) |
| B3: panel nie sprawdza odwróconej pary | `FeedFilter.vue:89` `if (false && dateRangeError(…))` | „„Od” późniejsze niż „Do” pokazuje błąd pola i nie zmienia adresu” (1 failed / 17 passed) |
| B4: znacznik zakresu zdejmuje tylko `to` | `feedFilter.ts:134` bez `delete rest.from` | „znacznik zakresu zdejmuje obie daty, a reszta filtra zostaje” (1 failed / 17 passed) |
| B5: dwie stałe kolumny pól przy 320 px | `FeedFilter.vue:284` `grid-template-columns: repeat(2, 12rem)` | „otwarty panel z datami przy 320 px nie przewija się w poziomie” (1 failed: prawa krawędź 425 > 320) |
| B6 (impl-review F2): panel nie sprawdza roku „Od” | `FeedFilter.vue` `fromError.value = dayError('')` | „rok dłuższy niż cztery cyfry w „Od” pokazuje błąd pola i nie zmienia adresu” (1 failed: brak `aria-invalid`) |
| B7 (impl-review fazy 4, F2): panel nie sprawdza daty wpisanej w części | `FeedFilter.vue` `if (field?.validity.badInput && false) return PARTIAL_ERROR` | „data wpisana w części w „Od” pokazuje błąd pola zamiast dymka przeglądarki i nie zmienia adresu” (1 failed: brak `aria-invalid`, panel zamknięty) |
| B8 (impl-review fazy 4, F2): formularz bez `novalidate` | `FeedFilter.vue` bez atrybutu `novalidate` na `<form>` | ten sam test (1 failed: Chromium blokuje wysłanie swoim dymkiem, `aria-invalid` puste) |

## Wzmocnienie po pierwszym B5

Pierwsza wersja testu 320 px sprawdzała tylko `document.documentElement.scrollWidth <= 320` i na złamaniu B5 została zielona. `.panel` ma `overflow: hidden`, więc za szerokie pole jest przycinane, a strona się nie przewija. Test sprawdza teraz także prawą krawędź panelu oraz pól „Od” i „Do” (`boundingBox`, `x + width <= 320`), tak jak blok 320 px w `post.spec.ts`. Po wzmocnieniu B5 jest czerwony.
