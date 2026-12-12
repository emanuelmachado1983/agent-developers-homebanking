# SPEC-006 – movements-service: unified statement (CQRS read model)

Depends on: SPEC-000, SPEC-002 (one new route), SPEC-003 and SPEC-004 (contract only: tests simulate both services by
producing their events). Port **8084**. Package `com.homebanking.movements`. DB `jdbc:h2:mem:movements`.

**A pure read model.** It owns no business data: it builds a query-optimised view of every money movement of a user,
across all their accounts, from events that already exist. It never changes a balance, never sends commands and
**publishes nothing**. It needs **no change to `docs/EVENTS.md`** (no new topics, no new messages).

## Why it exists
accounts-service answers "the ledger of one account". The user wants "everything that happened to my money": all accounts
in one list, filters by date and type, and for transfers the other account and how the transfer ended. Building that in
accounts-service would mix the write model (balances, locks) with read concerns, and accounts-service doesn't know the
outcome of a transfer. movements-service joins both streams into one view (CQRS: separate read side).

## Sources (consumer group `movements-service`)
| Topic | Message | Effect on the read model |
|---|---|---|
| `accounts.events` | `AccountOpened.v1` | upsert `AccountView` (accountNumber, ownerId, type, currency, openedAt) |
| `accounts.events` | `LedgerEntryRecorded.v1` | insert `Movement` (one per ledger entry) |
| `transfers.events` | `TransferCompleted.v1` | upsert `TransferOutcome` with status `COMPLETED` |
| `transfers.events` | `TransferFailed.v1` | upsert `TransferOutcome` with status `FAILED` and `compensated` |

## Domain
### `Movement` (immutable, one per ledger entry)
`entryId (= LedgerEntryRecorded.entryId), accountNumber, ownerId, entryType, direction, amount (Money), balanceAfter (Money),
description, reference, recordedAt`.
- `direction` is derived from `entryType`: `CREDIT` for `DEPOSIT`, `TRANSFER_IN`, `TRANSFER_REVERSAL`; `DEBIT` for
  `WITHDRAWAL`, `TRANSFER_OUT`. An unknown `entryType` is an invalid message.
- `amount` > 0; `balanceAfter` ≥ 0; both with the event's currency (`ARS`/`USD`).

### `AccountView`
`accountNumber, ownerId, type, currency, openedAt`, unique by **(accountNumber, ownerId)**. Used for the account filter's
ownership check and for the account type shown next to each movement (joined by accountNumber **and** ownerId). Never
used for money. The composite key means a replayed `AccountOpened` from an earlier run of the stack can never hide or
take over an account of the current run (see D-006-04).

### `TransferOutcome`
`transferId, sourceAccountNumber, destinationAccountNumber, status (COMPLETED | FAILED), compensated, finishedAt`.
The failure `reason` of `TransferFailed.v1` is **not stored** (D-004-10: the receiver must not see it, and the transfer
screen already shows it to the sender).

### Joining the streams (order independence)
The three entities are stored as received and **joined at query time**: a movement with `entryType` `TRANSFER_*` is linked
to the `TransferOutcome` whose `transferId` equals the movement's `reference`. The two topics are not ordered with respect
to each other, so:
- A transfer movement whose outcome has not arrived yet (or never will, e.g. `REQUIRES_ATTENTION`) shows
  `transfer.status = "IN_PROGRESS"` and `counterpartyAccountNumber = null`.
- An outcome that arrives before its movements is stored and applies when they arrive.
- A movement whose `AccountView` is missing (e.g. `AccountOpened` still in a retry topic) is stored anyway; its
  `accountType` is `null` until the account arrives.
- Counterparty: for `TRANSFER_OUT` and `TRANSFER_REVERSAL` it is the outcome's destination; for `TRANSFER_IN`, the source.

## Consumers
- Every listener uses the `libs/messaging` defaults: idempotency by `messageId` (`processed_message`), `@RetryableTopic`
  defaults, invalid messages → `<topic>-dlt`.
- **Idempotent by natural key too:** the same `entryId`, `transferId` or (`accountNumber`, `ownerId`) delivered again with a different
  `messageId` changes nothing (no duplicate row, no error, logged at DEBUG).
- A `TransferCompleted`/`TransferFailed` for a `transferId` that already has the other final status is a contradiction:
  log WARN, keep the first one. Not an error, not DLT.
- Invalid messages (missing required field, unknown currency or `entryType`, amount not in the strict D-15 format,
  `amount` ≤ 0, a `TRANSFER_*` ledger entry whose `reference` is null or not a UUID — D-006-05) →
  `InvalidMessageException` → `<topic>-dlt`, no row written.
- The service has the `outbox_message` table from `libs/messaging` like every service, but never writes to it.

## REST endpoints (protected, owner from `X-User-Id`; missing header → 401)
### `GET /api/movements`
Query params (all optional):
| Param | Rules |
|---|---|
| `accountNumber` | must be an account of the caller (by `AccountView` **or** by an existing movement of the caller); otherwise 404 `ACCOUNT_NOT_FOUND`, identical for missing and not owned |
| `from`, `to` | ISO-8601 UTC instants (`2026-12-12T03:00:00Z`), half-open range `[from, to)` (D-006-02). Either one may be sent alone. `from` ≥ `to` or not an instant → 400 |
| `entryType` | repeatable (`?entryType=DEPOSIT&entryType=TRANSFER_IN`); unknown value → 400 |
| `page`, `size` | as in CONVENTIONS: default `0`/`20`, `size` capped at 100; `page` < 0 or `size` < 1 → 400 |

Returns the caller's movements (only rows whose `ownerId` is the caller), **newest first** by `recordedAt`, with a
deterministic tiebreak so pages never overlap or skip rows. Page shape as in CONVENTIONS (D-004-06).
Movement DTO:
```json
{
  "entryId": "…", "accountNumber": "0000000001", "accountType": "CAJA_AHORRO", "currency": "ARS",
  "entryType": "TRANSFER_OUT", "direction": "DEBIT", "amount": "150.00", "balanceAfter": "850.00",
  "description": "Alquiler", "recordedAt": "2026-12-12T14:03:22.104Z",
  "transfer": { "transferId": "…", "counterpartyAccountNumber": "0000000002", "status": "COMPLETED" }
}
```
`transfer` is `null` for `DEPOSIT`/`WITHDRAWAL`. `transfer.status`: `IN_PROGRESS`, `COMPLETED`, `FAILED`.

### `GET /api/movements/summary`
Same `accountNumber`, `from`, `to`, `entryType` params and errors as the list. Totals of the filtered movements,
**one row per currency** (currencies are never added together), ordered `ARS`, `USD`, only currencies with movements:
```json
{ "totals": [ { "currency": "ARS", "credits": "1500.00", "debits": "200.00", "net": "1300.00", "count": 7 } ] }
```
`net = credits − debits` (may be negative). Sums with `BigDecimal`, scale 2. No movements → `{ "totals": [] }`.

### Persistence notes
Index `movement(owner_id, recorded_at)` and `movement(account_number, recorded_at)`. Money columns `DECIMAL(19,2)`.
Filtering and paging happen in the database, never by loading all of a user's movements into memory.

## Gateway (SPEC-002 module)
New route `movements-service`: `Path=/api/movements/**` → `${MOVEMENTS_URL:http://localhost:8084}`, protected like the
others (JWT, `X-User-Id` replaced, correlation id). Gateway test for the route (forwarded with `X-User-Id`; 401 without token).

## Module setup
- `services/movements-service` added to the parent `pom.xml`; same dependencies as transfers-service (no new libraries).
- Hexagonal layout and the ArchUnit rules of SPEC-000, unchanged.
- `services/movements-service/CLAUDE.md` with the rules of this service (read model, publishes nothing, join at query time,
  idempotency by natural key).
- `application.yml`: port 8084, `group-id: ${spring.application.name}`, `auto-offset-reset: earliest` (a read model
  started after events already exist must see them), plus the rebuild on startup of D-006-04.

## Acceptance criteria
- AC-006-01 `LedgerEntryRecorded.v1` → the movement appears in `GET /api/movements` of its owner with every DTO field
  right (amounts as strings with 2 decimals, `direction` derived from `entryType`).
- AC-006-02 Unified: a user with an ARS and a USD account sees the movements of both in one list, newest first.
- AC-006-03 A user never sees another user's movements: list, summary and `accountNumber` filter (another user's account
  → 404 identical to a missing account).
- AC-006-04 Filters `accountNumber`, `from`/`to` (half-open UTC range, D-006-02: a movement exactly at `from` is
  included, one exactly at `to` is not) and repeated `entryType` work alone and combined.
- AC-006-05 Invalid query params → 400 `VALIDATION_ERROR` with `errors`: `from` ≥ `to`, a date without time or offset
  (`2026-12-12`), unknown `entryType`,
  `size` 0, negative `page`. `size` 500 → capped at 100.
- AC-006-06 Paging: 45 movements, `size=20` → pages of 20/20/5, no row repeated or missing across pages, even when several
  movements share the same `recordedAt`.
- AC-006-07 Transfer completed: `TRANSFER_OUT` of the sender and `TRANSFER_IN` of the receiver both show
  `status COMPLETED` and the other account as counterparty, **whichever order** the events arrive in
  (outcome before movements and after).
- AC-006-08 Transfer failed with compensation: the sender sees `TRANSFER_OUT` and `TRANSFER_REVERSAL`, both `FAILED`;
  the summary nets them to `0.00`. No failure reason in any response.
- AC-006-09 Transfer without outcome → `IN_PROGRESS`, `counterpartyAccountNumber` null; when `TransferCompleted` arrives,
  the same movement shows `COMPLETED`.
- AC-006-10 Idempotency: the same message twice (same `messageId`) and the same entry/outcome/account with a different
  `messageId` → one row each, statement unchanged.
- AC-006-11 Summary: per-currency `credits`, `debits`, `net`, `count` exact for a known set of movements (including
  amounts that would be wrong with `double`, e.g. ten movements of `0.10`); ARS and USD never mixed.
- AC-006-12 Read model consistency: after replaying the events of a scenario (deposits, withdrawals, completed and
  compensated transfers), for each account the newest movement's `balanceAfter` equals
  Σ credits − Σ debits of its movements.
- AC-006-13 Poison / invalid message on `accounts.events` and on `transfers.events` → `<topic>-dlt`, nothing stored.
- AC-006-14 A movement whose `AccountOpened` hasn't arrived is listed with `accountType: null`; it fills in when it arrives.
- AC-006-15 Missing `X-User-Id` → 401. Gateway routes `/api/movements/**` with `X-User-Id` from the token (gateway test).
- AC-006-16 The service publishes no Kafka message in any test (nothing on any topic, outbox table empty).
- AC-006-17 Rebuild (D-006-04): events published before the service starts are in the statement; after a restart with an
  empty DB and committed offsets in Kafka, the statement is the same as before the restart (no rows missing, none duplicated).

## End-to-end check (manual, documented in the PR)
With the whole stack (+ movements-service on 8084): two users, deposits, a completed transfer and one rejected for
insufficient funds. `GET /api/movements` through the gateway shows the right list for each user, and the summary
matches the ledgers of accounts-service.

## Out of scope
Frontend (next spec), text search, CSV/PDF export, statements of closed periods, snapshots, read model rebuild endpoint,
PostgreSQL, showing `REQUIRES_ATTENTION` (no event exists for it; saga timeouts are a later spec).

## Docs to update when this spec is approved (by the coordinator, in this spec's PR)
- `docs/ARCHITECTURE.md`: diagram and services table (movements-service, port 8084, consumes `accounts.events` and
  `transfers.events`, publishes nothing).
- `docs/EVENTS.md`: topics table consumers ("stage 2: movements" → movements). No message changes.
- `CLAUDE.md`: repository layout and the "running the whole stack" table (port 8084).

## Decisions (approved by the human, 2026-12-12)
- D-006-01 Retry/DLT topics stay per topic (`<topic>-retry-N`, `<topic>-dlt`), as in `libs/messaging`. transfers-service
  and movements-service both consume `accounts.events`, so each group also receives the other's retry records and logs
  the other's DLT records. This is correct thanks to idempotency (a retry of a message already processed is skipped).
  Document it in `services/movements-service/CLAUDE.md`. Per-group suffixes, if wanted, are a separate chore.
- D-006-02 Times are always UTC, as in CONVENTIONS: `from`/`to` are ISO-8601 `Instant`s, half-open range `[from, to)`.
  The backend knows no time zone. Turning "the customer's day" into instants is the frontend's job (browser time zone),
  and is specified in the frontend statement spec.
- D-006-03 `GET /api/movements/summary` is part of this spec.

- D-006-04 **Rebuild on startup.** The DB is in memory, but Kafka keeps the committed offsets, so a restarted
  movements-service would come back empty and only see new events. On startup, the listeners of `accounts.events` and
  `transfers.events` seek to the beginning of their assigned partitions and rebuild the read model (idempotent by natural
  key, so the replay is safe). Only the main topics are replayed, not the retry topics or DLTs. This shows the main CQRS
  property: the read side can be thrown away and rebuilt from the log.
  *Other services also in H2:* if the whole stack restarts while Kafka keeps its data, the replay also
  loads movements of the previous run. They belong to userIds that no longer exist (users-service issues new UUIDs), so
  no current user can see them: they are orphan rows, not errors. Account numbers are random 10-digit numbers, and
  `AccountView` is keyed by (accountNumber, ownerId), so an old account can't take over a new one. `docker compose down`
  wipes Kafka (no volume), and then everything starts empty and consistent. Without the rebuild, the real inconsistency
  is a restart of movements-service alone: the statement comes back empty while accounts-service still has the balances.

## Decisions (approved by the human, 2026-12-12, after review round 1)
- D-006-05 A `TRANSFER_OUT` / `TRANSFER_IN` / `TRANSFER_REVERSAL` ledger entry whose `reference` is null or not a UUID
  is an invalid message (→ `accounts.events-dlt`, nothing stored): `reference` is the transferId (accounts-service sets
  it to the sagaId) and the join with `TransferOutcome` needs it. A contract-compliant producer never sends one.
  Deposits and withdrawals keep `reference` null.
