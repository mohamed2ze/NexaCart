# Configuration and Operations

This document covers runtime configuration, profiles, local operations, deployment expectations, and known limitations. For build/test conventions, see [DEVELOPMENT.md](DEVELOPMENT.md). For symptom-based fixes, see [TROUBLESHOOTING.md](TROUBLESHOOTING.md).

## Profiles

| Profile | Purpose |
|---|---|
| default (no profile) | Production-like safe defaults: no dev seeding, no payment simulator. A valid JWT secret and database are still required. OpenAPI is enabled unless the production profile is active. |
| `dev` | Enables idempotent sample data and the payment simulator. Used by `compose.yaml`. |
| `test` | Test-only JWT secret and fee configuration, used with Testcontainers. Rate limiting is disabled for deterministic tests. |
| `prod` / `production` | Resolved seed/simulator enablement fails startup. OpenAPI off, ECS JSON logs, private management on loopback 8081. `production` includes `prod`. |
| `otlp` (additional) | Enables OTLP metrics/traces only with both environment-provided signal endpoints. Use with `prod`, not instead of it. |

`application-prod.yml` is a baseline, not a complete platform. See [PRODUCTION.md](PRODUCTION.md) and
`deploy/prod/` for TLS, separate DB roles, private networks, mounted secrets, monitoring and runnable
backup/restore controls. `ProductionGuard` checks resolved settings regardless of profile ordering.

## Environment variables

Copy `.env.example` to `.env` when using Docker Compose. Never commit `.env` or real credentials.

```bash
cp .env.example .env
sed -i "s|^NEXACART_JWT_SECRET=.*|NEXACART_JWT_SECRET=$(openssl rand -base64 48)|" .env
```

The app refuses to start if `NEXACART_JWT_SECRET` is missing, is not valid Base64, or decodes to fewer than 32 bytes. Compose does not provide an insecure fallback.

| Variable | Required | Default | Purpose |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | No | none | Selects a Spring profile (`dev`, `test`, `prod`/`production`). Compose sets `dev`. |
| `NEXACART_JWT_SECRET` | Yes | none | Base64-encoded HMAC key, at least 32 decoded bytes. Generate with `openssl rand -base64 48`. |
| `NEXACART_JWT_ISSUER` | No | `nexacart` | JWT issuer and issuer validation. |
| `NEXACART_JWT_TTL_SECONDS` | No | `900` | Access-token lifetime in seconds. |
| `DB_URL` | No | `jdbc:postgresql://localhost:5432/nexacart` | JDBC URL. Compose sets the `postgres` service host. |
| `DB_USER` | No | `nexacart` | Database user. |
| `DB_PASSWORD` | No | `nexacart_dev_password` | Database password. Use a real secret outside local development. |
| `DB_POOL_SIZE` | No | `10` | Hikari maximum pool size. |
| `SERVER_PORT` | No | `8080` | Application HTTP port. Compose maps host `APP_PORT` to container port 8080. |
| `NEXACART_CORS_ALLOWED_ORIGINS` | No | `http://localhost:3000,http://localhost:5173` | Comma-separated explicit frontend origins. |
| `NEXACART_SHIPPING_FEE` | No | `5.99` | Flat shipping fee. |
| `NEXACART_FREE_SHIPPING_THRESHOLD` | No | `100.00` | Free-shipping subtotal threshold. |
| `NEXACART_CURRENCY` | No | `USD` | ISO currency code stored on orders/payments. |
| `NEXACART_UNPAID_ORDER_EXPIRY_SECONDS` | No | `0` | Age in seconds after which an unpaid pending order qualifies for automatic cancellation. Zero disables expiry. |
| `NEXACART_PAYMENT_SIMULATOR_ENABLED` | No | `false` (`true` in `dev`) | Enables the development simulator; `true` fails production startup. Runtime guard remains. |
| `NEXACART_RATE_LIMIT_ENABLED` | No | `true` | Enables IP and all-attempt per-account login limiting. |
| `NEXACART_RATE_LIMIT_MAX_ATTEMPTS` | No | `10` | Requests per IP and endpoint per window. |
| `NEXACART_RATE_LIMIT_WINDOW_SECONDS` | No | `60` | IP limiter fixed window length in seconds. |
| `NEXACART_RATE_LIMIT_ACCOUNT_MAX_ATTEMPTS` | No | `5` | All logins per normalized email per window; `0` disables account limiting only. |
| `NEXACART_RATE_LIMIT_ACCOUNT_WINDOW_SECONDS` | No | `900` | Account window in seconds; success does not reset it. |
| `NEXACART_SEED_ENABLED` | No | `false` (`true` in `dev`) | Enables the dev-only seeder. |
| `NEXACART_SEED_CUSTOMER_PASSWORD` | No | `Customer123!` in `dev` | Password for seeded customers. Development only. |
| `NEXACART_ADMIN_EMAIL` | No | `admin@nexacart.local` | Development administrator email. |
| `NEXACART_ADMIN_PASSWORD` | No | empty | If set in `dev`, creates the administrator. Never commit a real admin password. |
| `NEXACART_OPENAPI_ENABLED` | No | `false` in `prod` | Enables Swagger/OpenAPI in the production profile. |
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `DB_PORT`, `APP_PORT` | Compose only | dev values | Compose database and port configuration. |
| `FORWARD_HEADERS_STRATEGY` | No | `none` | `native` only behind a deliberately trusted Tomcat proxy. |
| `TRUSTED_PROXY_REGEX` | No | empty | Exact proxy IP regex; empty trusts none. |
| `MANAGEMENT_PORT`, `MANAGEMENT_ADDRESS` | No | `8081`, `127.0.0.1` in prod | Private production actuator listener. |
| `NEXACART_PROMETHEUS_ENABLED` | No | `false` | Optional registry; prod exposes its endpoint privately with ADMIN required. |
| `OTEL_EXPORTER_OTLP_METRICS_ENDPOINT` | With `otlp` | none | Full OTLP HTTP/protobuf metrics URL. |
| `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT` | With `otlp` | none | Full OTLP HTTP/protobuf traces URL. |
| `TRACING_SAMPLING_PROBABILITY` | No | `0.1` | Trace sampling probability, 0–1. |
| `NVD_API_KEY` | Security CI | none | Actions secret, never in the runtime app. |

The application refuses to start without a valid JWT secret. Compose forwards the JWT issuer, TTL, CORS, order, payment, rate-limit, and seed settings shown in `.env.example` and `compose.yaml`.

Compose does not forward every variable in this table. In particular, `DB_POOL_SIZE` and `NEXACART_OPENAPI_ENABLED` are not in the `app` service environment; add them to `compose.yaml` if they must be set for the container. The app container always listens on port `8080`; `APP_PORT` only changes the host-side mapping. Use `SERVER_PORT` when running the JAR directly.

For frontend integration, CORS allows only the configured origins, the methods `GET`/`POST`/`PUT`/`PATCH`/`DELETE`/`OPTIONS`, the headers `Authorization`, `Content-Type`, and `Idempotency-Key`, and exposes `Location`. Credentials are disabled. See the [API guide](API.md#cors-and-rate-limiting).

## Authentication rate limiting

POST login/register use separate IP/endpoint windows keyed by servlet `getRemoteAddr()` and the
canonical path. Context/matrix stripping, segment-wise URI decoding (not form/`URLDecoder` decoding),
duplicate-slash and dot-segment normalization unify equivalent keys. Encoded separators cannot
change structure. The unchanged StrictHttpFirewall rejects matrix/duplicate/dot/unsafe paths
before routing; filter unit tests conservatively count those forms too. Encoded unreserved letters
actually route through MockMvc and share the plain endpoint bucket in the integration test.
Raw `X-Forwarded-For` is ignored; only the container's configured proxy trust may rewrite the address.
Without it, proxy clients share a bucket. See the exact-IP reference in [PRODUCTION.md](PRODUCTION.md).

Login additionally admits **all** attempts atomically by trimmed/lower-case (`Locale.ROOT`) email
across IPs: five attempts per 900 seconds by default, including successes. Success does not clear
the window. Counting admissions avoids concurrent check/failure-update races. DTO binding happens
before account limiting; the filter never reads the body. Blocked requests do not extend the window.

Both limits return `429 RATE_LIMIT_EXCEEDED` and remaining-window `Retry-After`. Each map has a hard
10,000-key bound: expired entries are reclaimed on traffic, and new keys fail closed when all slots
are active (no active-key eviction bypass). `NEXACART_RATE_LIMIT_ENABLED=false` disables both; account
maximum `0` disables only account limiting. State is per-instance/reset on restart. The normal test
profile disables limits; focused tests explicitly enable them. Replicas need shared storage/a gateway.

## Database setup and migrations

Flyway runs automatically at startup from `src/main/resources/db/migration`. The initial migration creates the normalized schema, constraints, partial unique indexes, and search indexes, and enables the PostgreSQL `pg_trgm` extension.

Hibernate is configured with `ddl-auto: validate`; it never modifies the schema. Flyway `clean` is disabled.

`V2__widen_monetary_bounds.sql` widens order aggregates, order-item line totals and payment amounts to
`NUMERIC(18,2)`, preserving `NUMERIC(12,2)` unit prices and V1 data. Checkout caps every computed order
amount at `9,999,999,999,999.99` with `422 ORDER_TOTAL_EXCEEDED`. Plan for DDL locks on large tables.
Fresh-install and V1-upgrade integration tests cover this migration.

Admin role/enabled changes serialize through the global `nexacart.admin.invariant` transaction
advisory lock. Address mutations serialize per `nexacart.address:<user UUID>`; carts use an upsert
before reads/row locks. These locks share the JPA/JDBC transaction and release on commit/rollback.
For slow mutations, inspect `pg_stat_activity` / `pg_locks`; never substitute session locks.

Start only PostgreSQL with Compose:

```bash
docker compose up -d postgres
docker compose ps
```

The named volume `nexacart_pgdata` persists data across restarts. To reset local data intentionally:

```bash
docker compose down -v
```

To inspect the database:

```bash
docker compose exec postgres psql -U nexacart -d nexacart
```

## Running the application

The [quick start](../README.md#quick-start) covers the local Compose stack and Maven with PostgreSQL.

### Packaged JAR

Start PostgreSQL with `docker compose up -d postgres`, or set `DB_URL`, `DB_USER`, and `DB_PASSWORD` for an existing database.

```bash
mvn -DskipTests package
export NEXACART_JWT_SECRET="$(openssl rand -base64 48)"
java -jar target/nexacart-1.0.0.jar
```

Without the `dev` profile, seeding and the payment simulator remain disabled.

## Development accounts and seed data

Seeding runs only with `dev & !prod & !production` and `nexacart.seed.enabled=true`, idempotently by
email/SKU. Production startup rejects enabled seeding or simulation. It creates:

- An administrator from `NEXACART_ADMIN_EMAIL` / `NEXACART_ADMIN_PASSWORD` when the password is non-blank.
- Customers `customer1@nexacart.local` and `customer2@nexacart.local` with `NEXACART_SEED_CUSTOMER_PASSWORD`.
- One default address for `customer1` if the account has no addresses.
- Four categories and twelve products with varying stock levels and low-stock thresholds.

With the example `.env.example` values:

| Account | Email | Password |
|---|---|---|
| Administrator | `admin@nexacart.local` | `ChangeMe_Admin_Dev_123!` |
| Customer | `customer1@nexacart.local` | `Customer123!` |
| Customer | `customer2@nexacart.local` | `Customer123!` |

Use these credentials only for local development. The seeder leaves existing accounts in place, including their passwords. Follow the [first checkout walkthrough](DEVELOPMENT.md#try-a-first-checkout) to exercise the API with the seeded data.

## Endpoints and API documentation

When running:

- Swagger UI: `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`
- Health: `http://localhost:8080/actuator/health`
- Actuator info (authenticated): `http://localhost:8080/actuator/info`

Use the **Authorize** button in Swagger UI with a token from the login endpoint. In `prod`/`production`, OpenAPI is disabled by default and can only be enabled explicitly with `NEXACART_OPENAPI_ENABLED=true`.

## Logging, health, and shutdown

- The application uses graceful shutdown with a 20-second shutdown phase timeout.
- Actuator normally exposes `health` and `info`; non-health routes require ADMIN. Production adds
  optional `prometheus` on its separate loopback management listener, not a public diagnostic surface.
- Probes `/actuator/health/liveness` and `/actuator/health/readiness` are enabled. Overall health also
  checks PostgreSQL; liveness excludes it. Use readiness for routing, liveness for restarts.
- Production stdout uses native ECS JSON with trace/span correlation. Export is **off by default**;
  add `otlp` plus both endpoint variables for metrics/traces. Development logs remain readable.
  Never enable body/Authorization/bind-value logging. See [monitoring examples](PRODUCTION.md#3-monitoring-metrics-and-tracing).
- The Compose health check calls `GET /actuator/health` and waits for `"status":"UP"`.
- SQL logging is set to `WARN` by the `dev` profile. Raise it temporarily with `LOGGING_LEVEL_ORG_HIBERNATE_SQL=DEBUG` (or `--logging.level.org.hibernate.SQL=DEBUG`) when diagnosing queries. Do not log request bodies containing passwords or `Authorization` headers.
- Logs do not include passwords or bearer tokens. Application errors are handled centrally, and `500` responses do not include stack traces.

## Payment simulation limitations

- `SimulatedPaymentProvider` is **not a real payment processor**. A simulated success is only a local state transition; no money moves and no card data is accepted or stored.
- The simulator is enabled by the `dev` profile or by setting `NEXACART_PAYMENT_SIMULATOR_ENABLED=true` outside `prod`/`production`. It is always blocked in `prod`/`production`, regardless of that setting.
- Both payment initiation (`POST /api/v1/orders/{orderId}/payments`) and simulation (`POST /api/v1/payments/{id}/simulate`) require an enabled provider and return `503 PAYMENT_PROVIDER_UNAVAILABLE` otherwise. Reading existing payment records is not gated.
- There is no raw card-number or CVV storage anywhere in the schema or API.
- Duplicate completion notifications are safe because the payment row is locked, terminal states are checked, provider references are unique, and only one pending payment per order is allowed.
- Refunds are synchronous in the simulator. A real provider may require asynchronous callbacks, signatures, and reconciliation.
- To integrate a real provider, implement `PaymentProvider`, verify webhook signatures against the provider's official documentation, store provider event IDs for deduplication, and disable the simulator in production.
- The client-provided simulation outcome is trusted only because this is an explicitly isolated development simulator. It is never treated as production payment evidence.

## Security posture

- BCrypt cost 12; plaintext passwords are never stored or returned.
- JWT HMAC-SHA256 signature, expiry, and issuer are validated; `jti` revocation and current account state are checked per request.
- The JWT secret is loaded from the environment and must be at least 32 bytes after Base64 decoding.
- Sessions are stateless and CSRF is disabled because no cookies are used for authentication. If cookie-based authentication is added, CSRF protection must be enabled.
- CORS uses an explicit origin list and allows only the headers required by the API.
- Method and URL authorization protect administrative endpoints.
- Ownership checks protect cart, addresses, orders, payments, and reviews. Cross-customer access returns 404 to avoid resource enumeration.
- Review eligibility requires a delivered purchase and one review per customer/product; ownership-protected updates/deletes return 404.
- Administrators cannot demote/disable themselves; transaction-serialized mutations preserve the last enabled administrator under concurrency.
- DTOs prevent mass assignment; public registration cannot assign a role; requests never contain trusted prices or totals.
- Bean Validation covers request bodies; database constraints enforce critical invariants.
- JPA parameter binding and specification predicates avoid string-concatenated SQL.
- Central exception handling returns stable error codes without stack traces.
- Actuator exposure is minimal; only status-only health is public. Production metrics are private/admin-authenticated.
- Login/register have bounded canonical IP buckets and a separate all-attempt login email bucket, per instance.
- Logs do not include passwords or bearer tokens.
- Database `clean` is disabled and Flyway migrations own schema changes.

### Security and operational limitations

- The rate limiter is in-memory and per-instance; a distributed deployment needs Redis or an API gateway.
- Access tokens cannot be un-issued except through the denylist (logout), account disablement, or role changes. There are no refresh tokens or token families.
- Every authenticated request performs database checks for revocation and current role. This is a deliberate security-over-latency trade-off.
- The payment simulator is development-only and does not represent a production payment integration.
- Order creation reserves stock immediately by deducting it. [Unpaid order expiry](#unpaid-order-expiry) can release abandoned reservations.
- Admin status changes are trusted administrative operations; an admin may confirm an unpaid order deliberately.
- Swagger/OpenAPI is public in `dev`. Disable it in `prod` (the default in `application-prod.yml`).
- `deploy/prod/` supplies a TLS/private-network reference and [PRODUCTION.md](PRODUCTION.md) supplies
  concrete secrets, monitoring and restore procedures; the hosting platform still owns secret
  storage, backup scheduling, alerting and HA.

## Unpaid order expiry

Set `NEXACART_UNPAID_ORDER_EXPIRY_SECONDS` to a positive value such as `3600` to enable expiry.
The job considers up to 100 pending orders each minute, oldest first. A due order becomes
`CANCELLED` through the normal cancellation transaction. It releases inventory and closes any
pending payment. The ledger identifies the expiry in its reason and leaves the actor empty.
An order confirmed manually or with a successful payment keeps its reservation.

The job measures age from the original creation time, including orders placed before expiry was
enabled. Review the existing pending backlog before turning it on or shortening the window.
A failed cancellation leaves its order pending, logs the order ID, and lets the sweep move on.
After a failed stock restore, lower available stock to make room and let a later sweep retry,
or retry cancellation through the API.

## Known limitations

- No refresh tokens, email verification, password reset, or multi-factor authentication.
- No discount-code engine; `discountAmount` is a persisted field currently always `0.00`.
- No email/SMS notifications, outbox, or message broker.
- No product variants/options or per-variant inventory.
- No real payment-provider integration.
- No admin review moderation.
- Shipping fee and free-shipping threshold are global configuration, not per-region rules.
- Search is SQL `LIKE` over trigram-indexed `lower(name)`/`lower(description)` expressions plus an unindexed SKU match, rather than a dedicated search engine.
- Rate limiting and other in-memory state do not coordinate across instances.
- Backup/restore and recovery procedures are documented in [PRODUCTION.md](PRODUCTION.md), but no
  automated backup scheduler/PITR or migration rollback is included. Flyway remains forward-only.

## Potential future improvements

- Real payment-provider adapter with signed webhooks, provider event deduplication, and asynchronous refunds.
- Refresh-token rotation and token-family revocation.
- Redis-backed distributed rate limiting/caching.
- Transactional outbox plus email notifications for order events.
- Discount/promotion engine with usage limits.
- Product variants and warehouse-level inventory.
- Full-text search or a dedicated search engine if catalog size requires it.
- Managed durable telemetry/backup backends and platform alerting/retention.

## CI and security scanning

`.github/workflows/ci.yml` runs on PRs, `main` pushes, weekly schedules and manual dispatch:

1. `mvn -B clean verify`: PostgreSQL tests, Checkstyle 3.6.0 / engine 14.4.0, SpotBugs 4.10.5.0,
   JaCoCo 0.8.16 (84% line / 69% branch gates), packaged JAR and CycloneDX 2.9.3 JSON SBOM.
2. Validate both Compose files, build `nexacart:ci`, and scan **that actual image** with Trivy 0.76.2.
   The filesystem scan reuses the verification job's Maven cache to resolve dependencies and checks
   secrets and misconfigurations. The image and filesystem scans each produce their own reports and
   enforce a HIGH/CRITICAL gate that includes **unfixed** findings. Full JSON/table/SARIF reports
   retain all severities.
3. OSV-Scanner action 2.7.0 scans POM and resolved SBOM and fails on **any** known vulnerability
   (scanner's nonzero exit default, equivalent to `fail-on-vuln: true`), including full PR/fork scans.
4. OWASP Dependency-Check 13.0.0 uses the `security` Maven profile, fails on CVSS **>= 7.0**, and
   generates HTML/JSON/SARIF. `NVD_API_KEY` is strongly recommended generally and **required by this
   CI gate**: configure the Actions secret. Missing/invalid keys or update/scan errors fail, never pass
   silently. Local execution here was blocked by an empty key/no NVD data, not suppressed.

Normal Maven builds do not query vulnerability feeds. The distribution SBOM includes compile,
runtime/provided and transitive dependencies, excludes test-only tools, is attached with Maven's
`cyclonedx` classifier and uploaded as `sbom`. Dependency-Check includes test scope; OSV also scans
the POM. CI caches NVD data in `~/.cache/dependency-check` by tool version/date and refreshes it;
never accept stale/error results as a successful scan.

Artifacts: `target/bom.json`, `target/site/jacoco/{index.html,jacoco.xml}`, `target/checkstyle-result.xml`,
`target/spotbugs{Xml.xml,.html}`, `target/surefire-reports/`, `target/dependency-check-report.*`, and
`reports/{osv.sarif,trivy-*.json,trivy-*.txt,trivy-*.sarif}` in scan jobs. Artifacts upload even on
gating failures; SARIF goes to code scanning when the token can write security events. Fork PRs
receive no NVD key and skip Dependency-Check; their OSV/Trivy gates still run, preserving artifacts
instead of privileged SARIF uploads. No `pull_request_target` or secret-bearing fork execution.

Actions have immutable full SHA pins and read-only contents permissions; only scan publishing jobs
request `security-events: write`. The [March 2026 Trivy advisory](https://github.com/aquasecurity/trivy/security/advisories/GHSA-69fq-xp46-6x23)
was reviewed: legacy mutable tags were compromised. The pinned post-incident **immutable, signed and
verified** [v0.36.0 release](https://github.com/aquasecurity/trivy-action/releases/tag/v0.36.0) resolves
to `ed142fd0673e97e23eac54620cfb913e5ce36c25`; nested setup/cache actions are SHA-pinned too.
The CLI is explicitly 0.76.2, not compromised 0.69.4/0.69.5/0.69.6. OSV 2.7.0 resolves to
`b1d267aea5211fa648d9d442fa64b90dbdcbdd36` (official release; its tag key is not GitHub-verified).
Other action pins were resolved from official releases and their commits verified using GitHub's API.
Review provenance and transitive actions/images again on updates, not just the mutable tag name.

OSV initially detected **CVE-2026-118259 / GHSA-ccrj-gw8r-854m** in OTel 1.62.0. The aligned 1.68.0
BOM fixes it (upstream fixes start at 1.67.0); remove the explicit override only when Boot manages a
patched version. No vulnerability suppressions are currently included. A future false-positive
suppression must identify the exact package/advisory, evidence/reason, reviewer and expiry; never
globally ignore severities or packages. SpotBugs has only individually enumerated constructor/field
DI false positives in `config/spotbugs/exclude.xml`, not vulnerability/general static-check exclusions.

Local scans (Docker for OSV/image; Trivy installed from an official verified release):

```bash
mvn clean verify
export NVD_API_KEY # inject securely; do not put its value in shell history
mvn -B -Psecurity dependency-check:check
docker build --tag nexacart:ci .
trivy fs --scanners vuln,secret,misconfig --severity HIGH,CRITICAL --exit-code 1 .
trivy image --severity HIGH,CRITICAL --exit-code 1 nexacart:ci
docker run --rm -v "$PWD:/src:ro" -w /src ghcr.io/google/osv-scanner-action:v2.7.0 \
  --lockfile=pom.xml --lockfile=target/bom.json
```

Dependabot monitors Maven, GitHub Actions, Docker and both Compose manifests weekly. Minor/patch
updates are grouped; majors require individual review and nothing is auto-merged. Keep Dependabot
alerts/security updates enabled in repository settings; the config does not disable security fixes.

The Dockerfile is a multi-stage Java 21 build. The runtime stage upgrades its BusyBox and OpenSSL
packages from the base image's Alpine stable repositories before switching to the `nexacart` user.
Root Compose binds the development stack to localhost. See `deploy/prod/` and
[the production runbook](PRODUCTION.md) for the production reference.
