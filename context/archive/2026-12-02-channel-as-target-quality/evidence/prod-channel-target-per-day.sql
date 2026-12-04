SET default_transaction_read_only = on;
WITH ok AS (
  SELECT a.id, a.post_id, p.source, p.channel, (a.assessed_at AT TIME ZONE 'Europe/Warsaw')::date AS day, a.output
  FROM assessments a JOIN posts p ON p.id = a.post_id
  WHERE a.status='ok' AND a.result_source='model'
), tg AS (
  SELECT ok.id, ok.post_id, ok.source, ok.day, ok.channel, t->'anchor'->>'quote' AS quote
  FROM ok CROSS JOIN LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(ok.output->'targets')='array' THEN ok.output->'targets' ELSE '[]'::jsonb END) t
  WHERE jsonb_typeof(t->'anchor'->'quote')='string'
), n AS (
  SELECT *, btrim(regexp_replace(lower(quote), '[[:space:] ]+', ' ', 'g')) AS q0,
            btrim(regexp_replace(lower(channel), '[[:space:] ]+', ' ', 'g')) AS c0 FROM tg
), m AS (
  SELECT *, btrim(regexp_replace(regexp_replace(q0, '^#+', ''), '^/?r/', '')) AS qn,
            btrim(regexp_replace(q0, '^#+', '')) AS qh FROM n
), per_target AS (
  SELECT day, source, count(*) AS targets,
         count(*) FILTER (WHERE qn = c0) AS viol,
         count(*) FILTER (WHERE qh = c0) AS viol_no_r,
         count(DISTINCT post_id) AS posts_with_targets,
         count(DISTINCT post_id) FILTER (WHERE qn = c0) AS posts_with_viol,
         count(*) FILTER (WHERE qn <> c0 AND position(c0 in qn) > 0) AS contains_channel
  FROM m GROUP BY 1,2
), per_attempt AS (
  SELECT day, source, count(*) AS ok_attempts FROM ok GROUP BY 1,2
)
SELECT a.day, a.source, a.ok_attempts, coalesce(t.posts_with_targets,0) AS posts_with_targets,
       coalesce(t.targets,0) AS targets, coalesce(t.viol,0) AS viol, coalesce(t.viol_no_r,0) AS viol_no_r,
       coalesce(t.posts_with_viol,0) AS posts_with_viol, coalesce(t.contains_channel,0) AS contains_channel
FROM per_attempt a LEFT JOIN per_target t USING (day, source) ORDER BY 1,2;
