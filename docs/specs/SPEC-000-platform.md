# SPEC-000 – Platform: monorepo, shared libraries, Kafka, architecture rules

## Goal
Leave the repository ready so every service spec only adds business code. No business features in this spec.

## 1. Maven multi-module
```
homebanking/
├── pom.xml                      parent (packaging pom): Spring Boot 4.1.2 parent, Spring Cloud 2025.1.4 BOM, Java 21
├── libs/contracts/              message records + topic names (plain Java + Jackson annotations only if needed)
├── libs/messaging/              outbox, idempotent consumer, Kafka config, correlation id
├── libs/testing/                ArchUnit rules + test helpers (used with <scope>test</scope>)
├── services/users-service/      empty Spring Boot app (port 8081)
├── services/accounts-service/   empty Spring Boot app (port 8082)
├── services/transfers-service/  empty Spring Boot app (port 8083)
└── gateway/                     empty Spring Cloud Gateway Server WebFlux app (port 8080)
```
- Maven wrapper (`mvnw`, `mvnw.cmd`, `.mvn/`) at the root.
- The module folders already exist with a `CLAUDE.md` inside: create the modules in those folders and keep those files.
- Versions managed only in the parent: ArchUnit `1.4.2`. Spring Boot 4 uses modular starters and Jackson 3; check the
  official Spring Boot 4 docs when unsure about a starter name instead of guessing.
- Each service has the hexagonal package skeleton from ARCHITECTURE.md (empty packages with a `package-info.java`).
- Each service: `application.yml` with its port, its own H2 DB (`jdbc:h2:mem:<service>`), `open-in-view: false`,
  Kafka bootstrap `${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}`.

## 2. `libs/contracts`
- Java records for **every message in docs/EVENTS.md**, package `com.homebanking.contracts.v1`, field names exactly as documented.
- Amounts are `BigDecimal` in the records and are serialized as JSON strings with 2 decimals (`"100.00"`).
- `Topics` class with constants for all topic names.
- `MessageTypes` registry: `messageType` header value ↔ record class.

## 3. `libs/messaging`
Spring auto-configuration (so services only add the dependency):
- **Outbox**: JPA entity `OutboxMessage(id, topic, messageKey, messageType, payload, headers, createdAt, publishedAt)`,
  an `OutboxWriter` (`write(topic, key, payload)` — must be called inside an existing transaction, fails otherwise),
  and an `OutboxRelay` that every 500 ms publishes unpublished rows in creation order and sets `publishedAt` only after the
  broker acknowledges.
- **Idempotency**: JPA entity `ProcessedMessage(messageId, processedAt)` and a helper that, inside the consumer's
  transaction, returns false if the messageId was already processed and records it otherwise.
- **Headers**: builds the envelope headers (`messageId`, `messageType`, `correlationId`, `causationId`, `occurredAt`, `replyTo`).
- **Correlation id**: servlet filter that reads `X-Correlation-Id` into the MDC; Kafka producer/consumer interceptors that
  propagate it.
- **Error handling defaults** for `@RetryableTopic`: 3 attempts, backoff 1s/2s/4s, DLT suffix `-dlt`, deserialization and
  `InvalidMessageException` not retryable.
- **Topics**: `NewTopic` beans are declared by each service for the topics it **produces** (3 partitions, replication 1).

## 4. `libs/testing`
- `HexagonalArchitectureRules` (ArchUnit) usable by every service:
  - `domain` does not depend on `org.springframework..`, `jakarta.persistence..`, `org.apache.kafka..`, `tools.jackson..`, `com.fasterxml.jackson..`, `..application..`, `..adapter..`
  - `application` does not depend on `..adapter..`, `jakarta.persistence..`, `org.apache.kafka..`, `org.springframework.kafka..`, `org.springframework.web..`
  - `adapter.in` and `adapter.out` don't depend on each other
  - no package cycles
  - classes annotated with `@Entity` reside in `..adapter.out.persistence..` (or in `libs/messaging`)
- Each service has an `ArchitectureTest` that applies these rules to its own package.

## 5. Docker Compose
`docker-compose.yml` at the root (already provided): Kafka 4 KRaft single node (host port 9092) and Kafka UI (8090).
Services run from the IDE or with `./mvnw -pl services/<name> spring-boot:run` for now.

## Acceptance criteria
- AC-000-01 `./mvnw clean verify` passes from the root.
- AC-000-02 Each service and the gateway start (with Kafka up) and expose `/actuator/health` = UP.
- AC-000-03 ArchitectureTest runs in every service and fails if a domain class imports a Spring/JPA class (verify with a temporary violation, then remove it).
- AC-000-04 Outbox: a message written inside a transaction that commits is published to Kafka with all envelope headers;
  a message written inside a transaction that rolls back is never published.
- AC-000-05 Outbox: `OutboxWriter.write` outside a transaction throws.
- AC-000-06 Outbox relay: if Kafka is unavailable, rows stay unpublished and are sent when it comes back (no loss).
- AC-000-07 Idempotency helper: the same messageId processed twice → effect applied once.
- AC-000-08 A message that always throws ends up in `<topic>-dlt` after 3 attempts; a non-deserializable message goes to the DLT without retries.
- AC-000-09 Every record in `libs/contracts` round-trips through JSON unchanged; amounts are serialized as `"100.00"`.
- AC-000-10 Correlation id set in the MDC is present in the produced message headers and restored when consuming.

Tests use `@EmbeddedKafka` (no Docker needed to run the test suite).

## Out of scope
Business endpoints, Dockerfiles for the services, PostgreSQL.
