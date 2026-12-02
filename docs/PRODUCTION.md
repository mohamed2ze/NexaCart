# Production deployment and recovery runbook

This is a **single-host reference**, not an HA platform or a payment-processing deployment.
Payments remain unavailable in production until a real provider is implemented. Read
[OPERATIONS.md](OPERATIONS.md) for settings and [ARCHITECTURE.md](ARCHITECTURE.md) for invariants.

## 1. Prerequisites and release order

- Linux host with supported Docker Engine/Compose, persistent encrypted storage, DNS, and
  inbound TCP 80/443 (UDP 443 optional). Restrict SSH and Docker administration to operators.
- Reserve the unused `172.30.0.0/28` subnet. The dynamic pool `172.30.0.8/29` leaves the
  proxy's fixed address outside the pool. If changing the subnet, update the pool, proxy address,
  and app's exact `TRUSTED_PROXY_REGEX` together.
- A secret manager, an OTLP backend if enabled, encrypted offsite backups, and tested restore access.
- Run `mvn clean verify` and the CI security gates. Review the SBOM and scan reports. Prefer an
  approved registry image pinned by digest via `NEXACART_IMAGE` rather than rebuilding on a host.
- Back up before a release. Apply forward migrations once, wait for healthy readiness, then
  send traffic. Drain old instances before an incompatible migration; no automatic rollback is promised.

Validate the reference without starting anything:

```bash
docker compose --env-file deploy/prod/.env.prod.example -f deploy/prod/compose.yaml config --quiet
```

Set non-secret platform environment variables (`SITE_ADDRESS`, `ACME_EMAIL`,
`NEXACART_CORS_ALLOWED_ORIGINS`, `NEXACART_IMAGE`, `NEXACART_SECRET_DIR`). The example file documents
them; do **not** deploy credentials through `.env`, shell history, image build arguments, or Git.

For the reference's file-backed Compose secrets, provision these files **outside the repository**
from the platform secret store. Compose file secrets are mounts, not an encrypted secret store.
Keep the parent directory root-owned and `0700`; selected mounted files must be readable by the
non-root container users (e.g. `0444` under that protected directory). Never print the contents.

| File in `NEXACART_SECRET_DIR` | Mount / purpose |
|---|---|
| `db_admin_password` | PostgreSQL bootstrap administrator; never mounted into the app |
| `db_migration_password` | `nexacart_migrator` / `spring.flyway.password` |
| `db_runtime_password` | `nexacart` / `spring.datasource.password` |
| `jwt_secret` | `nexacart.security.jwt.secret`, Base64 with at least 32 decoded bytes |

Example generation on a dedicated host (run as the operator permitted to provision secrets):

```bash
sudo install -d -m 0700 /run/nexacart
sudo sh -c 'umask 077; openssl rand -base64 48 > /run/nexacart/jwt_secret'
sudo sh -c 'umask 077; openssl rand -hex 32 > /run/nexacart/db_admin_password'
sudo sh -c 'umask 077; openssl rand -hex 32 > /run/nexacart/db_migration_password'
sudo sh -c 'umask 077; openssl rand -hex 32 > /run/nexacart/db_runtime_password'
sudo chmod 0444 /run/nexacart/jwt_secret /run/nexacart/db_admin_password \
  /run/nexacart/db_migration_password /run/nexacart/db_runtime_password
```

`/run` may be volatile: the platform must reprovision on reboot. Do not regenerate passwords for
an existing database without also rotating the corresponding PostgreSQL role credentials.
The production profile imports mounted config-tree secrets from `/run/secrets/`; environment variables are an
alternative when securely injected by a platform. Do not use both for the same key accidentally.

Start the private database first, then the app, then the TLS proxy:

```bash
docker compose -p nexacart-prod -f deploy/prod/compose.yaml up -d postgres
docker compose -p nexacart-prod -f deploy/prod/compose.yaml up -d app
docker compose -p nexacart-prod -f deploy/prod/compose.yaml up -d proxy
docker compose -p nexacart-prod -f deploy/prod/compose.yaml ps
curl --fail https://api.example.com/actuator/health/readiness
```

When building the reference locally, first run `docker compose -p nexacart-prod -f
deploy/prod/compose.yaml build app`. Do not run `down -v` on production data.

`10-init.sh` runs **only for a new volume**. It preinstalls `pg_trgm`, gives migrations a schema
owner role, and grants the runtime role DML/sequence privileges only, including future tables.
Neither app role is a superuser. On a managed/existing database, have the DBA provision equivalent
roles, extension, schema ownership and default privileges before starting. The reference mounts
migration credentials in the app for startup Flyway; a stronger platform can run migrations as a
separate release job and omit those credentials from the long-running process.

No production administrator is seeded. Register the initial account normally, then have a DBA
promote the verified account during controlled bootstrap, e.g. `UPDATE users SET role='ADMIN',
version=version+1, updated_at=now() WHERE email='verified.operator@example.com' AND enabled;`.
Subsequent changes go through the admin API and its invariant lock. Audit the bootstrap operation.

## 2. Production guards, TLS and network boundaries

- `prod` (or its `production` alias) is mandatory. Resolved seed or simulator enablement causes
  startup to fail, even if `dev` is also active. Do not override the guard to deploy simulated payments.
- Only the proxy publishes host ports. PostgreSQL has **no host port**, and application 8080 and
  management 8081 are internal. Never publish Docker's socket or OTLP receivers.
- Caddy obtains/renews TLS certificates, redirects HTTP to HTTPS, and sets HSTS, nosniff,
  frame-denial, referrer and API-appropriate CSP headers. Its `/data` certificate volume must persist.
  Verify DNS, certificate renewal and expiry alerts. Enable HSTS only for a domain whose subdomains
  all support HTTPS; adjust `includeSubDomains` for your own domain policy.
- Readiness includes PostgreSQL connectivity. Liveness checks the application lifecycle.
- Caddy exposes only the status-only health probes from the management listener. Other actuator
  routes and OpenAPI are blocked at the proxy. The app independently requires ADMIN for non-health
  actuator endpoints and never exposes `env`, `heapdump`, `threaddump` or `metrics`.
- Forwarding defaults to `none`. This reference uses Tomcat's `native` forwarding with **only**
  proxy `172.30.0.2` trusted. Caddy replaces client-supplied `X-Forwarded-*` and removes `Forwarded`.
  Test spoofed forwarding headers before changing this topology. Never use unrestricted framework
  forwarding on a listener reachable by arbitrary clients. The limiter uses `getRemoteAddr()` only.
- Networks separate ingress, proxy/app, database and telemetry. Containers have restart policies,
  resource limits, health checks, read-only roots and reduced privileges where practical. The
  PostgreSQL entrypoint temporarily needs its normal initialization privileges; the database process
  drops to the image's PostgreSQL user. The collector's health extension is private port 13133.

JWT HMAC rotation: generate a new secret, replace it in the platform secret store, and roll **all**
instances together. This implementation has no key ring: rotation invalidates existing tokens.
Force re-login, drain old instances, and revoke compromised credentials. Never log bearer tokens,
request bodies, passwords or exporter authentication headers. `NVD_API_KEY` belongs only in CI's
secret store; it is not a runtime application secret.

## 3. Monitoring, metrics and tracing

Production logs use native Boot ECS JSON, including MDC trace/span correlation when available.
Development logs remain readable. Ship stdout through the platform log agent with access controls,
retention and redaction; do not turn on HTTP-body/header or Hibernate bind-parameter logging.

OTLP is opt-in with the **additional** `otlp` Spring profile. Both full HTTP/protobuf signal URLs
must be configured; ordinary builds/tests export nothing and have no localhost collector dependency.
For the optional collector, inject these non-secret settings and an approved TLS backend endpoint:

```bash
export OTEL_PROFILE_SUFFIX=,otlp
export OTEL_EXPORTER_OTLP_METRICS_ENDPOINT=http://collector:4318/v1/metrics
export OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=http://collector:4318/v1/traces
export OTEL_BACKEND_ENDPOINT=https://your-otlp-backend.example
docker compose -p nexacart-prod -f deploy/prod/compose.yaml --profile telemetry up -d
```

Internal app-to-collector HTTP is confined to the private telemetry network. Backend export uses
TLS verification. Configure backend authentication/mTLS using platform-injected secrets in
`otel-collector.yaml` as appropriate; the reference intentionally includes no vendor credentials.
The collector batches and bounds memory; backend outages can lose telemetry (no durable queue).
Use a managed collector for durable buffering/HA. Traces sample 10% by default
(`TRACING_SAMPLING_PROBABILITY`); metrics are not sampled. Do not add account IDs/emails to metric tags.

Prometheus is optional: set `NEXACART_PROMETHEUS_ENABLED=true`. Scrape the **private** management
listener with an ADMIN bearer token, never through the public reverse proxy. Example platform job:

```yaml
scrape_configs:
  - job_name: nexacart
    metrics_path: /actuator/prometheus
    scheme: http # private network only; use TLS/mTLS across hosts
    static_configs:
      - targets: [app:8081]
    authorization:
      type: Bearer
      credentials_file: /run/secrets/nexacart_monitor_token
```

Tokens expire (default 15 minutes): automate secure token renewal or provide a private authenticated
scrape proxy/identity integration. A permanent hardcoded admin JWT is not a monitoring solution.
Do not disable endpoint authorization just to make a scrape work.

Configure platform alerts for:

| Signal | Initial alert / operational response |
|---|---|
| `/actuator/health/liveness` | Restart only on liveness failure; it intentionally excludes DB health |
| `/actuator/health/readiness` | Remove from traffic while unready; pair with overall health/DB alerts |
| HTTP 5xx and latency (`http.server.requests`) | Sustained >1% 5xx or p95 above the service SLO; investigate traces |
| `hikaricp.connections.*`, DB connections/locks | Pending connections, saturation, long transactions or advisory waits |
| JVM heap/GC/threads and container restarts | Sustained heap pressure, pause time or restart loop |
| Host/volume disk, PostgreSQL WAL and certificate expiry | Capacity runway and renewal failures |
| Last successful offsite backup and last restore drill | Missing daily backup or overdue monthly verification |

Readiness uses Boot's readiness state, not every dependency; `/actuator/health` additionally checks
the DB. Choose dependency-aware readiness at the load balancer if desired, without coupling DB
failure to liveness restarts. The proxy health check alone does not prove the application is ready.

## 4. Backup and offsite retention

Initial **targets**, to validate with drills: RPO 24 hours with daily logical backups; RTO 4 hours
for this small single-host reference. Large data sets need measured restore times and usually
managed PostgreSQL PITR/WAL archiving for tighter RPO. A volume snapshot alone is not the runbook.

Install `age` and your offsite storage client on the backup host. Keep the decryption identity in
a separate secret store, not alongside backups. Use a scheduled, monitored job equivalent to:

```bash
set -euo pipefail
stamp=$(date -u +%Y%m%dT%H%M%SZ)
backup="/secure-backups/nexacart-$stamp.dump.age"
umask 077
docker compose -p nexacart-prod -f deploy/prod/compose.yaml exec -T postgres \
  pg_dump -U postgres -d nexacart -Fc --no-owner --no-acl \
  | age -r "$BACKUP_RECIPIENT" -o "$backup"
sha256sum "$backup" > "$backup.sha256"
aws s3 cp "$backup" "$BACKUP_BUCKET/" --sse aws:kms --sse-kms-key-id "$BACKUP_KMS_KEY"
aws s3 cp "$backup.sha256" "$BACKUP_BUCKET/" --sse aws:kms --sse-kms-key-id "$BACKUP_KMS_KEY"
```

Use an offsite/versioned bucket with a backup-only write identity, object-lock retention where
available, and separate restore permissions. Example policy: 7 daily, 4 weekly and 6 monthly copies;
set this in the storage platform, validate deletion protection, and alert on job/upload failures.
Record timestamp, release digest, Flyway version, dump size and checksum. Retain role/bootstrap
configuration separately (no plaintext password-bearing SQL dumps). For directly comparable row
counts, pause writes during capture or use an exported PostgreSQL snapshot shared with `pg_dump`.

## 5. Restore into a fresh database; never overwrite the only copy

Stop writes/traffic, preserve the failed volume for investigation, fetch an approved backup, and
verify its ciphertext checksum. Restore first on an isolated host/database with the required roles
and extension provisioned. The following drill uses a **new database** on the reference server;
a real recovery should use a clean isolated server and the same role/bootstrap configuration.

```bash
sha256sum --check /secure-backups/nexacart-APPROVED.dump.age.sha256
docker compose -p nexacart-prod -f deploy/prod/compose.yaml exec -T postgres \
  createdb -U postgres -O nexacart_migrator nexacart_restore
docker compose -p nexacart-prod -f deploy/prod/compose.yaml exec -T postgres \
  psql -U postgres -d nexacart_restore -v ON_ERROR_STOP=1 -c 'CREATE EXTENSION IF NOT EXISTS pg_trgm'
set -o pipefail
age -d -i /run/backup-keys/identity.txt /secure-backups/nexacart-APPROVED.dump.age \
  | docker compose -p nexacart-prod -f deploy/prod/compose.yaml exec -T postgres \
      pg_restore -U postgres -d nexacart_restore --role=nexacart_migrator \
      --no-owner --no-privileges --exit-on-error
docker compose -p nexacart-prod -f deploy/prod/compose.yaml exec -T postgres \
  psql -U postgres -d nexacart_restore -v ON_ERROR_STOP=1 -c '
    SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;
    SELECT count(*) AS users FROM users;
    SELECT count(*) AS orders FROM orders;
    SELECT count(*) AS order_items FROM order_items;
    SELECT count(*) AS inventory_ledger FROM inventory_transactions;
    SELECT count(*) AS payments FROM payments;'
```

Reapply/verify runtime grants (default privileges from section 1 apply to newly restored tables
owned by `nexacart_migrator`) and `GRANT CONNECT ON DATABASE nexacart_restore TO nexacart;`.
Compare counts and important order/inventory/payment balances against the backup manifest. Start
the matching release against the restored database in isolation: Flyway must validate successfully
and Hibernate must keep `ddl-auto: validate`. Check health, login, a read-only order lookup and
ledger consistency before permitting writes. Prevent old instances from writing to the old DB.
Record measured RPO/RTO, switch traffic/DB routing deliberately, and retain the original until reviewed.

Perform a restore drill at least monthly and after significant schema/deployment changes. A backup
is not verified until restored. Never remove a production volume as part of a drill.

## 6. Migration failure and incident recovery

- Migrations are forward-only. Never edit applied SQL or run Flyway clean. Back up **before** release;
  V2 widens totals without changing V1 checksums. Plan the brief DDL lock during deployment.
- On migration failure, stop the rollout, inspect Flyway history and PostgreSQL logs, and determine
  whether the transaction rolled back. Do not blindly repair history or roll old code over a newer
  incompatible schema. Use a reviewed corrective migration or restore to a fresh database and redeploy
  the matching release. Assess lost writes since the recovery point before switching traffic.
- On credential compromise, isolate ingress, preserve logs/volumes, revoke/rotate database, JWT,
  platform and CI credentials, rebuild from approved sources, restore only validated data, and audit
  admin/inventory/payment state. JWT secret rotation invalidates all existing sessions/tokens.
- Admin invariant changes use the shared `nexacart.admin.invariant` transaction lock. Address mutations
  use `nexacart.address:<user UUID>`. Investigate `pg_stat_activity` / `pg_locks` for long-running
  transactions; do not substitute session locks or bypass validation. Locks release at commit/rollback.
- Scale-out requires a gateway or Redis limiter: both auth maps are bounded **per JVM**, reset on
  restart, and are not a global abuse-control service. Account lockout can itself be abused; monitor
  429s and consider MFA/adaptive controls. Native forwarding must trust only configured proxies.

## Intentionally out of scope

No HA PostgreSQL/failover, Kubernetes/cloud-specific infrastructure, automated backup scheduler,
PITR setup, distributed limiter, real payment provider, durable telemetry backend, password reset,
MFA or production SLA is included. The reference adds boundaries and runnable recovery procedures;
operators must supply secret storage, alerting, backup automation and regular restore drills.
