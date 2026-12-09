-- The facts of a post's assessment (target-projection), written once with its ok assessment so the list of posts
-- and the catalogue of targets need not unpack the latest ok assessment's JSON at every request:
--   posts.investment — whether the post is an investment post (the scope rule: its latest ok assessment is not the
--                      prefilter's and its relevance is not 'not_investment_related'); NULL = no facts. Only an
--                      assessed post has a value (ck_posts_investment_stage).
--   post_targets     — the targets of an investment post's assessment, one row each (contract-v2.md D15: a post
--                      outside the investment scope has none): its position in the assessment (ordinal), the
--                      anchor's text (quote) with its lower-case copy (quote_lower, STORED: Postgres 18 makes a
--                      generated column virtual by default, which would compute lower() at every row read), the
--                      target's kind, the direction of the author's stance and a copy of the post's published_at
--                      (set once by the post's INSERT, so the copy never goes stale). kind and direction are the
--                      values of agents/assessor/contract TargetKind and Direction.
-- The application writes them only through posts/PostFacts (with the assessment in pipeline/state/PostTransitions
-- .record, and at the server's start for an assessed post without them) and never deletes or overwrites them.
-- ix_posts_stage_published carries investment, so the list's counts read the index alone.
-- Backfill: every assessed post with an ok assessment gets its facts from its latest one (latest assessed_at, then
-- greatest id), by a frozen copy of PostFacts' rule (persistence/V17BackfillIT compares the two); a post in another
-- stage or without an ok assessment stays without facts. investment is set before the targets are inserted and
-- before the constraint that ties it to the stage.
-- Fix-forward: never edit a migration once deployed; correct it with a new one.

ALTER TABLE posts ADD COLUMN investment BOOLEAN NULL;

CREATE TABLE post_targets (
    post_id      UUID        NOT NULL,
    ordinal      INTEGER     NOT NULL,
    published_at TIMESTAMPTZ NOT NULL,
    quote        TEXT        NOT NULL,
    quote_lower  TEXT        NOT NULL GENERATED ALWAYS AS (lower(quote)) STORED,
    kind         TEXT        NOT NULL,
    direction    TEXT        NOT NULL,
    CONSTRAINT post_targets_pkey PRIMARY KEY (post_id, ordinal),
    CONSTRAINT fk_post_targets_post FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE,
    CONSTRAINT ck_post_targets_kind CHECK (kind IN ('company', 'asset', 'sector', 'macro_topic', 'other',
        'unknown')),
    CONSTRAINT ck_post_targets_direction CHECK (direction IN ('bullish', 'bearish', 'neutral', 'mixed',
        'not_expressed', 'unclear'))
);

UPDATE posts p
SET investment = (latest.result_source <> 'prefilter'
    AND (latest.output ->> 'relevance') IS DISTINCT FROM 'not_investment_related')
FROM (SELECT DISTINCT ON (a.post_id) a.post_id, a.output, a.result_source
      FROM assessments a
      WHERE a.status = 'ok'
      ORDER BY a.post_id, a.assessed_at DESC, a.id DESC) latest
WHERE latest.post_id = p.id
  AND p.stage = 'assessed';

INSERT INTO post_targets (post_id, ordinal, published_at, quote, kind, direction)
SELECT p.id, t.ordinal, p.published_at, t.target -> 'anchor' ->> 'quote', t.target ->> 'kind',
       t.target -> 'stance' ->> 'direction'
FROM posts p
CROSS JOIN LATERAL (
    SELECT a.output
    FROM assessments a
    WHERE a.post_id = p.id AND a.status = 'ok'
    ORDER BY a.assessed_at DESC, a.id DESC
    LIMIT 1) latest
CROSS JOIN LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(latest.output -> 'targets') = 'array'
    THEN latest.output -> 'targets' ELSE CAST('[]' AS jsonb) END) WITH ORDINALITY AS t (target, ordinal)
WHERE p.investment;

ALTER TABLE posts ADD CONSTRAINT ck_posts_investment_stage CHECK (investment IS NULL OR stage = 'assessed');

DROP INDEX ix_posts_stage_published;
CREATE INDEX ix_posts_stage_published ON posts (stage, published_at DESC, id DESC) INCLUDE (investment);
