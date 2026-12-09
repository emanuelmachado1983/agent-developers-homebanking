# SPEC-003 – accounts-service: accounts, balance and ledger

Depends on: SPEC-000. Port 8082. **Owner of balances and ledger entries.**

## Domain
### `Account`
| Field | Rules |
|---|---|
| id | internal, never exposed |
| accountNumber | 10 digits, unique, generated |
| ownerId | userId (UUID); never changes |
| type | `CAJA_AHORRO`, `CUENTA_CORRIENTE` |
| currency | `ARS`, `USD` |
| balance | `Money`, starts at `0.00`, never negative |
| status | `ACTIVE` |
| openedAt | Instant |

At most one account per (owner, type, currency).

### `LedgerEntry` (immutable)
`id, accountNumber, entryType, amount (>0), balanceAfter, description (≤140), reference (nullable), recordedAt`.
Credit types: `DEPOSIT`, `TRANSFER_IN`, `TRANSFER_REVERSAL`. Debit types: `WITHDRAWAL`, `TRANSFER_OUT`.

**Invariant:** `balance == Σ credits − Σ debits` and the latest entry's `balanceAfter == balance`.
Every balance change creates its ledger entry and its `LedgerEntryRecorded.v1` outbox message **in the same transaction**,
under a pessimistic write lock on the account.

## REST endpoints (protected, owner from `X-User-Id`)
| Method & path | Result |
|---|---|
| `POST /api/accounts` `{type, currency}` | 201 + `Location` · 400 · 409 `ACCOUNT_ALREADY_EXISTS` |
| `GET /api/accounts` | 200 caller's accounts ordered by `openedAt` |
| `GET /api/accounts/{n}` | 200 · 404 `ACCOUNT_NOT_FOUND` (missing or not owned) |
| `GET /api/accounts/{n}/entries?page=0&size=20` | 200 page, newest first, `size` capped at 100 · 404 |
| `POST /api/accounts/{n}/deposits` `{amount, description?}` | 201 ledger entry · 400 · 404 |
| `POST /api/accounts/{n}/withdrawals` `{amount, description?}` | 201 · 400 · 404 · 422 `INSUFFICIENT_FUNDS` |

Deposits and withdrawals simulate cash operations at a branch, so there is money to play with in the demo.
Account DTO: `{accountNumber, type, currency, balance, status, openedAt}`. Entry DTO: `{id, entryType, amount, balanceAfter, description, reference, recordedAt}`.
Opening an account (REST or event) publishes `AccountOpened.v1`.

## Kafka consumers
### `users.events` → `UserRegistered.v1`
Opens a `CAJA_AHORRO` in `ARS` for the new user. Idempotent: if the user already has that account, do nothing.

### `accounts.commands` → `DebitAccount.v1` / `CreditAccount.v1`
1. If `operationId` was already applied → send the **same reply** again, change nothing.
2. Validate in this order: account exists (`ACCOUNT_NOT_FOUND`) → if `requestedBy` is not null, it must be the owner
   (`NOT_ACCOUNT_OWNER`) → currency matches (`CURRENCY_MISMATCH`) → for debits, funds (`INSUFFICIENT_FUNDS`).
3. On success: lock, change balance, ledger entry (`reference` = sagaId), `LedgerEntryRecorded.v1`, store operationId,
   and the reply (`AccountDebited`/`AccountCredited`) to the `replyTo` topic — all in one transaction (through the outbox).
4. On a business rejection: store operationId with the rejection and send the `...Rejected` reply. **Not an exception, not DLT.**
5. A command without `replyTo` or with an invalid payload → DLT (non-retryable).

## Acceptance criteria
- AC-003-01 Opening an account returns 201, balance `"0.00"`, 10-digit number; publishes `AccountOpened.v1`.
- AC-003-02 Same (type, currency) twice → 409; a different combination works.
- AC-003-03 A user only sees their own accounts; another user's account → 404 identical to a missing one (all endpoints, including deposits/withdrawals/entries).
- AC-003-04 `UserRegistered.v1` creates the default ARS savings account; the same event delivered twice creates only one.
- AC-003-05 Deposit/withdrawal change the balance exactly and create the right ledger entry and `LedgerEntryRecorded.v1`.
- AC-003-06 Withdrawal above the balance → 422, nothing changes, nothing published. Withdrawing exactly the balance → `"0.00"`.
- AC-003-07 Invalid amounts → 400: `"0"`, negative, 3 decimals, above `"1000000.00"`, not numeric, or sent as a JSON number instead of a string.
- AC-003-08 `DebitAccount` OK → balance decreases, `TRANSFER_OUT` entry, `AccountDebited` sent to `replyTo` with correct `balanceAfter`.
- AC-003-09 `DebitAccount` with insufficient funds / wrong owner / wrong currency / missing account → the matching `AccountDebitRejected` reason, balance unchanged, nothing in the DLT.
- AC-003-10 The same `DebitAccount` (same operationId) delivered 3 times → debited once, 3 identical replies.
- AC-003-11 `CreditAccount` OK and rejections, same as 08–10.
- AC-003-12 Concurrency (REST): balance `1000.00`, 100 parallel withdrawals of `20.00` → exactly 50 succeed, final `0.00`, 50 entries.
- AC-003-13 Concurrency (Kafka): 100 `DebitAccount` of `20.00` with different operationIds on an account with `1000.00` → 50 debited, 50 rejected `INSUFFICIENT_FUNDS`, final `0.00`.
- AC-003-14 After any test, the ledger invariant holds.
- AC-003-15 A poison message on `accounts.commands` ends in `accounts.commands-dlt`.

## Out of scope
Closing/freezing accounts, CBU/alias, overdraft, fees.

## Decisions (approved by the human, 2026-12-08)
- D-003-01 AC-003-10 means **3 different messages** (3 different messageIds) with the same `operationId`: the balance
  changes once and 3 replies with the same payload are produced (each with its own messageId). A redelivery of the
  same message (same messageId) is skipped by the messageId deduplication and produces no reply.
- D-003-02 A `DebitAccount`/`CreditAccount` whose amount passes the D-15 format but is invalid for the business
  (`0.00`, above `1000000.00`) or whose currency is unknown is an invalid message (`InvalidMessageException`): straight
  to `accounts.commands-dlt`, no reply, no balance change. The reply reasons of EVENTS.md are not extended.
- D-003-03 Personal data rule of `docs/CONVENTIONS.md` (Logging) applies: no email, DNI or full name in logs. The
  Hibernate JDBC loggers are silenced as in users-service if constraint errors can carry such values.
- D-003-04 `replyTo` must be a known reply topic (stage 1: only `transfers.replies`, as a configurable allowlist that
  later stages extend). Any other value → invalid message → `accounts.commands-dlt`, no reply.
- D-003-05 Also invalid (→ DLT, no reply, no change): an `operationId` already used for the other direction, an
  `entryType` of the wrong direction, a `description` over 140 characters.
- D-003-06 Commands only record transfer entries: `DebitAccount` accepts only `TRANSFER_OUT`; `CreditAccount` accepts
  only `TRANSFER_IN` and `TRANSFER_REVERSAL`. Any other `entryType` (including `DEPOSIT`/`WITHDRAWAL`) → DLT.
- D-003-07 REST amounts accept up to 2 decimals (`"10"`, `"10.5"`, `"10.50"`), padded to scale 2 without rounding;
  the strict D-15 format applies only to Kafka payloads.
