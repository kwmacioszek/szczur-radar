# src/contract — response contract

Response bodies the SPA reads, shared with the API's tests (`ContractFiles`). They live here because the web image typechecks its tests from its own build context.

## Local rules

- Every `*.json` here except `rules.json` is a contract file: `shapes.test.ts`, `mockApi.test.ts` and `ContractVariantsTest` glob them. Put no other JSON here.
- Each contract file has its typed sample in `samples.ts` (`SAMPLES`); `shapes.test.ts` is red for a missing or differing pair.
- A new field of a record changes the file, its sample and the TS type in `src/api/` in one PR; response types have no optional `?:` field (`responseTypes.test.ts`).
- A new `/api/` route the SPA reads gets its file, its sample, an entry in `ContractRegistry.SHAPES` and a route in `ROUTES` of `mockApi.test.ts`. A new SPA route answering an already covered file is added to `ROUTES` and `SHAPES` by hand: nothing finds it missing.
- A new `@Nullable` field or list needs a file where it is `null` / non-empty and one where it is not, or a `KNOWN_GAPS` entry with its reason (`ContractVariantsTest`).

## rules.json

- The registry of every rule copied between API and SPA: white space set, `limits`, `values`, `errorCodes`. A changed copied rule changes `rules.json` and both sides in one PR; `SpaRulesTest` (API) and `rules.test.ts` (SPA) compare it.
- A new mock mode or value goes into the mock's `MODE_VALUES` and `MOCK_MODE_VALUES` in `mockModes.ts`; `mockApi.test.ts` compares them both ways.

Run: `npm test -- src/contract`; in `szczur-radar-api/` `./mvnw -B test -Dtest='ContractVariantsTest,SpaRulesTest'`.
