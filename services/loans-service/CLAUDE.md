# loans-service

Spec: `docs/specs/SPEC-014-loans.md` + the "Loan sagas" section of `docs/EVENTS.md`. Port 8087.
**Saga orchestrator. It never touches balances**: it asks accounts-service to credit (disbursement) and debit
(installments) and reacts to the replies on `loans.replies`. Reference implementations: fixed-deposits-service
(SPEC-010: rate table, day length, scheduled job) and transfers-service (SPEC-004 + SPEC-008).

## What makes this service critical
- **The state machine lives in the domain.** `Loan` has one method per reply / trigger (`onCredited`, `onCreditRejected`,
  `onCollectionDue`, `onDebited`, `onDebitRejected`, `onTimeout`) that validates state and step and returns the command to
  send. Invalid transitions are `InvalidTransitionException`, not `if`s in a listener.
- **State + outgoing command in the same transaction** (outbox), under a pessimistic write lock on the loan
  (`findByIdForUpdate`): replies, the collection job and the timeout job never interleave on one loan. Re-check the
  state under the lock.
- **Deterministic operationIds:** disbursement `nameUUIDFromBytes(loanId + ":disbursement")`; installment attempt
  `nameUUIDFromBytes(loanId + ":installment:" + n + ":attempt:" + a)`. **A new attempt of an overdue installment has a new
  operationId** (accounts replays the reply of a known operationId, so reusing it would replay the rejection). A timeout
  re-send keeps the operationId of its attempt. A reply for an earlier attempt matches no `COLLECTING` installment and is
  ignored (INFO).
- **Oldest first, one at a time (D-014-06):** only the oldest unpaid installment may be `COLLECTING` / `OVERDUE`. The domain
  keeps `nextCollectionAt` (due date of that installment, or its `nextAttemptAt`; null while collecting) so the job finds
  the due loans through the index `(status, next_collection_at)`.
- **One active loan per user in the database (D-014-04):** `active_owner_id` (the owner while the loan is `PENDING`,
  `ACTIVE` or `REQUIRES_ATTENTION`, else null) has a unique constraint; the new row is flushed in `LoanPort.save`, and a
  violation is `ActiveLoanExistsException` (409). The read-then-insert check in the use case is only the fast path.
- **Money never changes silently.** Timeouts exhausted or a rejection other than funds → `REQUIRES_ATTENTION` + ERROR log
  with `loanId`, state, installment number, `attentionReason`, correlationId (after commit). Nothing else is collected for
  that loan.
- **No event is published** (D-014-08): only commands on `accounts.commands`. The statement shows a loan through its ledger
  entries (`LOAN_DISBURSEMENT`, `LOAN_INSTALLMENT`, `reference` = loan id).
- The accounts replica is only for the synchronous validation of the POST. accounts-service decides ownership, currency and
  funds (`requestedBy` = loan owner).

## French amortization (domain: `AmortizationSchedule`)
- `i = annualRate / 1200`, `installment = P x i x (1+i)^n / ((1+i)^n - 1)` with `BigDecimal` and `MathContext.DECIMAL128`,
  rounded **once** to scale 2 HALF_EVEN. Interest per row = `round(balance x i)`; the last row takes the whole balance as
  principal, so `balance_n = 0.00` and its amount may differ by cents. Never `double`.
- Rate and schedule are **frozen** when the loan is created; changing the table affects later loans only.
- Validation order of the POST: body (400) -> account owned (404) -> ARS account -> term offered -> limits (422) -> no other
  active loan (409).
- The offer is read in `config/` (`LoansProperties`, strings only) and passed to the domain (`LoanOffer`) as plain values. A
  term without rate, a rate <= 0 / > 200.00 / with more than 2 decimals, a minimum <= 0 or above the maximum, a maximum above
  `1000000.00` (accounts-service command limit) or a non-positive `day-length` fail the startup.

## Time (D-014-09)
- `loans.day-length` (default `1d`, `1m` with the `dev` profile). A month is 30 days: `dueAt_k = disbursedAt + k x 30 x
  day-length`; an overdue retry waits `1 x day-length`. It never changes amounts. Saga timeouts do not depend on it.
- Jobs use the injected `Clock`: `InstallmentCollectionJob` (`loans.collection.*`, each loan in its own transaction, catch-up
  after a pause, still one installment at a time) and `LoanTimeoutJob` (`loans.saga.timeout.*`, SPEC-008 rules for `PENDING`
  and for an installment in `COLLECTING`; an `ACTIVE` loan waiting for a due date has `nextTimeoutAt = null`).
  `*.scheduling-enabled=false` turns each one off; tests call `InstallmentCollectionUseCase.collectDueInstallments()` /
  `LoanTimeoutUseCase.resendDueCommands()`.
- The commands of both jobs keep the correlationId of the POST that created the loan (stored on the loan); causationId = the
  loan id.

## Replies
- A reply for a step is recognised by its `operationId`. Duplicate or late replies: ignored, INFO. Unknown sagaId:
  `InvalidMessageException` -> `loans.replies-dlt`. A reply for a loan that gave up by timeout changes nothing and is logged at
  ERROR (D-008-02).
- The topic name `loans.replies` is `config/LoanTopics.REPLIES` (not in `libs/contracts`: SPEC-014 changes that library by
  javadoc only).

## Known limitation
H2 in memory, as every service: restarting this service loses its loans, **including `ACTIVE` ones whose money was already
credited** (the credit stays in the ledger of accounts-service and nothing collects it back). Fixed when PostgreSQL arrives.
Do not "fix" it with ad-hoc recovery code.

## Tests that matter most here
Every transition of both diagrams, the two exact amortization examples and a `double` trap, offer validation at startup,
collection with a controllable Clock (nothing before `dueAt`, exactly one debit, new operationId per attempt), oldest first,
the collection job twice in parallel, timeouts for `PENDING` and `COLLECTING` (never `ACTIVE` waiting), duplicates, late
replies (also of an earlier attempt), unknown sagaId, ownership, two parallel POSTs of one user (one 202, one 409). Simulate
accounts-service by producing replies on `loans.replies` and `AccountOpened.v1` on `accounts.events`.
