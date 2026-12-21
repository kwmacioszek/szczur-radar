# posts — posts, assessments and the reads over their facts

The feed, the catalogue of targets, a target's card and the day's overview read the facts of each post's latest `ok` assessment (`posts.investment`, `post_targets`), never the assessments' JSON, except for a card's `hedged`.

## Local rules

- Facts are derived only by `PostFacts` (the one place of the scope rule): `project` in the assessment's transaction, `projectMissing` at start-up. They are written once, never deleted or overwritten by the application.
- "The latest `ok` assessment" is one rule: `AssessmentRepository.findLatestOk`. Never write a second query for it.
- A target's key in SQL is `target_key()`, the copy of `text/AnchorText.normalize`; change both together (`text/TargetKeyRuleIT`). A key or a day from a request goes through `api/TargetKey` and `api/PublicationDay`.
- Each variant of a feed read (order, target condition, search) is its own SQL constant chosen in Java, never one text with a switch; `PostRepositoryQueriesTest` pins the texts and their `_OLDEST` twins.
- A change of `search_fold` (a migration) changes `searchFold` of `szczur-radar-web/src/contract/rules.json` too (`SpaRulesTest`, `PostRepositoryIT`).
- `AssessmentQuality`, `TargetTally` and `PostFilter` are under PIT (`./mvnw -Pmutation test`): a surviving mutant gets a test or an `AcceptedMutants` entry.

## Tests

- A test that stores an assessment past `pipeline/state/PostTransitions.record` writes its facts through `PostSeeds` (`ok`, `prefiltered`, `refreshFacts`, `clearFacts`, `unassess`), never a copy of the rule; a `TRUNCATE` of `posts` lists `post_targets`.
- A change of a feed, catalogue or overview read is measured by `measurement/ReadCostProbe`: `./mvnw -Pmeasurement test -Dtest=ReadCostProbe -Dcost.threshold=450` (Docker, no key; `measurement/README.md`).
