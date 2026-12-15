-- The key of a target in the database (target-exact-feed-filter, #214): the anchor's text normalized as FR-011a
-- compares anchors, stored with each target, so the catalogue of targets, a target's card, the day's overview and the
-- list of posts filtered by a target (GET /api/posts?target=) group and match the same bytes.
--   target_key(text) — a copy of text/AnchorText.normalize, which stays the definition (text/TargetKeyRuleIT compares
--                       the two on a corpus, also in a database of the locale C): Unicode NFC, then lower case, then
--                       every leading '#' taken off with any white space of contract-v2.md §10 between them, then each
--                       run of §10 white space one space and the spaces at both ends trimmed (text/Whitespace, the set
--                       of Whitespace.regexClass() written as \uXXXX), then NFC again: lower case can leave a text that
--                       is not NFC (İ + U+033B, H + U+0331, W + U+030A), and the last NFC makes the rule a fixed point,
--                       so a key sent back from /api/targets normalizes to itself. lower() runs under the builtin
--                       collation pg_unicode_fast (full Unicode case mapping, Postgres 18), not the database's: in the
--                       locale C lower() leaves the Polish capitals as they are (ŁÓDŹ becomes ŁÓdŹ), and in the others
--                       it differs from Java elsewhere, so the key would depend on where the database was created or
--                       restored (restore-check.sh restores in C.UTF-8). One known difference stays: a capital sigma
--                       after a cased letter and a capital outside the BMP (K⁄ê𐐆Σ〒) is final ς here and σ in Java;
--                       the test pins it. SQL, IMMUTABLE, one RETURN over pg_catalog's functions, as search_fold
--                       (V18): a generated column and an index need IMMUTABLE. normalize is called as
--                       pg_catalog.normalize(value, 'NFC'): its keyword form NFC does not parse with the schema
--                       written out.
--   post_targets.target_key — target_key(quote); STORED (Postgres 18 makes a generated column virtual by default,
--                       which an index cannot have). Written by every INSERT of posts/PostFacts with no change there;
--                       the ALTER fills the rows already written. '' for an anchor of '#' alone, which no key matches.
--   ix_post_targets_target_key — btree on it: the list's filter by a target reads only the target's rows.
-- The ALTER rewrites post_targets under ACCESS EXCLUSIVE until the commit: the reads of the catalogue and of the list
-- with a target condition wait for it (seconds at tens of thousands of targets).
-- Fix-forward: never edit a migration once deployed; correct it with a new one.

CREATE FUNCTION target_key(value text) RETURNS text
    LANGUAGE sql IMMUTABLE PARALLEL SAFE
    RETURN pg_catalog.normalize(
        pg_catalog.btrim(
            pg_catalog.regexp_replace(
                pg_catalog.regexp_replace(
                    pg_catalog.lower(pg_catalog.normalize(value, 'NFC') COLLATE pg_catalog.pg_unicode_fast),
                    '^[#\u0009-\u000D\u001C-\u001F\u0020\u0085\u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000]+',
                    ''),
                '[\u0009-\u000D\u001C-\u001F\u0020\u0085\u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000]+',
                ' ', 'g'),
            ' '),
        'NFC');

ALTER TABLE post_targets ADD COLUMN target_key TEXT NOT NULL GENERATED ALWAYS AS (target_key(quote)) STORED;

CREATE INDEX ix_post_targets_target_key ON post_targets (target_key);
