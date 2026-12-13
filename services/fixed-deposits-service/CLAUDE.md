# fixed-deposits-service

Spec: `docs/specs/SPEC-010-fixed-deposits.md` + the "Fixed deposit sagas" section of `docs/EVENTS.md`. Port 8085.
**Saga orchestrator. It never touches balances**: it asks accounts-service to debit (constitution) and credit (payout)
and reacts to the replies on `fixed-deposits.replies`. Reference implementation: transfers-service (SPEC-004 + SPEC-008).

## What makes this service critical
- **The state machine lives in the domain.** `FixedDeposit` has one method per reply / trigger (`onDebited`,
  `onDebitRejected`, `onMaturity`, `onCredited`, `onCreditRejected`, `onTimeout`) that validates state and step and
  returns the command to send. Invalid transitions are `InvalidTransitionException`, not `if`s in a listener.
- **State + outgoing command in the same transaction** (outbox), under a pessimistic write lock on the deposit
  (`findByIdForUpdate`): replies, the maturity job and the timeout job never interleave on one deposit. Re-check the
  state under the lock.
- **Deterministic operationIds:** `nameUUIDFromBytes(depositId + ":debit" | ":payout")`. Never random.
- **Money never changes silently.** A rejected payout is `REQUIRES_ATTENTION` (`PAYOUT_REJECTED`) + ERROR log with
  `fixedDepositId`, state, `attentionReason`, correlationId (after commit). Same for timeouts exhausted.
- **No event is published** (D-010-06): only commands on `accounts.commands`. The statement shows a deposit through its
  two ledger entries (`FIXED_DEPOSIT_DEBIT`, `FIXED_DEPOSIT_PAYOUT`, `reference` = deposit id).
- The accounts replica is only for the synchronous validation of the POST. accounts-service decides ownership,
  currency and funds (`requestedBy` = caller).

## Interest and rates (domain: `RateTable`)
- Simple interest, 365-day year, `principal x rate / 100 x termDays / 365`, `BigDecimal` at full precision, rounded
  **once** at the end (scale 2 HALF_EVEN). Never `double`. Interest uses `termDays`, never elapsed time.
- The rate and the interest are **frozen** when the deposit is created. Changing the table affects later deposits only.
- Validation order of the POST: body (400) → account owned (404) → term offered → minimum → payout <= 1000000.00 (422).
- The table is read in `config/` (`FixedDepositsProperties`, strings only) and passed to the domain as plain values.
  An incomplete or invalid table, a missing minimum or a non-positive `day-length` fail the startup.

## Time (D-010-04)
- `fixed-deposits.day-length` (default `1d`, `1m` with the `dev` profile): `maturesAt = constitutedAt + termDays x
  day-length`. It never changes the interest. The saga timeouts (SPEC-008 rules, `fixed-deposits.saga.*`) do not depend
  on it. `ACTIVE` has no timeout.
- Jobs use the injected `Clock`: `MaturityJob` (`fixed-deposits.maturity.*`, `ACTIVE` with `maturesAt <= now`, each
  deposit in its own transaction, catch-up after a pause) and `FixedDepositTimeoutJob` (`fixed-deposits.saga.timeout.*`,
  `PENDING` and `MATURING`: re-send the same command, never decide an outcome). `*.scheduling-enabled=false` turns
  each one off; tests call `MaturityUseCase.payMaturedDeposits()` / `FixedDepositTimeoutUseCase.resendDueCommands()`.
- The commands of both jobs keep the correlationId of the POST that created the deposit (stored on the deposit);
  causationId = the deposit id.

## Replies
- A reply for a step is recognised by its `operationId`. Duplicate or late replies: ignored, INFO. Unknown sagaId:
  `InvalidMessageException` -> `fixed-deposits.replies-dlt`. A reply for a deposit that gave up by timeout changes
  nothing and is logged at ERROR (D-008-02).
- The topic name `fixed-deposits.replies` is `config/FixedDepositTopics.REPLIES` (not in `libs/contracts`: SPEC-010
  changes that library by javadoc only).

## Known limitation
H2 in memory, as every service: restarting this service loses its deposits, **including `ACTIVE` ones whose money was
already debited** (the debit stays in the ledger of accounts-service and nothing pays it back). Fixed when PostgreSQL
arrives. Do not "fix" it with ad-hoc recovery code.

## Tests that matter most here
Every transition of the diagram, interest examples and a `double` trap, rate table validation at startup, maturity with
a controllable Clock (nothing before `maturesAt`, exactly one payout command), the maturity job twice in parallel, timeouts
for `PENDING` and `MATURING` (never `ACTIVE`), duplicates, late replies, unknown sagaId, ownership. Simulate
accounts-service by producing replies on `fixed-deposits.replies` and `AccountOpened.v1` on `accounts.events`.
