# NexaCart

NexaCart is a Java 21 and Spring Boot e-commerce REST API backed by PostgreSQL 17. The modular monolith includes accounts, catalog, carts, stock management, addresses, idempotent checkout, and verified-purchase reviews. Payments use a development simulator. Maven manages the build and dependency versions.

## Prerequisites

- JDK 21 or newer (the build targets Java 21).
- Maven 3.9+.
- Docker Engine with a running daemon (PostgreSQL, Testcontainers, and containerized runs).
- Docker Compose v2+.
- `openssl` for generating a local JWT secret.

## Quick start

### Option A: Full Docker Compose stack

On a fresh checkout, create `.env` with a generated JWT secret. The command refuses to overwrite an existing `.env`.

```bash
(
  umask 077
  set -C
  jwt_secret=$(openssl rand -base64 48) || exit 1
  sed "s|^NEXACART_JWT_SECRET=.*|NEXACART_JWT_SECRET=$jwt_secret|" .env.example > .env
)
docker compose up --build --wait
```

Compose waits for PostgreSQL and the app health check. Both services bind to `127.0.0.1`. The app uses port `8080` unless you set `APP_PORT` in `.env`. Stop the stack with `docker compose down`.

### Option B: Maven with a local PostgreSQL container

```bash
docker compose up --wait postgres
export NEXACART_JWT_SECRET="$(openssl rand -base64 48)"
SPRING_PROFILES_ACTIVE=dev SERVER_ADDRESS=127.0.0.1 mvn spring-boot:run
```

If you customize the database port or credentials in Compose, set `DB_URL`, `DB_USER`, and `DB_PASSWORD` in the Maven shell to match. Change the host-run app port with `SERVER_PORT`. See [port and startup troubleshooting](docs/TROUBLESHOOTING.md#startup-and-configuration).

Both paths require a Base64 JWT secret that decodes to at least 32 bytes. By default, `dev` enables the payment simulator and seeds customers and catalog data. To seed an administrator, supply `NEXACART_ADMIN_PASSWORD` in `.env` for Compose or export it in the Maven shell. See [development accounts and seed data](docs/OPERATIONS.md#development-accounts-and-seed-data).

Check readiness on the app's host port before using the seeded data. Expect the JSON `status` field to be `UP`.

```bash
curl --fail --silent --show-error http://127.0.0.1:8080/actuator/health/readiness
```

- Interactive API reference: <http://localhost:8080/swagger-ui.html>
- OpenAPI JSON: <http://localhost:8080/v3/api-docs>

## API and checkout

Use the [first checkout walkthrough](docs/DEVELOPMENT.md#try-a-first-checkout) to log in as a seeded customer, add an item to the cart, and place an order.

Select **Orders** in the API reference sidebar to see the endpoints for creating, viewing, and cancelling orders. Use **Authorize** to enter a bearer token and **Try it out** to send requests. See the [order API reference](docs/API.md#orders) for request headers and examples.

![NexaCart API reference showing the endpoint index and the Orders section](docs/images/swagger-orders.png)

Checkout saves the order, deducts stock, records the inventory change, and clears the cart in one transaction. See the [checkout transaction](docs/ARCHITECTURE.md#order-creation) for lock ordering and retries.

![Checkout transaction showing the cart lock, stock and price validation, atomic writes, and idempotent retries](docs/images/checkout-flow.png)

## Verification

The test suite uses PostgreSQL 17 through Testcontainers, so Docker must be running.

```bash
mvn test          # unit + integration tests
mvn clean verify  # tests, Checkstyle, SpotBugs, coverage gates, JAR and SBOM
```

The suite uses real PostgreSQL locking, partial indexes and constraints, with no H2 fallback. CI verifies tests/quality, builds the actual image, and gates OSV, Dependency-Check and Trivy findings on PRs, `main` and a weekly schedule. Configure the `NVD_API_KEY` Actions secret for Dependency-Check; fork PRs use the keyless OSV/Trivy gates. See [security scanning](docs/OPERATIONS.md#ci-and-security-scanning).

## Documentation

Start with the [documentation index](docs/README.md). For API requests, use the [API guide](docs/API.md) or import the [Postman collection](docs/nexacart.postman_collection.json). For deployment scope and feature gaps, see [known limitations](docs/OPERATIONS.md#known-limitations).
