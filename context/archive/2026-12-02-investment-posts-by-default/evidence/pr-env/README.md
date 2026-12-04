# Kontrola w PR env (S-52, kryterium 4.4)

- **Środowisko i commit:** `szczur-radar-pr-207`, `https://szczur-radar-web-szczur-radar-pr-207.up.railway.app`. Web wdrożony z `1201ed9` (faza 3, `SUCCESS`), API z `59193ca` (faza 1; późniejsze commity nie zmieniały ścieżek API, więc Railway je pominął). Commit `b38dbc2` (faza 4, sama dokumentacja) pominięty przez obie usługi.
- **Konto:** jednorazowe konto admina `agent-investment-posts-by-default@example.com`, założone przez `railway ssh … create-user --role admin` w PR env (nigdy na produkcji), według lekcji „W PR env agent sam zakłada jednorazowe konto admina…”. Aktywacja 204, logowanie 200, `/api/auth/me` → `admin`. Link, hasło i ciasteczko były tylko w zmiennych powłoki i w pliku w scratchpadzie, usuniętym po kontroli. Konto zostaje w bazie PR env.
- **Dane (krok 2, przegląd planu F5):** baza PR env była pusta (`scopeCounts.all = 0`). Uruchomiłem przebieg `POST /api/admin/pipeline-runs` z dniem 2026-12-01 i oboma źródłami. Run `ba4047dc-2192-488f-bcf5-4aaf4ab73bd4` skończył się statusem `partial` bez powodów „wymaga uwagi”: pobrane 299 postów (Wykop 245, Reddit 54, oba `succeeded`).
- **Narzędzie:** Chromium przez `playwright-cli` z wczytanym stanem sesji; liczby rodzajów z `GET /api/posts` (`size=100`, wszystkie strony).

| Krok | Wynik |
| --- | --- |
| 3. `/posts` | grupa „Zakres postów”: „Inwestycyjne 187” `aria-pressed="true"`, „Wszystkie 232” `aria-pressed="false"`; `GET /api/posts` → `scope = investment`, `total = 187 = scopeCounts.investment`, `scopeCounts.all = 232` (M > N) |
| 3a. Skład zakresów (API) | „Inwestycyjne” 187: model `investment_related` 151, model `unclear` 36; brak `not_investment_related` i odsiewu. „Wszystkie” 232: do tego model `not_investment_related` 27 i odsiew (`prefilter`, `unclear`) 18 |
| 4. Klik „Wszystkie” | adres `/posts?scope=all`; przełącznik nadal „Inwestycyjne 187”, „Wszystkie 232”; na pierwszej stronie 12 wierszy z „nie inwestycyjny” albo „za mało treści”. (Na stronie domyślnej 8 wierszy ma „za mało treści” jako flagę oceny modelu — to posty inwestycyjne, zgodnie z 3a.) |
| 5. Post i Esc | post `/posts/7342f617-…?scope=all` w dialogu; po Esc adres `/posts?scope=all` |
| 6. 375 px | `/posts?scope=all`: `scrollWidth` 375; przełącznik `x=12`, szerokość 293 px, mieści się w nagłówku |
