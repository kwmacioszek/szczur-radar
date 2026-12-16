# Reguła klucza celu w SQL a `AnchorText.normalize` (pomiar z researchu, 2026-12-15)

Jednorazowy pomiar dla `research.md` (pytanie 1): czy funkcja SQL w Postgresie 18 daje bajt w bajt ten sam klucz co
`text/AnchorText.normalize` (Java 25) i czy wynik zależy od lokalizacji bazy.

## Jak powtórzyć

1. Skopiuj `AnchorText.java` i `Whitespace.java` z `szczur-radar-api/src/main/java/pl/szczurradar/api/text/` do
   `pl/szczurradar/api/text/` obok `Gen.java`, potem `javac -d out pl/szczurradar/api/text/*.java Gen.java && java -cp out Gen`.
   Powstaje `corpus.tsv` (1 606 649 wierszy, hex UTF-8 wejścia i oczekiwanego klucza z Javy). Plik nie jest w repo, bo
   ma ok. 100 MB i odtwarza się z ziarna 42.
   - Korpus: każdy punkt kodowy 1…U+10FFFF bez surogatów; każdy punkt kodowy 1…U+2FFFF jako `a<znak>b`; 27 przypadków
     ręcznych (`ŁÓDŹ`, `#Giełda`, `# #gielda`, twarde spacje, `İstanbul`, `ΟΔΟΣ`, rozłożone `S` + U+0301 itd.); 300 000
     losowych napisów 1–12 znaków z ASCII, łaciny rozszerzonej, greki, cyrylicy, znaków łączących, spacji, `#` i
     liter spoza BMP.
2. `docker run -d --name keyrule-pg18 -e POSTGRES_PASSWORD=x -v "$PWD":/w postgres:18`, cztery bazy (domyślna
   `en_US.utf8` z obrazu, `LOCALE 'C.UTF-8'` libc, `LOCALE_PROVIDER builtin BUILTIN_LOCALE 'C.UTF-8'`, `LOCALE 'C'`),
   w każdej `psql -f rule.sql`.

## Wynik (Postgres 18.7, obraz `postgres:18`; JDK 25.0.4.1)

| Baza (collate/ctype/provider) | Wierszy | Różnic `key_db` (`lower()` w collation bazy) | Różnic `key_fast` (`lower(… COLLATE pg_unicode_fast)`) |
| --- | --- | --- | --- |
| `en_US.utf8` / libc | 1 606 649 | 686 | 105 |
| `C.UTF-8` / libc | 1 606 649 | 686 | 105 |
| `C.UTF-8` / builtin | 1 606 649 | 686 | 105 |
| `C` / libc | 1 606 649 | 226 313 | 105 |

- `key_fast`: wszystkie 105 różnic mają w wejściu `Σ`. Java daje `σ`, Postgres `ς` (sigma końcowa). W 12 obejrzanych
  przykładach przed `Σ` stoi wielka litera spoza BMP (Deseret, Adlam), czasem z odstępem nieliterowym. 0 różnic w
  wierszach bez `Σ`. Proste przypadki `aΣ`, `ΟΔΟΣ`, `ΟΔΟΣ ΚΑΙ` i `İstanbul` są zgodne.
- `key_db` w bazie `C`: 104 z 2 123 wierszy złożonych tylko z ASCII i polskich liter się różni (polskie wielkie litery
  zostają wielkie: `ǝĄY` → `ǝĄy`). W pozostałych trzech bazach różnice dotyczą m.in. `İ` (Java: `i̇`, Postgres: `i`).
- Kolumna `GENERATED ALWAYS AS (key_fast(quote)) STORED` i indeks btree na niej powstają bez błędu (1000 wierszy).

Funkcja `key_fast` z `rule.sql` jest kandydatem do migracji; nazwa i postać ostateczna należą do planu.
