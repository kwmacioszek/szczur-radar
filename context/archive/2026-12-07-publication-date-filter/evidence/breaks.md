# S-55: złamania testów API (faza 1)

## Granica dnia liczona w UTC zamiast w kalendarzu warszawskim

- **Złamanie:** w `PostController.list` obie granice liczone z `java.time.ZoneOffset.UTC` zamiast `PipelineRunService.ZONE`:
  - `from.atStartOfDay(ZoneOffset.UTC)`;
  - `to.plusDays(1).atStartOfDay(ZoneOffset.UTC)`.
  Edycja tylko w drzewie roboczym.
- **Polecenie:** `./mvnw -B verify -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=PostsApiIT`, z `DOCKER_HOST` OrbStacka i syntetycznymi `LLM_*`.
- **Wynik:** czerwony, `Tests run: 49, Failures: 3`:
  - `aDayOfPublicationIsTheWarsawDayNotTheUtcOne`;
  - `theDayTheClocksGoBackKeepsAllOfItsTwentyFiveHours`;
  - `eachDayBoundAloneLeavesOutOnlyThePostsOnItsSide`.
- **Przywrócenie:** `git checkout -- …/PostController.java` (do wersji ze stagingu), diff pusty.
