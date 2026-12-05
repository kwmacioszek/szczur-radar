# Nowe testy E2E czerwone na swoim złamaniu (S-52, faza 3)

Każde złamanie było edycją tylko w drzewie roboczym. Każdy test uruchomiono pojedynczo (`npx playwright test e2e/<spec> -g "<nazwa>"`), co buduje aplikację od nowa. Zmiany fazy 3 nie były jeszcze w commicie ani w stagingu, więc `git checkout -- <plik>` cofnąłby całą fazę. Każdy złamany plik przywrócono więc z kopii zrobionej przed złamaniami, a po wszystkich złamaniach `cmp` potwierdził, że pliki są identyczne z kopiami. Potem `npm test`, `npm run build` i cały `npm run e2e` (91 testów) były zielone.

| Test | Złamanie | Wynik |
| --- | --- | --- |
| `scope.spec.ts` „lista domyślnie pokazuje tylko posty inwestycyjne, a przełącznik liczby obu zakresów” | `FeedView.vue`: `fetchPosts(…, 'all')` zamiast zakresu z adresu | czerwony: brak „Strona 1 z 3” (lista ma 4 strony) |
| `scope.spec.ts` „„Wszystkie” dokłada posty nieinwestycyjne i odsiane, z zakresem w adresie i tymi samymi liczbami” | `FeedView.vue` `changeScope`: adres z zakresem na ekranie zamiast wybranego (`listQuery(filter.value, next === next ? scope.value : next)`) | czerwony: oczekiwano `/posts?scope=all`, jest `/posts` |
| `scope.spec.ts` „zakres „Wszystkie” z adresu zostaje po przeładowaniu strony” | `feedFilter.ts` `scopeFromQuery`: `=== 'all' && false` (adres nigdy nie daje „Wszystkie”) | czerwony: „Wszystkie 165” ma `aria-pressed="false"` |
| `scope.spec.ts` „„Inwestycyjne” z zakresu „Wszystkie” chowa posty nieinwestycyjne i odsiane, a liczby zostają” | `FeedView.vue` watcher adresu bez trzeciego przypadku: `if (!first && !filterChanged && !pageChanged) return` (sama zmiana `scope` nic nie wczytuje; ustalenie F2 przeglądu planu) | czerwony: brak „Strona 1 z 3”, lista zakresu „Wszystkie” zostaje |
| `scope.spec.ts` „filtr przy zakresie „Wszystkie” zawęża liczby, a „Wyczyść filtry” zostawia zakres” | (a) `FeedView.vue` `applyFilter`: `filterToQuery(next)` jak przed zmianą | czerwony: oczekiwano `/posts?q=orlen&direction=bullish&scope=all`, jest bez `scope=all` |
| ten sam test | (b) `FeedView.vue` `clearFromChips`: `query: {}` jak przed zmianą | czerwony: oczekiwano `/posts?scope=all`, jest `/posts` |
| `scope.spec.ts` „„Starsze” przy zakresie „Wszystkie” zostawia zakres w adresie” | `FeedView.vue` `goTo`: `{ ...filterToQuery(filter.value), page }` zamiast `{ ...route.query, page }` | czerwony: oczekiwano `/posts?scope=all&page=1`, jest `/posts?page=1` |
| `scope.spec.ts` „przełącznik zakresu w trakcie wczytywania listy jest wyłączony i bez liczb” | `FeedView.vue` `scopeCounts`: `{ investment: 0, all: 0 }` zamiast `null` bez wyniku | czerwony: brak wyłączonego przycisku „Inwestycyjne” (jest włączony „Inwestycyjne 0”) |
| `feed.spec.ts` „lista wszystkich postów przy 320 px nie przewija się w poziomie” | `ScopeSwitch.vue`: `.scope-switch { min-width: 30rem }` | czerwony: `scrollWidth` 498 > 320 |
| `post.spec.ts` „zamknięcie posta otwartego przy zakresie „Wszystkie” wraca na listę z tym samym zakresem i stroną” | `FeedView.vue`: odnośnik wiersza z `query: { ...route.query, scope: undefined }` | czerwony: adres posta bez `scope=all` (`/posts/…050?page=1`) |

Dwie pierwsze próby (złamania 2 i 3 w wersji bez użycia `next` i `first`) przerwały build: `vue-tsc` odrzuca nieużyte nazwy, więc testy nie ruszyły. Druga wersja każdego z nich zostawiła nazwę w użyciu i była prawdziwym złamaniem.

Zakres żyje tylko w adresie, więc test przeładowania nie ma złamania, które działałoby wyłącznie przy przeładowaniu. Złamanie odczytu z adresu czerwieni go już przy pierwszym wejściu, przed `page.reload()`.

Pusty zakres „Inwestycyjne” („Brak postów inwestycyjnych” z przyciskiem „Pokaż wszystkie”) ma test jednostkowy w `FeedView.test.ts`, nie E2E: atrapa nie ma danych, w których zakres „Inwestycyjne” jest pusty, a „Wszystkie” nie (plan, faza 3 §3).
