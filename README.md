# Szczur Radar

## Local development on macOS

Docker Compose runs a local Postgres and builds the web service from the same
Dockerfile and Caddyfile used on Railway. The API (Spring Boot, Java 25) runs on
the Mac. The containers publish ports only on localhost. The API binds to all
host interfaces so the web container can reach it through Docker Desktop; use
this workflow on a trusted local network.

Start the database and web container from the repository root:

```sh
docker compose -f compose.local.yaml up -d --build
```

Start the API in a second terminal (JDK 25; the three LLM settings are described
in `szczur-radar-api/README.md`, keep them outside the repo):

```sh
cd szczur-radar-api
export JAVA_HOME=$(/usr/libexec/java_home -v 25)
export PGHOST=127.0.0.1 PGPORT=5432 PGDATABASE=szczur_radar_local PGUSER=szczur_local PGPASSWORD=local_only
source ~/.config/szczur-radar/llm.env   # LLM_API_PROVIDER, LLM_MODEL, LLM_API_KEY
./mvnw -q -DskipTests package
java -jar target/szczur-radar-api.jar migrate   # once, and after new migrations
java -jar target/szczur-radar-api.jar           # API on :8000
```

Create the first local admin with
`java -jar target/szczur-radar-api.jar create-admin --email <e-mail>` (same
variables; the password is asked twice, hidden).

Open `http://localhost:8080`. The web container proxies `/api/*` to the API
through Docker Desktop's `host.docker.internal`. Check
`http://localhost:8080/api/health` and `http://localhost:8080/api/ready`.
Rebuild the web container after changing Vue code:

```sh
docker compose -f compose.local.yaml up -d --build web
```

Stop the containers with `docker compose -f compose.local.yaml down`. The named
Postgres volume persists across restarts. The database credentials above are
local-only test values; this setup reads no Railway secrets.

`railway dev up` is not used with the current production environment. Its
generated local Compose file includes the production Postgres `WAL_ARCHIVE_*`
settings, which could make local writes use the production PITR bucket. The
committed local Compose file uses Railway's Postgres image without those
settings. Do not copy production variables into this local setup.

## Known limitations

- **Search and the quote filter compare text without Unicode normalization.**
  `search_fold` (migration V18) and `post_targets.quote_lower` (V17) lower-case
  the text and fold the precomposed Polish letters, but do not normalize it to
  NFC. A post whose text spells "ą" as "a" plus a combining ogonek (text pasted
  from macOS or a PDF) is not found by a search for the composed word. Measured
  on production on 2026-12-30: 1 post of 29 802 and 0 anchor quotes of 43 090
  are affected, so no migration was made
  (`context/archive/2026-12-30-final-code-review/findings.md`, M-1). The target
  key (V19) already normalizes to NFC.
