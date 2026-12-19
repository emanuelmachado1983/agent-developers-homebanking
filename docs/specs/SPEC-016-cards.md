# SPEC-016 – cards-service: credit card (purchases, statements, payment)

Depends on: SPEC-000, SPEC-002 (one new route), SPEC-003 (contract + small changes listed below), SPEC-006 (small
changes listed below), SPEC-008 (same timeout approach), SPEC-010/014 (same day-length approach). Port **8089**.
Package `com.homebanking.cards`. DB `jdbc:h2:mem:cards`. The frontend is SPEC-017.

## Goal
A user gets **one ARS credit card** with a fixed credit limit, approved automatically (D-016-01). There are no real
merchants: the user makes **simulated purchases** from the app, against a fictional, configurable merchant catalog,
in one payment or in 3/6/12 interest-free installments (D-016-02). Every 30 days the card **closes a statement**
(installments billed in the period, interest, payments); the statement is due 10 days later (D-016-03). The user
**pays** the statement manually from one of their ARS accounts: the full balance, the minimum or another amount. Any
balance left unpaid at the due date is carried to the next statement **with financing interest**; if not even the
minimum was paid, the card **rejects new purchases** until the overdue minimum is covered (D-016-04, D-016-05).

Only the payment touches accounts-service. One saga step orchestrated by cards-service, like payments-service:
**Debit:** `DebitAccount` (entryType `CARD_PAYMENT`). Debited → payment `COMPLETED` and the card debt goes down;
rejected → `FAILED`. Purchases, statements and interest are local to cards-service (no ledger entry, no message).

## Domain
### Configuration (read in `config/`, passed to the domain as plain values; strings, never floating point)
```yaml
cards:
  credit-limit: "500000.00"            # ARS; > 0 and ≤ 1000000.00 (the accounts-service command limit, D-003-02)
  installment-options: [1, 3, 6, 12]   # must contain 1; each 1..24; no repeats
  financing-rate: "80.00"              # TNA in percent; > 0 and ≤ 200.00; ≤ 2 decimals
  minimum-payment-percent: "10.00"     # > 0 and ≤ 100.00
  minimum-payment-floor: "1000.00"     # ≥ 0
  cycle-days: 30                       # > 0
  due-days: 10                         # > 0 and < cycle-days
  day-length: 1d                       # Duration > 0; `dev` profile: 1m
  merchants:
    - { id: urban-market,    name: "Urban Market",      category: SUPERMARKET }
    - { id: pixel-store,     name: "Pixel Store",       category: ELECTRONICS }
    - { id: north-fuel,      name: "North Fuel",        category: FUEL }
    - { id: casa-bistro,     name: "Casa Bistro",       category: RESTAURANT }
    - { id: thread-and-co,   name: "Thread & Co.",      category: CLOTHING }
    - { id: skyway-travel,   name: "Skyway Travel",     category: TRAVEL }
    - { id: streamly,        name: "Streamly",          category: ENTERTAINMENT }
    - { id: green-pharmacy,  name: "Green Pharmacy",    category: HEALTH }
```
Merchant `id` `[a-z0-9-]{3,40}` unique; `name` 1–60 characters, a proper noun, never translated; `category` one of
`SUPERMARKET`, `ELECTRONICS`, `FUEL`, `RESTAURANT`, `CLOTHING`, `TRAVEL`, `ENTERTAINMENT`, `HEALTH` (the frontend
translates it). Startup fails on any invalid value above or an empty merchant list. A change affects only what happens
afterwards (purchases copy the merchant name; statements are frozen).

### `Card`
| Field | Rules |
|---|---|
| `id` | UUID |
| `ownerId` | caller (`X-User-Id`); **at most one card per owner**, enforced in the DB (unique constraint) |
| `last4` | 4 random digits, display only (`•••• 1234`); no full card number, CVV or expiry is stored or generated |
| `currency` | always `ARS` |
| `creditLimit` | `Money`, copied from configuration at issuance |
| `debt` | `Money` ≥ 0: everything the user owes, billed or not (see "Debt and available credit") |
| `issuedAt` | `Instant` |
| `nextClosingAt` | `issuedAt + k × cycle-days × day-length` for the next statement number `k` |
| `version`/lock | pessimistic write lock for every change (purchase, closing, payment outcome) |

### Debt and available credit
- A **purchase** adds its full amount to `debt` (all its installments, billed or not).
- **Interest** charged at a closing adds to `debt`.
- A **COMPLETED payment** subtracts its amount from `debt`. PENDING / FAILED / REQUIRES_ATTENTION payments change nothing.
- `availableCredit = max(0, creditLimit − debt)`.
- Invariant (tested): `debt = Σ unbilled installments + outstanding of the last statement` (`0` + unbilled before the
  first closing).

### `Purchase`
| Field | Rules |
|---|---|
| `id` | UUID |
| `cardId` | |
| `merchantId`, `merchantName`, `merchantCategory` | copied from the catalog at creation |
| `amount` | `Money`, > 0, ≤ 2 decimals |
| `installments` | one of `installment-options` |
| `createdAt` | `Instant` |
| installment rows | `number`, `amount`, `statementNumber` (null until billed) |

**Installment split (D-016-02):** `share = round(amount / n)` (scale 2, HALF_EVEN, `BigDecimal`); installments 1..n−1
are `share`; installment `n` is `amount − (n−1) × share` (absorbs the rounding). No interest.
Examples (exact, part of the tests): `1000.00` in 3 → `333.33`, `333.33`, `333.34`; `100.00` in 6 → `16.67` ×5 and
`16.65`; `500.00` in 12 → `41.67` ×11 and `41.63`; `250.00` in 1 → `250.00`.
**Billing:** installment 1 is billed in the statement that closes next after the purchase; installment `k` in the
`(k−1)`-th statement after that one. A purchase is never billed twice.

**Purchases are synchronous** (no saga): validated and stored in one transaction under the card lock, so the available
credit holds under concurrency (two parallel purchases that together exceed the available credit → exactly one 201).

### `Statement` (frozen when closed)
| Field | Rules |
|---|---|
| `cardId`, `number` | 1, 2, 3, … per card (unique together) |
| `periodStart`, `closingAt` | `periodStart` = previous `closingAt` (or `issuedAt`); `closingAt = issuedAt + number × cycle-days × day-length` |
| `dueAt` | `closingAt + due-days × day-length` |
| `previousBalance` | `totalBalance` of the previous statement (`0.00` for the first) |
| `payments` | Σ COMPLETED payments with `createdAt` in `(periodStart, closingAt]` |
| `interest` | financing interest on the previous statement's balance unpaid at its due date (below) |
| `charges` | Σ installments billed in this statement |
| `totalBalance` | `previousBalance − payments + interest + charges` (never negative, see payments) |
| `minimumPayment` | see below |
| `lines` | frozen detail: one line per billed installment (`purchaseId`, `purchaseDate`, merchant name and category, `installmentNumber`/`installments`, `amount`), one per payment in the period (`paymentId`, date, amount), one interest line if `interest > 0` |

**Interest (D-016-04):** for statement `S+1`, `unpaidAtDue(S) = max(0, S.totalBalance − Σ COMPLETED payments with
createdAt in (S.closingAt, S.dueAt])`; `interest = round(unpaidAtDue × financing-rate / 1200)` (scale 2 HALF_EVEN,
`MathContext.DECIMAL128`; one month of interest, whatever the day length). No punitive interest, no fees, no taxes.
**Minimum payment:** `0.00` if `totalBalance = 0`; otherwise
`min(totalBalance, max(round(totalBalance × minimum-payment-percent / 100), minimum-payment-floor))` (HALF_EVEN).
Examples: `50000.00` → `5000.00`; `8000.00` → `1000.00`; `600.00` → `600.00`; `12345.65` → `1234.56` (HALF_EVEN);
interest on `10000.00` unpaid at `80.00` → `666.67`.

**Statement outstanding** (what can still be paid of the last closed statement):
`outstanding = last.totalBalance − Σ COMPLETED payments with createdAt > last.closingAt`.

### Card status (derived, never stored)
`BLOCKED` when the most recent statement with `dueAt ≤ now` has `minimumPayment >` Σ COMPLETED payments with
`createdAt > its closingAt`; otherwise `ACTIVE` (D-016-05). Once a newer statement falls due, that one decides.
`BLOCKED` rejects purchases only; payments are always allowed.

### Worked example (part of the tests; day length irrelevant)
Limit `500000.00`. Purchase A `30000.00` in 3 and purchase B `1500.00` in 1 during period 1.
- Statement 1: previous `0.00`, payments `0.00`, interest `0.00`, charges `11500.00` (A 1/3 `10000.00` + B `1500.00`),
  total `11500.00`, minimum `1150.00`. Debt `31500.00`, available `468500.00`.
- A payment of `5000.00` before the due date → outstanding `6500.00`, debt `26500.00`; `unpaidAtDue = 6500.00`.
- Statement 2: previous `11500.00`, payments `5000.00`, interest `433.33`, charges `10000.00` (A 2/3), total
  `16933.33`, minimum `1693.33`. Debt `26933.33` (= unbilled `10000.00` + `16933.33`).
- Nothing paid by the due date of statement 2 → card `BLOCKED`, a purchase → 422 `CARD_BLOCKED`; a payment of
  `1693.33` → `ACTIVE` again.

### `CardPayment` (saga instance)
| Field | Rules |
|---|---|
| `id` | UUID = sagaId; the ledger `reference` of its entry |
| `cardId`, `ownerId` | |
| `accountNumber` | an ARS account of the caller |
| `amount` | `Money`, > 0, ≤ 2 decimals |
| `status` | `PENDING`, `COMPLETED`, `FAILED`, `REQUIRES_ATTENTION` (same diagram and rules as SPEC-012 payments) |
| `failureReason` | only in `FAILED` |
| `createdAt`, `completedAt`, `updatedAt` | `Instant`s |
| `correlationId`, `stepAttempts`, `nextTimeoutAt`, `attentionReason` | internal, as in SPEC-008; not in the REST body |

```
POST ─► PENDING ──send DebitAccount(CARD_PAYMENT)──►
          ├─ AccountDebited ────────► COMPLETED (completedAt; card debt −= amount, under the card lock)   [final]
          ├─ AccountDebitRejected ──► FAILED (failureReason)                                              [final]
          └─ timeouts exhausted ────► REQUIRES_ATTENTION (DEBIT_TIMEOUT), ERROR log                        [final]
```
- **One payment in flight per card (D-016-06):** a new payment while another is `PENDING` → 409
  `PAYMENT_IN_PROGRESS`, enforced under the card lock. A payment in `REQUIRES_ATTENTION` does not block new ones.
- A payment's `createdAt` decides which statement / due date it counts for; only `COMPLETED` payments count.
- Debit command: `DebitAccount.v1`, `requestedBy` = owner, `entryType` `CARD_PAYMENT`, `description`
  `"Card payment •••• <last4>"`, `replyTo` `cards.replies`, key = accountNumber, operationId
  `nameUUIDFromBytes(paymentId + ":debit")`, correlationId of the request, `causationId` = payment id.

## Scheduled jobs (adapter, injected `Clock`)
### Closing job
Every `cards.closing.scan-interval` (default `5s`): cards with `nextClosingAt ≤ now`, at most `batch-size` (`100`) per
run, via an index. **Each card in its own transaction**: lock, re-check, close exactly one statement (bill the due
installments, compute interest and minimum, freeze the lines), advance `nextClosingAt`. A card with a `PENDING`
payment is skipped this run (closed on a later run, with the closing date it should have had). Cards behind by several
cycles catch up one statement per run. A failure on one card is logged and doesn't stop the others. Statements are
created even when there was no activity (all zeros).

### Timeout job
Exactly the SPEC-008 rules for a `PENDING` payment (`cards.saga.timeout.*`, `cards.saga.max-attempts`, same defaults as
payments-service): re-send the same command with a new `messageId`; after the last attempt → `REQUIRES_ATTENTION`.

## REST endpoints (protected, owner from `X-User-Id`; missing header → 401; another user's card, purchase, statement or payment → 404 identical to a missing one)
### `GET /api/cards/merchants`
`{ "merchants": [ { "id", "name", "category" } ] }`, ordered by `name`.

### `POST /api/cards` (request the card; empty body)
1. The caller owns at least one ARS account in the replica → else 422 `ARS_ACCOUNT_REQUIRED`
2. The caller has no card → else 409 `CARD_ALREADY_EXISTS` (DB-enforced; two parallel POSTs → one 201, one 409)
Response **201** + `Location` + the card body below.

### `GET /api/cards`
`{ "items": [ <card> ] }`: the caller's card, or an empty list.

### `GET /api/cards/{cardId}`
```json
{ "id", "last4", "currency": "ARS", "status": "ACTIVE", "creditLimit": "500000.00", "debt": "31500.00",
  "availableCredit": "468500.00", "unbilledAmount": "20000.00", "issuedAt", "currentPeriodStart", "nextClosingAt",
  "lastStatement": { "number", "closingAt", "dueAt", "totalBalance", "minimumPayment", "paidSinceClosing",
                     "outstanding", "minimumCovered": true } }
```
`lastStatement` is `null` before the first closing. `unbilledAmount` = Σ installments not yet billed.

### `POST /api/cards/{cardId}/purchases`
`{ "merchantId": "urban-market", "amount": "1500.00", "installments": 3 }`
Validation order: 1. body (amount as D-003-07; `installments` an integer) → 400 `VALIDATION_ERROR`; 2. card → 404
`CARD_NOT_FOUND`; 3. merchant → 422 `MERCHANT_NOT_FOUND`; 4. installments offered → 422 `INSTALLMENTS_NOT_OFFERED`;
5. `installments > 1` and `amount < installments × 1.00` → 422 `AMOUNT_TOO_LOW_FOR_INSTALLMENTS` (every installment is
at least 1.00); 6. card `BLOCKED` → 422 `CARD_BLOCKED`; 7. `amount > availableCredit` → 422 `INSUFFICIENT_CREDIT`.
Response **201** + `Location` + the purchase (`id, merchantId, merchantName, merchantCategory, amount, installments,
createdAt, installmentRows: [ { number, amount, statementNumber } ]`).

### `GET /api/cards/{cardId}/purchases?page=0&size=20`
Newest first, page shape of CONVENTIONS, `size` ≤ 100; items as above plus `billedInstallments`.

### `GET /api/cards/{cardId}/statements?page=0&size=20` and `GET /api/cards/{cardId}/statements/{number}`
List newest first (without `lines`); detail with `lines` ordered by date. Unknown number → 404 `STATEMENT_NOT_FOUND`.

### `POST /api/cards/{cardId}/payments`
`{ "accountNumber": "0000000001", "amount": "1150.00" }`
Validation order: 1. body → 400 `VALIDATION_ERROR`; 2. card → 404 `CARD_NOT_FOUND`; 3. account in the replica and
owned → 404 `ACCOUNT_NOT_FOUND`; 4. account currency ARS → 422 `CURRENCY_NOT_SUPPORTED`; 5. a `PENDING` payment exists
→ 409 `PAYMENT_IN_PROGRESS`; 6. `outstanding = 0` (or no statement yet) → 422 `NOTHING_TO_PAY`; 7. `amount >
outstanding` → 422 `PAYMENT_EXCEEDS_BALANCE`.
On success, in one transaction under the card lock: payment `PENDING` + outbox `DebitAccount.v1`.
Response **202** + `Location: /api/cards/{cardId}/payments/{id}` + `{ "id", "status": "PENDING" }`.

### `GET /api/cards/{cardId}/payments/{paymentId}` and `GET /api/cards/{cardId}/payments?page&size`
`{ id, cardId, accountNumber, amount, status, failureReason, createdAt, completedAt }`; 404 `CARD_PAYMENT_NOT_FOUND`.
List newest first, paginated.

## Sagas (consumer of `cards.replies`)
Same rules as SPEC-012: idempotent by messageId; the step is identified by the operationId; transition + debt change
saved in one transaction under the payment and card locks, state re-checked; duplicate/late replies ignored (INFO);
unknown sagaId → `cards.replies-dlt`; reply for a payment in `REQUIRES_ATTENTION` changes nothing and logs at ERROR.
No event is published by this service (D-016-07): no `cards.events` topic.

## `AccountReplica`
`accountNumber, ownerId, currency` from `AccountOpened.v1` on `accounts.events` (idempotent upsert), as in
loans-service; other messages ignored.

## Changes in other modules (part of this spec)
### `libs/contracts`
Javadoc of `LedgerEntryRecorded` (and anything else listing entry types) gets `CARD_PAYMENT`. No record changes.

### accounts-service
- `EntryType`: `CARD_PAYMENT` (debit). D-003-06 extended: `DebitAccount` also accepts `CARD_PAYMENT`; using it in
  `CreditAccount` → DLT as today.
- D-003-04 extended: the `replyTo` allowlist adds `cards.replies` (and the `NewTopic` beans for `cards.replies` and its
  retry/DLT topics, like the others).
- Every existing accounts test keeps passing unchanged.

### movements-service
- `EntryType`: `CARD_PAYMENT` → `DEBIT`; accepted by the `entryType` filter.
- Movement DTO: new nullable field `cardPaymentId` (= `reference` for `CARD_PAYMENT`, `null` otherwise); the other
  link fields stay `null` for it. A `CARD_PAYMENT` entry whose `reference` is null or not a UUID → `accounts.events-dlt`
  (as D-006-05).

### transfers-service, fixed-deposits-service, payments-service, loans-service
No change. Their `accounts.events` consumers keep ignoring `LedgerEntryRecorded` with `CARD_PAYMENT` (a test each).

### gateway
Route `cards-service`: `Path=/api/cards/**` → `${CARDS_URL:http://localhost:8089}`, protected. Gateway test.

## Module setup
- `services/cards-service` in the parent `pom.xml`; same dependencies as loans-service (no new libraries).
- Hexagonal layout and ArchUnit rules unchanged. Installment split, statement closing, interest, minimum, status and
  limits are domain code.
- `services/cards-service/CLAUDE.md` with the rules of this service.
- `application.yml`: port 8089, `group-id: ${spring.application.name}`, consumers of `accounts.events` and
  `cards.replies`, `NewTopic` beans for `cards.replies*`, the `dev` profile (`day-length: 1m`: a statement every
  30 minutes, due 10 minutes later). Tests use small values in `application-test.yml`.
- Known limitation (H2 in memory): restarting cards-service loses cards and statements; documented in its `CLAUDE.md`.

## Docs to update in this spec's PR (by the coordinator, after the human approves this spec)
`docs/EVENTS.md` (topic `cards.replies`, producer/consumer lists, `CARD_PAYMENT`, allowlist, "Card payment saga"),
`docs/ARCHITECTURE.md` (diagram and table, port 8089), `docs/ROADMAP.md` (cards = SPEC-016/017), `CLAUDE.md` (layout
and stack table).

## Acceptance criteria
- AC-016-01 `POST /api/cards` → 201 with limit, `last4`, debt `0.00`; without an ARS account → 422
  `ARS_ACCOUNT_REQUIRED`; a second card → 409; two parallel requests → one 201 and one 409.
- AC-016-02 Merchants endpoint as configured; startup fails with an invalid configuration (each rule).
- AC-016-03 Purchase validation 1–6 with the right status and code; exactly the available credit is accepted, one cent
  more is rejected; two parallel purchases exceeding the available credit together → exactly one 201.
- AC-016-04 Installment split: the four examples exact; `Σ installments = amount` for every option.
- AC-016-05 Closing with a controllable `Clock`: nothing before `nextClosingAt`; at it exactly one statement with the
  installments due (installment `k` in the `(k−1)`-th statement after the first), never billed twice; catch-up one per
  run; a card with a PENDING payment is skipped and closed later with the right dates.
- AC-016-06 The worked example exact (statements 1 and 2, debt, available credit, interest, minimum, BLOCKED and back to
  ACTIVE); the minimum examples exact; the debt invariant holds after every step.
- AC-016-07 Payment: valid POST → 202 and exactly one `DebitAccount.v1` with `CARD_PAYMENT`, the description,
  `replyTo` `cards.replies`, deterministic operationId; `AccountDebited` → `COMPLETED` and debt/outstanding/available
  updated; `AccountDebitRejected(INSUFFICIENT_FUNDS)` → `FAILED`, nothing changes on the card.
- AC-016-08 Payment validation 1–7 (another user's account, a USD account, a pending payment, nothing to pay, one cent
  above the outstanding, exactly the outstanding accepted).
- AC-016-09 Timeouts (SPEC-008) for a pending payment; duplicate and late replies change nothing twice; unknown sagaId →
  DLT; reply on `REQUIRES_ATTENTION` → ERROR log, no change.
- AC-016-10 Ownership: every endpoint returns 404 for another user's card / purchase / statement / payment.
- AC-016-11 accounts-service: `DebitAccount` with `CARD_PAYMENT` from `cards.replies` applies and replies there;
  `CreditAccount` with it → DLT; ledger invariant holds.
- AC-016-12 movements-service: `CARD_PAYMENT` as debit with `cardPaymentId`; filter; invalid reference → DLT. The other
  consumers ignore it.
- AC-016-13 Gateway routes `/api/cards/**` with `X-User-Id`; missing header on the service → 401.
- AC-016-14 `./mvnw clean verify` passes for the whole build (all existing tests unchanged).

## End-to-end check (manual, documented in the PR)
Whole stack with cards-service on 8089 in the `dev` profile: request the card, make a purchase in 3 installments and
one in 1, wait for the first statement (30 minutes, or a shorter `day-length` for the check), pay the minimum from an
ARS account and see the `CARD_PAYMENT` debit in the ledger and in movements; let the next statement fall due without
paying and see the card `BLOCKED` and a purchase rejected; pay and see it `ACTIVE`.

## Out of scope
Several cards or additional cards, USD balance, real card numbers/CVV/expiry, card blocking by the user, refunds or
purchase cancellation, cash advances, punitive interest, fees and taxes, automatic debit of the statement, paying
before the first closing (prepayment of unbilled amounts), changing the limit, a `cards.events` topic, the frontend
(SPEC-017).

## Decisions (approved by the human, 2026-12-16)
- D-016-01 One ARS credit card per user, requested from the app, approved automatically with a fixed configurable limit
  (default `500000.00`); requires an ARS account.
- D-016-02 Simulated purchases from the app against a fictional merchant catalog; one payment or 3/6/12
  interest-free installments (the last absorbs rounding).
- D-016-03 A statement closes every 30 days (configurable day length, `1m` in `dev`) and is due 10 days later; the user
  pays manually from an ARS account (total, minimum or another amount) through a debit saga with `CARD_PAYMENT`.
- D-016-04 The balance unpaid at the due date goes to the next statement with financing interest (TNA `80.00`, one month
  = balance × TNA / 1200); minimum payment 10% of the balance with a floor of `1000.00` (or the total if lower).
- D-016-05 If the minimum isn't covered at the due date the card rejects new purchases until it is.
- D-016-06 One payment in flight per card.
- D-016-07 Contract: `v1` is extended (`CARD_PAYMENT` debit, topic `cards.replies`, allowlist); accounts-service and
  movements-service updated in the same PR; no `cards.events` topic; saga timeouts with the SPEC-008 rules. Models as
  SPEC-012/014.
