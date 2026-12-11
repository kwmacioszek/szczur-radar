# Sonda wyszukiwania (kod jednorazowy z researchu, nie część aplikacji)

`patch.py` tworzy `SearchCostProbe` z `measurement/ReadCostProbe` w **kopii** modułu `szczur-radar-api` leżącej obok niego
i wkleja `SearchPart.java.txt`. Uruchomienie w kopii: `./mvnw -Pmeasurement test -Dtest=SearchCostProbe
-Dsearch.corpus=<katalog z build_corpus.py> -Dcost.out=<raport> [-Dsearch.days=52] [-Dsearch.onepass=true]`.

Kod ma stan końcowy: warianty E i F. Warianty A–D (pierwszy przebieg) różniły się tylko DDL i warunkiem; są opisane
w `research.md`, a ich wyniki w `search-200k-first-run-A-D.md`.
