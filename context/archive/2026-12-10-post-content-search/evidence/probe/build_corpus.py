"""Run from the repository root: python3 -I build_corpus.py <out dir>. Real texts already in the repo, one per line."""
import json, pathlib, sys
out = pathlib.Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True)
one = lambda s: " ".join((s or "").split())
w = json.load(open("context/archive/2026-09-27-assessment-contract-harness/pilot/wykop-gielda-sample-2026-09-29.json"))
g = json.load(open("szczur-radar-api/src/test/resources/fixtures/assessor/gold/posts.json"))
r = json.load(open("context/archive/2026-10-30-reddit-quality-and-cost/sample/posts.json"))
texts = {"pl": [one(x.get("body")) for x in w] + [one(p["input"]["item"].get("body")) for p in g],
         "en": [one(p["input"]["item"].get("body")) for p in r],
         "en-titles": [one(p["input"]["item"].get("title")) for p in r]}
for name, lines in texts.items():
    (out / (name + ".txt")).write_text("\n".join(x for x in lines if x) + "\n")
