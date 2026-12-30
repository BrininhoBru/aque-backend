# External Integrations

## APIs & External Services

**Pluggy (Open Finance, read-only)** — the only outbound HTTP integration, in `src/main/java/com/aque/pluggy/`.
- What: pulls investments (`GET /investments`) and accounts (`GET /accounts`) of each configured Pluggy item (bank connection made via Pluggy Passport) and turns them into `assets` rows with `source=PLUGGY`. Never writes to Pluggy and never triggers a bank refresh (`PATCH /items`) — it reads what Pluggy already has.
- Client: `PluggyClient` — Spring `RestClient` (no extra lib), 30s connect/read timeout. `POST /auth` with client id/secret → `apiKey`, cached in memory for 100 min (valid 2h), sent as `X-API-KEY`. Pages with `pageSize=500` until `totalPages`. 4xx → `PluggyException(code)` with Pluggy's textual `code` (or `HTTP_<status>`); 5xx/I-O/timeout/invalid JSON → `PLUGGY_UNAVAILABLE`. The exception never carries the response body, apiKey or secret.
- Mapping (`PluggyAssetMapper`): `currentValue` = `balance` (net of IR/IOF, matches the bank app), never `amount` (gross). Ignored, and reported back with a reason: `TOTAL_WITHDRAWAL` (`WITHDRAWN`), balance ≤ 0 (`ZERO_BALANCE`), value date more than 30 days before the sync date (`STALE`), credit-card accounts (`CREDIT_ACCOUNT`). Checking/savings accounts become type `CONTA`. One row per Pluggy position (lots of the same security aren't merged). `external_id` = Pluggy's investment/account `id`, the only identifier that survives a sync (the asset's own `id` changes every time); `original_value` = `amountOriginal`, which Pluggy only sends for fixed income. Neither is exposed by the API.
- Sync (`PluggySyncService`): per connection, network calls outside any transaction, then one `TransactionTemplate` transaction deletes that item's `PLUGGY` rows, inserts the new ones and updates `pluggy_connections`. A failing connection keeps its previous assets and records `last_error`. In-memory `ReentrantLock`: concurrent sync → 409. Manual assets are never touched. Goal links live in `goal_links`, keyed by `Asset.linkKey()` (no FK to `assets`), so they outlive this delete-and-insert.
- Triggers: `PluggySyncJob` daily at 07:00 `America/Sao_Paulo` (`@Lazy(false)`), and `POST /api/assets/sync`. State per connection: `GET /api/assets/connections`.
- Config (`application.properties`, `@Value`): `app.pluggy.base-url` (`PLUGGY_BASE_URL`, default `https://api.pluggy.ai`), `app.pluggy.client-id` (`PLUGGY_CLIENT_ID`), `app.pluggy.client-secret` (`PLUGGY_CLIENT_SECRET`), `app.pluggy.item-ids` (`PLUGGY_ITEM_IDS`, `Institution=<itemId>[:Person]` comma-separated; malformed entries are dropped with a warning that doesn't echo the value). "Configured" = client id + secret + at least one valid connection.
- Without credentials (dev, CI, tests): everything boots; the job logs and skips, `POST /assets/sync` returns 409 "não configurada", `GET /assets/connections` returns `[]`. Tests mock `PluggyClient` with `@MockitoBean`; `PluggyClient` itself is tested with `MockRestServiceServer`.
- Logging: never monetary values, asset names, full itemId, apiKey or secret — only institution name, counts and short error codes.
- Not handled: client secret expiry warning, automatic retry, multi-instance locking (ShedLock).

**Package registry (build-time only):**
- GitHub Packages — `io.loghub:loghub-logger` dependency resolved from `https://maven.pkg.github.com/LogHub-Open/loghub-sdk` (`pom.xml`)
  - Auth: GitHub token via Maven `settings.xml`, injected as Docker BuildKit secret `maven_settings` in `Dockerfile` (not committed, not in `.env.example`)
  - Dependency is declared but has no call sites in `src/main/java` — not actively used at runtime

## Data Storage

**Databases:**
- PostgreSQL (single database)
  - Connection: `spring.datasource.url` built from `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASS` env vars (`application-prod.properties`); hardcoded `jdbc:postgresql://localhost:5432/aque` in dev
  - Client/ORM: Spring Data JPA + Hibernate, driver `org.postgresql:postgresql`
  - Schema managed by Flyway migrations: `src/main/resources/db/migration/V1__create_schema.sql` … `V13__create_goal_links.sql`; `ddl-auto=validate` (Hibernate never auto-generates schema)
  - Prod pool: HikariCP, `maximum-pool-size=5`, `minimum-idle=2`, `connection-timeout=20000` (tuned for Raspberry Pi 3B)
  - Test databases: real Postgres via Testcontainers, injected via `@ServiceConnection`

**File Storage:** None.
**Caching:** None (no Redis/Caffeine/Spring Cache).

## Authentication & Identity

Custom, self-hosted JWT auth (no external identity provider / OAuth):
- `src/main/java/com/aque/security/JwtFilter.java` (validates `Authorization: Bearer` header per request), `JwtService.java` (issues/parses tokens via `io.jsonwebtoken` / jjwt 0.12.6), `CustomUserDetailsService.java`
- Config: `src/main/java/com/aque/config/SecurityConfig.java`
- Stateless — no server-side sessions
- Secret/expiry: `app.jwt.secret` (env `JWT_SECRET`, no default outside dev/test — boot fails if unset in prod), `app.jwt.expiration-ms` (env `JWT_EXPIRATION_MS`, default `86400000` ms / 24h)
- Login/registration flow: `src/main/java/com/aque/auth/` (`AuthController`, `AuthService`, DTOs under `auth/dto/`)

## Monitoring & Observability

**Error Tracking:** None (no Sentry, Bugsnag, or similar).

**Logs:** Logback (Spring Boot default), configured in `src/main/resources/logback-spring.xml`. Log levels per profile: dev sets `com.aque=DEBUG`, `org.springframework.security=DEBUG`; prod sets `com.aque=INFO`, `org.springframework.security=WARN`. `io.loghub:loghub-logger` dependency present in `pom.xml` but unused in code.

## CI/CD & Deployment

Self-hosted on an x86_64 homelab server, production runtime is a Docker container built from `Dockerfile`. `.github/workflows/ci.yml` runs the tests on every PR and push to `dev`/`main`, and on push to `main` publishes the image to GHCR (`latest` + `sha-<commit>`); the homelab pulls and runs it.

## Environment Configuration

**Required env vars** (`.env.example`):
- `DB_USER`, `DB_PASS`, `DB_HOST` (default `localhost`), `DB_PORT` (default `5432`), `DB_NAME` (default `aque_db`)
- `JWT_SECRET` (required, no default in prod), `JWT_EXPIRATION_MS` (default `86400000`)
- `CORS_ALLOWED_ORIGINS` (empty by default — same-origin only)
- `PLUGGY_CLIENT_ID`, `PLUGGY_CLIENT_SECRET`, `PLUGGY_ITEM_IDS` (optional — Pluggy sync is off without them), `PLUGGY_BASE_URL` (optional)

**Secrets location:**
- Local dev: `.env` file (gitignored, templated by `.env.example`) — not read by Spring directly; must be exported to the process environment or supplied via `./mvnw` / Docker Compose env injection
- Docker build: Maven GitHub Packages credentials supplied via BuildKit secret `maven_settings`, not stored in this repo
- Production secrets (DB creds, JWT secret, Pluggy client id/secret and item ids) are injected as container environment variables at deploy time

## Webhooks & Callbacks

None — no incoming or outgoing webhook endpoints.
