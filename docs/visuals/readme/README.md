# Zrzuty ekranu do README

Zrzuty w głównym `README.md` pochodzą z SPA uruchomionego lokalnie na atrapie API
(`szczur-radar-web/dev/mock-api.js`), a nie z produkcji. Dane są demonstracyjne: posty, autorzy i liczby wymyślono na
potrzeby testów E2E i zrzutów porównawczych.

| Plik | Widok | Adres |
| --- | --- | --- |
| `overview-light.png`, `overview-dark.png` | przegląd dnia | `/?day=2026-10-12` |
| `post-light.png`, `post-dark.png` | lista postów z panelem posta | `/posts/00000000-0000-4000-8000-000400000000` |
| `targets-light.png`, `targets-dark.png` | katalog celów | `/targets?period=30d` |
| `target-light.png`, `target-dark.png` | karta celu (Orlen) | `/targets/orlen?period=30d` |
| `admin-light.png`, `admin-dark.png` | panel admina, część „Przebiegi” | `/admin` |

## Odświeżenie

Okno 1280×900. Zegar przeglądarki i atrapy jest zatrzymany na `FIXED_NOW` testów
(`szczur-radar-web/src/contract/mockModes.ts`), bo z dzisiejszą datą katalog celów z „ostatnich 30 dni” byłby pusty.
Fokus po zmianie widoku jest zdejmowany, żeby obramowanie fokusu nie trafiło na zrzut.

```sh
cd szczur-radar-web && npm ci && npx vite --port 5173 --strictPort &
# z korzenia repo (playwright-cli czyta .playwright/cli.config.json)
NOW=2026-10-20T10:00:00Z
playwright-cli -s=readme open http://localhost:5173/login
playwright-cli -s=readme resize 1280 900
playwright-cli -s=readme run-code "async page => { await page.clock.setFixedTime('$NOW'); await ($(cat szczur-radar-web/dev/mock-api.js))(page, { now: '$NOW' }) }"
for scheme in light dark; do
  playwright-cli -s=readme set-color-scheme $scheme
  for pair in "overview|/?day=2026-10-12" "post|/posts/00000000-0000-4000-8000-000400000000" \
              "targets|/targets?period=30d" "target|/targets/orlen?period=30d" "admin|/admin"; do
    name=${pair%%|*}; url=${pair#*|}   # nie "path": w zsh to PATH
    playwright-cli -s=readme goto "http://localhost:5173$url"; sleep 1.5
    playwright-cli -s=readme eval "document.activeElement && document.activeElement.blur()"
    playwright-cli -s=readme screenshot --filename=docs/visuals/readme/$name-$scheme.png
  done
done
playwright-cli -s=readme close
```

Po odświeżeniu obejrzyj każdy plik: właściwy widok i motyw, widoczne dane, bez stanu ładowania i komunikatu o błędzie.
