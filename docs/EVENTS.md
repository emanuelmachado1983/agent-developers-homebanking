# Events, commands and sagas (contract between services)

This file is the contract. Message records live in `libs/contracts` (package `com.homebanking.contracts.v1`) and must
match this document exactly. Changing a message means a new version (`v2`), never editing `v1` in place.

## Envelope
Payload: JSON (the record). Metadata goes in **Kafka headers**:

| Header | Always | Meaning |
|---|---|---|
| `messageId` | yes | UUID, unique per message. Used for consumer deduplication |
| `messageType` | yes | e.g. `DebitAccount.v1`. Used to choose the record type when deserializing |
| `correlationId` | yes | Same value across the whole business flow (comes from `X-Correlation-Id`) |
| `causationId` | yes | `messageId` of the message that caused this one (or the HTTP request id) |
| `occurredAt` | yes | ISO-8601 instant |
| `replyTo` | commands only | Topic where the reply must be sent |

Amounts are strings with 2 decimals (`"100.00"`). Currencies: `ARS` / `USD`.

## Topics (stage 1)
All topics: 3 partitions, replication factor 1 (single local broker). Each consumed topic also has `-retry-N` and `-dlt`.

| Topic | Producer | Consumers | Key | Messages |
|---|---|---|---|---|
| `users.events` | users | accounts | userId | `UserRegistered.v1` |
| `accounts.events` | accounts | transfers, movements | accountNumber | `AccountOpened.v1`, `LedgerEntryRecorded.v1` |
| `accounts.commands` | transfers (later: payments, loans, ...) | accounts | accountNumber | `DebitAccount.v1`, `CreditAccount.v1` |
| `transfers.replies` | accounts | transfers | sagaId | `AccountDebited.v1`, `AccountDebitRejected.v1`, `AccountCredited.v1`, `AccountCreditRejected.v1` |
| `transfers.events` | transfers | movements | transferId | `TransferCompleted.v1`, `TransferFailed.v1` |

## Messages

### `UserRegistered.v1`
`{ userId, email, fullName, registeredAt }`

### `AccountOpened.v1`
`{ accountNumber, ownerId, type, currency, openedAt }`

### `LedgerEntryRecorded.v1`
`{ entryId, accountNumber, ownerId, entryType, amount, currency, balanceAfter, description, reference, recordedAt }`
`entryType`: `DEPOSIT`, `WITHDRAWAL`, `TRANSFER_OUT`, `TRANSFER_IN`, `TRANSFER_REVERSAL`.
`reference`: id of the business operation (e.g. transferId), null for deposits/withdrawals.

### `DebitAccount.v1` (command → accounts)
`{ operationId, sagaId, accountNumber, requestedBy, amount, currency, entryType, description }`
- `operationId`: UUID, **idempotency key of the money movement**. Same operationId twice → applied once, same reply sent again.
- `requestedBy`: userId that must own the account, or `null` when no ownership check applies.

### `CreditAccount.v1` (command → accounts)
`{ operationId, sagaId, accountNumber, amount, currency, entryType, description }`

### Replies (accounts → `replyTo`)
- `AccountDebited.v1` `{ operationId, sagaId, accountNumber, amount, balanceAfter }`
- `AccountDebitRejected.v1` `{ operationId, sagaId, accountNumber, reason }`
- `AccountCredited.v1` `{ operationId, sagaId, accountNumber, amount, balanceAfter }`
- `AccountCreditRejected.v1` `{ operationId, sagaId, accountNumber, reason }`

`reason`: `ACCOUNT_NOT_FOUND`, `NOT_ACCOUNT_OWNER`, `CURRENCY_MISMATCH`, `INSUFFICIENT_FUNDS`.

### `TransferCompleted.v1`
`{ transferId, sourceAccountNumber, destinationAccountNumber, amount, currency, completedAt }`

### `TransferFailed.v1`
`{ transferId, sourceAccountNumber, destinationAccountNumber, amount, currency, reason, compensated, failedAt }`

## Transfer saga (orchestrated by transfers-service)
```
POST /api/transfers
   │ (sync validation against the accounts replica: ownership, destination, same account, currency)
   ▼
PENDING ──send DebitAccount(source)──►
   ├─ AccountDebitRejected ──────────────────────────────► FAILED (reason, compensated=false)
   └─ AccountDebited ─► DEBITED ──send CreditAccount(destination)──►
          ├─ AccountCredited ────────────────────────────► COMPLETED  → TransferCompleted
          └─ AccountCreditRejected ─► COMPENSATING ──send CreditAccount(source, TRANSFER_REVERSAL)──►
                 ├─ AccountCredited ─────────────────────► FAILED (reason, compensated=true) → TransferFailed
                 └─ AccountCreditRejected ───────────────► REQUIRES_ATTENTION (log ERROR; manual fix)
```
Rules:
- Each state change and the command it triggers are saved in the **same transaction** (state + outbox row).
- operationIds are deterministic per step: `debit`, `credit`, `reversal` → e.g. `UUID.nameUUIDFromBytes(transferId + ":debit")`.
  A redelivered command can never move money twice.
- A reply that doesn't match the current state (duplicate or late) is ignored and logged at INFO.
- A reply for an unknown sagaId goes to the DLT (non-retryable).
- `FAILED` with `INSUFFICIENT_FUNDS` is a normal outcome, not an error.
- **Timeouts (SPEC-008).** A step (`PENDING`, `DEBITED`, `COMPENSATING`) with no reply in time **re-sends the same
  command** (same `operationId` and payload, new `messageId`, same `correlationId`), with exponential backoff. A timeout
  never decides an outcome and never sends a compensation: accounts is idempotent by `operationId`, so a re-send either
  applies the command once or repeats the reply. After the last attempt the transfer goes to `REQUIRES_ATTENTION`
  (log ERROR, manual fix, no event). A reply that arrives after that changes nothing and is logged at ERROR.
