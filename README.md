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

```bash
cp .env.example .env
sed -i "s|^NEXACART_JWT_SECRET=.*|NEXACART_JWT_SECRET=$(openssl rand -base64 48)|" .env
docker compose up --build
```

The app waits for PostgreSQL and starts at <http://localhost:8080>. Both app and database ports bind **only to 127.0.0.1**; the local stack is not exposed to your network. Stop it with `docker compose down`; `docker compose down -v` also deletes the local database volume.

### Option B: Maven with a local PostgreSQL container

```bash
docker compose up -d postgres
export NEXACART_JWT_SECRET="$(openssl rand -base64 48)"
export NEXACART_ADMIN_PASSWORD="ChangeMe_Admin_Dev_123!"
export NEXACART_SEED_CUSTOMER_PASSWORD="Customer123!"
SPRING_PROFILES_ACTIVE=dev mvn spring-boot:run
```

The `dev` profile enables the payment simulator and idempotent sample data. The application refuses to start without a valid `NEXACART_JWT_SECRET` (Base64, at least 32 decoded bytes). If startup or container health fails, see [Troubleshooting](docs/TROUBLESHOOTING.md).

[Seeded accounts and sample data](docs/OPERATIONS.md#development-accounts-and-seed-data) are available in the development profile.

Once running:

- Interactive API reference: <http://localhost:8080/swagger-ui.html>
- OpenAPI JSON: <http://localhost:8080/v3/api-docs>
- Health: <http://localhost:8080/actuator/health>

## API and checkout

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
