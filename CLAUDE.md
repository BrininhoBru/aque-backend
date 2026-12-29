# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Commands

```bash
# Run the app (dev profile, needs Postgres — see .env.example)
./mvnw spring-boot:run

# Run all tests (JUnit 5 + Testcontainers, needs Docker)
./mvnw test

# Run a single test class
./mvnw test -Dtest=TransactionServiceTest

# Build jar
./mvnw clean package
```

Lint/format: no formatter is configured yet (no Spotless/Checkstyle, no `.editorconfig`) —
match the indentation and style of neighboring files.

## Architecture

**aque-backend** is a Spring Boot 4 (Java 25) REST API for a personal finance app, serving the `aque-web` Angular SPA. All routes are under `/api` (`server.servlet.context-path`).

### Package-by-feature layout

`src/main/java/com/aque/<domain>/` — each domain (`auth`, `user`, `transaction`, `category`, `person`, `recurring`, `split`, `dashboard`, `asset`, `goal`) follows the same shape:

```
<domain>/
  <Domain>Controller.java
  <Domain>Service.java
  <Domain>Repository.java
  <Domain>.java          # JPA entity
  dto/request/, dto/response/   # request/response DTOs (records)
```

Cross-cutting concerns live outside the domains: `config/` (`SecurityConfig`, `OpenApiConfig`), `security/` (`JwtFilter`, `JwtService`, `CustomUserDetailsService`), `exception/` (global exception handling), `health/` (Docker healthcheck endpoint).

### Auth

Stateless JWT auth. `JwtFilter` validates the `Authorization: Bearer` header on every request; `JwtService` issues/parses tokens (secret + expiry via `app.jwt.secret` / `app.jwt.expiration-ms`, both env-overridable — see `.env.example`). No sessions.

**401 vs 403 contract with `aque-web`:** `401` is returned only by `GlobalExceptionHandler.handleBadCredentials` for wrong credentials at `POST /auth/login`. A missing, invalid, or expired token on any protected route falls through to Spring Security's default (`403`), since `JwtFilter` never populates the `SecurityContext` for those requests — there's no custom `AuthenticationEntryPoint` overriding it. `aque-web`'s `authInterceptor` depends on this exact split to decide when to force a logout. If this ever changes (e.g. adding an `AuthenticationEntryPoint` that returns 401 for missing tokens), update the matching note in `aque-web/CLAUDE.md` and its `authInterceptor`.

### Database

PostgreSQL, schema managed by **Flyway** (`src/main/resources/db/migration/V*.sql`, `ddl-auto=validate` — never let Hibernate auto-generate schema, add a new `V{n}__description.sql` migration instead). Tests use Testcontainers to spin up a real Postgres.

### Config profiles

`application.properties` holds shared config; `application-dev.properties` / `application-prod.properties` hold profile overrides. Active profile defaults to `dev` (`spring.profiles.active`).

### API docs
Swagger UI at `/api/swagger-ui.html`, OpenAPI JSON at `/api/v3/api-docs` (springdoc).

### CORS
Explicit `CorsConfigurationSource` in `SecurityConfig`, allowed origins from `app.cors.allowed-origins` (env `CORS_ALLOWED_ORIGINS`, empty by default). **Required in local dev**: `aque-web`'s dev proxy uses `changeOrigin: true`, so the backend sees a `Host` header that doesn't match the browser's `Origin` header — Spring treats this as a real cross-origin request even though it's same-origin from the browser's point of view. Without `CORS_ALLOWED_ORIGINS=http://localhost:4200` (or whatever port the dev server uses) in `.env`, every request from `aque-web` — including `/auth/login` — is rejected with `403` before it reaches any controller. In production this stays empty, since Nginx proxies same-origin with no `changeOrigin` rewrite.

### Pluggy (first external integration)

Bank assets come from a read-only sync with [Pluggy](https://pluggy.ai) (Open Finance, personal
access via Pluggy Passport), in `pluggy/`: `PluggyClient` (Spring `RestClient`, 30s timeout,
apiKey cached 100 min), `PluggyAssetMapper` (pure mapping + ignore rules), `PluggySyncService`
(per-connection atomic replace of `source=PLUGGY` assets in its own transaction; a failing
connection keeps its previous assets) and `PluggySyncJob` (daily 07:00 America/Sao_Paulo,
`@Lazy(false)` because prod uses lazy init). Manual endpoint `POST /assets/sync`, connection
state at `GET /assets/connections`. Config via `PLUGGY_CLIENT_ID`, `PLUGGY_CLIENT_SECRET`,
`PLUGGY_ITEM_IDS` (`Institution=<itemId>[:Person]`, comma-separated) — see `.env.example`.
**Runs fine without credentials**: the job just logs and `POST /assets/sync` returns 409; tests
mock `PluggyClient` (`@MockitoBean`) and never call the real API. Assets with `source=PLUGGY`
can't be edited/deleted (409); manual assets are never touched by the sync. Never log monetary
values, asset names, itemIds, apiKey or secret. Details in `.claude/docs/INTEGRATIONS.md`.

## Reference docs

Deeper, verified-against-code analysis lives in `.claude/docs/`: `ARCHITECTURE.md` (layers, data flow, anti-patterns), `CONVENTIONS.md` (naming, error handling, style), `STACK.md` (dependencies, versions), `STRUCTURE.md` (where to add new code), `TESTING.md` (test patterns/fixtures), `INTEGRATIONS.md` (external services, env vars), `CONCERNS.md` (tech debt, known bugs, fragile areas). Read the relevant one before a structural change or when this file doesn't have the answer.

Narrower, path-triggered conventions live in `.claude/rules/` (style, testing, security, API design, migrations, team-wide standards) and load automatically based on the files you touch.

## Key decisions

- **Single-admin, no ownership model** — personal/household finance app, not multi-tenant SaaS. Don't add `owner_id`/multi-tenancy without a real second-user requirement.
- **Flyway over Hibernate auto-DDL** — predictable, reviewable schema changes in production.
- **Stateless JWT, no sessions** — simple REST API consumed by one SPA (`aque-web`).

## Workflow

- Never commit directly to `main` or `dev` — always via PR (see `.claude/rules/standards.md`). PRs target `dev`; `main` only moves via a `dev` → `main` release PR, which is the only push that publishes an image (tag = full commit SHA, plus an `image-digest` artifact). The homelab deploys it on its own within ~1 min — see **Deploy** below. `.github/workflows/ci.yml` runs `test` (`./mvnw -B verify`, Testcontainers) → `build` (Docker image, linux/amd64) → `report` on every PR and push to `dev`/`main`; only a push to `main` pushes the image to GHCR (`latest` + `sha-<commit>`). Third-party actions are pinned by commit SHA and kept current by Dependabot (`.github/dependabot.yml`, targets `dev`).
- Commit messages follow Conventional Commits (`feat:`, `fix:`, `chore:`...) — the `commit-msg` skill generates and commits directly.
- Known gaps against `.claude/rules/standards.md`'s mandatory tooling: no automated lint/format (no Spotless/Checkstyle, so CI has no quality stage), no pre-commit hook, no semantic-release/automatic versioning. CI does gate on tests (`ci.yml`).

## Deploy

Production runs on an x86_64 homelab (LAN only, Traefik at `http://aque.internal`) from a checkout of
this repo. `deploy/` holds the production compose (Postgres + backend + web) and the `aque-deployer`
container, which polls each repo's `main` every 60 s, downloads the `image-digest` artifact of the
CI run and deploys by `<sha>@<digest>`, with a `pg_dump` before every backend deploy and automatic
rollback on a failed healthcheck. Runbook (logs, manual rollback, DB restore, bootstrap):
`deploy/README.md`. Consequences for code changes:
- Migrations must stay compatible with the previous backend version (rollback swaps only the image) —
  see `.claude/rules/migrations.md`
- Changes under `deploy/deployer/*.py|*.sh` reach production with the next backend release; changes
  to `deploy/deployer/Dockerfile` or the `aque-deployer` service need a manual
  `docker compose up -d --build aque-deployer` on the homelab

## Common flows

- Security review of a diff: `/security-review`
- Generate a PR description from the git diff: `/gerar-pr`
- Generate a commit message (Conventional Commits, English, no ticket prefix — this team doesn't use a ticket/board on branch names): skill `commit-msg` — triggers automatically on "commit this" / "write a commit message", and commits directly
- Standalone code review (no edits): delegate to the `code-reviewer` subagent
- Investigate a bug/failing test: delegate to the `debugger` subagent
