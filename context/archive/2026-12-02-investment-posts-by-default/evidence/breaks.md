# Złamania testów fazy 1 (S-52, kryterium 1.8)

## Domyślny zakres bez warunku inwestycyjnego

- **Złamanie:** w `szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java` stała `INVESTMENT` (jedna reguła zakresu „Inwestycyjne” dla strony i zliczania) zastąpiona przez `"(true)"`, tylko w drzewie roboczym.
- **Test:** `PostsApiIT#theDefaultScopeLeavesOutPostsNotInvestmentRelatedAndThoseThePrefilterDecided`.
- **Polecenie:** `./mvnw -B verify -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dit.test='PostsApiIT#theDefaultScopeLeavesOutPostsNotInvestmentRelatedAndThoseThePrefilterDecided'` (z `szczur-radar-api/`, Docker przez `DOCKER_HOST` OrbStacka, ustawienia LLM z `~/.config/szczur-radar/llm.env`).
- **Wynik na złamanym kodzie:** czerwony — `Tests run: 1, Failures: 1` w `PostsApiIT`, asercja AssertJ „Expecting actual: … but some elements were not expected” (lista domyślnego zakresu zawierała post `not_investment_related` i post odsiany).
- **Przywrócenie:** `git checkout -- szczur-radar-api/src/main/java/pl/szczurradar/api/posts/PostRepository.java`; diff pliku pusty, commit fazy zawiera regułę bez zmian.
