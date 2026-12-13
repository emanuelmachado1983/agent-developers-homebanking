# SPEC-010 – fixed-deposits-service: fixed deposits (plazos fijos)

Depends on: SPEC-000, SPEC-002 (one new route), SPEC-003 (contract + small changes listed below), SPEC-006 (small
changes listed below), SPEC-008 (same timeout approach). Port **8085**. Package `com.homebanking.fixeddeposits`.
DB `jdbc:h2:mem:fixeddeposits`. The frontend is SPEC-011.

## Goal
A user puts money from one of their accounts into a **non-cancellable fixed deposit** for a fixed term at a fixed annual
rate. At maturity the bank always pays capital + interest back into the same account. There is no early cancellation and
no renewal (D-010-01).

Two sagas orchestrated by fixed-deposits-service, both reusing the "command to accounts-service + reply" pattern of the
transfer saga:
1. **Constitution:** debit the account. Debited → the deposit is `ACTIVE`; rejected → `FAILED`.
2. **Payout:** when the deposit matures, a scheduled job credits capital + interest to the same account → `PAID`.

## Domain
### `FixedDeposit` (saga instance)
| Field | Rules |
|---|---|
| `id` | UUID = sagaId of both steps; the ledger `reference` of its entries |
| `ownerId` | caller (`X-User-Id`) |
| `accountNumber`, `currency` | source account (and payout account); currency taken from the account |
| `principal` | `Money`, the amount the user deposits |
| `termDays` | one of the offered terms (D-010-02) |
| `annualRate` | TNA in percent, `BigDecimal` scale 2 (e.g. `29.00`), **frozen at creation** from the rate table |
| `interest` | `Money`, computed at creation (formula below), never recomputed |
| `payoutAmount` | `principal + interest` |
| `status` | see below |
| `failureReason` | rejection reason of the debit (`INSUFFICIENT_FUNDS`, …), only in `FAILED` |
| `createdAt`, `constitutedAt`, `maturesAt`, `paidAt`, `updatedAt` | `Instant`s; `constitutedAt`/`maturesAt` set when the debit is confirmed, `paidAt` when the payout is confirmed |
| `stepAttempts`, `nextTimeoutAt`, `attentionReason` | internal, as in SPEC-008; not in the REST body |

Status and transitions (any other transition is rejected by the domain):
```
POST ─► PENDING ──send DebitAccount──►
          ├─ AccountDebitRejected ──────────────► FAILED (failureReason)              [final]
          ├─ timeouts exhausted ────────────────► REQUIRES_ATTENTION (DEBIT_TIMEOUT)   [final]
          └─ AccountDebited ─► ACTIVE (constitutedAt, maturesAt)
                                 │ maturity job: maturesAt ≤ now
                                 ▼
                              MATURING ──send CreditAccount(payoutAmount)──►
                                 ├─ AccountCredited ─────────► PAID (paidAt)                         [final]
                                 ├─ AccountCreditRejected ───► REQUIRES_ATTENTION (PAYOUT_REJECTED)  [final]
                                 └─ timeouts exhausted ──────► REQUIRES_ATTENTION (PAYOUT_TIMEOUT)   [final]
```
- `REQUIRES_ATTENTION` logs at ERROR (`fixedDepositId`, state, `attentionReason`, correlationId): manual fix. A rejected
  payout should never happen (the account can't be closed and the currency is the account's), but if it does the
  money must not be lost silently.
- `ACTIVE` waits for time, not for a reply: it has no timeout (`nextTimeoutAt = null`).

### Interest (simple interest, D-010-03)
`interest = principal × annualRate / 100 × termDays / 365`, computed with `BigDecimal` at full precision and rounded
**once**, at the end, to scale 2 `HALF_EVEN`. A 365-day year always (no leap-year rule).
- Example: ARS `100000.00`, 30 days, `29.00` → `2383.5616…` → `2383.56`; payout `102383.56`.
- Example (HALF_EVEN): USD `103.00`, 365 days, `1.50` → `1.545` → `1.54` (HALF_UP would give `1.55`).
- The interest uses `termDays`, never the elapsed time: the day length below only changes **when** it is paid.

### Day length (demo time, D-010-04)
`fixed-deposits.day-length` (`Duration`, default `1d`). `maturesAt = constitutedAt + termDays × day-length`.
A `dev` Spring profile in `application.yml` sets it to `1m` (a 30-day deposit matures in 30 minutes). Must be > 0;
otherwise the service fails at startup.

### Rate table and limits (configuration, D-010-02)
```yaml
fixed-deposits:
  terms: [30, 60, 90, 180, 365]
  rates:            # TNA in percent, per currency and term
    ARS: { 30: "29.00", 60: "30.00", 90: "31.00", 180: "32.00", 365: "33.00" }
    USD: { 30: "0.50",  60: "0.75",  90: "1.00",  180: "1.25",  365: "1.50" }
  minimum-amount: { ARS: "1000.00", USD: "100.00" }
```
- Maximum amount: `1000000.00` (CONVENTIONS), for every currency. The **payout** (capital + interest) must also be
  ≤ `1000000.00`, because accounts-service treats a command above it as an invalid message (D-003-02) — see D-010-08.
- Startup fails if a currency (`ARS`, `USD`) lacks a rate for an offered term or a minimum, or if a rate is negative,
  over `100.00` or has more than 2 decimals. Rates and minimums are strings (never floating point).
- A change to the table affects only deposits created afterwards (the rate is frozen on the deposit).

### `AccountReplica`
`accountNumber, ownerId, currency`, filled from `AccountOpened.v1` on `accounts.events` (idempotent upsert), as in
transfers-service. Other messages on that topic are ignored. Used only for the synchronous validation of the POST; the
real ownership, currency and funds check happens in accounts-service (`requestedBy`).

## REST endpoints (protected, owner from `X-User-Id`; missing header → 401)
### `GET /api/fixed-deposits/rates`
What the bank offers, for the form:
```json
{ "terms": [30, 60, 90, 180, 365],
  "rates": [ { "currency": "ARS", "termDays": 30, "annualRate": "29.00" }, … ],
  "limits": [ { "currency": "ARS", "minimumAmount": "1000.00", "maximumAmount": "1000000.00" }, … ] }
```
`rates` ordered by currency (`ARS`, `USD`) then term; `annualRate` always 2 decimals.

### `GET /api/fixed-deposits/quote?currency=ARS&amount=100000.00&termDays=30`
A simulation; stores nothing (the frontend never does arithmetic on amounts):
```json
{ "currency": "ARS", "amount": "100000.00", "termDays": 30, "annualRate": "29.00",
  "interest": "2383.56", "payoutAmount": "102383.56", "estimatedMaturesAt": "2027-01-12T14:03:22Z" }
```
`estimatedMaturesAt = now + termDays × day-length` (the real one is fixed when the debit is confirmed).
Errors: missing/invalid param or amount format (D-003-07 rules) → 400 `VALIDATION_ERROR`; term not offered → 422
`TERM_NOT_OFFERED`; amount under the currency's minimum → 422 `AMOUNT_BELOW_MINIMUM`; payout over `1000000.00` → 422
`PAYOUT_ABOVE_MAXIMUM`.

### `POST /api/fixed-deposits`
`{ "accountNumber": "0000000001", "amount": "100000.00", "termDays": 30 }`
Validation order:
1. Body (amount as in D-003-07: string, ≤ 2 decimals, > 0, ≤ `1000000.00`; `termDays` an integer) → 400 `VALIDATION_ERROR`
2. Account in the replica and owned by the caller → else 404 `ACCOUNT_NOT_FOUND` (identical for missing and not owned)
3. `termDays` offered → else 422 `TERM_NOT_OFFERED`
4. Amount ≥ minimum for the account's currency → else 422 `AMOUNT_BELOW_MINIMUM`
5. Payout (amount + interest) ≤ `1000000.00` → else 422 `PAYOUT_ABOVE_MAXIMUM`
(Funds are not checked here: accounts-service decides.)

On success, in one transaction: `FixedDeposit` in `PENDING` (rate frozen, interest computed) + outbox `DebitAccount.v1`
(`requestedBy` = caller, `entryType` `FIXED_DEPOSIT_DEBIT`, `replyTo` `fixed-deposits.replies`, key = accountNumber,
`description` null).
Response: **202** + `Location: /api/fixed-deposits/{id}` + `{ "id", "status": "PENDING" }`.

### `GET /api/fixed-deposits/{id}`
200 if the caller is the owner; otherwise 404 `FIXED_DEPOSIT_NOT_FOUND`. Body:
`{ id, accountNumber, currency, amount, termDays, annualRate, interest, payoutAmount, status, failureReason, createdAt,
constitutedAt, maturesAt, paidAt, updatedAt }` (`amount` = principal; nulls where not reached yet).

### `GET /api/fixed-deposits?page=0&size=20`
The caller's deposits, newest first by `createdAt` (deterministic tiebreak), page shape of CONVENTIONS (D-004-06),
`size` capped at 100. Same item shape as the detail.

## Sagas (consumer of `fixed-deposits.replies`)
Same rules as the transfer saga (EVENTS.md, SPEC-004 decisions, SPEC-008):
- operationIds are deterministic: `UUID.nameUUIDFromBytes(id + ":debit")` and `UUID.nameUUIDFromBytes(id + ":payout")`.
  The step a reply belongs to is identified by its `operationId` (D-004-04).
- Each transition and the command it triggers are saved in the same transaction (state + outbox), under a pessimistic
  write lock on the deposit.
- Duplicate or late replies are ignored and logged at INFO; a reply for an unknown sagaId → `fixed-deposits.replies-dlt`
  (non-retryable); a reply for a deposit that gave up by timeout changes nothing and is logged at ERROR (D-008-02).
- `AccountDebited` → `ACTIVE`, `constitutedAt = now`, `maturesAt = now + termDays × day-length`.
- Payout command: `CreditAccount.v1` to the same account, `amount` = `payoutAmount`, `entryType` `FIXED_DEPOSIT_PAYOUT`,
  `replyTo` `fixed-deposits.replies`, key = accountNumber, `description` null (D-010-05: one credit).
- `FAILED` with `INSUFFICIENT_FUNDS` is a normal outcome, not an error.
- No event is published by this service (D-010-06): no `fixed-deposits.events` topic. The statement shows the deposit
  through the two ledger entries.

## Scheduled jobs (adapter, injected `Clock`)
### Maturity job
Every `fixed-deposits.maturity.scan-interval` (default `5s`): deposits in `ACTIVE` with `maturesAt ≤ now`, ordered by
`maturesAt`, at most `fixed-deposits.maturity.batch-size` (default `100`) per run, via an index on `(status, matures_at)`.
**Each deposit in its own transaction**: lock, re-check under the lock, `ACTIVE → MATURING`, `stepAttempts = 1`,
`nextTimeoutAt = now + timeout(1)`, payout command in the outbox. A failure on one deposit is logged and doesn't stop the
others. Deposits that matured while the service was paused (not restarted) are paid on the next run (catch-up).
The command's `correlationId` is the one of the POST that created the deposit (stored on the deposit); `causationId` is
the deposit id.

### Timeout job (exactly the SPEC-008 rules, steps `PENDING` and `MATURING`)
Config `fixed-deposits.saga.timeout.first` (`30s`), `.multiplier` (`2`), `.max` (`5m`), `.scan-interval` (`5s`),
`.batch-size` (`100`), `fixed-deposits.saga.max-attempts` (`4`); `timeout(n) = min(first × multiplier^(n−1), max)`,
evaluated with the attempt count after the increment. A timeout **re-sends the same command** (same `operationId` and
payload, new `messageId`, same `correlationId`) and never decides an outcome; after the last attempt →
`REQUIRES_ATTENTION` with `DEBIT_TIMEOUT` / `PAYOUT_TIMEOUT`. The timeouts don't depend on `day-length`.

## Changes in other modules (part of this spec)
### `libs/contracts`
Javadoc of `LedgerEntryRecorded` (and anything else that lists entry types) gets the two new values. No record changes.

### accounts-service
- `EntryType`: `FIXED_DEPOSIT_DEBIT` (debit) and `FIXED_DEPOSIT_PAYOUT` (credit).
- D-003-06 extended: `DebitAccount` accepts `TRANSFER_OUT` and `FIXED_DEPOSIT_DEBIT`; `CreditAccount` accepts
  `TRANSFER_IN`, `TRANSFER_REVERSAL` and `FIXED_DEPOSIT_PAYOUT`. Any other value → DLT as today.
- D-003-04 extended: the `replyTo` allowlist is `transfers.replies` and `fixed-deposits.replies`.
- The ledger and the account endpoints show the new entries like any other (`reference` = deposit id).
- Every existing accounts test keeps passing unchanged.

### movements-service
- `EntryType`: `FIXED_DEPOSIT_DEBIT` → `DEBIT`, `FIXED_DEPOSIT_PAYOUT` → `CREDIT`; accepted by the `entryType` filter.
- Movement DTO: new nullable field `fixedDepositId` (= `reference` for `FIXED_DEPOSIT_*` entries, `null` otherwise);
  `transfer` stays `null` for them. As in D-006-05, a `FIXED_DEPOSIT_*` entry whose `reference` is null or not a UUID is
  an invalid message (→ `accounts.events-dlt`).
- Every existing movements test keeps passing unchanged.

### transfers-service
No change. Its `accounts.events` consumer must keep ignoring `LedgerEntryRecorded` with the new entry types (add a
test if none covers an unknown `entryType` being ignored).

### gateway
New route `fixed-deposits-service`: `Path=/api/fixed-deposits/**` → `${FIXED_DEPOSITS_URL:http://localhost:8085}`,
protected like the others. Gateway test for the route.

## Module setup
- `services/fixed-deposits-service` in the parent `pom.xml`; same dependencies as transfers-service (no new libraries).
- Hexagonal layout and ArchUnit rules of SPEC-000 unchanged. Rate table, interest and transitions are domain code; the
  configuration is read in `config/` and passed to the domain as plain values.
- `services/fixed-deposits-service/CLAUDE.md` with the rules of this service.
- `application.yml`: port 8085, `group-id: ${spring.application.name}`, consumer of `accounts.events` (replica) and
  `fixed-deposits.replies`, the `dev` profile of D-010-04. Tests use small values in `application-test.yml`.
- Known limitation (H2 in memory, as every service): restarting fixed-deposits-service loses its deposits, including
  `ACTIVE` ones whose money was already debited. Documented in the service `CLAUDE.md`; fixed when PostgreSQL arrives.

## Docs to update in this spec's PR (by the coordinator, after the human approves this spec)
- `docs/EVENTS.md`: topic `fixed-deposits.replies` (producer accounts, consumer fixed-deposits, key sagaId);
  fixed-deposits as producer of `accounts.commands` and consumer of `accounts.events`; the two new `entryType` values;
  a "Fixed deposit sagas" section with the diagram above.
- `docs/ARCHITECTURE.md`: diagram and services table (fixed-deposits-service, port 8085).
- `docs/ROADMAP.md`: Stage 3 = SPEC-010/011, non-cancellable only (early cancellation later).
- `CLAUDE.md`: repository layout and "running the whole stack" (port 8085, `dev` profile).

## Acceptance criteria
- AC-010-01 Valid POST → 202, deposit `PENDING` with the frozen rate, interest and payout; exactly one `DebitAccount.v1`
  with `FIXED_DEPOSIT_DEBIT`, `requestedBy` = caller, `replyTo` `fixed-deposits.replies`, deterministic operationId,
  correlationId of the request.
- AC-010-02 Validation 1–5 return the right status/code and publish nothing (including 3 decimals, JSON number amount,
  another user's account, a term not offered, an amount 0.01 under the minimum; exactly the minimum is accepted).
- AC-010-03 `AccountDebited` → `ACTIVE`, `constitutedAt` and `maturesAt = constitutedAt + termDays × day-length`.
- AC-010-04 `AccountDebitRejected(INSUFFICIENT_FUNDS)` → `FAILED` with the reason; no payout ever sent.
- AC-010-05 Maturity: with a controllable `Clock`, nothing is sent before `maturesAt`; at `maturesAt` exactly one
  `CreditAccount.v1` of `payoutAmount` with `FIXED_DEPOSIT_PAYOUT`; `AccountCredited` → `PAID` with `paidAt`.
- AC-010-06 Interest: the two examples above exact (`2383.56`; `1.54` HALF_EVEN), every currency × term of a test rate
  table, and a case that would be wrong with `double`. Interest doesn't change if `day-length` changes.
- AC-010-07 Payout rejected → `REQUIRES_ATTENTION` (`PAYOUT_REJECTED`), ERROR log with id and correlationId.
- AC-010-08 Timeouts (SPEC-008 rules) for `PENDING` and `MATURING`: re-send with the same operationId and a new
  messageId, backoff, give up → `REQUIRES_ATTENTION` (`DEBIT_TIMEOUT` / `PAYOUT_TIMEOUT`); `ACTIVE` never times out.
- AC-010-09 Duplicate replies, late replies and the duplicate reply caused by a re-send change nothing twice and send no
  command twice; unknown sagaId → `fixed-deposits.replies-dlt`.
- AC-010-10 Race: the maturity job on the same deposit twice in parallel (or the timeout job and a reply) → one payout
  command, one consistent outcome.
- AC-010-11 Ownership: detail and list show only the caller's deposits; another user's deposit → 404 identical to a
  missing one.
- AC-010-12 `GET /rates` and `GET /quote` as specified (2-decimal strings, order, errors); quote stores nothing and
  sends nothing.
- AC-010-13 accounts-service: `DebitAccount` with `FIXED_DEPOSIT_DEBIT` and `CreditAccount` with `FIXED_DEPOSIT_PAYOUT`
  from `replyTo` `fixed-deposits.replies` apply, record the entries and reply there; wrong-direction entry types and
  unknown reply topics still go to the DLT; the ledger invariant holds.
- AC-010-14 movements-service: both new entries appear with the right direction, `fixedDepositId` and `transfer: null`;
  filter by the new types; summary nets a paid deposit to `+interest`.
- AC-010-15 `AccountOpened.v1` delivered twice → one replica row; other `accounts.events` messages are ignored.
- AC-010-16 Gateway routes `/api/fixed-deposits/**` with `X-User-Id` from the token; missing `X-User-Id` on the
  service → 401.
- AC-010-17 Startup fails with an incomplete or invalid rate table, a missing minimum or a non-positive `day-length`.
- AC-010-18 `./mvnw clean verify` passes for the whole build (all existing tests unchanged).

## End-to-end check (manual, documented in the PR)
Whole stack with fixed-deposits-service on 8085 in the `dev` profile: deposit ARS into an account, create a 30-day
deposit, see the debit in the ledger and `ACTIVE`; after 30 minutes (or with a shorter `day-length` for the check) see
`PAID`, the payout in the ledger and both movements in `GET /api/movements`. A deposit above the balance → `FAILED`.

## Out of scope
Early cancellation (pre-cancellable deposits, a later spec), automatic renewal, UVA/CER-adjusted deposits, taxes,
compound interest, business-day calendars, a `fixed-deposits.events` topic, an operator screen for
`REQUIRES_ATTENTION`, the frontend (SPEC-011).

## Decisions (approved by the human, 2026-12-13)
- D-010-01 Only non-cancellable fixed deposits; the pre-cancellable kind comes later. No renewal: at maturity the
  bank always pays capital + interest into the source account.
- D-010-02 Rates per currency **and** term (TNA, configurable table); terms 30/60/90/180/365 days; minimums ARS
  `1000.00` / USD `100.00`; maximum `1000000.00`; the rate is frozen at creation.
- D-010-03 Simple interest over a 365-day year, rounded once at the end (scale 2, HALF_EVEN).
- D-010-04 Configurable day length (`1d` by default, `1m` in the `dev` profile); scheduler and maturity use it; interest
  doesn't.
- D-010-05 One credit at maturity for capital + interest (`FIXED_DEPOSIT_PAYOUT`); the breakdown is in the deposit detail.
- D-010-06 Contract: `v1` is extended (new `entryType` values `FIXED_DEPOSIT_DEBIT` / `FIXED_DEPOSIT_PAYOUT`, new topic
  `fixed-deposits.replies`); accounts-service and movements-service are updated in the same PR. No
  `fixed-deposits.events` topic for now.
- D-010-07 Saga timeouts from the start, with the SPEC-008 rules.
- D-010-08 The payout must fit the command limit of accounts-service
  (`1000000.00`, D-003-02): a deposit whose capital + interest exceeds it is rejected with 422 `PAYOUT_ABOVE_MAXIMUM`
  (POST and quote). The limit of accounts-service doesn't change.
