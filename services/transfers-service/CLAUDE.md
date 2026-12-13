# transfers-service

Spec: `docs/specs/SPEC-004-transfers.md` + the saga section of `docs/EVENTS.md`. Port 8083.
**Saga orchestrator. It never touches balances**: it asks accounts-service to debit/credit and reacts to the replies.

## What makes this service critical
- **The state machine lives in the domain.** `Transfer` has one method per reply (`onDebited`, `onDebitRejected`,
  `onCredited`, `onCreditRejected`) that validates the current state and returns the next command/event to send.
  Invalid transitions are rejected by the domain, not by `if`s in the listener.
- **State + outgoing message in the same transaction** (outbox). A state saved without its command (or the opposite) can
  leave money debited and never credited.
- **Deterministic operationIds:** `nameUUIDFromBytes(transferId + ":debit" | ":credit" | ":reversal")`. Never random:
  a retried command must be recognised by accounts-service.
- **Duplicate or late replies** are ignored (logged at INFO). **Unknown sagaId** → DLT.
- **Compensation:** credit rejected → reversal credit to the source. Reversal rejected → `REQUIRES_ATTENTION` + ERROR log.
- The accounts replica is only for fast validation and visibility. Never trust it for money decisions: accounts-service decides.
- The replica may lag behind (eventual consistency). A just-opened account might not be there yet: that's an expected 404.
- Propagate `correlationId` from the POST to every saga message; `causationId` = the reply's messageId.

## Saga timeouts (SPEC-008)
- **A timeout re-sends, it never guesses.** No reply in time: the same command again (same deterministic operationId and
  payload; new messageId, same correlationId, causationId = transfer id). accounts-service is idempotent by operationId.
- State: `stepAttempts` (1 when a step starts), `nextTimeoutAt` (null in final states), `attentionReason`
  (`REVERSAL_REJECTED`, `DEBIT_TIMEOUT`, `CREDIT_TIMEOUT`, `REVERSAL_TIMEOUT`). Internal, never in the REST body.
- `Transfer.onTimeout(now, policy)` is the domain rule: no-op outside waiting states or before `nextTimeoutAt`; attempts
  left: same command, `stepAttempts+1`, `nextTimeoutAt = now + timeout(stepAttempts)`; otherwise `REQUIRES_ATTENTION`,
  nothing sent, nothing published (D-004-07, D-008-01). `failureReason` and `compensated` don't change.
- Policy from config: `transfers.saga.timeout.first|multiplier|max|scan-interval|batch-size`, `transfers.saga.max-attempts`
  (defaults 30s, 2, 5m, 5s, 100, 4). `timeout(n) = min(first * multiplier^(n-1), max)`.
- `TransferTimeoutJob` is scheduled and uses the injected `Clock`. `transfers.saga.timeout.scheduling-enabled=false` turns
  the schedule off; `TransferTimeoutUseCase.resendDueCommands()` runs one scan. Each due transfer: own transaction, same
  pessimistic lock as the replies, re-check under the lock, save + outbox. One failing transfer doesn't stop the rest.
- A reply for a transfer that gave up by timeout changes nothing and is logged at **ERROR** (transferId, operationId,
  reply type, correlationId): it tells what accounts-service really did (D-008-02). Other late/duplicate replies: INFO.
- Logs: re-send WARN, give up ERROR (after commit).

## Tests that matter most here
Every transition of the diagram, compensation, duplicates, out-of-order replies, unknown sagaId, deterministic operationIds.
Simulate accounts-service by producing replies on `transfers.replies`.
