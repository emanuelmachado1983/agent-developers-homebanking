# SPEC-015 – frontend: personal loans ("Préstamos")

Depends on: SPEC-005, SPEC-007, SPEC-009, SPEC-011, SPEC-013 (frontend), SPEC-014 (loans-service, through the gateway).
Folder `frontend/`. **`docs/UI-GUIDELINES.md` and the i18n rules of SPEC-009 are part of this spec.** No new npm
dependencies.

## Goal
The user can simulate a personal loan in ARS (amount and term → installment, rate, totals and schedule, all computed by
the backend), take it into one of their ARS accounts, and follow it: disbursement, installments paid, the next
installment and any overdue one. They can also see the list of their loans. It uses only `GET /api/loans/offer`,
`GET /api/loans/quote`, `POST /api/loans`, `GET /api/loans/{id}`, `GET /api/loans` (SPEC-014) and `GET /api/accounts`
(SPEC-003). **The frontend never does arithmetic on amounts or rates**: every figure comes from the API.

## Routes and navigation
New lazy-loaded feature `features/loans/` (it must not grow the initial bundle):
| Route | Content |
|---|---|
| `/loans` | List of the user's loans + button "Pedir un préstamo" / "Take a loan" |
| `/loans/new` | Step 1: simulator + account. Step 2: confirmation. Only "Confirmar" sends the POST |
| `/loans/:id` | Detail, status and schedule |

Navigation (D-015-01):
- **Side navigation** (desktop): new item **"Préstamos" / "Loans"** (Material Symbol `request_quote`), after
  "Plazos fijos" (seven items).
- **Bottom bar** (mobile): five items: Cuentas, Movimientos, Transferencias, Pagos, **"Más" / "More"** (Material Symbol
  `more_horiz`). "Más" opens a menu (Angular Material menu or bottom sheet already available in the project; no new
  dependency) with "Plazos fijos" and "Préstamos", each with its icon. The menu is keyboard accessible, closes on
  Escape and on navigation, and returns focus to the "Más" button.
- Active-item highlight on mobile: "Más" is highlighted on `/fixed-deposits/**` and `/loans/**`; the menu marks the
  current item. On desktop each side-nav item is highlighted as today.
- The five bottom-bar items keep fitting at 360 px with visible labels.

## New loan (`/loans/new`)
On load: `GET /offer` and `GET /accounts` (skeleton while loading, error state with "Reintentar").

**Active loan check (D-015-04):** the user may have only one active loan (`PENDING`, `ACTIVE`, `REQUIRES_ATTENTION`).
On load the page also reads `GET /api/loans?page=0&size=1`; if the newest loan is active, the form is not shown:
instead a message "Ya tenés un préstamo en curso" / "You already have a loan in progress" with a link "Ver préstamo" /
"View loan" to its detail. A 409 `ACTIVE_LOAN_EXISTS` from the POST shows the same message (race with another tab).

### Step 1: simulator + account
- **Amount:** same amount input as transfers/fixed deposits/payments (string, ≤ 2 decimals, > 0, formatted per
  language). A hint shows the limits from the offer ("Entre $ 10.000,00 y $ 1.000.000,00"). Out of limits → field error
  "El monto debe estar entre … y …" / "The amount must be between … and …" (comparison done on the strings parsed as
  decimal values with the existing amount utilities; no floating point arithmetic on money).
- **Term:** a select (or radio group / segmented buttons) with the offered terms from the API, each showing the term
  and its TNA formatted per language ("12 meses · TNA 65,00 %" / "12 months · 65.00% APR"). Never a hard-coded term
  or rate.
- **Quote:** whenever amount and term are both valid, the page calls `GET /quote` (debounced ~400 ms, the previous
  request cancelled when values change; no request for invalid values). It shows: installment amount ("Cuota mensual"),
  TNA, total interest, total to repay, and a note that the last installment may differ by a few cents. The full
  schedule (number, amount, principal, interest, balance after) is in a collapsible section "Ver cronograma" /
  "See schedule" (collapsed by default; table on desktop, compact rows/cards on mobile without horizontal scroll).
  While loading: a small skeleton in the quote area. A 422 from the quote (`AMOUNT_BELOW_MINIMUM`,
  `AMOUNT_ABOVE_MAXIMUM`, `TERM_NOT_OFFERED`) shows the mapped message on the field; another error shows an inline
  error with "Reintentar". The quote result is announced with `aria-live="polite"`.
- **Account:** select with the user's **ARS accounts only** (type, currency, grouped number, available balance), with
  a hint "Acá vas a recibir el dinero y se debitarán las cuotas" / "The money goes here and the installments are
  debited from here". If the user has no ARS account: inline message "Necesitás una cuenta en pesos para pedir un
  préstamo" / "You need an ARS account to take a loan" and "Continuar" stays disabled. Preselected from
  `?account=<number>` when present, valid and ARS.
- **Query params:** `?amount=<amount>&term=<months>` preselect the fields when valid (used by "Intentar de nuevo").
- "Continuar" is enabled only with a valid form **and** a quote for the current values.

### Step 2: confirmation
Summary: amount, term, TNA, monthly installment, total interest, total to repay, account; a sentence explaining the
automatic debit ("Las cuotas se debitan automáticamente de esta cuenta cada 30 días desde la acreditación. Si no hay
saldo, la cuota queda vencida y la reintentamos todos los días, sin recargos." / equivalent in English). "Confirmar"
sends the POST with the same amount and term as the quote (button disabled while in flight, no double submit);
"Volver" goes back keeping the values. 202 → navigate to `/loans/:id`. 4xx → message from the `errorCode` map, stay on
the page (field errors next to the field: `ACCOUNT_NOT_FOUND` / `CURRENCY_NOT_SUPPORTED` on the account,
`TERM_NOT_OFFERED` on the term, `AMOUNT_BELOW_MINIMUM` / `AMOUNT_ABOVE_MAXIMUM` on the amount, `VALIDATION_ERROR` per
field; `ACTIVE_LOAN_EXISTS` as described above).

## Detail (`/loans/:id`)
- **Loan status chip** (shared status chip, labels in en/es): `PENDING` "Procesando…" / "Processing…", `ACTIVE`
  "Activo" / "Active", `PAID_OFF` "Pagado" / "Paid off", `FAILED` "Rechazado" / "Rejected", `REQUIRES_ATTENTION`
  "En revisión" / "Under review".
- **Always:** amount, term, TNA, installment amount, total interest, total to repay, account, created at; disbursed at
  and paid off at when present (local time, language formats of SPEC-009).
- **Progress (D-015-03) — only in `ACTIVE`, `PAID_OFF` and `REQUIRES_ATTENTION`:** "Cuotas pagas: 3 de 12" /
  "Installments paid: 3 of 12" (with a progress bar), outstanding principal ("Capital pendiente"), and, when
  `nextInstallment` is not null, a highlighted "Próxima cuota" / "Next installment" block: number, amount, due date and,
  if `overdue`, a "Vencida" / "Overdue" badge with the message "No pudimos debitar la cuota por saldo insuficiente.
  La vamos a reintentar automáticamente; depositá en tu cuenta para pagarla." (reason from the failure-reason map when
  `lastFailureReason` is present; a generic overdue message when it is absent).
  **In `PENDING` and `FAILED` none of this is shown** (no paid count, no outstanding principal, no next installment),
  whatever the API sends.
- **Schedule:** the installments. In `ACTIVE`, `PAID_OFF` and `REQUIRES_ATTENTION`: number, due date, amount, principal,
  interest, balance after, and an installment chip: `PAID` "Pagada" / "Paid" (with paid at), `SCHEDULED` "Pendiente" /
  "Upcoming", `COLLECTING` "Cobrando…" / "Collecting…", `OVERDUE` or `overdue: true` "Vencida" / "Overdue". In `PENDING`
  and `FAILED`: titled "Plan de cuotas" / "Repayment plan", without due dates or chips. Desktop: table; mobile: compact
  rows/cards without horizontal scroll. Long schedules (36 rows) stay readable (no nested scroll areas).
- `FAILED`: readable reason from the existing failure-reason map + "Intentar de nuevo" →
  `/loans/new?account=<number>&amount=<amount>&term=<months>`.
- `REQUIRES_ATTENTION`: a neutral message ("Estamos revisando este préstamo; tu dinero está seguro…"), no technical
  reason (`attentionReason` is not in the API anyway).
- `PAID_OFF`: a message "¡Terminaste de pagar este préstamo!" / "You've paid off this loan!" and a secondary action
  "Pedir otro préstamo" / "Take another loan" → `/loans/new`.
- **Polling:** while the loan is `PENDING`, or its next installment is `COLLECTING`, poll `GET /{id}` every 1 s for at
  most 30 s (as `/transfers/:id`); then stop and show "Actualizar". Status changes announced with `aria-live="polite"`.
- 404 `LOAN_NOT_FOUND` → "No encontramos ese préstamo" / "We couldn't find that loan" + link to the list.

## List (`/loans`)
Newest first, paginated like the other lists (20 / 50 / 100). Each item: created at, amount, term, installment
amount, account (type, currency, grouped number), status chip, and — only for `ACTIVE` — "3/12 cuotas pagas" and the
next due date (with the "Vencida" badge if `nextInstallment.overdue`); the whole row links to the detail. Desktop:
table; mobile (≤ 768 px): cards. Empty: "Todavía no pediste préstamos" / "You haven't taken any loans yet" + "Pedir un
préstamo". Loading skeleton and error state with "Reintentar" (UI-GUIDELINES).

## Changes in existing screens
- **Navigation** as described above (D-015-01): seventh side-nav item and the "Más" menu in the bottom bar.
- **Entry type labels** (account ledger, movements list, movements type filter): `LOAN_DISBURSEMENT` "Acreditación de
  préstamo" / "Loan disbursement", `LOAN_INSTALLMENT` "Cuota de préstamo" / "Loan installment". The ledger description
  (from the backend) is shown as is, like the other entry types.
- **Movements** (`/movements`): a movement with `loanId` shows a link "Ver préstamo" / "View loan" to `/loans/:id`
  (like the transfer, fixed deposit and payment links).
- **Account detail**: for ARS accounts only, a secondary action "Pedir un préstamo" / "Take a loan" →
  `/loans/new?account=<number>`.

## i18n (SPEC-009 rules)
- Keys under `loans.*` (and `layout.nav.loans`, `layout.nav.more`, `accounts.entryType.LOAN_DISBURSEMENT`,
  `accounts.entryType.LOAN_INSTALLMENT`), in **both** `en.json` and `es.json`; the parity test keeps passing.
- Rates are formatted per language with 2 decimals (`65,00 %` / `65.00%`), from the API string, without floating point
  rounding; terms with plural forms ("1 mes" is not offered, but the text must not be hard-coded to a number).
- New `errorCode`s in both files: `TERM_NOT_OFFERED`, `AMOUNT_BELOW_MINIMUM`, `AMOUNT_ABOVE_MAXIMUM`,
  `CURRENCY_NOT_SUPPORTED`, `ACTIVE_LOAN_EXISTS`, `LOAN_NOT_FOUND` (only those not already there); the "every errorCode
  has a message" test includes them.
- No hard-coded user-facing text (reviewer MAJOR).

## Unit tests (angular-dev)
- Loans service: requests and params of the five endpoints.
- Form: terms and rates from the offer, limits hint, amount validation against the offer limits, accounts filtered to
  ARS, the "no ARS account" message, query-param preselection, quote requested only for valid values and debounced,
  stale quote cancelled, quote 422 mapped to the field, "Continuar" disabled without a current quote, the confirmation
  summary, no double submit, field errors mapped from each `errorCode`, the active-loan block (on load and on 409).
- Detail: chip per loan status, progress shown only in `ACTIVE` / `PAID_OFF` / `REQUIRES_ATTENTION` and hidden in
  `PENDING` / `FAILED`, next installment with the overdue badge and reason, installment chips (`overdue: true` on a
  `SCHEDULED` row shows "Vencida"), polling starts/stops (PENDING, COLLECTING) and stops after 30 s, `FAILED` reason
  and retry link with query params, `REQUIRES_ATTENTION` message, `PAID_OFF` message, 404.
- List: rendering (progress only for `ACTIVE`), empty and error states.
- Navigation: seven side-nav items; five bottom-bar items with "Más"; the menu contains Plazos fijos and Préstamos;
  "Más" highlighted on `/fixed-deposits` and `/loans/...`.
- Entry type labels, the movements filter options and the movements link for `loanId`; the account-detail action only
  for ARS accounts.

## Acceptance criteria
- AC-015-01 "Préstamos" in the side navigation; on mobile the bottom bar has five items with visible labels at 360 px,
  "Más" opens a keyboard-accessible menu with Plazos fijos and Préstamos, and the active highlight is correct.
- AC-015-02 The simulator shows the terms and rates from the offer and the backend quote (installment, TNA, totals,
  collapsible schedule) for valid values only; no amount is computed in the frontend.
- AC-015-03 Amount limits from the offer are enforced in the form; backend 422s appear on the right field.
- AC-015-04 The account select shows only ARS accounts; the "no ARS account" case is handled.
- AC-015-05 The POST is sent only from the confirmation step, once; 202 opens the detail; an active loan blocks the
  form (on load and on 409) with a link to it.
- AC-015-06 The detail goes from "Procesando…" to "Activo" (or "Rechazado" with the reason) by polling; progress, next
  installment and overdue state are shown only where D-015-03 says.
- AC-015-07 Ledger and movements show the two new entry labels and the backend description; the movements type filter
  offers them; a loan movement links to its detail; account detail offers "Pedir un préstamo" for ARS accounts.
- AC-015-08 Loading, empty and error states on every new screen; 404 handled.
- AC-015-09 Everything in English and Spanish, switching language live (SPEC-009); parity and errorCode tests pass.
- AC-015-10 No horizontal scroll at 360, 768 and 1280 px (36-installment schedule included); cards on mobile.
- AC-015-11 Whole flow usable with the keyboard; form fields with visible labels; quote and status changes announced
  with `aria-live="polite"`.
- AC-015-12 `npm test` and `npm run build` pass within the current budget (the feature is lazy-loaded); no new
  dependencies in `package.json`.
- AC-015-13 ui-reviewer and spring-reviewer verdicts APPROVED.

## Manual check (ui-reviewer, documented in the PR)
Whole stack with loans-service in the `dev` profile: take a loan of `10000.00` at 6 months into an ARS account with
a balance, see it go from "Procesando…" to "Activo", the disbursement in the account ledger and in movements (with the
link to the loan), and the schedule with due dates. A second loan attempt shows the active-loan block. (Seeing an
installment paid takes 30 minutes in `dev`; optional.)

## Out of scope
Early repayment, changing the collection account, PDF schedules or receipts, comparing several simulations, an operator
screen, backend changes.

## Decisions (approved by the human, 2026-12-15)
- D-015-01 Navigation: "Préstamos" is a seventh side-navigation item; the mobile bottom bar keeps five items (Cuentas,
  Movimientos, Transferencias, Pagos, Más) and "Más" opens a menu with Plazos fijos and Préstamos (cards will go there
  too).
- D-015-02 Flow: one page with the simulator (amount + term → backend quote, collapsible schedule) and the account,
  then a confirmation step, then the detail with polling; plus a paginated list.
- D-015-03 Progress (paid installments, outstanding principal, next installment, overdue) is shown only for `ACTIVE`,
  `PAID_OFF` and `REQUIRES_ATTENTION`; for `PENDING` and `FAILED` the schedule is shown as a plan only.
- D-015-04 The one-active-loan rule is checked on load (newest loan of the list) and on a 409, with a link to the active
  loan.
