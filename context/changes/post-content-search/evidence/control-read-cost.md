# Kontrola: oryginalna ReadCostProbe w tym samym środowisku (OrbStack), 2026-12-10

## Trasy

| Trasa | Wynik | Plan niestandardowy: mediana | maks. | Plan ogólny: mediana | maks. | Gorsza mediana | Przed (gorsza mediana) |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Lista, Inwestycyjne, bez filtra | 50 postów na stronie; Inwestycyjne 160122, Wszystkie 199982 | 208,0 ms | 280,9 ms | 148,4 ms | 176,1 ms | **208,0 ms** | 892,5 ms |
| Lista, Wszystkie, bez filtra | 50 postów na stronie; Inwestycyjne 160122, Wszystkie 199982 | 210,9 ms | 278,7 ms | 132,2 ms | 197,3 ms | **210,9 ms** | 895,0 ms |
| Lista, rzadkie `q` | 50 postów na stronie; Inwestycyjne 6375, Wszystkie 6375 | 116,2 ms | 185,7 ms | 109,9 ms | 180,5 ms | **116,2 ms** | 1220,0 ms |
| Lista, `q` bez trafień | 0 postów na stronie; Inwestycyjne 0, Wszystkie 0 | 110,8 ms | 181,0 ms | 107,2 ms | 173,2 ms | **110,8 ms** | 2507,4 ms |
| Lista, szerokie `q` | 50 postów na stronie; Inwestycyjne 27951, Wszystkie 27951 | 118,4 ms | 178,9 ms | 105,7 ms | 169,1 ms | **118,4 ms** | 1236,3 ms |
| Lista, rodzaj i kierunek | 50 postów na stronie; Inwestycyjne 44627, Wszystkie 44627 | 92,7 ms | 112,1 ms | 96,5 ms | 101,8 ms | **96,5 ms** | 1159,2 ms |
| Lista, rzadkie `q` i tydzień dat | 50 postów na stronie; Inwestycyjne 102, Wszystkie 102 | 93,6 ms | 96,8 ms | 93,2 ms | 212,6 ms | **93,6 ms** | 64,5 ms |
| Lista, daleka strona bez filtra (strona 2000) | 50 postów na stronie; Inwestycyjne 160122, Wszystkie 199982 | 300,6 ms | 606,7 ms | 238,2 ms | 662,9 ms | **300,6 ms** | 1503,9 ms |
| Lista, daleka strona z rzadkim `q` (strona 40) | 50 postów na stronie; Inwestycyjne 6375, Wszystkie 6375 | 149,6 ms | 382,6 ms | 116,4 ms | 189,0 ms | **149,6 ms** | 1710,8 ms |
| Katalog, 30 dni | 21101 wierszy celów, 7147 celów, 50 na stronie; Inwestycyjne 11301, Wszystkie 14110 | 75,9 ms | 85,2 ms | 74,6 ms | 99,8 ms | **75,9 ms** | 278,0 ms |
| Katalog, 7 dni | 4849 wierszy celów, 2204 celów, 50 na stronie; Inwestycyjne 2635, Wszystkie 3290 | 24,4 ms | 28,1 ms | 28,4 ms | 41,0 ms | **28,4 ms** | 57,2 ms |
| Katalog, 30 dni, szerokie `q`, kolejność po nazwie | 21101 wierszy celów, 939 celów, 50 na stronie; Inwestycyjne 1952, Wszystkie 1952 | 53,4 ms | 57,4 ms | 54,4 ms | 72,9 ms | **54,4 ms** | 197,2 ms |

Czas sondy: dane 52 s, pomiar 49 s.
