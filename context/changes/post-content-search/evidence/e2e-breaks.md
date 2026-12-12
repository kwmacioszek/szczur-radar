# Złamania nowych testów E2E wyszukiwania (faza 4)

Każdy nowy test E2E z `szczur-radar-web/e2e/feed.spec.ts` (S-56) został uruchomiony na celowo złamanym kodzie i był czerwony. Procedura dla każdego złamania:

1. kopia pliku w scratchpadzie (`cp`);
2. jedna zmiana w pliku;
3. `npx playwright test e2e/feed.spec.ts -g "<nazwa testu>"`, czyli build produkcyjny, `vite preview` i atrapa `dev/mock-api.js`;
4. przywrócenie pliku przez `cp` z kopii i sprawdzenie `cmp`, które potwierdziło identyczność bajtów.

Po wszystkich złamaniach pięć nowych testów przeszło na przywróconym kodzie (`5 passed`), a cały pakiet E2E też przechodzi (`131 passed`).

| Test | Złamanie | Wynik na złamaniu |
| --- | --- | --- |
| „słowa wpisane bez polskich znaków znajdują post, trafiają do adresu i stoją jako znacznik” | `src/api/posts.ts`: `fetchPosts` nie wysyła `search` (usunięta linia `params.set('search', …)`) | czerwony: przełącznik nie pokazuje „Inwestycyjne 1”, bo lista nie jest zawężona (`expect(locator).toBeVisible()`, element nie istnieje) |
| ten sam test (licznik) | `src/components/FeedFilter.vue`: „Filtry: N” liczy też `search` | czerwony: brak przycisku „Filtry” bez liczby (jest „Filtry: 1”; `toBeVisible()`, element nie istnieje) |
| „przycisk „Szukaj” łączy słowa z filtrem celu” | `src/components/FeedFilter.vue`: przy zamkniętym panelu stosowane są same słowa, bez filtra już zastosowanego (`withoutFilterKey({}, 'search')`) | czerwony: `toHaveURL` oczekiwał `/posts?search=zabka&q=cdr`, a dostał `/posts?search=zabka` |
| „ponad 10 słów pokazuje błąd pod polem i nie zmienia adresu” | `src/components/FeedFilter.vue`: limit słów pomnożony przez 100, więc błąd nigdy nie powstaje | czerwony: `aria-invalid` pola miało być `"true"`, a jest puste |
| „znacznik wyszukiwania zdejmuje tylko słowa, a „Wyczyść filtry” czyści pole i adres” | `src/feedFilter.ts`: `sameFilter` bez porównania `search` | czerwony: po „Usuń filtr: Szukaj: zarzad” pole miało być puste, a zostało `zarzad` |
| „pole wyszukiwania przy 320 px zajmuje cały wiersz, a przyciski stoją pod nim” (blok „na najwęższym ekranie”) | `src/components/FeedFilter.vue`: poniżej 900 px pole ma `flex: 1 0 40%` zamiast `1 0 100%` | czerwony: szerokość pola różni się od szerokości formularza o 105,6 px (oczekiwane ≤ 1) |

## Powtórzenie w głównym kontekście (bramka 4.4)

Po stagingu plików fazy 4 dwa złamania powtórzono jeszcze raz poza agentem fazy (edycja tylko w worktree, odtworzenie `git checkout -- <plik>` z wersji w stagingu, pusty diff sprawdzony):

- `src/api/posts.ts:220` — `fetchPosts` nie wysyła `search` (`if (filter.search) void 0`): czerwone „słowa wpisane bez polskich znaków znajdują post…” i „przycisk „Szukaj” łączy słowa z filtrem celu” (`expect(locator).toBeVisible() failed`).
- `src/components/FeedFilter.vue:63` — licznik „Filtry: N” liczy też wyszukiwanie (`+ (props.filter.search ? 1 : 0)`): czerwone te same dwa testy.
- Po odtworzeniu: `npx playwright test e2e/feed.spec.ts` — 25 passed.
