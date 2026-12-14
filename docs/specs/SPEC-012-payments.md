# SPEC-012 – payments-service: bill payments

Depends on: SPEC-000, SPEC-002 (one new route), SPEC-003 (contract + small changes listed below), SPEC-006 (small
changes listed below), SPEC-008 (same timeout approach). Port **8086**. Package `com.homebanking.payments`.
DB `jdbc:h2:mem:payments`. The frontend is SPEC-013.

## Goal
A user pays a bill (electricity, water, phone, …) from one of their accounts. The bank offers a **fixed, configurable
catalog of billers** (D-012-01); the user picks a biller, types their customer reference with that biller and an amount,
and the account is debited. There are no invoices, no external biller system and no scheduled payments (D-012-02):
once the debit is confirmed the payment is `COMPLETED`.

One saga step orchestrated by payments-service, the "debit the account and then do X" pattern of Stage 3 (here X is
just recording the outcome):
**Debit:** send `DebitAccount` to accounts-service. Debited → `COMPLETED`; rejected → `FAILED`.

## Domain
### `Biller` (catalog, read from configuration)
| Field | Rules |
|---|---|
| `id` | slug, `[a-z0-9-]{3,40}`, unique; stable (stored on payments) |
| `name` | display name, 1–60 characters; a proper noun, never translated |
| `category` | `ELECTRICITY`, `WATER`, `GAS`, `PHONE`, `INTERNET`, `TAXES`, `INSURANCE` (the frontend translates it) |
| `currency` | `ARS` or `USD`; the only currency the biller accepts (D-012-03) |
| `referencePattern` | a Java regex the **whole** customer reference must match (e.g. `\d{8,12}`) |

Default catalog in `application.yml` (fictional names; D-012-01):
```yaml
payments:
  billers:
    - { id: northern-electric, name: "Northern Electric",  category: ELECTRICITY, currency: ARS, reference-pattern: "\\d{8,12}" }
    - { id: river-water,       name: "River Water Co.",    category: WATER,       currency: ARS, reference-pattern: "\\d{6,10}" }
    - { id: metro-gas,         name: "Metro Gas",          category: GAS,         currency: ARS, reference-pattern: "\\d{10}" }
    - { id: telenova,          name: "TeleNova Mobile",    category: PHONE,       currency: ARS, reference-pattern: "\\d{10}" }
    - { id: fibernet,          name: "FiberNet",           category: INTERNET,    currency: ARS, reference-pattern: "[A-Z]{2}\\d{6}" }
    - { id: city-tax-office,   name: "City Tax Office",    category: TAXES,       currency: ARS, reference-pattern: "\\d{4}-\\d{6}" }
    - { id: atlas-insurance,   name: "Atlas Insurance",    category: INSURANCE,   currency: USD, reference-pattern: "POL-\\d{7}" }
```
Startup fails if the list is empty, an `id` is repeated or malformed, a `name` is blank or too long, a `category` or
`currency` is unknown, or a `reference-pattern` doesn't compile. The catalog is read in `config/` and passed to the
domain as plain values; the domain matches with `java.util.regex` (JDK, not a framework).

### `Payment` (saga instance)
| Field | Rules |
|---|---|
| `id` | UUID = sagaId; the ledger `reference` of its entry |
| `ownerId` | caller (`X-User-Id`) |
| `accountNumber`, `currency` | source account; currency taken from the account (= the biller's) |
| `billerId`, `billerName` | the biller; the name is **copied** at creation so a later catalog change doesn't rewrite history |
| `customerReference` | as typed by the user after trimming; 1–30 characters, matches the biller's pattern |
| `amount` | `Money`, scale 2 |
| `status` | see below |
| `failureReason` | rejection reason of the debit (`INSUFFICIENT_FUNDS`, …), only in `FAILED` |
| `createdAt`, `completedAt`, `updatedAt` | `Instant`s; `completedAt` when the debit is confirmed |
| `correlationId`, `stepAttempts`, `nextTimeoutAt`, `attentionReason` | internal, as in SPEC-008 / SPEC-010; not in the REST body |

Status and transitions (any other transition is rejected by the domain):
```
POST ─► PENDING ──send DebitAccount──►
          ├─ AccountDebited ────────────────────► COMPLETED (completedAt)                 [final]
          ├─ AccountDebitRejected ──────────────► FAILED (failureReason)                  [final]
          └─ timeouts exhausted ────────────────► REQUIRES_ATTENTION (DEBIT_TIMEOUT)      [final]
```
- `REQUIRES_ATTENTION` logs at ERROR (`paymentId`, state, `attentionReason`, correlationId): manual fix.
- `FAILED` with `INSUFFICIENT_FUNDS` is a normal outcome, not an error.

### Ledger description (D-012-05)
The `DebitAccount.description` is `"<billerName> <customerReference>"` (one space), e.g. `"Northern Electric 00123456"`.
Always ≤ 91 characters, so it fits the 140 limit of accounts-service. The statement shows it as any other description.

### `AccountReplica`
`accountNumber, ownerId, currency`, filled from `AccountOpened.v1` on `accounts.events` (idempotent upsert), as in
fixed-deposits-service. Other messages on that topic are ignored. Used only for the synchronous validation of the POST;
the real ownership, currency and funds check happens in accounts-service (`requestedBy`).

## REST endpoints (protected, owner from `X-User-Id`; missing header → 401)
### `GET /api/payments/billers`
The catalog, for the form, ordered by `name`:
```json
{ "billers": [ { "id": "atlas-insurance", "name": "Atlas Insurance", "category": "INSURANCE", "currency": "USD",
                 "referencePattern": "POL-\\d{7}" }, … ] }
```
`referencePattern` lets the frontend validate before sending; the backend validates again.

### `POST /api/payments`
`{ "accountNumber": "0000000001", "billerId": "northern-electric", "customerReference": "00123456", "amount": "15000.00" }`
Validation order:
1. Body → 400 `VALIDATION_ERROR`: `accountNumber` and `billerId` non-blank strings; `customerReference` a string, 1–30
   characters after trimming; `amount` as in D-003-07 (string, ≤ 2 decimals, > 0, ≤ `1000000.00`) (D-012-04).
2. Account in the replica and owned by the caller → else 404 `ACCOUNT_NOT_FOUND` (identical for missing and not owned)
3. Biller in the catalog → else 422 `BILLER_NOT_FOUND`
4. Account currency = biller currency → else 422 `CURRENCY_MISMATCH`
5. Trimmed `customerReference` matches the biller's pattern (whole match) → else 422 `INVALID_CUSTOMER_REFERENCE`
(Funds are not checked here: accounts-service decides.)

On success, in one transaction: `Payment` in `PENDING` + outbox `DebitAccount.v1` (`requestedBy` = caller, `entryType`
`PAYMENT_DEBIT`, `replyTo` `payments.replies`, key = accountNumber, `description` as in D-012-05, operationId
`UUID.nameUUIDFromBytes(id + ":debit")`, correlationId of the request, `stepAttempts = 1`,
`nextTimeoutAt = now + timeout(1)`).
Response: **202** + `Location: /api/payments/{id}` + `{ "id", "status": "PENDING" }`.

### `GET /api/payments/{id}`
200 if the caller is the owner; otherwise 404 `PAYMENT_NOT_FOUND`. Body:
`{ id, accountNumber, currency, billerId, billerName, customerReference, amount, status, failureReason, createdAt,
completedAt, updatedAt }` (nulls where not reached yet).

### `GET /api/payments?page=0&size=20`
The caller's payments, newest first by `createdAt` (deterministic tiebreak), page shape of CONVENTIONS (D-004-06),
`size` capped at 100. Same item shape as the detail.

## Saga (consumer of `payments.replies`)
Same rules as the transfer and fixed deposit sagas (EVENTS.md, SPEC-004 decisions, SPEC-008, SPEC-010):
- The step a reply belongs to is identified by its `operationId` (D-004-04).
- Each transition is saved in one transaction under a pessimistic write lock on the payment; state re-checked under
  the lock.
- Duplicate or late replies are ignored and logged at INFO; a reply for an unknown sagaId → `payments.replies-dlt`
  (non-retryable); a reply for a payment that gave up by timeout changes nothing and is logged at ERROR (D-008-02).
- `AccountCredited` / `AccountCreditRejected` on this topic are never expected: treated as an invalid message → DLT.
- No event is published by this service (D-012-06): no `payments.events` topic. The statement shows the payment
  through its ledger entry.

## Timeout job (adapter, injected `Clock`; exactly the SPEC-008 rules, step `PENDING`)
Config `payments.saga.timeout.first` (`30s`), `.multiplier` (`2`), `.max` (`5m`), `.scan-interval` (`5s`),
`.batch-size` (`100`), `payments.saga.max-attempts` (`4`); `timeout(n) = min(first × multiplier^(n−1), max)`, evaluated
with the attempt count after the increment. Each payment in its own transaction (lock, re-check). A timeout **re-sends
the same command** (same `operationId` and payload, new `messageId`, same `correlationId`) and never decides an outcome;
after the last attempt → `REQUIRES_ATTENTION` with `DEBIT_TIMEOUT` (D-012-07).

## Changes in other modules (part of this spec)
### `libs/contracts`
Javadoc of `LedgerEntryRecorded` (and anything else that lists entry types) gets `PAYMENT_DEBIT`. No record changes.

### accounts-service
- `EntryType`: `PAYMENT_DEBIT` (debit).
- D-003-06 extended: `DebitAccount` accepts `TRANSFER_OUT`, `FIXED_DEPOSIT_DEBIT` and `PAYMENT_DEBIT`. `CreditAccount`
  unchanged. Any other value → DLT as today (a `CreditAccount` with `PAYMENT_DEBIT` too).
- D-003-04 extended: the `replyTo` allowlist is `transfers.replies`, `fixed-deposits.replies` and `payments.replies`.
- The ledger and the account endpoints show the new entries like any other (`reference` = payment id).
- Every existing accounts test keeps passing unchanged.

### movements-service
- `EntryType`: `PAYMENT_DEBIT` → `DEBIT`; accepted by the `entryType` filter.
- Movement DTO: new nullable field `paymentId` (= `reference` for `PAYMENT_DEBIT` entries, `null` otherwise);
  `transfer` and `fixedDepositId` stay `null` for them. As in D-006-05, a `PAYMENT_DEBIT` entry whose `reference` is
  null or not a UUID is an invalid message (→ `accounts.events-dlt`).
- Every existing movements test keeps passing unchanged.

### transfers-service, fixed-deposits-service
No change. Their `accounts.events` consumers must keep ignoring `LedgerEntryRecorded` with the new entry type (a test
for each, if none already covers an unknown `entryType` being ignored).

### gateway
New route `payments-service`: `Path=/api/payments/**` → `${PAYMENTS_URL:http://localhost:8086}`, protected like the
others. Gateway test for the route.

## Module setup
- `services/payments-service` in the parent `pom.xml`; same dependencies as fixed-deposits-service (no new libraries).
- Hexagonal layout and ArchUnit rules of SPEC-000 unchanged. Catalog validation of a payment and the transitions are
  domain code.
- `services/payments-service/CLAUDE.md` with the rules of this service.
- `application.yml`: port 8086, `group-id: ${spring.application.name}`, consumer of `accounts.events` (replica) and
  `payments.replies`. Tests use small timeout values and their own small catalog in `application-test.yml`.
- Known limitation (H2 in memory): restarting payments-service loses its payments, including `PENDING` ones. Documented
  in the service `CLAUDE.md`; fixed when PostgreSQL arrives.

## Docs to update in this spec's PR (by the coordinator, after the human approves this spec)
- `docs/EVENTS.md`: topic `payments.replies` (producer accounts, consumer payments, key sagaId); payments as producer of
  `accounts.commands` and consumer of `accounts.events`; the new `entryType`; the `replyTo` allowlist; a "Payment saga"
  section with the diagram above.
- `docs/ARCHITECTURE.md`: diagram and services table (payments-service, port 8086).
- `docs/ROADMAP.md`: Stage 4 = payments (SPEC-012/013), then loans, then cards.
- `CLAUDE.md`: repository layout and "running the whole stack" (port 8086).

## Acceptance criteria
- AC-012-01 Valid POST → 202, payment `PENDING` with the biller name copied; exactly one `DebitAccount.v1` with
  `PAYMENT_DEBIT`, `requestedBy` = caller, `replyTo` `payments.replies`, deterministic operationId, the description of
  D-012-05 and the correlationId of the request.
- AC-012-02 Validation 1–5 return the right status/code and publish nothing (including 3 decimals, a JSON number
  amount, `0.00`, `1000000.01`, a blank or 31-character reference, another user's account, an unknown biller, a USD
  account paying an ARS biller, a reference that matches only partly). A reference with surrounding spaces that
  matches after trimming is accepted and stored trimmed.
- AC-012-03 `AccountDebited` → `COMPLETED` with `completedAt`.
- AC-012-04 `AccountDebitRejected(INSUFFICIENT_FUNDS)` → `FAILED` with the reason.
- AC-012-05 Timeouts (SPEC-008 rules): re-send with the same operationId and payload and a new messageId, backoff,
  give up → `REQUIRES_ATTENTION` (`DEBIT_TIMEOUT`) with an ERROR log; a reply after that changes nothing (ERROR log).
- AC-012-06 Duplicate replies, late replies and the duplicate reply caused by a re-send change nothing twice;
  unknown sagaId → `payments.replies-dlt`; a credit reply on `payments.replies` → DLT.
- AC-012-07 Race: the timeout job and a reply on the same payment in parallel → one consistent outcome, no extra command.
- AC-012-08 Ownership: detail and list show only the caller's payments; another user's payment → 404 identical to a
  missing one. List order and paging as specified.
- AC-012-09 `GET /billers` returns the configured catalog ordered by name with every field.
- AC-012-10 Startup fails with an empty catalog, a repeated or malformed id, an unknown category or currency, a blank
  or too long name, or a pattern that doesn't compile.
- AC-012-11 accounts-service: `DebitAccount` with `PAYMENT_DEBIT` from `replyTo` `payments.replies` applies, records the
  entry with the description and reference, and replies there; `CreditAccount` with `PAYMENT_DEBIT` and unknown reply
  topics still go to the DLT; the ledger invariant holds.
- AC-012-12 movements-service: the new entry appears as `DEBIT` with `paymentId`, `transfer: null` and
  `fixedDepositId: null`; filter by `PAYMENT_DEBIT`; a `PAYMENT_DEBIT` entry without a UUID reference → DLT.
- AC-012-13 `AccountOpened.v1` delivered twice → one replica row; other `accounts.events` messages are ignored.
  transfers-service and fixed-deposits-service ignore `PAYMENT_DEBIT` ledger entries.
- AC-012-14 Gateway routes `/api/payments/**` with `X-User-Id` from the token; missing `X-User-Id` on the service → 401.
- AC-012-15 `./mvnw clean verify` passes for the whole build (all existing tests unchanged).

## End-to-end check (manual, documented in the PR)
Whole stack with payments-service on 8086: deposit ARS into an account, pay Northern Electric, see `COMPLETED`, the
debit with its description in the ledger and in `GET /api/movements` with `paymentId`. A payment above the balance →
`FAILED` (`INSUFFICIENT_FUNDS`); an ARS account paying Atlas Insurance → 422 `CURRENCY_MISMATCH`.

## Out of scope
Scheduled or recurring payments, invoices / amounts owed per biller, saved billers ("favourites"), per-biller amount
limits, fees, receipts as PDF, a `payments.events` topic, an operator screen for `REQUIRES_ATTENTION`, the frontend
(SPEC-013).

## Decisions (approved by the human, 2026-12-13)
- D-012-01 A payment is a bill payment against a fixed catalog of billers read from configuration (fictional names).
  No invoices and no external system.
- D-012-02 Immediate payments only; scheduled payments may come later.
- D-012-03 Each biller accepts one currency and has a customer reference pattern; the account's currency must match
  (422 `CURRENCY_MISMATCH`) and the reference must match the pattern (422 `INVALID_CUSTOMER_REFERENCE`).
- D-012-04 Amount limits are the global ones (> 0, ≤ `1000000.00`); no per-biller limits.
- D-012-05 The ledger description is `"<billerName> <customerReference>"`.
- D-012-06 Contract: `v1` is extended (new `entryType` `PAYMENT_DEBIT`, new topic `payments.replies`, `replyTo`
  allowlist); accounts-service and movements-service are updated in the same PR. No `payments.events` topic.
- D-012-07 Saga timeouts from the start, with the SPEC-008 rules.
