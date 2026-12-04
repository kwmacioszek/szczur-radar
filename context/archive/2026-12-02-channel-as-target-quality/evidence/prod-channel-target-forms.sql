SET default_transaction_read_only = on;
WITH ok AS (
  SELECT a.id, p.source, p.channel, a.model, a.prompt_version, a.output,
         (a.assessed_at AT TIME ZONE 'Europe/Warsaw')::date AS day
  FROM assessments a JOIN posts p ON p.id = a.post_id
  WHERE a.status='ok' AND a.result_source='model'
), tg AS (
  SELECT ok.*, t->'anchor'->>'quote' AS quote, t->>'kind' AS kind
  FROM ok CROSS JOIN LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(ok.output->'targets')='array' THEN ok.output->'targets' ELSE '[]'::jsonb END) t
  WHERE jsonb_typeof(t->'anchor'->'quote')='string'
), m AS (
  SELECT *, btrim(regexp_replace(regexp_replace(btrim(regexp_replace(lower(quote), '[[:space:] ]+', ' ', 'g')), '^#+', ''), '^/?r/', '')) AS qn,
            btrim(regexp_replace(lower(channel), '[[:space:] ]+', ' ', 'g')) AS c0 FROM tg
)
SELECT 'by_model' AS part, source, coalesce(model,'?') AS k1, coalesce(prompt_version,'?') AS k2,
       min(day)::text AS first_day, max(day)::text AS last_day, count(*) AS targets, count(*) FILTER (WHERE qn=c0) AS viol
FROM m GROUP BY 2,3,4
UNION ALL
SELECT 'channels', source, channel, '', min(day)::text, max(day)::text, count(*), count(*) FILTER (WHERE qn=c0)
FROM m GROUP BY 2,3
UNION ALL
SELECT 'viol_forms', source, quote, coalesce(kind,'?') || ' @ ' || channel, min(day)::text, max(day)::text, count(*), count(*)
FROM m WHERE qn=c0 GROUP BY 2,3,4
ORDER BY 1,2,3,4;
