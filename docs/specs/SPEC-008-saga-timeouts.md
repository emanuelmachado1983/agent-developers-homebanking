# SPEC-008 – transfers-service: saga timeouts

Depends on: SPEC-004 (transfer saga), SPEC-003 (contract only: tests simulate accounts-service with messages).
Changes only `services/transfers-service` (+ the saga section of `docs/EVENTS.md`, updated in this spec's PR).

## Problem
Today a transfer waits forever if accounts-service never answers a command (EVENTS.md: "Out of scope in stage 1: saga
timeouts"). A command or its reply can be lost in practice: accounts-service down for a long time, a reply that ended in a
DLT, a bug. The user then sees "Procesando…" forever and, if the debit was applied, the money is stuck.

## Key idea: a timeout re-sends, it never guesses
When a step gets no reply in time, transfers-service **cannot know** whether accounts-service applied the command (the
command or only the reply may have been lost). So a timeout never decides an outcome. It **re-sends the same command**,
with the same deterministic `operationId` (debit / credit / reversal). accounts-service is idempotent by `operationId`
(SPEC-003 D-003-01): if the command was applied, it re-sends the same reply without moving money again; if it never
arrived, it applies it now. Re-sending is therefore always safe, and it turns "no reply" into "a reply" in almost every case.

Only when the retries are exhausted does the saga give up: the transfer goes to `REQUIRES_ATTENTION` (manual fix), as
today when a reversal is rejected. A timeout never sends a compensation it can't justify (e.g. a reversal for a debit
that may not have happened, or after a credit that may have been applied).

## Domain
### New fields of `Transfer` (internal, not in the REST body)
| Field | Meaning |
|---|---|
| `stepAttempts` | how many times the command of the **current** step has been sent (1 when the step starts) |
| `nextTimeoutAt` | `Instant` when the current step times out; `null` in final states |
| `attentionReason` | why a transfer is in `REQUIRES_ATTENTION`: `REVERSAL_REJECTED` (existing case), `DEBIT_TIMEOUT`, `CREDIT_TIMEOUT`, `REVERSAL_TIMEOUT`; `null` otherwise |

- Every transition into a waiting state (`PENDING`, `DEBITED`, `COMPENSATING`) sets `stepAttempts = 1` and
  `nextTimeoutAt = now + timeout(1)`. Every transition into a final state sets `nextTimeoutAt = null`.
- The existing reversal-rejected case sets `attentionReason = REVERSAL_REJECTED` (behaviour otherwise unchanged).

### `Transfer.onTimeout(now, policy)` (domain method, like `onDebited` & co.)
Valid only in `PENDING`, `DEBITED`, `COMPENSATING` with `nextTimeoutAt ≤ now`; otherwise it is a no-op (returns "nothing
to do"), never an exception.
- If `stepAttempts < maxAttempts`: `stepAttempts + 1`, `nextTimeoutAt = now + timeout(stepAttempts)`, and returns the
  **same command** of the current step (same `operationId`, same payload) to send again.
- Otherwise: status `REQUIRES_ATTENTION`, `attentionReason` = `DEBIT_TIMEOUT` / `CREDIT_TIMEOUT` / `REVERSAL_TIMEOUT`
  by state, `nextTimeoutAt = null`, nothing to send, nothing published (D-004-07 still holds).
- `failureReason` and `compensated` don't change on a timeout.

### Policy (configuration, not hard-coded)
`transfers.saga.timeout.first` (default `30s`), `transfers.saga.timeout.multiplier` (default `2`),
`transfers.saga.timeout.max` (default `5m`), `transfers.saga.max-attempts` (default `4`: the first send + 3 re-sends).
`timeout(n) = min(first × multiplier^(n−1), max)` → defaults wait 30 s, 1 min, 2 min, 4 min: the saga gives up about
7.5 minutes after a step started. Tests use small values (e.g. `200ms`) through `application-test.yml`.

## Timeout job (adapter, scheduled)
- Runs every `transfers.saga.timeout.scan-interval` (default `5s`). It uses the injected `Clock` (already in the service)
  so tests can control time.
- Finds transfers with `status` in (`PENDING`, `DEBITED`, `COMPENSATING`) and `nextTimeoutAt ≤ now`, ordered by
  `nextTimeoutAt`, at most `transfers.saga.timeout.batch-size` (default `100`) per run, via an index on
  `(status, next_timeout_at)`.
- Handles **each transfer in its own transaction**: load it with the **same pessimistic write lock** the reply consumer
  uses, re-check the condition under the lock, call `onTimeout`, save the transfer and the re-sent command (outbox, key
  and headers as for the original command) in that transaction. A failure on one transfer is logged and doesn't stop
  the others.
- The re-sent command keeps the transfer's `correlationId`; its `causationId` is the transfer id; it gets a **new
  `messageId`** (it is a new message; accounts-service recognises it by `operationId`).
- Logging: a re-send at WARN (`transferId`, state, attempt, correlationId); giving up at ERROR (`transferId`, state,
  `attentionReason`, correlationId), like the reversal-rejected case.

## Interaction with replies (race conditions)
- A reply and the timeout job never change the same transfer at the same time: both take the pessimistic lock and
  re-check the state under it.
- A reply that arrives after a re-send is handled exactly as today (by `operationId`, D-004-04). The duplicate reply
  caused by the re-send is a duplicate reply: ignored and logged at INFO (D-004-05).
- A reply for a step of a transfer that already gave up (`REQUIRES_ATTENTION` by timeout) is **not** applied (the state is
  final), but it is no longer harmless information: it tells what accounts-service really did. It is logged at **ERROR**
  with `transferId`, `operationId`, the reply type and correlationId, for the manual fix (see Q-2).

## Docs (updated in this spec's PR, approved with it)
`docs/EVENTS.md`, saga section: add the timeout rules (re-send with the same operationId, give up → `REQUIRES_ATTENTION`
with no event) and remove "Out of scope in stage 1: saga timeouts". **No new topics or messages** (see Q-1).
`services/transfers-service/CLAUDE.md`: the timeout rules of this spec.

## Acceptance criteria
- AC-008-01 A transfer in `PENDING` with no reply: after `timeout(1)`, exactly one new `DebitAccount.v1` with the **same
  `operationId`** and payload, a new `messageId`, the same `correlationId`; `stepAttempts = 2`.
- AC-008-02 Same for `DEBITED` (re-sent `CreditAccount.v1` to the destination) and `COMPENSATING` (re-sent reversal
  `CreditAccount.v1` to the source).
- AC-008-03 Backoff: re-sends happen at `timeout(1)`, `timeout(2)`, … with the configured multiplier and cap; never before.
- AC-008-04 After a re-send, the normal reply (`AccountDebited`, …) continues the saga exactly as today (e.g. `DEBITED` +
  credit sent, then `COMPLETED` + `TransferCompleted.v1`).
- AC-008-05 Exhausted attempts → `REQUIRES_ATTENTION`, `attentionReason` `DEBIT_TIMEOUT` / `CREDIT_TIMEOUT` /
  `REVERSAL_TIMEOUT` by state; nothing sent, nothing published on `transfers.events`; ERROR log with transferId and
  correlationId.
- AC-008-06 A transfer that got its reply in time is never re-sent; a transfer in a final state is never touched by the job.
- AC-008-07 Race: a reply and the timeout job on the same transfer at the same moment → one consistent outcome: either the
  reply is applied and no re-send happens, or the re-send happens and the reply is then applied; never a lost transition,
  a double transition or two commands of the next step.
- AC-008-08 The duplicate reply produced by a re-send (same `operationId`, different `messageId`) is ignored: no second
  transition, no second command, no second event.
- AC-008-09 A reply arriving after the transfer gave up by timeout doesn't change it and is logged at ERROR with
  transferId and operationId.
- AC-008-10 The reversal-rejected case still ends in `REQUIRES_ATTENTION` with `attentionReason = REVERSAL_REJECTED`; all
  SPEC-004 tests still pass unchanged.
- AC-008-11 One failing transfer in a batch doesn't stop the job from handling the others.
- AC-008-12 `GET /api/transfers/{id}` and the list are unchanged: the new fields are not exposed; a transfer that gave up
  shows `REQUIRES_ATTENTION` as today.

Tests drive time with a controllable `Clock` (and small timeouts); "accounts-service doesn't answer" means the test simply
doesn't produce the reply on `transfers.replies`.

## Out of scope
A new event or REST field for `REQUIRES_ATTENTION`; an operator endpoint or screen to resolve stuck transfers; timeouts in
other services; changes to accounts-service; resuming a transfer after it gave up.

## Open questions for the human
- Q-1 **Event for `REQUIRES_ATTENTION`.** Today it publishes nothing (D-004-07), so movements-service shows those transfer
  movements as `IN_PROGRESS` forever, and with timeouts that state becomes more likely during an outage.
  Recommendation: keep it as is in this spec (no contract change); a `TransferRequiresAttention.v1` event + a movements
  status would be a later contract change. Alternative: add the event now (EVENTS.md + `libs/contracts` + movements-service
  + frontend chip), which turns this into a three-module spec.
- Q-2 **Late reply after giving up.** Recommendation: log at ERROR and change nothing (`REQUIRES_ATTENTION` stays final, a
  human fixes it). Alternative: let a late reply resume the saga (`REQUIRES_ATTENTION` would no longer be final — a bigger
  change to SPEC-004's state machine).
- Q-3 **Defaults.** Recommendation: 4 attempts (first + 3 re-sends), 30 s → 1 min → 2 min → 4 min, give up after ~7.5 min.
  Alternative: shorter for the demo (e.g. 10 s first, ~2.5 min in total), so a stuck transfer is visible quickly when
  stopping accounts-service by hand.
