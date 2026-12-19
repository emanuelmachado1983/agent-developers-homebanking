# Roadmap

Each stage ends with something that works end to end (frontend → gateway → services → Kafka).

## Stage 1 – foundation (current)
- SPEC-000 platform: Maven multi-module, `libs/contracts`, `libs/messaging`, `libs/testing`, docker-compose (Kafka), ArchUnit rules
- SPEC-001 users-service: register, login (JWT), me, `UserRegistered`
- SPEC-002 gateway: routing, JWT validation, `X-User-Id`, correlation id, CORS
- SPEC-003 accounts-service: accounts, balance, ledger, deposits/withdrawals, `DebitAccount`/`CreditAccount`
- SPEC-004 transfers-service: transfer saga with compensation, accounts replica
- SPEC-005 frontend: Angular – login/register, accounts, ledger, deposit/withdraw, transfer + status

Order: 000 first. After 000 is merged, 001 and 003 can run in parallel (git worktrees). Then 002, 004, 005.

## Stage 2 – movements
movements-service: read model (CQRS) built from `accounts.events` and `transfers.events`; unified statement in the frontend.
Saga timeouts for transfers.

## Between stages 2 and 3 – languages
SPEC-009 i18n: the frontend in English and Spanish (Transloco, ES/EN selector, formats per language). Backend errors
are already English; the frontend translates `errorCode`.

## Stage 3 – fixed deposits
SPEC-010 fixed-deposits-service (backend): non-cancellable fixed deposits; constitution saga (debit the account),
scheduled maturity (credit capital + interest to the same account), configurable day length for demos, rates per
currency and term. SPEC-011 frontend: rates, quote, constitution flow, detail and list, in en/es.
Later: pre-cancellable fixed deposits (early cancellation rules).

## Stage 4 – payments, loans, credit cards
Reuse the "debit account and then do X" saga pattern. Order: payments, then loans, then cards.
- Payments: SPEC-012 payments-service (backend): immediate bill payments against a configurable biller catalog (one
  currency and a customer reference pattern per biller), debit saga with timeouts. SPEC-013 frontend.
- Loans: SPEC-014 loans-service (backend): personal ARS loans, French amortization, automatic approval (one active
  loan per user), disbursement saga, installments debited automatically on due date with daily overdue retries
  (oldest first), configurable day length. SPEC-015 frontend.
- Cards: SPEC-016 cards-service (backend): one ARS credit card per user (automatic approval, fixed limit), simulated
  purchases in 1/3/6/12 interest-free installments, statement every 30 days due 10 days later, manual payment saga
  (total, minimum or other amount), financing interest on the unpaid balance, purchases blocked if the minimum is
  not paid, configurable day length. SPEC-017 frontend.

## Later
PostgreSQL per service, Dockerfiles for every service and full docker-compose, RS256 + JWKS instead of HS256,
frontend e2e tests (Playwright) with a dedicated tester agent, observability (OpenTelemetry + Grafana).
