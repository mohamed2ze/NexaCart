# Project Structure

Production Java code lives in [`src/main/java/com/nexacart`](../src/main/java/com/nexacart). Each business package owns its controllers, DTOs, entities, repositories, and services as needed. See the [module map](ARCHITECTURE.md#module-boundaries) for domain ownership.

| Location | Responsibility |
| --- | --- |
| `common` | Shared base entity, pricing, HTTP error and page types, and domain-neutral helpers |
| `config` | Application properties, security and OpenAPI wiring, and dev seeding |
| `security` | JWT validation, rate limiting, and security responses |
| [`src/main/resources`](../src/main/resources) | Runtime profiles and Flyway migrations under `db/migration` |
| [`src/main/resources/api-reference`](../src/main/resources/api-reference) | API reference layout and styles for Springdoc's Swagger UI |
| [`src/test`](../src/test) | Tests mirrored by domain and shared fixtures under `support` |
| [`pom.xml`](../pom.xml), [CI workflow](../.github/workflows/ci.yml) | Build, dependency versions, and automated verification |
| [`compose.yaml`](../compose.yaml), [`Dockerfile`](../Dockerfile) | Local app and PostgreSQL stack, and the app image build |
| [`docs`](README.md) | API, design, development, and operations guides |

Start the app with `NexaCartApplication`. For an HTTP contract, look in the domain's `controller` and `dto` packages. For a transaction, start at the owning service. Add schema changes under `db/migration` and runtime settings through `NexaCartProperties` and the relevant profile. Document settings in [Operations](OPERATIONS.md).

Maven generates `target/`. Flyway migrations and the [Postman collection](nexacart.postman_collection.json) are maintained in source. See the [development guide](DEVELOPMENT.md) for conventions and test commands.
