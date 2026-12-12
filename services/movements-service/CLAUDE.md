# movements-service

Spec: `docs/specs/SPEC-006-movements.md`. Port 8084. **A pure read model (CQRS read side)**: the unified statement of a
user across all their accounts, built from events that already exist.

## Rules of this service
- **Publishes nothing.** No outbox rows, no commands, no replies, no `NewTopic` beans. The `outbox_message` table comes
  from libs/messaging but is never written. It never changes a balance: accounts-service owns balances.
- **No business data of its own.** `Movement` (one per ledger entry), `AccountView` (unique by accountNumber **and**
  ownerId) and `TransferOutcome` are stored as received. The failure `reason` of `TransferFailed` is never stored
  (D-004-10).
- **Join at query time, never at write time.** The topics are not ordered with respect to each other. A movement whose
  outcome or account has not arrived yet is stored anyway and shows `IN_PROGRESS` / `accountType: null`; it fills in
  by itself later. Do not add "wait for the other event" logic.
- **Filtering, ordering and paging happen in the database** (newest first, tiebreak `entryId`). Never load all the
  movements of a user into memory.
- **Idempotent twice:** by `messageId` (`processed_message`, libs/messaging) and by natural key (`entryId`,
  `transferId`, (`accountNumber`, `ownerId`)). The same key with another messageId changes nothing (DEBUG). A
  contradicting outcome (COMPLETED vs FAILED) for the same transfer: WARN, keep the first, never an error.
- **Invalid message** (missing field, unknown currency or entryType, amount not `^\d+\.\d{2}$`, amount <= 0, a
  transfer entry without a UUID reference) -> `InvalidMessageException` -> `<topic>-dlt`, nothing stored.
- **Ownership:** the owner is always `X-User-Id`. Only rows of that `ownerId` are ever returned. An `accountNumber`
  filter that is not the caller's answers 404 `ACCOUNT_NOT_FOUND`, identical to a missing account.
- Money: `BigDecimal`/`Money`, scale 2, HALF_EVEN, strings in JSON. Totals are per currency, never mixed.
- Times are UTC; `from`/`to` are `Instant`s, half-open `[from, to)` (D-006-02). The backend knows no time zone.

## D-006-01 shared retry topics
Retry and DLT topics stay per topic (`accounts.events-retry-N`, `accounts.events-dlt`). transfers-service and
movements-service both consume `accounts.events`, so each group also receives the other's retry records and logs the
other's DLT records. That is correct: a retry of a message already processed is skipped by idempotency.

## D-006-04 rebuild on startup
The DB is in memory but Kafka keeps the committed offsets. On startup the listeners of `accounts.events` and
`transfers.events` (`ReplayFromBeginningListener`, `ConsumerSeekAware`) seek to the beginning of their assigned
partitions, once per partition per application instance, and rebuild the read model. Retry topics and DLTs are not
replayed. `auto-offset-reset: earliest` covers a first start. Do not replace libs/messaging's retry configuration or
record interceptor (the service would fail at startup). Replayed events of an earlier run of the whole stack create
orphan rows (owners that no longer exist): harmless, nobody can see them.

**Known side effect (accepted for H2):** every startup replays the invalid records still on the main topics too, so
they go to `<topic>-dlt` again and are logged at ERROR again. DLT records pile up across restarts; it is not a
correctness problem. **If the service moves to PostgreSQL (persistent DB), the rebuild on every startup must be
revisited:** with a persistent read model it is no longer needed (resume from the committed offsets, rebuild only on
demand), and keeping it would re-send invalid records to the DLT on every restart for nothing.

## Tests that matter most here
Out-of-order arrival (outcome before/after movements), duplicates by messageId and by natural key, ownership, paging
without overlaps with equal `recordedAt`, per-currency exact sums, rebuild after a restart, nothing published.
Simulate accounts-service and transfers-service by producing their events on `accounts.events` / `transfers.events`.
