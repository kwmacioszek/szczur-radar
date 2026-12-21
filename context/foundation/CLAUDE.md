# context/foundation — living documents across changes

These documents outlive any one change. Conventions: `README.md`. A change's own documents go to `context/changes/<change-id>/`, never here, and nothing writes to `context/archive/`.

## Local rules

- Edit a document in place, without dated copies and without reformatting the rest of it. A document replaced by a new approach moves to `archive/YYYY-MM-DD-<doc>.md` and its replacement takes the original path.
- `lessons.md` is append-only: add a new lesson at the end (through `/10x-lesson`, sections Context, Problem, Rule); never edit or delete an earlier one.
- A change of `roadmap.md` updates the data in `tools/render_roadmap_svg.py` and regenerates `docs/visuals/roadmap.svg` with `python3 tools/render_roadmap_svg.py` in the same commit.
- `prd.md` holds the requirements and each FR's priority. Code that contradicts it is flagged to the owner, never resolved silently in the code or in the PRD.
- `ui-design.md` and `ui-design/` are the design of the SPA. A change is the owner's decision on screenshots, and `node tools/design-check/design-check.mjs app` stays green (`tools/design-check/README.md`).
- `verification-scope.md`, section „Co zostanie ręczne”, is the only list of checks left for a PR env; anything else replayable becomes a CI scenario.

## Who writes what

Skills write most documents: `/10x-prd` → `prd.md`, `/10x-roadmap` → `roadmap.md`, `/10x-lesson` → `lessons.md`, `/10x-infra-research` → `infrastructure.md`. Change those through their skill.
