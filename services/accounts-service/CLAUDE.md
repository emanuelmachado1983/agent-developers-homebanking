# accounts-service

Spec: `docs/specs/SPEC-003-accounts.md`. Port 8082. **The only owner of balances in the whole system.**

## What makes this service critical
- **Ledger invariant:** `balance == Σ credits − Σ debits` and the latest entry's `balanceAfter == balance`. Any change that
  can break this is a BLOCKER.
- **One method, one transaction, everything inside:** lock account (pessimistic write) → validate → change balance →
  ledger entry → `LedgerEntryRecorded` outbox row → (for commands) store operationId + reply outbox row.
  If any step fails, everything rolls back.
- **Lock before reading the balance**, never after. Load with `@Lock(PESSIMISTIC_WRITE)` from the repository adapter.
- **Two idempotency levels for commands:** `messageId` (any redelivery) and `operationId` (same money movement sent again,
  even in a new message). A repeated operationId resends the stored reply and changes nothing.
- **Rejections are replies.** `INSUFFICIENT_FUNDS`, `NOT_ACCOUNT_OWNER`, `CURRENCY_MISMATCH`, `ACCOUNT_NOT_FOUND` →
  `...Rejected` reply. Only invalid/poison messages go to the DLT.
- `requestedBy` null means "no ownership check" (credits, and debits from trusted sagas). Never skip the check when it's set.
- Kafka keys: `accountNumber` for `accounts.events` (everything about an account); replies to commands are keyed by
  `sagaId`, as `docs/EVENTS.md` says.

## Domain model hints
- `Money` value object (amount + currency) with `add`, `subtract`, `isGreaterThan`; rejects negative, >2 decimals, null.
- `Account.debit(Money)` / `Account.credit(Money)` return the new `LedgerEntry` and enforce the rules (funds, currency).
  Business rules live here, not in the service class.

## Tests that matter most here
Concurrency (REST and Kafka), duplicate commands, invariant after every test, rejections never reaching the DLT.
