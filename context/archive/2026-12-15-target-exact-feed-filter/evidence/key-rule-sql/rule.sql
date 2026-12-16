DROP TABLE IF EXISTS corpus, c, t; DROP FUNCTION IF EXISTS key_db(text); DROP FUNCTION IF EXISTS key_fast(text);
CREATE TABLE corpus (input_hex text, expected_hex text);
\copy corpus FROM 'corpus.tsv'
CREATE TABLE c AS SELECT convert_from(decode(input_hex,'hex'),'UTF8') AS input, convert_from(decode(expected_hex,'hex'),'UTF8') AS expected FROM corpus;
-- candidate 1: lower() under the database's collation
CREATE FUNCTION key_db(value text) RETURNS text LANGUAGE sql IMMUTABLE PARALLEL SAFE
RETURN pg_catalog.btrim(pg_catalog.regexp_replace(pg_catalog.regexp_replace(pg_catalog.lower(pg_catalog.normalize(value, 'NFC')),
  '^[#\u0009-\u000D\u001C-\u001F \u0085   -     　]+', ''),
  '[\u0009-\u000D\u001C-\u001F \u0085   -     　]+', ' ', 'g'), ' ');
-- candidate 2: lower() under the builtin pg_unicode_fast collation (full case mapping)
CREATE FUNCTION key_fast(value text) RETURNS text LANGUAGE sql IMMUTABLE PARALLEL SAFE
RETURN pg_catalog.btrim(pg_catalog.regexp_replace(pg_catalog.regexp_replace(pg_catalog.lower(pg_catalog.normalize(value, 'NFC') COLLATE pg_catalog.pg_unicode_fast),
  '^[#\u0009-\u000D\u001C-\u001F \u0085   -     　]+', ''),
  '[\u0009-\u000D\u001C-\u001F \u0085   -     　]+', ' ', 'g'), ' ');
SELECT current_setting('server_version') v, (SELECT datcollate||'/'||datctype||'/'||datlocprovider::text FROM pg_database WHERE datname=current_database()) loc,
  count(*) total,
  count(*) FILTER (WHERE key_db(input) IS DISTINCT FROM expected) diff_db,
  count(*) FILTER (WHERE key_fast(input) IS DISTINCT FROM expected) diff_fast
FROM c;
SELECT 'fast' f, to_hex(ascii(input)) cp, input, expected, key_fast(input) got FROM c WHERE key_fast(input) IS DISTINCT FROM expected LIMIT 12;
SELECT 'db' f, input, expected, key_db(input) got FROM c WHERE key_db(input) IS DISTINCT FROM expected AND input ~ '[ĄĆĘŁŃÓŚŹŻ]' LIMIT 3;
-- a generated STORED column with the function, and an index on it
CREATE TABLE t (quote text NOT NULL, quote_key text NOT NULL GENERATED ALWAYS AS (key_fast(quote)) STORED);
INSERT INTO t SELECT input FROM c LIMIT 1000;
CREATE INDEX ON t (quote_key);
SELECT count(*) stored_ok FROM t;
