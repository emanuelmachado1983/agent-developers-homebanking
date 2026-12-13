# SPEC-011 – frontend: fixed deposits ("Plazos fijos")

Depends on: SPEC-005, SPEC-007, SPEC-009 (frontend), SPEC-010 (fixed-deposits-service, through the gateway). Folder
`frontend/`. **`docs/UI-GUIDELINES.md` and the i18n rules of SPEC-009 are part of this spec.** No new npm dependencies.

## Goal
The user can see the bank's rates, simulate a non-cancellable fixed deposit, constitute it from one of their accounts,
follow it until it is active, and see it paid at maturity. It uses only `GET /api/fixed-deposits/rates`,
`GET /api/fixed-deposits/quote`, `POST /api/fixed-deposits`, `GET /api/fixed-deposits/{id}`, `GET /api/fixed-deposits`
(SPEC-010) and `GET /api/accounts` (SPEC-003).

## Routes and navigation
New lazy-loaded feature `features/fixed-deposits/` (it must not grow the initial bundle):
| Route | Content |
|---|---|
| `/fixed-deposits` | List of the user's fixed deposits + button "Constituir plazo fijo" / "New fixed deposit" |
| `/fixed-deposits/new` | Step 1: form + live quote. Step 2: confirmation. Only "Confirmar" sends the POST |
| `/fixed-deposits/:id` | Detail and status |

New navigation item **"Plazos fijos" / "Fixed deposits"** (Material Symbol `savings`), last, in the side navigation and
in the bottom bar (D-011-01: five items; they must still fit at 360 px with visible labels).

## New fixed deposit (`/fixed-deposits/new`)
### Step 1
- **Account:** select with the user's accounts (type, currency, grouped number, available balance). Preselected from
  `?account=<number>` when present and valid.
- **Amount:** same amount input as deposits/transfers (string, ≤ 2 decimals, formatted per language). Hint with the
  minimum and maximum of the account's currency, from `GET /rates` (`limits`).
- **Term:** one option per offered term, each showing its days and the rate for the selected account's currency
  ("30 días · TNA 29,00 %" / "30 days · 29.00% annual rate"). The rates come from `GET /rates`; nothing is hard-coded.
- **Quote card:** when account, amount and term are valid, call `GET /quote` (debounced ~400 ms, the last request
  wins, cancelled when the inputs change) and show rate, interest, payout and estimated maturity date. While loading:
  skeleton; on a 422 the message of its `errorCode` next to the amount (`AMOUNT_BELOW_MINIMUM`, `PAYOUT_ABOVE_MAXIMUM`)
  or the term (`TERM_NOT_OFFERED`). **No arithmetic on amounts or rates in the frontend**: every number shown is the
  API's.
- A visible notice: the deposit **can't be cancelled before maturity**; at maturity capital + interest go back to the
  same account.
- "Continuar" is enabled only with a valid form and a successful quote for exactly those inputs.

### Step 2: confirmation
Summary: account, amount, term, rate, interest, payout, estimated maturity, and the notice again. "Confirmar" sends the
POST (button disabled while in flight, no double submit); "Volver" goes back keeping the values. 202 → navigate to
`/fixed-deposits/:id`. 4xx → message from the `errorCode` map, stay on the page (field errors next to the field).

## Detail (`/fixed-deposits/:id`)
- Status chip (new shared component or the transfer chip generalised; labels in en/es):
  `PENDING` "Procesando…", `ACTIVE` "Vigente" / "Active", `MATURING` "Acreditando…" / "Paying out…", `PAID` "Pagado" /
  "Paid", `FAILED` "Rechazado" / "Rejected", `REQUIRES_ATTENTION` "En revisión" / "Under review".
- Data: account, amount, term, rate, interest, payout, created, constituted, maturity date and time, paid at (local time,
  language formats of SPEC-009).
- `FAILED`: readable reason from the existing failure-reason map ("Saldo insuficiente", …) + "Intentar de nuevo" →
  `/fixed-deposits/new` with the same account.
- `REQUIRES_ATTENTION`: a neutral message ("We are reviewing this deposit; your money is safe…"), no technical reason.
- **Polling:** while `PENDING` or `MATURING`, poll `GET /{id}` every 1 s for at most 30 s (as `/transfers/:id`); then
  stop and show "Actualizar". `ACTIVE` is not polled (maturity can be days away), but has an "Actualizar" button.
- 404 `FIXED_DEPOSIT_NOT_FOUND` → "No encontramos ese plazo fijo" + link to the list.

## List (`/fixed-deposits`)
Newest first, paginated like the other lists (20 / 50 / 100). Each item: account (type, currency, grouped number),
amount, term and rate, maturity date (or "—" before it is active), payout, status chip; the whole row links to the
detail. Desktop: table; mobile (≤ 768 px): cards. Empty: "Todavía no tenés plazos fijos" + "Constituir plazo fijo".
Loading skeleton and error state with "Reintentar" (UI-GUIDELINES).

## Changes in existing screens
- **Entry type labels** (account ledger, movements list, movements type filter): `FIXED_DEPOSIT_DEBIT` "Plazo fijo
  constituido" / "Fixed deposit", `FIXED_DEPOSIT_PAYOUT` "Cobro de plazo fijo" / "Fixed deposit payout".
- **Movements** (`/movements`): a movement with `fixedDepositId` shows a link "Ver plazo fijo" / "View fixed deposit" to
  `/fixed-deposits/:id` (like the transfer link).
- **Account detail**: a secondary action "Constituir plazo fijo" → `/fixed-deposits/new?account=<number>`.

## i18n (SPEC-009 rules)
- Keys under `fixedDeposits.*` (and `layout.nav.fixedDeposits`, `accounts.entryType.FIXED_DEPOSIT_*`), in **both**
  `en.json` and `es.json`; the parity test keeps passing.
- New `errorCode`s in both files: `TERM_NOT_OFFERED`, `AMOUNT_BELOW_MINIMUM`, `PAYOUT_ABOVE_MAXIMUM`,
  `FIXED_DEPOSIT_NOT_FOUND`; the "every errorCode has a message" test includes them.
- Rates are shown with 2 decimals and the language's decimal separator (`29,00 %` in es, `29.00%` in en), from the
  API string, without converting it to a floating-point number for display arithmetic.
- No hard-coded user-facing text (reviewer MAJOR).

## Unit tests (angular-dev)
- Fixed deposits service: requests and params of the five endpoints.
- Form: term options per account currency, minimum/maximum hints, quote debounce and cancellation, quote errors shown
  on the right field, "Continuar" disabled without a matching quote, the confirmation summary, no double submit.
- Detail: chip per status, polling starts/stops by status and stops after 30 s, `FAILED` reason, `REQUIRES_ATTENTION`
  message, 404.
- List: rendering, empty and error states.
- Entry type labels and the movements link for `fixedDepositId`.

## Acceptance criteria
- AC-011-01 "Plazos fijos" in the navigation (desktop and mobile, 360 px included) opens the list.
- AC-011-02 The form shows the rates of the selected account's currency per term and the limits, all from the API.
- AC-011-03 A valid input shows the API's quote (interest, payout, estimated maturity); changing an input updates it and
  only the last answer is shown; quote errors appear next to the right field.
- AC-011-04 The POST is sent only from the confirmation step, once; 202 opens the detail.
- AC-011-05 The detail goes from "Procesando…" to "Vigente" (or "Rechazado" with the reason) by polling; with the
  backend `dev` profile, a deposit later shows "Pagado" and the payout.
- AC-011-06 The non-cancellable notice is visible on the form and on the confirmation.
- AC-011-07 Ledger and movements show the two new entry labels; the movements type filter offers them; a fixed deposit
  movement links to its detail.
- AC-011-08 Loading, empty and error states on every new screen; 404 handled.
- AC-011-09 Everything in English and Spanish, switching language live (SPEC-009); parity and errorCode tests pass.
- AC-011-10 No horizontal scroll at 360, 768 and 1280 px; cards on mobile.
- AC-011-11 Whole flow usable with the keyboard; form fields with visible labels; status changes announced with
  `aria-live="polite"`.
- AC-011-12 `npm test` and `npm run build` pass within the current budget (the feature is lazy-loaded); no new
  dependencies in `package.json`.
- AC-011-13 ui-reviewer and spring-reviewer verdicts APPROVED.

## Out of scope
Early cancellation, renewal, a rates page outside the form, charts, notifications at maturity, backend changes.

## Decisions (approved by the human, 2026-12-13)
- (from Stage 3 planning) The frontend is its own spec, after SPEC-010 is merged; all texts in en/es.
- D-011-01 "Plazos fijos" is a fifth navigation item, last, in the
  side navigation and the bottom bar.
