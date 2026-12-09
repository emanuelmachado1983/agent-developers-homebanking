# SPEC-004 – transfers-service: transfer saga

Depends on: SPEC-000, SPEC-003 (contract only; tests simulate accounts-service with messages). Port 8083.
Read the transfer saga section in docs/EVENTS.md: it is part of this spec.

## Domain
### `Transfer` (saga instance)
`id (UUID = sagaId), sourceAccountNumber, destinationAccountNumber, requestedBy (userId), amount, currency,
description (≤140), status, failureReason, compensated, createdAt, updatedAt`.
Status: `PENDING`, `DEBITED`, `COMPENSATING`, `COMPLETED`, `FAILED`, `REQUIRES_ATTENTION`.
Final states: `COMPLETED`, `FAILED`, `REQUIRES_ATTENTION`. Transitions only as in the EVENTS.md diagram; any other
transition is rejected by the domain.

### `AccountReplica`
`accountNumber, ownerId, currency, status`, filled from `AccountOpened.v1` on `accounts.events` (idempotent upsert).
Used only for fast validation and for "who can see this transfer". The real check happens in accounts-service.

## REST endpoints (protected)
### `POST /api/transfers`
`{ "sourceAccountNumber", "destinationAccountNumber", "amount": "100.00", "description" }`
Validation order:
1. Body → 400 `VALIDATION_ERROR`
2. Source in replica and owned by caller → else 404 `ACCOUNT_NOT_FOUND`
3. Destination in replica → else 404 `DESTINATION_NOT_FOUND`
4. Same account → 422 `SAME_ACCOUNT`
5. Currencies match → else 422 `CURRENCY_MISMATCH`
(Funds are not checked here: accounts-service decides.)

On success, in one transaction: `Transfer` in `PENDING` + outbox `DebitAccount.v1` (`requestedBy` = caller, `entryType` =
`TRANSFER_OUT`, `replyTo` = `transfers.replies`, key = source accountNumber).
Response: **202** + `Location: /api/transfers/{id}` + `{ "id", "status": "PENDING" }`.

### `GET /api/transfers/{id}`
200 if the caller owns the source or the destination account (by replica); otherwise 404 `TRANSFER_NOT_FOUND`.
Body: `{ id, sourceAccountNumber, destinationAccountNumber, amount, currency, description, status, failureReason, createdAt, updatedAt }`.

### `GET /api/transfers?page=0&size=20`
Transfers where the caller is sender or receiver, newest first, size capped at 100.

## Saga handling (consumer of `transfers.replies`)
Exactly as in docs/EVENTS.md. Each transition and its outgoing command/event are saved in the same transaction.
Credit command to destination: `entryType` `TRANSFER_IN`, `requestedBy` null. Reversal: `CreditAccount` to the source with
`entryType` `TRANSFER_REVERSAL`. `COMPLETED` / `FAILED` publish `TransferCompleted.v1` / `TransferFailed.v1` on
`transfers.events`; `REQUIRES_ATTENTION` publishes nothing (see D-004-07).

## Acceptance criteria
- AC-004-01 Valid request → 202, transfer `PENDING`, exactly one `DebitAccount.v1` with the right fields, headers and deterministic operationId.
- AC-004-02 Validation errors 1–5 return the right status/code and publish nothing.
- AC-004-03 `AccountDebited` → `DEBITED` + one `CreditAccount.v1` to the destination.
- AC-004-04 `AccountCredited` (for the credit step) → `COMPLETED` + `TransferCompleted.v1`.
- AC-004-05 `AccountDebitRejected(INSUFFICIENT_FUNDS)` → `FAILED`, reason `INSUFFICIENT_FUNDS`, `compensated=false`, `TransferFailed.v1`, no credit sent.
- AC-004-06 `AccountCreditRejected` → `COMPENSATING` + reversal `CreditAccount.v1` to the source; then `AccountCredited` → `FAILED`, `compensated=true`.
- AC-004-07 Reversal rejected → `REQUIRES_ATTENTION`, logged at ERROR with transferId and correlationId.
- AC-004-08 Duplicate replies (same reply twice) don't change state twice and don't send commands twice.
- AC-004-09 Out-of-order/late reply (e.g. `AccountDebited` for a `COMPLETED` transfer) is ignored.
- AC-004-10 Reply with unknown sagaId → `transfers.replies-dlt`.
- AC-004-11 `GET /api/transfers/{id}` visible to sender and receiver, 404 for a third user.
- AC-004-12 `AccountOpened.v1` delivered twice → one replica row.
- AC-004-13 Correlation id from the POST request is present on every message of the saga.

## End-to-end check (manual, documented in the PR)
With Kafka, users, accounts, transfers and gateway running: register two users, deposit into A, transfer A→B,
follow `GET /api/transfers/{id}` until `COMPLETED`, check both ledgers. Then a transfer above the balance → `FAILED`.

## Out of scope
Saga timeouts, scheduled transfers, transfers to other banks, limits, fees, idempotency key on the POST.

## Decisions (approved by the human, 2026-12-09)
- D-004-01 POST amount format as in SPEC-003 D-003-07: up to 2 decimals (`"10"`, `"10.5"`, `"10.50"`), padded to
  scale 2 without rounding; > 0 and ≤ 1000000.00; JSON number → 400. Commands on Kafka always carry the strict D-15 format.
- D-004-02 `description` in the POST is optional, ≤ 140 characters.
- D-004-03 A reply whose sagaId is unknown is an invalid message: straight to `transfers.replies-dlt`, no retries
  (a reply can't arrive before its transfer exists, because the command leaves through the outbox after the commit).
- D-004-04 The step a reply belongs to is identified by its `operationId` (deterministic: debit / credit / reversal),
  not by the current state, so an `AccountCredited` for the credit step is never mistaken for the reversal's.
- D-004-05 Duplicate or late replies are ignored and logged at INFO; they don't go to the DLT.

## Decisions (approved by the human, 2026-12-09, after PR #8)
- D-004-06 Lists (`GET /api/transfers`, like `GET /api/accounts/{n}/entries`) use the page shape in CONVENTIONS:
  `{ content, page, size, totalElements, totalPages }`.
- D-004-07 `REQUIRES_ATTENTION` publishes nothing on `transfers.events` (EVENTS.md: log ERROR, manual fix). Only
  `COMPLETED` and `FAILED` publish `TransferCompleted.v1` / `TransferFailed.v1`.
- D-004-08 When the reversal is rejected, its reason is persisted in its own field `reversalFailureReason` (bounded to
  255 like `failureReason`; `failureReason` keeps the credit rejection's reason). It is internal: not in the REST body.
- D-004-09 Rejection reasons outside EVENTS.md's set are stored as received (bounded to 255), not normalized.
- D-004-10 The receiver sees only the status of a transfer: in `GET /api/transfers/{id}` and in the list,
  `failureReason` is `null` when the caller doesn't own the source account (it may reveal the sender's balance).
