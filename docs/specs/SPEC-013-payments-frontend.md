# SPEC-013 – frontend: bill payments ("Pagos")

Depends on: SPEC-005, SPEC-007, SPEC-009, SPEC-011 (frontend), SPEC-012 (payments-service, through the gateway).
Folder `frontend/`. **`docs/UI-GUIDELINES.md` and the i18n rules of SPEC-009 are part of this spec.** No new npm
dependencies.

## Goal
The user can pay a bill from one of their accounts: pick a biller from the bank's catalog, type their customer
reference and the amount, confirm, and follow the payment until it is completed or rejected. They can also see the list
of their payments. It uses only `GET /api/payments/billers`, `POST /api/payments`, `GET /api/payments/{id}`,
`GET /api/payments` (SPEC-012) and `GET /api/accounts` (SPEC-003).

## Routes and navigation
New lazy-loaded feature `features/payments/` (it must not grow the initial bundle):
| Route | Content |
|---|---|
| `/payments` | List of the user's payments + button "Pagar un servicio" / "Pay a bill" |
| `/payments/new` | Step 1: form. Step 2: confirmation. Only "Confirmar" sends the POST |
| `/payments/:id` | Detail and status |

Navigation (D-013-01):
- **Side navigation** (desktop): new item **"Pagos" / "Payments"** (Material Symbol `receipt`), after "Nueva
  transferencia" and before "Plazos fijos" (six items).
- **Bottom bar** (mobile): five items: Cuentas, Movimientos, Transferencias, **Pagos**, Plazos fijos. "Nueva
  transferencia" leaves the bottom bar; it stays in the side navigation and is reachable on mobile from a new
  "Nueva transferencia" / "New transfer" button on the transfers list (`/transfers`). The five items must fit at 360 px
  with visible labels.
- The active-item highlight keeps working: on mobile, `/transfers/new` highlights "Transferencias".

## New payment (`/payments/new`)
### Step 1
- **Biller:** a select with the catalog from `GET /billers`, **grouped by category** (category names translated), each
  option showing the biller name and its currency ("Northern Electric · ARS"). Biller names are proper nouns and are
  never translated. Preselected from `?biller=<id>` when present and valid.
- **Account:** select with the user's accounts (type, currency, grouped number, available balance), **only the
  accounts in the selected biller's currency**. If the selected account doesn't match a newly chosen biller, the
  account is cleared. If the user has no account in that currency, an inline message says so ("No tenés cuentas en
  USD para pagar este servicio" / "You have no USD account to pay this bill") and "Continuar" stays disabled.
  Preselected from `?account=<number>` when present, valid and of the biller's currency.
- **Customer reference:** text input, trimmed, 1–30 characters, validated against the biller's `referencePattern`
  (whole match, the API's pattern; never a hard-coded one). Error "El número de cliente no es válido para este
  servicio" / "This customer number is not valid for this biller". A hint shows the expected format in a generic way
  ("Número de cliente que figura en tu factura" / "Customer number shown on your bill").
- **Amount:** same amount input as deposits/transfers/fixed deposits (string, ≤ 2 decimals, > 0, ≤ 1.000.000,00,
  formatted per language). The available balance of the chosen account is shown; the frontend does **not** block an
  amount above the balance (accounts-service decides; the result is `FAILED` with "Saldo insuficiente").
- "Continuar" is enabled only with a valid form.

### Step 2: confirmation
Summary: biller (name + translated category), customer reference, account, amount (with currency). "Confirmar" sends
the POST (button disabled while in flight, no double submit); "Volver" goes back keeping the values. 202 → navigate to
`/payments/:id`. 4xx → message from the `errorCode` map, stay on the page (field errors next to the field:
`INVALID_CUSTOMER_REFERENCE` on the reference, `CURRENCY_MISMATCH` / `ACCOUNT_NOT_FOUND` on the account,
`BILLER_NOT_FOUND` on the biller, `VALIDATION_ERROR` per field).

## Detail (`/payments/:id`)
- Status chip (the shared status chip, labels in en/es): `PENDING` "Procesando…" / "Processing…", `COMPLETED`
  "Pagado" / "Paid", `FAILED` "Rechazado" / "Rejected", `REQUIRES_ATTENTION` "En revisión" / "Under review".
- Data: biller name and category, customer reference, account, amount, created at, completed at (local time, language
  formats of SPEC-009).
- `FAILED`: readable reason from the existing failure-reason map ("Saldo insuficiente", …) + "Intentar de nuevo" →
  `/payments/new?biller=<id>&account=<number>`.
- `REQUIRES_ATTENTION`: a neutral message ("Estamos revisando este pago; tu dinero está seguro…"), no technical reason.
- `COMPLETED`: a secondary action "Pagar otro servicio" / "Pay another bill" → `/payments/new`.
- **Polling:** while `PENDING`, poll `GET /{id}` every 1 s for at most 30 s (as `/transfers/:id`); then stop and show
  "Actualizar".
- 404 `PAYMENT_NOT_FOUND` → "No encontramos ese pago" / "We couldn't find that payment" + link to the list.

## List (`/payments`)
Newest first, paginated like the other lists (20 / 50 / 100). Each item: date, biller name and category, customer
reference, account (type, currency, grouped number), amount, status chip; the whole row links to the detail. Desktop:
table; mobile (≤ 768 px): cards. Empty: "Todavía no pagaste servicios" / "You haven't paid any bills yet" + "Pagar un
servicio". Loading skeleton and error state with "Reintentar" (UI-GUIDELINES).

## Changes in existing screens
- **Navigation** as described above (D-013-01), and the "Nueva transferencia" button on `/transfers`.
- **Entry type label** (account ledger, movements list, movements type filter): `PAYMENT_DEBIT` "Pago de servicio" /
  "Bill payment". The ledger description (`"<billerName> <customerReference>"`, from the backend) is shown as is.
- **Movements** (`/movements`): a movement with `paymentId` shows a link "Ver pago" / "View payment" to
  `/payments/:id` (like the transfer and fixed deposit links).
- **Account detail**: a secondary action "Pagar un servicio" / "Pay a bill" → `/payments/new?account=<number>`.

## i18n (SPEC-009 rules)
- Keys under `payments.*` (and `layout.nav.payments`, `accounts.entryType.PAYMENT_DEBIT`, the biller categories
  `ELECTRICITY`, `WATER`, `GAS`, `PHONE`, `INTERNET`, `TAXES`, `INSURANCE`), in **both** `en.json` and `es.json`; the
  parity test keeps passing. An unknown category from the API shows a generic "Otro" / "Other", never a raw key.
- New `errorCode`s in both files: `BILLER_NOT_FOUND`, `CURRENCY_MISMATCH` (if not already there),
  `INVALID_CUSTOMER_REFERENCE`, `PAYMENT_NOT_FOUND`; the "every errorCode has a message" test includes them.
- No hard-coded user-facing text (reviewer MAJOR).

## Unit tests (angular-dev)
- Payments service: requests and params of the four endpoints.
- Form: billers grouped by category, accounts filtered by the biller's currency, account cleared on a biller of
  another currency, the "no account in that currency" message, reference validation with the API pattern (whole match,
  trimmed), amount validation, query-param preselection, "Continuar" disabled when invalid, the confirmation summary,
  no double submit, field errors mapped from each `errorCode`.
- Detail: chip per status, polling starts/stops by status and stops after 30 s, `FAILED` reason and retry link with
  query params, `REQUIRES_ATTENTION` message, 404.
- List: rendering, empty and error states.
- Navigation: six side-nav items, five bottom-bar items without "Nueva transferencia", `/transfers/new` highlights
  "Transferencias" on mobile; the new button on `/transfers`.
- Entry type label and the movements link for `paymentId`.

## Acceptance criteria
- AC-013-01 "Pagos" in the side navigation and in the bottom bar (360 px included, five items with visible labels)
  opens the list; "Nueva transferencia" is reachable on mobile from `/transfers`.
- AC-013-02 The biller select shows the API catalog grouped by translated category; the account select shows only
  accounts in the biller's currency; the "no account" case is handled.
- AC-013-03 The customer reference is validated with the biller's pattern from the API; an invalid one blocks
  "Continuar" with a readable message; a backend `INVALID_CUSTOMER_REFERENCE` appears on the field.
- AC-013-04 The POST is sent only from the confirmation step, once; 202 opens the detail.
- AC-013-05 The detail goes from "Procesando…" to "Pagado" (or "Rechazado" with the reason) by polling.
- AC-013-06 Ledger and movements show the new entry label and the backend description; the movements type filter
  offers it; a payment movement links to its detail.
- AC-013-07 Loading, empty and error states on every new screen; 404 handled.
- AC-013-08 Everything in English and Spanish, switching language live (SPEC-009); parity and errorCode tests pass.
- AC-013-09 No horizontal scroll at 360, 768 and 1280 px; cards on mobile.
- AC-013-10 Whole flow usable with the keyboard; form fields with visible labels; status changes announced with
  `aria-live="polite"`.
- AC-013-11 `npm test` and `npm run build` pass within the current budget (the feature is lazy-loaded); no new
  dependencies in `package.json`.
- AC-013-12 ui-reviewer and spring-reviewer verdicts APPROVED.

## Out of scope
Scheduled or recurring payments, saved billers, receipts (PDF), searching the catalog, backend changes.

## Decisions (approved by the human, 2026-12-14)
- D-013-01 Navigation: "Pagos" is a sixth side-navigation item; the mobile bottom bar keeps five items (Cuentas,
  Movimientos, Transferencias, Pagos, Plazos fijos) and drops "Nueva transferencia", which gets a button on the
  transfers list.
- D-013-02 Flow like fixed deposits: form → confirmation → detail with polling, plus a paginated list.
