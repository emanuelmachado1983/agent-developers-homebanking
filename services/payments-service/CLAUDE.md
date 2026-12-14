# payments-service

Spec: `docs/specs/SPEC-012-payments.md` + the "Payment saga" section of `docs/EVENTS.md`. Port 8086.
**Saga orchestrator. It never touches balances**: it asks accounts-service to debit the account (`PAYMENT_DEBIT`) and
reacts to the reply on `payments.replies`. Reference implementations: fixed-deposits-service (SPEC-010) and
transfers-service (SPEC-004 + SPEC-008).

## What makes this service critical
- **The state machine lives in the domain.** `Payment` has one method per reply / trigger (`onDebited`,
  `onDebitRejected`, `onTimeout`) that validates state and step and returns the command to send. Invalid transitions
  are `InvalidTransitionException`, not `if`s in a listener.
- **State + outgoing command in the same transaction** (outbox), under a pessimistic write lock on the payment
  (`findByIdForUpdate`): replies and the timeout job never interleave on one payment. Re-check the state under the lock.
- **Deterministic operationId:** `nameUUIDFromBytes(paymentId + ":debit")`. Never random.
- **Money never changes silently.** A payment whose timeouts ran out is `REQUIRES_ATTENTION` (`DEBIT_TIMEOUT`) + ERROR
  log with `paymentId`, state, `attentionReason`, correlationId (after commit). A reply that arrives after that changes
  nothing and is logged at ERROR (D-008-02).
- **No event is published** (D-012-06): only the `DebitAccount` command on `accounts.commands`. The statement shows a
  payment through its ledger entry (`PAYMENT_DEBIT`, `reference` = payment id).
- The accounts replica is only for the synchronous validation of the POST. accounts-service decides ownership,
  currency and funds (`requestedBy` = caller).

## Biller catalog (D-012-01, D-012-03)
- Read from `payments.billers` in `config/` (`PaymentsProperties`, strings only) and passed to the domain as plain
  values (`Biller`, `BillerCatalog`). Matching the customer reference uses `java.util.regex` and the **whole**
  reference must match. An empty list, a repeated or malformed id, a blank or too long name, an unknown category or
  currency or a pattern that does not compile fails the startup.
- The biller name is **copied** to the payment when it is created; a later catalog change never rewrites history.
- Validation order of the POST: body (400) -> account in the replica and owned (404, same for missing) -> biller
  (422 `BILLER_NOT_FOUND`) -> currency (422 `CURRENCY_MISMATCH`) -> trimmed reference (422
  `INVALID_CUSTOMER_REFERENCE`). Funds are not checked here.
- Ledger description: `"<billerName> <customerReference>"` (at most 91 characters).

## Replies and timeouts
- A reply for a step is recognised by its `operationId`. Duplicate or late replies: ignored, INFO. Unknown sagaId, and
  `AccountCredited` / `AccountCreditRejected` (never expected here): `InvalidMessageException` ->
  `payments.replies-dlt`. Business rejections are replies, never exceptions.
- `PaymentTimeoutJob` (`payments.saga.timeout.*`, injected `Clock`, `scheduling-enabled=false` in tests; tests call
  `PaymentTimeoutUseCase.resendDueCommands()`): re-sends the same command (same operationId and payload, new
  messageId, same correlationId) and never decides an outcome. `timeout(n) = min(first x multiplier^(n-1), max)`
  evaluated with the attempt count after the increment.
- The topic name `payments.replies` is `config/PaymentTopics.REPLIES`.

## Known limitation
H2 in memory, as every service: restarting this service loses its payments, **including `PENDING` ones** (the debit may
already be in the ledger of accounts-service). Fixed when PostgreSQL arrives. Do not "fix" it with ad-hoc recovery code.

## Tests that matter most here
Every transition of the diagram, catalog validation at startup, POST validation order, trimmed reference, timeouts
(backoff, give up, ERROR logs), duplicates, late replies, unknown sagaId, credit replies to the DLT, the race between
the timeout job and a reply, ownership. Simulate accounts-service by producing replies on `payments.replies` and
`AccountOpened.v1` on `accounts.events`.
