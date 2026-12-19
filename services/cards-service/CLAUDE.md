# cards-service

Spec: `docs/specs/SPEC-016-cards.md` + the "Card payment saga" section of `docs/EVENTS.md`. Port 8089.
Credit card (one per user, ARS, fixed limit): simulated purchases, monthly statements, payment from an ARS account.
**It never touches balances.** Only the payment goes to accounts-service (`DebitAccount`, `CARD_PAYMENT`, reply on
`cards.replies`); purchases, statements and interest are local and produce no message or ledger entry. Reference
implementations: payments-service (SPEC-012, the saga) and loans-service (SPEC-014, day length and scheduled job).

## What makes this service critical
- **The card is the unit of consistency.** Every change (purchase, closing, payment outcome) happens under the
  pessimistic write lock of the card (`CardPort.findByIdForUpdate`) with the state re-checked under it. Two parallel
  purchases never exceed the available credit; the closing job and a payment outcome never interleave. Lock order when
  both are needed: payment first, card second (the reply handler); nobody takes the payment lock while holding the card.
- **One card per owner in the database** (`uk_card_owner`); the new row is flushed in `CardPort.save` and a violation is
  `CardAlreadyExistsException` (409). The read-then-insert check is only the fast path.
- **One `PENDING` payment per card** (D-016-06), checked under the card lock.
- **Debt invariant:** `debt = Σ unbilled installments + outstanding of the last statement`. Purchase: `+amount`. Closing:
  `+interest` (the charges were already in the debt). COMPLETED payment: `-amount`. `availableCredit = max(0, limit - debt)`.
- **Money is exact.** `BigDecimal`, scale 2, HALF_EVEN, DECIMAL128 for the interest and the minimum; strings in JSON.
  Installment split: `share = round(amount / n)`, the last installment absorbs the rest, so the sum is the amount.
- **The rules live in the domain:** `CardPolicy` (config as plain values, validated at startup; interest, minimum, split,
  closing/due dates), `Card`, `Purchase`, `Statement.close` (billing, interest, minimum, frozen lines) and `CardPayment`
  (state machine). The status `BLOCKED` is **derived, never stored** (`CardStateReader`): the most recent statement with
  `dueAt <= now` has a minimum above the COMPLETED payments created after its closing.

## Statements and the closing job
- `closingAt = issuedAt + number x cycle-days x day-length`; `dueAt = closingAt + due-days x day-length`. The card stores
  `nextClosingAt` (indexed) and `statementsClosed`.
- Installment 1 is billed in the next statement that closes after the purchase (`purchase.createdAt <= closingAt`),
  installment k in the (k-1)-th one after it: `Purchase.billNext` always bills the lowest unbilled one.
- A statement counts the COMPLETED payments with `createdAt` in `(periodStart, closingAt]`; the interest of statement S+1 is
  `round(unpaidAtDue(S) x rate / 1200)`, with `unpaidAtDue = max(0, S.total - COMPLETED payments in (S.closingAt, S.dueAt])`.
- `StatementClosingJob` (`cards.closing.*`, injected `Clock`, `scheduling-enabled=false` in tests; tests call
  `StatementClosingUseCase.closeDueStatements()`): **one card per transaction, one statement per run per card**; a card with
  a `PENDING` payment is skipped (closed later with the date it should have had); a failure on one card does not stop the
  others. Statements are created even with no activity.
- Statements are frozen: inserted once, never updated. Purchases copy the merchant name; a configuration change only
  affects what happens afterwards.

## Payment saga
- State machine in the domain (`CardPayment`: `onDebited`, `onDebitRejected`, `onTimeout`), same rules as payments-service.
  Deterministic operationId `nameUUIDFromBytes(paymentId + ":debit")`, ledger `reference` = payment id, description
  `"Card payment •••• <last4>"`, `replyTo` `cards.replies` (`config/CardTopics.REPLIES`).
- Replies: idempotent by messageId; duplicates and late replies ignored (INFO); unknown sagaId (and any other message type)
  -> `InvalidMessageException` -> `cards.replies-dlt`; a reply for a payment in `REQUIRES_ATTENTION` changes nothing and is
  logged at ERROR. `AccountDebited` completes the payment **and** lowers the card debt in the same transaction.
- `CardPaymentTimeoutJob` (`cards.saga.timeout.*`): SPEC-008 rules, re-sends the same command with a new messageId; after the
  last attempt `REQUIRES_ATTENTION` (`DEBIT_TIMEOUT`) + ERROR log.
- **No event is published** (D-016-07): only commands on `accounts.commands`. The statement shows a payment through its ledger
  entry (`CARD_PAYMENT`, `reference` = payment id).
- The accounts replica is only for the synchronous validation of the POSTs (an ARS account to get the card; the payment
  account owned and in ARS). accounts-service decides ownership, currency and funds (`requestedBy` = the card owner).

## Validation orders
- Purchase: body (400) -> card (404) -> merchant (422) -> installments offered (422)
  -> amount ≥ n × 1.00 when n > 1 (422 `AMOUNT_TOO_LOW_FOR_INSTALLMENTS`) -> blocked (422) -> credit (422).
- Payment: body (400) -> card (404) -> account owned (404) -> ARS (422) -> pending payment (409) -> something to pay (422)
  -> amount within the outstanding (422). Another user's card, statement or payment is a 404 identical to a missing one.

## Known limitation
H2 in memory, as every service: restarting this service loses cards, purchases, statements and payments, **including
`PENDING` payments** (the debit may already be in the ledger of accounts-service). Fixed when PostgreSQL arrives. Do not
"fix" it with ad-hoc recovery code.

## Tests that matter most here
The four split examples and `sum = amount` for every option; the worked example of the spec statement by statement (debt,
available credit, interest `433.33`, minimum, BLOCKED and back to ACTIVE) and the minimum examples; the debt invariant after
every step; the closing job with a controllable Clock (nothing before `nextClosingAt`, exactly one statement per run,
never billed twice, catch-up, skipped with a PENDING payment); two parallel purchases and two parallel POST /cards; every
transition of the saga, timeouts, duplicates, late replies, unknown sagaId; ownership of every endpoint; startup failing
with each invalid configuration value. Simulate accounts-service by producing replies on `cards.replies` and
`AccountOpened.v1` on `accounts.events`.
