# SPEC-014 – loans-service: personal loans

Depends on: SPEC-000, SPEC-002 (one new route), SPEC-003 (contract + small changes listed below), SPEC-006 (small
changes listed below), SPEC-008 (same timeout approach), SPEC-010 (same day-length approach). Port **8087**. Package
`com.homebanking.loans`. DB `jdbc:h2:mem:loans`. The frontend is SPEC-015.

## Goal
A user takes a **personal loan in ARS** (D-014-01). It is approved automatically within the limits, as long as the user
has no other active loan (D-014-04). The money is credited to one of their ARS accounts (disbursement). The loan is
repaid in equal monthly installments (**French amortization**, D-014-02), which the bank **debits automatically** from
the same account on each due date. If the account doesn't have enough money, the installment is **overdue** and is
retried once per day until it is paid, with no late fees (D-014-03). There is no early repayment (D-014-05).

Two kinds of saga step orchestrated by loans-service, reusing the "command to accounts-service + reply" pattern:
1. **Disbursement:** `CreditAccount` to the account. Credited → the loan is `ACTIVE`; rejected → `FAILED`.
2. **Installment collection** (one per installment, possibly several attempts): `DebitAccount` from the account.
   Debited → installment `PAID`; rejected for funds → installment `OVERDUE`, retried later.

## Domain
### `Loan` (saga instance)
| Field | Rules |
|---|---|
| `id` | UUID = sagaId of every step; the ledger `reference` of all its entries |
| `ownerId` | caller (`X-User-Id`) |
| `accountNumber` | the ARS account that receives the disbursement and pays the installments |
| `currency` | always `ARS` |
| `principal` | `Money`, the amount lent |
| `termMonths` | one of the offered terms |
| `annualRate` | TNA in percent, `BigDecimal` scale 2, **frozen at creation** from the rate table |
| `installmentAmount` | the French installment (the last one may differ by a few cents, see below) |
| `totalInterest`, `totalAmount` | sums over the schedule; `totalAmount = principal + totalInterest` |
| `status` | see below |
| `failureReason` | rejection reason of the disbursement, only in `FAILED` |
| `createdAt`, `disbursedAt`, `paidOffAt`, `updatedAt` | `Instant`s |
| `correlationId`, `stepAttempts`, `nextTimeoutAt`, `attentionReason` | internal, as in SPEC-008 / SPEC-010; not in the REST body |
| `installments` | the schedule, `termMonths` rows, created with the loan and never recomputed |

### `Installment`
| Field | Rules |
|---|---|
| `number` | 1..`termMonths` |
| `amount`, `principal`, `interest`, `balanceAfter` | `Money`, from the schedule (frozen) |
| `dueAt` | `Instant`, set when the loan is disbursed: `disbursedAt + number × 30 × day-length` |
| `status` | `SCHEDULED`, `COLLECTING`, `OVERDUE`, `PAID` |
| `attempts` | number of collection attempts started (0 until the first) |
| `nextAttemptAt` | only in `OVERDUE`: when the next attempt may start |
| `lastFailureReason` | reason of the last rejected attempt (`INSUFFICIENT_FUNDS`), only in `OVERDUE` |
| `paidAt` | when the debit was confirmed |

### Loan status and transitions (any other transition is rejected by the domain)
```
POST ─► PENDING ──send CreditAccount(principal, LOAN_DISBURSEMENT)──►
          ├─ AccountCreditRejected ─────────────► FAILED (failureReason)                       [final]
          ├─ timeouts exhausted ────────────────► REQUIRES_ATTENTION (DISBURSEMENT_TIMEOUT)     [final]
          └─ AccountCredited ─► ACTIVE (disbursedAt; every installment gets its dueAt)
                                  │ installments collected one at a time (below)
                                  ├─ last installment PAID ───► PAID_OFF (paidOffAt)            [final]
                                  ├─ installment rejected for a reason other than funds
                                  │                       ───► REQUIRES_ATTENTION (INSTALLMENT_REJECTED) [final]
                                  └─ installment timeouts exhausted
                                                          ───► REQUIRES_ATTENTION (INSTALLMENT_TIMEOUT)  [final]
```
- `REQUIRES_ATTENTION` logs at ERROR (`loanId`, state, installment number if any, `attentionReason`, correlationId):
  manual fix. Nothing else is collected for that loan.
- `FAILED` with `ACCOUNT_NOT_FOUND` / `CURRENCY_MISMATCH` is possible only if the replica was stale; it is a normal
  outcome, not an error.

### Installment status and transitions
```
SCHEDULED ──(collection job: dueAt ≤ now, it is the oldest unpaid one)──► COLLECTING ──send DebitAccount──►
   COLLECTING ├─ AccountDebited ────────────────────────────► PAID (paidAt)
              ├─ AccountDebitRejected(INSUFFICIENT_FUNDS) ──► OVERDUE (nextAttemptAt = now + 1 × day-length)
              ├─ AccountDebitRejected(other reason) ────────► loan REQUIRES_ATTENTION (INSTALLMENT_REJECTED)
              └─ timeouts exhausted ────────────────────────► loan REQUIRES_ATTENTION (INSTALLMENT_TIMEOUT)
OVERDUE ──(collection job: nextAttemptAt ≤ now)──► COLLECTING (new attempt)
```
- **Oldest first, one at a time (D-014-06):** for each `ACTIVE` loan only the oldest unpaid installment may be in
  `COLLECTING`/`OVERDUE`; a later installment is never attempted while an earlier one is unpaid, even if its own due
  date has passed. After an installment is `PAID`, the next one is picked by the job's next run if its `dueAt ≤ now`.
- An installment past its due date that is still `SCHEDULED` (because an earlier one was unpaid) is shown as overdue in
  the REST body (`overdue: true`, see below) but keeps its domain status until it is attempted.
- No late fees, no interest on arrears (D-014-03): the installment amount never changes.

### French amortization (D-014-02)
Monthly rate `i = annualRate / 1200`. With `n = termMonths` and `P = principal`:
`installment = P × i × (1+i)^n / ((1+i)^n − 1)`, computed with `BigDecimal` and `MathContext.DECIMAL128` (never
`double`) and rounded **once** to scale 2 HALF_EVEN. Then, for `k = 1..n`, with `balance₀ = P`:
- `interest_k = round(balance_{k−1} × i)` (scale 2 HALF_EVEN)
- `k < n`: `principal_k = installment − interest_k`, `amount_k = installment`
- `k = n`: `principal_n = balance_{n−1}`, `amount_n = principal_n + interest_n` (absorbs the rounding; may differ from
  `installment` by a few cents)
- `balance_k = balance_{k−1} − principal_k`; `balance_n` is exactly `0.00`.
`totalInterest = Σ interest_k`, `totalAmount = Σ amount_k = P + totalInterest`. Rates must be > 0 (no zero-rate loans).

Examples (exact, part of the tests):
- `P = 100000.00`, 12 months, `65.00` → installment `11549.22`; row 1: interest `5416.67`, principal `6132.55`,
  balance `93867.45`; row 12: amount `11549.20`, interest `593.44`, principal `10955.76`, balance `0.00`;
  totalInterest `38590.62`, totalAmount `138590.62`.
- `P = 10000.00`, 6 months, `60.00` → installment `1970.17`; row 6: amount `1970.20`, interest `93.82`, principal
  `1876.38`; totalInterest `1821.05`, totalAmount `11821.05`.

### Day length (demo time, as D-010-04)
`loans.day-length` (`Duration`, default `1d`). A month is **30 days**: `dueAt_k = disbursedAt + k × 30 × day-length`;
an overdue retry waits `1 × day-length`. A `dev` profile sets `1m` (an installment every 30 minutes, an overdue retry
every minute). Must be > 0; otherwise startup fails. The amortization uses months, never elapsed time.

### Rate table and limits (configuration, D-014-01)
```yaml
loans:
  terms: [6, 12, 18, 24, 36]
  rates: { 6: "60.00", 12: "65.00", 18: "68.00", 24: "70.00", 36: "75.00" }   # TNA in percent, ARS
  minimum-amount: "10000.00"
  maximum-amount: "1000000.00"
```
- The maximum can't be above `1000000.00` (the command limit of accounts-service, D-003-02; D-014-07). Startup fails
  if a term lacks a rate, a rate is ≤ 0, over `200.00` or has more than 2 decimals, the minimum is ≤ 0 or above the
  maximum, or the maximum is above `1000000.00`. Values are strings (never floating point).
- A change to the table affects only loans created afterwards.

### `AccountReplica`
`accountNumber, ownerId, currency`, from `AccountOpened.v1` on `accounts.events` (idempotent upsert), as in
fixed-deposits-service. Other messages ignored. Used only for the synchronous validation of the POST.

## REST endpoints (protected, owner from `X-User-Id`; missing header → 401)
### `GET /api/loans/offer`
```json
{ "currency": "ARS", "terms": [6, 12, 18, 24, 36],
  "rates": [ { "termMonths": 6, "annualRate": "60.00" }, … ],
  "minimumAmount": "10000.00", "maximumAmount": "1000000.00" }
```

### `GET /api/loans/quote?amount=100000.00&termMonths=12`
A simulation; stores nothing, sends nothing (the frontend never does arithmetic on amounts):
```json
{ "currency": "ARS", "amount": "100000.00", "termMonths": 12, "annualRate": "65.00",
  "installmentAmount": "11549.22", "totalInterest": "38590.62", "totalAmount": "138590.62",
  "installments": [ { "number": 1, "amount": "11549.22", "principal": "6132.55", "interest": "5416.67",
                      "balanceAfter": "93867.45" }, … ] }
```
Errors: missing/invalid param or amount format (D-003-07) → 400 `VALIDATION_ERROR`; term not offered → 422
`TERM_NOT_OFFERED`; amount under the minimum → 422 `AMOUNT_BELOW_MINIMUM`; above the maximum → 422
`AMOUNT_ABOVE_MAXIMUM`.

### `POST /api/loans`
`{ "accountNumber": "0000000001", "amount": "100000.00", "termMonths": 12 }`
Validation order:
1. Body (amount as in D-003-07; `termMonths` an integer) → 400 `VALIDATION_ERROR`
2. Account in the replica and owned by the caller → else 404 `ACCOUNT_NOT_FOUND` (identical for missing and not owned)
3. Account currency `ARS` → else 422 `CURRENCY_NOT_SUPPORTED`
4. `termMonths` offered → else 422 `TERM_NOT_OFFERED`
5. Amount within the limits → else 422 `AMOUNT_BELOW_MINIMUM` / `AMOUNT_ABOVE_MAXIMUM`
6. The caller has no active loan (`PENDING`, `ACTIVE` or `REQUIRES_ATTENTION`) → else 409 `ACTIVE_LOAN_EXISTS`

Rule 6 must hold under concurrency (D-014-04): two POSTs of the same user at the same time → exactly one 202, the other
409. Enforce it in the database (e.g. a per-owner row locked with a pessimistic write lock in the same transaction, or
a unique constraint on an "active loan per owner" column), not only with a read-then-insert check.

On success, in one transaction: `Loan` in `PENDING` with its frozen rate and full schedule (installments
`SCHEDULED`, `dueAt` null) + outbox `CreditAccount.v1` (`amount` = principal, `entryType` `LOAN_DISBURSEMENT`,
`description` `"Loan disbursement"`, `replyTo` `loans.replies`, key = accountNumber, operationId
`nameUUIDFromBytes(id + ":disbursement")`, correlationId of the request, `stepAttempts = 1`,
`nextTimeoutAt = now + timeout(1)`).
Response: **202** + `Location: /api/loans/{id}` + `{ "id", "status": "PENDING" }`.

### `GET /api/loans/{id}`
200 if the caller is the owner; otherwise 404 `LOAN_NOT_FOUND`. Body:
`{ id, accountNumber, currency, amount, termMonths, annualRate, installmentAmount, totalInterest, totalAmount, status,
failureReason, createdAt, disbursedAt, paidOffAt, updatedAt, paidInstallments, outstandingPrincipal,
nextInstallment, installments: [ { number, amount, principal, interest, balanceAfter, dueAt, status, overdue,
attempts, lastFailureReason, paidAt } ] }`
- `amount` = principal. `paidInstallments` = count of `PAID`. `outstandingPrincipal` = principal minus the principal
  of the paid installments (from the frozen schedule: the `balanceAfter` of the last paid one, or the principal).
- `nextInstallment` = the oldest unpaid installment (same shape) or `null`.
- `overdue` = `true` when the installment is `OVERDUE`, or when it is not `PAID` and `dueAt < now`.
- Installment `status` in the body is the domain status (`SCHEDULED`, `COLLECTING`, `OVERDUE`, `PAID`).

### `GET /api/loans?page=0&size=20`
The caller's loans, newest first by `createdAt` (deterministic tiebreak), page shape of CONVENTIONS (D-004-06), `size`
capped at 100. Items **without** `installments` (the other fields of the detail, including `nextInstallment`).

## Sagas (consumer of `loans.replies`)
Same rules as the other sagas (EVENTS.md, SPEC-004 decisions, SPEC-008, SPEC-010):
- **operationIds (deterministic):** disbursement `nameUUIDFromBytes(loanId + ":disbursement")`; installment attempt
  `nameUUIDFromBytes(loanId + ":installment:" + number + ":attempt:" + attempt)`. **Each new attempt of an overdue
  installment has a new operationId** (accounts replays the reply of a known operationId, so reusing it would replay
  the rejection); a timeout re-send keeps the operationId of its attempt. The step a reply belongs to is identified by
  its operationId (D-004-04).
- Each transition and the command it triggers are saved in one transaction (state + outbox) under a pessimistic write
  lock on the loan; the state is re-checked under the lock.
- Duplicate or late replies (including a reply for an earlier attempt) are ignored and logged at INFO; a reply for an
  unknown sagaId → `loans.replies-dlt` (non-retryable); a reply for a loan that is in `REQUIRES_ATTENTION` changes
  nothing and is logged at ERROR (D-008-02).
- Installment command: `DebitAccount.v1` from the loan's account, `requestedBy` = loan owner, `amount` = the
  installment's `amount`, `entryType` `LOAN_INSTALLMENT`, `description` `"Loan installment <number>/<termMonths>"`,
  `replyTo` `loans.replies`, key = accountNumber. Its `correlationId` is the one of the POST that created the loan;
  `causationId` is the loan id.
- No event is published by this service (D-014-08): no `loans.events` topic. The statement shows the loan through its
  ledger entries.

## Scheduled jobs (adapter, injected `Clock`)
### Collection job
Every `loans.collection.scan-interval` (default `5s`): `ACTIVE` loans whose **oldest unpaid** installment is either
`SCHEDULED` with `dueAt ≤ now` or `OVERDUE` with `nextAttemptAt ≤ now`; at most `loans.collection.batch-size` (default
`100`) per run, via indexes that avoid a full scan. **Each loan in its own transaction**: lock, re-check under the lock,
installment → `COLLECTING`, `attempts + 1`, loan `stepAttempts = 1`, `nextTimeoutAt = now + timeout(1)`, debit command
in the outbox. A failure on one loan is logged and doesn't stop the others. Loans that fell due while the service was
paused are collected on the next runs (catch-up), still one installment at a time per loan.

### Timeout job (exactly the SPEC-008 rules, for the disbursement and for a `COLLECTING` installment)
Config `loans.saga.timeout.first` (`30s`), `.multiplier` (`2`), `.max` (`5m`), `.scan-interval` (`5s`), `.batch-size`
(`100`), `loans.saga.max-attempts` (`4`); `timeout(n) = min(first × multiplier^(n−1), max)`, evaluated with the attempt
count after the increment. A timeout **re-sends the same command** (same `operationId` and payload, new `messageId`,
same `correlationId`) and never decides an outcome; after the last attempt → `REQUIRES_ATTENTION` with
`DISBURSEMENT_TIMEOUT` / `INSTALLMENT_TIMEOUT`. A loan that waits for time (`ACTIVE` with no installment in
`COLLECTING`) has no timeout (`nextTimeoutAt = null`). Saga timeouts don't depend on `day-length`; they are separate
from the overdue retry (which is a new attempt, not a re-send).

## Changes in other modules (part of this spec)
### `libs/contracts`
Javadoc of `LedgerEntryRecorded` (and anything else that lists entry types) gets the two new values. No record changes.

### accounts-service
- `EntryType`: `LOAN_DISBURSEMENT` (credit) and `LOAN_INSTALLMENT` (debit).
- D-003-06 extended: `DebitAccount` accepts `TRANSFER_OUT`, `FIXED_DEPOSIT_DEBIT`, `PAYMENT_DEBIT`, `LOAN_INSTALLMENT`;
  `CreditAccount` accepts `TRANSFER_IN`, `TRANSFER_REVERSAL`, `FIXED_DEPOSIT_PAYOUT`, `LOAN_DISBURSEMENT`. Any other value
  → DLT as today.
- D-003-04 extended: the `replyTo` allowlist adds `loans.replies` (and the `NewTopic`).
- Update the stale comment about the allowlist in `application.yml` (MINOR left open in PR #26).
- Every existing accounts test keeps passing unchanged.

### movements-service
- `EntryType`: `LOAN_DISBURSEMENT` → `CREDIT`, `LOAN_INSTALLMENT` → `DEBIT`; accepted by the `entryType` filter.
- Movement DTO: new nullable field `loanId` (= `reference` for `LOAN_*` entries, `null` otherwise); `transfer`,
  `fixedDepositId` and `paymentId` stay `null` for them. As in D-006-05, a `LOAN_*` entry whose `reference` is null or
  not a UUID is an invalid message (→ `accounts.events-dlt`).
- Every existing movements test keeps passing unchanged.

### transfers-service, fixed-deposits-service, payments-service
No change. Their `accounts.events` consumers must keep ignoring `LedgerEntryRecorded` with the new entry types (a test
for each, if none already covers an unknown `entryType` being ignored).

### gateway
New route `loans-service`: `Path=/api/loans/**` → `${LOANS_URL:http://localhost:8087}`, protected like the others.
Gateway test for the route.

## Module setup
- `services/loans-service` in the parent `pom.xml`; same dependencies as fixed-deposits-service (no new libraries).
- Hexagonal layout and ArchUnit rules of SPEC-000 unchanged. Rate table, amortization, transitions and the
  "oldest first" rule are domain code; configuration is read in `config/` and passed as plain values.
- `services/loans-service/CLAUDE.md` with the rules of this service.
- `application.yml`: port 8087, `group-id: ${spring.application.name}`, consumer of `accounts.events` (replica) and
  `loans.replies`, the `dev` profile. Tests use small values in `application-test.yml`.
- Known limitation (H2 in memory): restarting loans-service loses its loans, including disbursed ones. Documented in
  the service `CLAUDE.md`; fixed when PostgreSQL arrives.

## Docs to update in this spec's PR (by the coordinator, after the human approves this spec)
- `docs/EVENTS.md`: topic `loans.replies`; loans as producer of `accounts.commands` and consumer of `accounts.events`;
  the two new `entryType` values; the allowlist; a "Loan sagas" section with the diagrams above.
- `docs/ARCHITECTURE.md`: diagram and services table (loans-service, port 8087).
- `docs/ROADMAP.md`: loans = SPEC-014/015.
- `CLAUDE.md`: repository layout and "running the whole stack" (port 8087, `dev` profile).

## Acceptance criteria
- AC-014-01 Valid POST → 202, loan `PENDING` with frozen rate and full schedule; exactly one `CreditAccount.v1` with
  `LOAN_DISBURSEMENT`, the principal, `replyTo` `loans.replies`, deterministic operationId, correlationId of the request.
- AC-014-02 Validation 1–6 return the right status/code and publish nothing (3 decimals, JSON number, another user's
  account, a USD account, a term not offered, `9999.99` and `1000000.01`; exactly the minimum and the maximum accepted).
- AC-014-03 Amortization: the two examples above exact; for every term of the test table, `Σ principal = P`,
  `balance_n = 0.00`, `Σ amount = totalAmount`; a case that would be wrong with `double`.
- AC-014-04 `AccountCredited` → `ACTIVE`, `disbursedAt`, every `dueAt = disbursedAt + k × 30 × day-length`;
  `AccountCreditRejected` → `FAILED` with the reason and no installment is ever collected.
- AC-014-05 Collection: with a controllable `Clock`, nothing is sent before `dueAt`; at `dueAt` exactly one
  `DebitAccount.v1` with `LOAN_INSTALLMENT`, the installment amount, `requestedBy` = owner and the description;
  `AccountDebited` → `PAID`; after the last one the loan is `PAID_OFF` with `paidOffAt`.
- AC-014-06 Overdue: `AccountDebitRejected(INSUFFICIENT_FUNDS)` → `OVERDUE` with `nextAttemptAt = now + day-length`;
  no attempt before it; at it a new attempt with a **new** operationId; once funds exist the installment is `PAID`.
  The installment amount never changes.
- AC-014-07 Oldest first: with two installments due and the first overdue, the second is never attempted until the
  first is `PAID`; then it is collected on the next run.
- AC-014-08 A rejection other than funds → `REQUIRES_ATTENTION` (`INSTALLMENT_REJECTED`), ERROR log, no more
  collection for that loan.
- AC-014-09 Timeouts (SPEC-008 rules) for the disbursement and for a collecting installment: re-send with the same
  operationId, new messageId, backoff; give up → `REQUIRES_ATTENTION` (`DISBURSEMENT_TIMEOUT` / `INSTALLMENT_TIMEOUT`);
  `ACTIVE` waiting for a due date never times out.
- AC-014-10 Duplicate replies, late replies (including one for an earlier attempt) and the duplicate reply caused by a
  re-send change nothing twice; unknown sagaId → `loans.replies-dlt`.
- AC-014-11 Races: the collection job twice in parallel on the same loan, or the timeout job and a reply → one command
  per attempt, one consistent outcome. Two parallel POSTs of one user → one 202 and one 409 `ACTIVE_LOAN_EXISTS`.
- AC-014-12 One active loan: a second POST while the first is `PENDING`, `ACTIVE` or `REQUIRES_ATTENTION` → 409; after
  `FAILED` or `PAID_OFF` a new loan is allowed.
- AC-014-13 Ownership: detail and list show only the caller's loans; another user's loan → 404 identical to a missing
  one. Detail fields (`paidInstallments`, `outstandingPrincipal`, `nextInstallment`, `overdue`) as specified.
- AC-014-14 `GET /offer` and `GET /quote` as specified (strings with 2 decimals, schedule, errors); quote stores and
  sends nothing.
- AC-014-15 accounts-service: `CreditAccount` with `LOAN_DISBURSEMENT` and `DebitAccount` with `LOAN_INSTALLMENT` from
  `replyTo` `loans.replies` apply, record the entries and reply there; wrong-direction types and unknown reply topics
  still go to the DLT; the ledger invariant holds.
- AC-014-16 movements-service: both new entries with the right direction, `loanId` and the other links `null`; filter
  by the new types; an entry without a UUID reference → DLT.
- AC-014-17 `AccountOpened.v1` twice → one replica row; transfers, fixed-deposits and payments ignore the new entries.
- AC-014-18 Gateway routes `/api/loans/**` with `X-User-Id` from the token; missing `X-User-Id` on the service → 401.
- AC-014-19 Startup fails with an incomplete or invalid rate table or limits, or a non-positive `day-length`.
- AC-014-20 `./mvnw clean verify` passes for the whole build (all existing tests unchanged).

## End-to-end check (manual, documented in the PR)
Whole stack with loans-service on 8087 in the `dev` profile: take a 6-month loan of `10000.00` into an ARS account,
see the disbursement in the ledger and `ACTIVE`; after 30 minutes (or a shorter `day-length` for the check) see
installment 1 `PAID` and its debit in the ledger and in `GET /api/movements`. Withdraw the balance and see the next
installment `OVERDUE`, then deposit and see it paid on the next retry. A second loan while one is active → 409.

## Out of scope
Early repayment (full or partial), late fees and interest on arrears, USD loans, credit scoring, variable rates,
insurance/taxes (CFT), business-day calendars, changing the collection account, a `loans.events` topic, an operator
screen for `REQUIRES_ATTENTION`, the frontend (SPEC-015).

## Decisions (approved by the human, 2026-12-14)
- D-014-01 Personal loans in ARS only; terms 6/12/18/24/36 months; TNA per term from configuration; amount
  `10000.00`–`1000000.00`.
- D-014-02 French amortization (equal installments, the last one absorbs rounding); schedule computed and frozen at
  creation.
- D-014-03 Installments are debited automatically on their due date; insufficient funds → overdue, retried once per
  (configurable) day until paid; no late fees.
- D-014-04 Automatic approval, at most one active loan per user (`PENDING`, `ACTIVE`, `REQUIRES_ATTENTION`).
- D-014-05 No early repayment for now.
- D-014-06 Overdue installments are collected oldest first, one at a time.
- D-014-07 The maximum amount stays within the accounts-service command limit (`1000000.00`, D-003-02); that limit
  doesn't change.
- D-014-08 Contract: `v1` is extended (`LOAN_DISBURSEMENT` credit, `LOAN_INSTALLMENT` debit, topic `loans.replies`,
  allowlist); accounts-service and movements-service are updated in the same PR. No `loans.events` topic. Saga
  timeouts with the SPEC-008 rules.
- D-014-09 Demo time: a configurable day length (`1d` by default, `1m` in `dev`); a month is 30 days.
