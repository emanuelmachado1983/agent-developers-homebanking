# homebanking

Homebanking built as microservices, as a portfolio project.

- **Backend:** Java 25, Spring Boot 4.1, hexagonal architecture in every service, H2 per service
- **Messaging:** Kafka only between services — orchestrated sagas with compensation, transactional outbox,
  idempotent consumers, retry topics and DLTs
- **Edge:** Spring Cloud Gateway (JWT validation, routing, correlation id)
- **Frontend:** Angular 19 + Angular Material, in English and Spanish (Transloco)
- **Built with a team of Claude Code agents:** `spring-dev`, `spring-tester`, `spring-reviewer`, `angular-dev`,
  `ui-reviewer` (see `.claude/agents/` and `CLAUDE.md`). Every change goes through a PR reviewed and merged by a human.

## What the app does
A user registers, logs in and gets an ARS savings account. From there they can:

| Feature | What it does |
|---|---|
| **Accounts** | Savings and checking accounts in ARS or USD: balance, ledger, deposits and withdrawals |
| **Transfers** | Send money to any account in the same currency; if the credit fails, the debit is reversed (compensation) |
| **Statement** | Every movement of every account in one screen, filtered by account, dates and type, with totals |
| **Fixed deposits** | Quote by currency and term, constitute (the account is debited), and get capital + interest at maturity |
| **Bill payments** | Pay electricity, water, phone… from a biller catalog with a customer reference |
| **Personal loans** | Simulate (French amortization), get the money credited, installments debited on their due date; overdue retries |
| **Credit card** | Simulated purchases in 1/3/6/12 installments, monthly statements, pay total / minimum / other; interest on the unpaid balance and the card blocked if the minimum isn't paid |

Fixed deposits, loans and cards have a `dev` profile where one day lasts one minute, so a whole cycle can be shown live.

## Architecture at a glance
Eight Spring Boot services behind one gateway. Each one owns its data (its own database) and its piece of the business:

| Service | Owns | Role in the flows |
|---|---|---|
| users-service | users, credentials, JWT issuing | publishes `UserRegistered`, which opens the first account |
| accounts-service | accounts, **balances**, ledger | the only service that moves money; executes `DebitAccount` / `CreditAccount` |
| transfers-service | transfers | orchestrates the transfer saga (debit → credit → reversal if needed) |
| movements-service | read model of every movement | CQRS: builds the statement from events, publishes nothing |
| fixed-deposits-service | fixed deposits, rate table | orchestrates the constitution and payout sagas; maturity job |
| payments-service | bill payments, biller catalog | orchestrates the payment saga |
| loans-service | loans, installment schedules | orchestrates the disbursement and installment sagas; collection job |
| cards-service | card, purchases, statements | purchases and statements are local; orchestrates the card payment saga |

Every operation that moves money is an **orchestrated saga**: the REST call answers `202 Accepted` with an id and a
`PENDING` status, the saga runs over Kafka, and the frontend polls until the operation reaches its final state.

## Message flow
The frontend talks only to the gateway over HTTP. The gateway validates the JWT, adds `X-User-Id` and
`X-Correlation-Id`, and routes to each service. **Services never call each other over HTTP: everything goes through
Kafka.** `accounts-service` is the hub and the only owner of balances: it takes commands on `accounts.commands` and
answers each saga on its own `*.replies` topic. `movements-service` builds the statement from events (CQRS) and
publishes nothing.

```mermaid
flowchart TB
  UI["Angular frontend :4200"] -->|"HTTPS + JWT"| GW["Spring Cloud Gateway :8088<br/>validates JWT · adds X-User-Id, X-Correlation-Id"]

  subgraph HTTP["Microservices (HTTP only from the gateway)"]
    USERS["users-service :8081<br/>/api/auth · /api/users"]
    TRF["transfers-service :8083<br/>/api/transfers"]
    FD["fixed-deposits-service :8085<br/>/api/fixed-deposits"]
    PAY["payments-service :8086<br/>/api/payments"]
    LOAN["loans-service :8087<br/>/api/loans"]
    CARD["cards-service :8089<br/>/api/cards"]
    MOV["movements-service :8084<br/>/api/movements · read model"]
  end

  ACC["accounts-service :8082 · /api/accounts<br/>only owner of balances: ledger + pessimistic lock"]

  GW --> USERS & TRF & FD & PAY & LOAN & CARD & MOV & ACC

  subgraph KAFKA["Kafka topics (each consumed topic also has -retry-N and -dlt)"]
    UE[["users.events<br/>UserRegistered"]]
    CMD[["accounts.commands<br/>DebitAccount · CreditAccount"]]
    AE[["accounts.events<br/>AccountOpened · LedgerEntryRecorded"]]
    TE[["transfers.events<br/>TransferCompleted · TransferFailed"]]
    TR[["transfers.replies"]]
    FDR[["fixed-deposits.replies"]]
    PR[["payments.replies"]]
    LR[["loans.replies"]]
    CR[["cards.replies"]]
  end

  USERS --> UE --> ACC
  TRF & FD & PAY & LOAN & CARD --> CMD --> ACC
  ACC -.-> TR -.-> TRF
  ACC -.-> FDR -.-> FD
  ACC -.-> PR -.-> PAY
  ACC -.-> LR -.-> LOAN
  ACC -.-> CR -.-> CARD
  ACC --> AE
  AE --> MOV & TRF & FD & PAY & LOAN & CARD
  TRF --> TE --> MOV

  classDef topic fill:#fff3bf,stroke:#b08800,color:#3d2e00
  classDef hub fill:#ffd8a8,stroke:#d9480f,color:#4a1500
  class UE,CMD,AE,TE,TR,FDR,PR,LR,CR topic
  class ACC hub
```
Solid arrows: HTTP calls, commands and events. Dotted arrows: replies from accounts to a saga (`AccountDebited`,
`AccountCredited` or their `...Rejected` version). `accounts.events` also feeds the account replica each saga
orchestrator keeps, so it can validate a request without calling accounts.

**Messaging guarantees**
- **Transactional outbox:** a state change and the message it produces are saved in the same transaction and
  published afterwards, so nothing is lost if Kafka is down.
- **Idempotent consumers:** deduplication by `messageId`; accounts applies each money movement once per `operationId`,
  so a redelivered command never moves money twice.
- **Retries and DLT:** technical errors go to `-retry-N` topics, then to `-dlt`. A business rejection
  (e.g. `INSUFFICIENT_FUNDS`) is a normal reply, not a DLT message.
- **Saga timeouts:** with no reply in time, the orchestrator re-sends the same command with backoff; after the last
  attempt the operation goes to `REQUIRES_ATTENTION`.

Example, a card payment: `POST /api/cards/{id}/payments` → gateway → cards-service saves the payment as `PENDING`
plus a `DebitAccount` in its outbox and answers `202` → `accounts.commands` → accounts debits the account and publishes
`AccountDebited` on `cards.replies` and `LedgerEntryRecorded` on `accounts.events` → cards marks the payment
`COMPLETED` and movements adds the `CARD_PAYMENT` to the statement → the frontend polls with `GET` until the final state.

## Inside each service
- **Hexagonal architecture.** `domain` (pure Java: entities, `Money`, domain services) → `application` (use cases and
  ports) → `adapter` (REST, Kafka listeners, JPA, outbox writer). The domain has no framework imports, and
  **ArchUnit tests** fail the build if a layer depends on the wrong one.
- **Money.** `BigDecimal` with scale 2 and `HALF_EVEN` rounding, wrapped in a `Money` value object; amounts travel as
  strings in JSON (`"1500.50"`), and a JSON number is rejected. Floating point never touches money. Every balance
  change is a ledger entry plus an event in the same transaction, under a pessimistic lock on the account.
- **Security and ownership.** users-service issues JWTs; the gateway validates them, strips any incoming `X-User-Id`
  and sets it from the token. Services only trust that header. Asking for another user's resource returns the same
  `404` as a resource that doesn't exist.
- **Errors.** RFC 7807 `ProblemDetail` with a stable `errorCode` (`INSUFFICIENT_FUNDS`, `CARD_BLOCKED`…). Messages are in
  English for developers; the frontend translates the `errorCode` into the user's language.
- **Traceability.** One `X-Correlation-Id` travels from the gateway through every Kafka message and every log line, so
  one operation can be followed across all the services.
- **Shared libraries.** `libs/contracts` (message records, versioned `v1`), `libs/messaging` (outbox relay, idempotent
  consumer, retry/DLT setup, shared by every service) and `libs/testing`.

## Frontend
Angular 19 standalone components with Angular Material, lazy-loaded features (one per business area), and English and
Spanish with Transloco: an ES/EN selector, dates and amounts formatted per language, and no hard-coded user-facing
text. Asynchronous operations follow the backend pattern: form → confirm → result page that polls the operation until
it is final, with double-submit protection. Money arithmetic in the browser (installment previews, minimum payment) is
done in integer cents. The layout is responsive (side nav on desktop, bottom bar and "More" menu on mobile) and follows
`docs/UI-GUIDELINES.md`, including keyboard navigation and accessible names.

## Testing
- **Backend:** JUnit 5 + AssertJ; REST tests with MockMvc; Kafka tests with `@EmbeddedKafka` and Awaitility for sagas,
  timeouts, duplicates and concurrency; ArchUnit for the architecture. No Docker needed to run them.
- **Frontend:** unit tests for components, services and money helpers.
- Each acceptance criterion of a spec has at least one test, tagged with a comment like `// AC-016-07`.

## How it was built
The project is built by a **team of AI agents (Claude Code)** coordinated by a main session, with a human as reviewer
and decision maker:

1. The coordinator drafts a **spec** (`docs/specs/SPEC-0XX-*.md`) with acceptance criteria; the human approves it.
2. A developer agent implements it on a feature branch: `spring-dev` for the backend, `angular-dev` for the frontend.
3. Verification chain:
   - backend: `spring-tester` writes tests from the spec, not from the code, then `spring-reviewer` reviews security,
     money consistency, messaging reliability and architecture;
   - frontend: `ui-reviewer` checks the running app in a real browser while `spring-reviewer` reviews the code.
4. Any BLOCKER or MAJOR finding starts a new round (at most 3). MINOR findings are listed in the PR.
5. The coordinator opens the PR; **only the human merges**.

| Stage | Specs | Delivered |
|---|---|---|
| 1. Foundation | SPEC-000 to 005 | platform and libs, users, gateway, accounts, transfer saga, first frontend |
| 2. Movements | SPEC-006 to 008 | CQRS statement, statement screen, saga timeouts |
| Languages | SPEC-009 | the whole frontend in English and Spanish |
| 3. Fixed deposits | SPEC-010, 011 | fixed-deposits-service and its screens |
| 4. Payments, loans, cards | SPEC-012 to 017 | three new services and their screens |

## Status and known technical debt
Stages 1 to 4 are done and merged. The technical debt is tracked openly in the Status section of `CLAUDE.md`. The main
items:
- some manual end-to-end checks were not run, and part of the card screens (statement, payment and blocked card) is
  not verified on screen yet;
- the initial frontend bundle is close to its budget (about 974 kB) and needs more lazy loading;
- open MINOR review findings listed in each PR.

Next on the roadmap: pre-cancellable fixed deposits; later PostgreSQL per service, Dockerfiles and a full
docker-compose, RS256 + JWKS, Playwright e2e tests with their own tester agent, and observability with OpenTelemetry.

## Documentation
- [Architecture](docs/ARCHITECTURE.md) · [Conventions](docs/CONVENTIONS.md) · [Events and sagas](docs/EVENTS.md) · [Roadmap](docs/ROADMAP.md) · [UI guidelines](docs/UI-GUIDELINES.md)
- Specs: [docs/specs](docs/specs)

## Run locally
Requirements: **JDK 25** (`JAVA_HOME` must point to it, also at run time), Docker (only for Kafka), Node ≥ 20.19.

```bash
docker compose up -d                      # Kafka (9092) + Kafka UI (http://localhost:8090); wait until it is up
./mvnw -DskipTests install                # once, so the modules resolve libs/*
export JWT_SECRET="$(openssl rand -hex 32)"   # ≥ 32 chars; users-service and the gateway need the same value
```

Then start each piece in its own terminal (the ones that need it with the same `JWT_SECRET`):

| Piece | Port | Command |
|---|---|---|
| users-service | 8081 | `./mvnw -pl services/users-service spring-boot:run` |
| accounts-service | 8082 | `./mvnw -pl services/accounts-service spring-boot:run` |
| transfers-service | 8083 | `./mvnw -pl services/transfers-service spring-boot:run` |
| movements-service | 8084 | `./mvnw -pl services/movements-service spring-boot:run` |
| fixed-deposits-service | 8085 | `./mvnw -pl services/fixed-deposits-service spring-boot:run` |
| payments-service | 8086 | `./mvnw -pl services/payments-service spring-boot:run` |
| loans-service | 8087 | `./mvnw -pl services/loans-service spring-boot:run` |
| cards-service | 8089 | `./mvnw -pl services/cards-service spring-boot:run` |
| gateway | 8088 | `./mvnw -pl gateway spring-boot:run` |
| frontend | 4200 | `cd frontend && npm install && npm start` → http://localhost:4200 |

Notes:
- **Start Kafka first.** A service started before Kafka is ready can't create its topics, and its sagas stay
  `PENDING`: restart that service.
- **Faster time for the demo:** add `-Dspring-boot.run.profiles=dev` to fixed-deposits, loans and cards so that one
  day lasts one minute. A 30-day deposit pays out after 30 minutes, a loan installment is due every 30 minutes, and a
  card statement closes 30 minutes after the card is issued and falls due 10 minutes later.
- **Data is in memory:** every service uses its own in-memory H2 database, so restarting a service loses its data.
- **Low on memory?** Each `spring-boot:run` adds a Maven JVM. After `./mvnw -DskipTests install` you can run the jars
  with a capped heap instead, for example:
  `java -Xmx200m -XX:+UseSerialGC -jar services/accounts-service/target/accounts-service-0.0.1-SNAPSHOT.jar`
  (append `--spring.profiles.active=dev` for the `dev` profile).

Tests: `./mvnw clean verify` runs every backend test with an embedded Kafka (no Docker needed);
`cd frontend && npx ng test --watch=false` runs the frontend unit tests.
