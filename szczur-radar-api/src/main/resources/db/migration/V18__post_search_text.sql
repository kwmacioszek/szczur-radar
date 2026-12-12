-- The text of a post to search in (S-56, FR-036): its title and body, folded once when the post is written, with a
-- trigram index, so the feed's search (posts/PostRepository, GET /api/posts?search=) reads neither the raw texts nor
-- every row for a word of three letters or digits.
--   search_fold(text) — the one rule of folding: lower case, then the Polish letters without their marks. Both the
--                       column and the words of a search are folded by it, in the database. The map holds the capitals
--                       too, so the rule does not depend on the database's locale: in C (restore-check.sh restores in
--                       C.UTF-8) lower() may leave Polish capitals as they are. SQL, IMMUTABLE, one RETURN over
--                       pg_catalog's functions: a generated column and an index need IMMUTABLE, and the planner inlines
--                       it, so a custom plan folds a bound word once and the index's expression is the column's. The
--                       SPA's mock copies the map (rules.json searchFold, SpaRulesTest/PostRepositoryIT).
--   posts.search_text — search_fold(title || ' ' || body), each NULL as ''; STORED (Postgres 18 makes a generated
--                       column virtual by default, which an index cannot have). Not mapped by the entity Post.
--   ix_posts_search_trgm — GIN pg_trgm on it: a LIKE "contains" pattern of a word with a run of three letters or digits
--                       reads only the posts with its trigrams (posts/PostFilter picks that word).
-- The ALTER rewrites posts under ACCESS EXCLUSIVE until the commit: reads wait for it (seconds at ~25 000 posts).
-- Fix-forward: never edit a migration once deployed; correct it with a new one.

CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE FUNCTION search_fold(value text) RETURNS text
    LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE
    RETURN pg_catalog.translate(pg_catalog.lower(value), 'ąćęłńóśźżĄĆĘŁŃÓŚŹŻ', 'acelnoszzacelnoszz');

ALTER TABLE posts ADD COLUMN search_text TEXT
    GENERATED ALWAYS AS (search_fold(coalesce(title, '') || ' ' || coalesce(body, ''))) STORED;

CREATE INDEX ix_posts_search_trgm ON posts USING gin (search_text gin_trgm_ops);
