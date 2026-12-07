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

## Tests that matter most here
Every transition of the diagram, compensation, duplicates, out-of-order replies, unknown sagaId, deterministic operationIds.
Simulate accounts-service by producing replies on `transfers.replies`.
