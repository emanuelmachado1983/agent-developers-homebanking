# homebanking

Homebanking built as microservices, as a portfolio project.

- **Backend:** Java 25, Spring Boot 4.1, hexagonal architecture in every service, H2 per service
- **Messaging:** Kafka only between services — orchestrated sagas with compensation, transactional outbox,
  idempotent consumers, retry topics and DLTs
- **Edge:** Spring Cloud Gateway (JWT validation, routing, correlation id)
- **Frontend:** Angular
- **Built with a team of Claude Code agents:** `spring-dev`, `spring-tester`, `spring-reviewer`, `angular-dev`
  (see `.claude/agents/` and `CLAUDE.md`). Every change goes through a PR reviewed and merged by a human.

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

## Documentation
- [Architecture](docs/ARCHITECTURE.md) · [Conventions](docs/CONVENTIONS.md) · [Events and sagas](docs/EVENTS.md) · [Roadmap](docs/ROADMAP.md)
- Specs: [docs/specs](docs/specs)

## Run locally
```bash
docker compose up -d                      # Kafka (9092) + Kafka UI (http://localhost:8090)
export JWT_SECRET="$(openssl rand -base64 48)"
./mvnw -pl services/users-service spring-boot:run
./mvnw -pl services/accounts-service spring-boot:run
./mvnw -pl services/transfers-service spring-boot:run
./mvnw -pl gateway spring-boot:run        # http://localhost:8088
cd frontend && npm install && npm start   # http://localhost:4200
```
