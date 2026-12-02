# NexaCart Development Guide

Use the [quick start](../README.md#quick-start) to run the application and [Project structure](PROJECT_STRUCTURE.md) to find the files you need.

## Service and API changes

- Keep HTTP mapping in controllers, business rules and transactions in services, and data access in repositories. Validate request records and map response records inside the transaction where needed. Open-in-view is disabled.
- Check customer ownership in services and return 404 for another customer's private resource. Protect admin operations with method authorization and URL rules. Authorization uses the current database role.
- Keep server-side prices, totals, and roles authoritative. Use `BigDecimal` at scale 2 for money and `Instant` for persisted timestamps.
- Add a new Flyway migration for every schema change. Applied migrations are immutable. Keep Hibernate schema validation enabled and use database constraints for critical invariants.
- Update the [API guide](API.md) and [Postman collection](nexacart.postman_collection.json) when endpoints or payloads change. Update the [documentation index](README.md) when adding, renaming, or removing a guide.

## Transaction boundaries

Use service-level `@Transactional` for writes and `@Transactional(readOnly = true)` for reads that need a transaction. Checkout uses `TransactionTemplate` so an idempotency conflict can roll back before the service loads the winning order. Consult the [checkout and payment flows](ARCHITECTURE.md#4-transactions-and-consistency) before changing these operations.

## Inventory checklist

1. Acquire pessimistic inventory locks in ascending product-ID order. In checkout, use `CartItemRepository.findForCheckout` to keep inventory entities unloaded until the lock query.
2. Validate the operation before mutating stock.
3. Update the balance and insert an `InventoryTransaction` with the previous and new quantities, delta, type, reason, reference, and actor.
4. Guard retryable changes with idempotency or a state transition. Test the final stock and ledger counts.

## Testing guide

Place unit tests beside their domain under `src/test/java`. For database and HTTP behavior, extend `com.nexacart.support.IntegrationTestBase`, which provides MockMvc, activates `test`, and truncates domain tables before each test. Docker must be running for PostgreSQL Testcontainers.

Assert stable error codes alongside HTTP status. For concurrency cases, start service calls from separate threads and let each call own its transaction.

```bash
mvn -Dtest=AuthIntegrationTest test
mvn -Dtest=OrderIntegrationTest#cancellationRestoresStockExactlyOnce test
mvn clean verify
```

A successful full build applies Flyway migrations against PostgreSQL, validates the schema, and creates `target/nexacart-1.0.0.jar`. CI runs the same verification with JDK 21 and builds the container image.

## Database development

Inspect the development database with `docker compose exec postgres psql -U nexacart -d nexacart`. Flyway defines partial indexes and other constraints beyond Hibernate's table and column validation. The initial migration requires `pg_trgm`. See [Troubleshooting](TROUBLESHOOTING.md) for permission and checksum failures.
