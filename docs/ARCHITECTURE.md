# Architecture

## Overview
```
 Angular (4200)
      │ HTTP + JWT
      ▼
 gateway (8088) ── validates JWT, adds X-User-Id / X-Correlation-Id
      │ HTTP (north-south only)
      ├──────────────► users-service (8081)
      ├──────────────► accounts-service (8082)
      ├──────────────► transfers-service (8083)
      ├──────────────► movements-service (8084)
      ├──────────────► fixed-deposits-service (8085)
      ├──────────────► payments-service (8086)
      ├──────────────► loans-service (8087)
      └──────────────► cards-service (8089)

 users ──► accounts ◄──► transfers        (east-west: Kafka only)
              │              │
              ├──► movements ◄┘           (read model: consumes events, publishes nothing)
              ├◄─► fixed-deposits         (constitution and payout sagas)
              ├◄─► payments               (bill payment saga)
              ├◄─► loans                  (disbursement and installment sagas)
              └◄─► cards                  (card payment saga)
```

## Communication rules
| From → To | How |
|---|---|
| Frontend → gateway | HTTP/1.1 REST, JWT bearer token |
| Gateway → service | HTTP/1.1 REST. The gateway is the only HTTP client of the services |
| Service → service | **Kafka only.** A service never calls another service over HTTP, and never reads another service's database |

- **Queries** (GET) answer synchronously with data the service owns or replicates from events.
- **Operations that involve other services** (e.g. a transfer) answer `202 Accepted` with an id and a status.
  The client follows the status with `GET` until it reaches a final state.

## Services
| Service | Owns | Publishes | Consumes |
|---|---|---|---|
| users-service | users, credentials, JWT issuing | `users.events` | – |
| accounts-service | accounts, **balance and ledger entries** | `accounts.events`, replies to the requester's reply topic | `users.events`, `accounts.commands` |
| transfers-service | transfers, transfer saga state, replica of accounts | `transfers.events`, `accounts.commands` | `accounts.events`, `transfers.replies` |
| movements-service | read model (CQRS) of every money movement: unified statement | – | `accounts.events`, `transfers.events` |
| fixed-deposits-service | fixed deposits, their saga state, rate table, replica of accounts | `accounts.commands` | `accounts.events`, `fixed-deposits.replies` |
| payments-service | bill payments, their saga state, biller catalog, replica of accounts | `accounts.commands` | `accounts.events`, `payments.replies` |
| loans-service | loans, installment schedules, their saga state, rate table, replica of accounts | `accounts.commands` | `accounts.events`, `loans.replies` |
| cards-service | credit cards, purchases, statements, card payment saga state, merchant catalog, replica of accounts | `accounts.commands` | `accounts.events`, `cards.replies` |
| gateway | routing, authentication at the edge | – | – |

Each service has its **own H2 database** (in-memory, `jdbc:h2:mem:<service>`). No shared tables.
Data a service needs from another one is **replicated through events** (e.g. transfers keeps a replica of accounts).

## Hexagonal layout (every service)
```
com.homebanking.<service>
├── domain/                 pure Java: entities, value objects (Money), domain services, domain exceptions
├── application/
│   ├── port/in/            use case interfaces (OpenAccountUseCase, DebitAccountUseCase, ...)
│   ├── port/out/           interfaces the application needs (LoadAccountPort, SaveAccountPort, PublishEventPort, ...)
│   └── service/            use case implementations
├── adapter/
│   ├── in/web/             REST controllers, request/response DTOs, exception handler
│   ├── in/messaging/       Kafka listeners (translate messages into use case calls)
│   ├── out/persistence/    JPA entities, Spring Data repositories, mappers, port implementations
│   └── out/messaging/      outbox writer (implements PublishEventPort)
└── config/                 Spring configuration, bean wiring
```
Dependency rules (enforced with ArchUnit, see SPEC-000):
- `domain` depends on nothing outside the JDK (no Spring, no JPA, no Jackson, no Kafka).
- `application` depends only on `domain` (and `@Transactional` / `@Service` from Spring are allowed). No JPA, Kafka or web types.
- `adapter.in` and `adapter.out` depend on `application` ports; they never depend on each other.
- JPA entities live only in `adapter.out.persistence` and are mapped to domain objects. Domain objects are not JPA entities.

## Messaging reliability (all services)
1. **Transactional outbox.** A service never calls `KafkaTemplate.send` inside business logic. It writes the message to an
   `outbox_message` table in the same DB transaction as the business change. A relay (scheduled, every 500 ms) publishes
   pending rows and marks them as published. This avoids losing events or publishing events of rolled-back transactions.
2. **Idempotent consumers.** Kafka delivers at least once. Every consumer records the `messageId` in a `processed_message`
   table in the same transaction as its effect, and skips messages already processed.
   Commands that move money are additionally idempotent by `operationId` (see EVENTS.md).
3. **Retries and DLT.** Consumers use `@RetryableTopic` (3 attempts in total, exponential backoff 1s → 2s).
   After the last attempt the message goes to `<topic>-dlt`. Deserialization errors and invalid messages go to the DLT
   directly (not retryable). DLT messages are logged with `messageId` and `correlationId`; reprocessing is manual.
4. **Business failures are not errors.** "Insufficient funds" is a normal reply (`AccountDebitRejected`), never an exception
   that ends in the DLT.
5. **Ordering.** Messages about an account use the `accountNumber` as the Kafka key, so they land in the same partition
   and are processed in order.
6. **No Kafka transactions.** Atomicity comes from the outbox. Services don't set `transaction-id-prefix` and don't
   replace the library's record interceptor or retry-topic configuration; `libs/messaging` fails at startup if they do.

Shared code for 1–3 lives in `libs/messaging`, so each service doesn't reimplement it.

## Sagas
Business processes that span services are **orchestrated sagas**: one service owns the process, keeps its state in its DB,
sends commands and reacts to replies (including compensation). Simple notifications (`UserRegistered`) are plain events,
not sagas. Sagas: the transfer (SPEC-004, SPEC-008), the fixed deposit constitution and payout (SPEC-010),
the bill payment (SPEC-012), the loan disbursement and installments (SPEC-014) and the card payment (SPEC-016);
see EVENTS.md.

## Security
- users-service issues JWTs (HS256, secret `JWT_SECRET`). The gateway validates them with the same secret.
- The gateway **removes** any incoming `X-User-Id` header and sets it from the token's `sub` claim.
- Services trust `X-User-Id` because only the gateway can reach them (in a real deployment they are not exposed).
  A request without `X-User-Id` to a protected service endpoint returns 401.

## Traceability
- The gateway sets `X-Correlation-Id` (generates a UUID if the client didn't send one).
- Services put it in the MDC for logs, copy it into the `correlationId` header of every Kafka message they produce, and
  restore it from Kafka headers when consuming. One transfer can be followed across all services with a single id.

## Tech stack
Java 25, Spring Boot 4.1.x, Spring Cloud 2025.1.x (Gateway Server WebFlux), Spring for Apache Kafka, Spring Data JPA, H2,
Kafka 4 (KRaft, Docker), ArchUnit, JUnit 5, `@EmbeddedKafka` for tests, Angular (latest stable) for the frontend.
