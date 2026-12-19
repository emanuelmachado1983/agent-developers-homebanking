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

## Topics
All topics: 3 partitions, replication factor 1 (single local broker). Each consumed topic also has `-retry-N` and `-dlt`.

| Topic | Producer | Consumers | Key | Messages |
|---|---|---|---|---|
| `users.events` | users | accounts | userId | `UserRegistered.v1` |
| `accounts.events` | accounts | transfers, movements, fixed-deposits, payments, loans, cards | accountNumber | `AccountOpened.v1`, `LedgerEntryRecorded.v1` |
| `accounts.commands` | transfers, fixed-deposits, payments, loans, cards | accounts | accountNumber | `DebitAccount.v1`, `CreditAccount.v1` |
| `transfers.replies` | accounts | transfers | sagaId | `AccountDebited.v1`, `AccountDebitRejected.v1`, `AccountCredited.v1`, `AccountCreditRejected.v1` |
| `transfers.events` | transfers | movements | transferId | `TransferCompleted.v1`, `TransferFailed.v1` |
| `fixed-deposits.replies` | accounts | fixed-deposits | sagaId | `AccountDebited.v1`, `AccountDebitRejected.v1`, `AccountCredited.v1`, `AccountCreditRejected.v1` |
| `payments.replies` | accounts | payments | sagaId | `AccountDebited.v1`, `AccountDebitRejected.v1` |
| `loans.replies` | accounts | loans | sagaId | `AccountDebited.v1`, `AccountDebitRejected.v1`, `AccountCredited.v1`, `AccountCreditRejected.v1` |
| `cards.replies` | accounts | cards | sagaId | `AccountDebited.v1`, `AccountDebitRejected.v1` |

accounts-service only sends replies to a known reply topic (allowlist: `transfers.replies`, `fixed-deposits.replies`,
`payments.replies`, `loans.replies`, `cards.replies`).

## Messages

### `UserRegistered.v1`
`{ userId, email, fullName, registeredAt }`

### `AccountOpened.v1`
`{ accountNumber, ownerId, type, currency, openedAt }`

### `LedgerEntryRecorded.v1`
`{ entryId, accountNumber, ownerId, entryType, amount, currency, balanceAfter, description, reference, recordedAt }`
`entryType`: `DEPOSIT`, `WITHDRAWAL`, `TRANSFER_OUT`, `TRANSFER_IN`, `TRANSFER_REVERSAL`, `FIXED_DEPOSIT_DEBIT`,
`FIXED_DEPOSIT_PAYOUT` (added in SPEC-010, D-010-06), `PAYMENT_DEBIT` (added in SPEC-012, D-012-06),
`LOAN_DISBURSEMENT`, `LOAN_INSTALLMENT` (added in SPEC-014, D-014-08), `CARD_PAYMENT` (added in SPEC-016, D-016-07).
Credits: `DEPOSIT`, `TRANSFER_IN`, `TRANSFER_REVERSAL`, `FIXED_DEPOSIT_PAYOUT`, `LOAN_DISBURSEMENT`; debits: `WITHDRAWAL`, `TRANSFER_OUT`,
`FIXED_DEPOSIT_DEBIT`, `PAYMENT_DEBIT`, `LOAN_INSTALLMENT`, `CARD_PAYMENT`.
`reference`: id of the business operation (transferId, fixed deposit id, payment id, loan id, card payment id), null for
deposits/withdrawals.
Commands may carry: `DebitAccount` → `TRANSFER_OUT`, `FIXED_DEPOSIT_DEBIT`, `PAYMENT_DEBIT`, `LOAN_INSTALLMENT`,
`CARD_PAYMENT`;
`CreditAccount` → `TRANSFER_IN`, `TRANSFER_REVERSAL`, `FIXED_DEPOSIT_PAYOUT`, `LOAN_DISBURSEMENT`.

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

## Fixed deposit sagas (orchestrated by fixed-deposits-service, SPEC-010)
```
POST /api/fixed-deposits
   │ (sync validation against the accounts replica: ownership; term offered; minimum; payout ≤ 1000000.00)
   ▼
PENDING ──send DebitAccount(account, FIXED_DEPOSIT_DEBIT)──►
   ├─ AccountDebitRejected ──────────────────────────────► FAILED (reason)
   ├─ timeouts exhausted ────────────────────────────────► REQUIRES_ATTENTION (DEBIT_TIMEOUT)
   └─ AccountDebited ─► ACTIVE (maturesAt = now + termDays × day-length)
          │ maturity job: maturesAt ≤ now
          ▼
       MATURING ──send CreditAccount(same account, capital + interest, FIXED_DEPOSIT_PAYOUT)──►
          ├─ AccountCredited ────────────────────────────► PAID
          ├─ AccountCreditRejected ──────────────────────► REQUIRES_ATTENTION (PAYOUT_REJECTED)
          └─ timeouts exhausted ─────────────────────────► REQUIRES_ATTENTION (PAYOUT_TIMEOUT)
```
Rules: the same as the transfer saga (state + outbox in one transaction; deterministic operationIds `debit` / `payout`
from the deposit id; duplicate or late replies ignored; unknown sagaId → `fixed-deposits.replies-dlt`; timeouts re-send
the same command and never decide an outcome). Replies go to `fixed-deposits.replies`. No event is published by
fixed-deposits-service: the statement shows a deposit through its two ledger entries.

## Payment saga (orchestrated by payments-service, SPEC-012)
```
POST /api/payments
   │ (sync validation against the accounts replica: ownership; biller in the catalog; currency = biller's;
   │  customer reference matches the biller's pattern)
   ▼
PENDING ──send DebitAccount(account, PAYMENT_DEBIT, description "<billerName> <customerReference>")──►
   ├─ AccountDebited ────────────────────────────────────► COMPLETED
   ├─ AccountDebitRejected ──────────────────────────────► FAILED (reason)
   └─ timeouts exhausted ────────────────────────────────► REQUIRES_ATTENTION (DEBIT_TIMEOUT)
```
Rules: the same as the other sagas (state + outbox in one transaction; deterministic operationId `debit` from the
payment id; duplicate or late replies ignored; unknown sagaId → `payments.replies-dlt`; timeouts re-send the same
command and never decide an outcome). Replies go to `payments.replies`. No event is published by payments-service: the
statement shows a payment through its ledger entry.

## Loan sagas (orchestrated by loans-service, SPEC-014)
```
POST /api/loans
   │ (sync validation against the accounts replica: ownership; ARS account; term offered; limits;
   │  no other active loan of the user)
   ▼
PENDING ──send CreditAccount(account, principal, LOAN_DISBURSEMENT)──►
   ├─ AccountCreditRejected ─────────────────────────────► FAILED (reason)
   ├─ timeouts exhausted ────────────────────────────────► REQUIRES_ATTENTION (DISBURSEMENT_TIMEOUT)
   └─ AccountCredited ─► ACTIVE (dueAt_k = disbursedAt + k × 30 × day-length)
          │ collection job: oldest unpaid installment, dueAt ≤ now (or overdue retry due)
          ▼
       installment COLLECTING ──send DebitAccount(same account, installment amount, LOAN_INSTALLMENT)──►
          ├─ AccountDebited ─────────────────────────────► installment PAID (last one → loan PAID_OFF)
          ├─ AccountDebitRejected(INSUFFICIENT_FUNDS) ───► installment OVERDUE (new attempt after 1 × day-length)
          ├─ AccountDebitRejected(other) ────────────────► loan REQUIRES_ATTENTION (INSTALLMENT_REJECTED)
          └─ timeouts exhausted ─────────────────────────► loan REQUIRES_ATTENTION (INSTALLMENT_TIMEOUT)
```
Rules: the same as the other sagas (state + outbox in one transaction; duplicate or late replies ignored; unknown
sagaId → `loans.replies-dlt`; timeouts re-send the same command and never decide an outcome). Deterministic
operationIds: `disbursement` and `installment:<n>:attempt:<a>` from the loan id; each new attempt of an overdue
installment has a new operationId, a timeout re-send keeps it. Installments are collected oldest first, one at a time.
Replies go to `loans.replies`. No event is published by loans-service: the statement shows a loan through its ledger
entries.

## Card payment saga (orchestrated by cards-service, SPEC-016)
```
POST /api/cards/{cardId}/payments
   │ (sync validation: ownership of card and account via the accounts replica; ARS account; no payment in flight;
   │  amount ≤ outstanding of the last statement)
   ▼
PENDING ──send DebitAccount(account, amount, CARD_PAYMENT)──►
   ├─ AccountDebited ─────────► COMPLETED (card debt −= amount)
   ├─ AccountDebitRejected ───► FAILED (reason)
   └─ timeouts exhausted ─────► REQUIRES_ATTENTION (DEBIT_TIMEOUT)
```
Rules: the same as the other sagas. Deterministic operationId `debit` from the payment id. Replies go to
`cards.replies`. Purchases, statements and interest are local to cards-service and produce no message or ledger entry.
No event is published by cards-service.
