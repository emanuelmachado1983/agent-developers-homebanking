# SPEC-000 – Platform: monorepo, shared libraries, Kafka, architecture rules

## Goal
Leave the repository ready so every service spec only adds business code. No business features in this spec.

## 1. Maven multi-module
```
homebanking/
├── pom.xml                      parent (packaging pom): Spring Boot 4.1.2 parent, Spring Cloud 2025.1.4 BOM, Java 25
├── libs/contracts/              message records + topic names (plain Java + Jackson annotations only if needed)
├── libs/messaging/              outbox, idempotent consumer, Kafka config, correlation id
├── libs/testing/                ArchUnit rules + test helpers (used with <scope>test</scope>)
├── services/users-service/      empty Spring Boot app (port 8081)
├── services/accounts-service/   empty Spring Boot app (port 8082)
├── services/transfers-service/  empty Spring Boot app (port 8083)
└── gateway/                     empty Spring Cloud Gateway Server WebFlux app (port 8088)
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
- **Error handling defaults** for `@RetryableTopic`: 3 attempts in total (1 + 2 retries), backoff 1s/2s, retry topics suffixed by index (`-retry-0`, `-retry-1`), DLT suffix `-dlt`, deserialization and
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

## Decisions (approved by the human, 2026-12-07)
These clarify the sections above and are part of the spec.
- D-01 Java 25 (current LTS) instead of 21.
- D-02 Retries: 3 attempts in total (1 + 2 retries), backoff 1s → 2s. Retry topics are suffixed by **index**
  (`<topic>-retry-0`, `<topic>-retry-1`), not by delay value. DLT: `<topic>-dlt`.
- D-03 Correlation id and outbox: `OutboxWriter` captures `correlationId` / `causationId` into the row's `headers` at
  write time. The relay publishes those headers as stored. The Kafka producer interceptor only fills `correlationId`
  when the header is absent; it never overwrites a stored value.
- D-04 `OutboxWriter` API: `write(topic, key, payload)` and `write(topic, key, payload, replyTo)` (commands).
  `messageType` is resolved from `MessageTypes` by the payload's class (unknown class → exception). `messageId` is a new
  UUID; `occurredAt` = now.
- D-05 `causationId`: when consuming, the incoming `messageId` becomes the causation id of any message written while
  processing it. In HTTP flows the correlation filter generates a request id (UUID) per request and uses it as causation id.
- D-06 Record field types in `libs/contracts`: `UUID` for userId, ownerId, operationId, sagaId, transferId, entryId and
  requestedBy; `String` for accountNumber (10 digits); `Instant` for every timestamp; `BigDecimal` for amounts;
  **`String`** (not enums) for `type`, `entryType`, `reason`, `currency`, `email`, `fullName`, `description`, `reference`.
  `compensated` is `boolean`.
- D-07 `InvalidMessageException` lives in `libs/messaging` and is non-retryable (straight to the DLT).
- D-08 ArchUnit rules use `allowEmptyShould(true)` so they pass on the empty skeleton. This is **not** weakening a rule;
  everything else about the rules stays as written.
- D-09 Correlation filter: if `X-Correlation-Id` is missing, generate a UUID. The filter is only active in servlet web apps.
- D-10 Allowed dependencies: Spring Boot 4 starters for webmvc, data-jpa, kafka, actuator, validation (+ their test
  starters); `h2`; `spring-cloud-starter-gateway-server-webflux`; test: `archunit-junit5`, `spring-kafka-test`, `awaitility`.
- D-11 Versions: Spring Boot 4.1.2 with Spring Cloud 2025.1.4 as written. If the official docs show they are not
  compatible, stop and report; don't change versions on your own.
- D-12 Amounts in Kafka payloads must be JSON **strings**. A payload with an amount as a JSON number is an invalid
  message: it is not retried and goes straight to `<topic>-dlt` (same treatment as a deserialization error).
- D-13 The D-02 retry settings apply to **every** `@KafkaListener` without any annotation: `libs/messaging` provides
  them globally (a `RetryTopicConfiguration` bean). Services do not need `@RetryableTopic`; `@HomebankingRetryableTopic`
  is optional and not mandatory. A listener that declares its own `@RetryableTopic` overrides the global settings.
- D-14 Required fields: every field of every v1 record is required **except** `requestedBy`, `reference` and
  `description`, which may be null. A Kafka payload where a required field is null or missing is an invalid message:
  rejected by `libs/messaging` while deserializing, never reaching the listener, not retried, straight to `<topic>-dlt`.
- D-15 Amount format in Kafka payloads: a JSON string matching exactly `^[0-9]+\.[0-9]{2}$` (ASCII digits only; no sign, no exponent, no
  surrounding spaces, exactly 2 decimals; e.g. `"100.00"`, `"0.50"`). Anything else (`""`, `"  "`, `"100"`, `"1e2"`,
  `" 100.00 "`, `"100.005"`, `"-5.00"`) is an invalid message: straight to `<topic>-dlt`. Business limits (> 0, maximum)
  stay in each service's `Money`.
- D-16 Every record sent to a `-dlt` topic is logged at ERROR by `libs/messaging` with `messageId`, `messageType`,
  `correlationId`, original topic and the failure reason (no payload).

## Hardening (after the first merge)
- H-1 Poison outbox rows: strict creation order is kept (the relay still stops at the first failed row). After N
  consecutive failures of the same row (configurable, default 10) the relay logs at ERROR with the row's `messageId`
  and `messageType` once per failure streak of the same row (the streak resets on success or when another row fails),
  not every 500 ms. Relay logs use `messageId`, not the DB id.
- H-2 Kafka `correlationId` restored into the MDC is validated like the HTTP one (D-09): it must match
  `[A-Za-z0-9._:-]{1,64}`; an invalid or missing value is replaced by a new UUID.
- H-3 A null Kafka value (tombstone) is an invalid message: straight to `<topic>-dlt`.
- H-4 A `messageId` that the idempotency table cannot store is an invalid message (`InvalidMessageException`), not a DB error.
- H-5 Partition/replication constants are defined once.
- H-6 The Kafka `messageId` header must be a UUID (EVENTS.md). Otherwise the message is invalid: straight to
  `<topic>-dlt`, and the raw value never reaches the MDC or the `causationId` of produced messages.
- H-7 Fail fast at startup if a service would silently disable the library's Kafka safety nets: a listener container
  whose record interceptor does not include the library's, a service-level retry-topic configurer /
  `RetryTopicConfigurationSupport`, or Kafka transactions (`spring.kafka.producer.transaction-id-prefix`).
- H-8 Kafka test helpers (send raw records, drain to end offsets, "reached the DLT without retries") live in
  `libs/testing` so services reuse them; `libs/messaging` uses them with test scope.
- H-9 Small fixes: the D-16 line says the message is being sent to the DLT (it is logged before the publish); the cause
  walk in DLT logging is bounded; duplicate JSON keys in a payload make it invalid; a poison outbox row's WARN is
  throttled (first failure and at the threshold only).
- H-10 A `messageId` header is accepted in either letter case and normalised to lowercase before deduplication,
  in the MDC and as causationId (same UUID = same message).
- H-11 Batch listeners are not supported (they bypass the record interceptors): `libs/messaging` fails at startup if a
  service declares one.
- H-12 A blocked outbox (a row that keeps failing past the H-1 threshold) is visible on `/actuator/health` through an
  `outbox` health indicator with status DOWN and details (blocked row messageId, topic, failure count, since); no
  periodic log reminder.

## Out of scope
Business endpoints, Dockerfiles for the services, PostgreSQL.
