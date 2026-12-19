# SPEC-017 – frontend: credit card ("Tarjetas")

Depends on: SPEC-005, SPEC-007, SPEC-009, SPEC-013, SPEC-015 (frontend), SPEC-016 (cards-service, through the gateway).
Folder `frontend/`. **`docs/UI-GUIDELINES.md` and the i18n rules of SPEC-009 are part of this spec.** No new npm
dependencies.

## Goal
The user can request their ARS credit card, see it (limit, available credit, debt, last statement), make simulated
purchases in 1/3/6/12 interest-free installments, read their statements and pay the last one (total, minimum or another
amount) from an ARS account, following the payment until it completes. A blocked card (minimum not paid) is explained
and offers to pay. It uses only the endpoints of SPEC-016 under `/api/cards` and `GET /api/accounts` (SPEC-003).

**Amounts:** every figure shown comes from the API, except the two cases in "Money arithmetic in the frontend" below
(installment preview and the remaining minimum), which use exact integer-cent arithmetic on the API strings.

## Routes and navigation
New lazy-loaded feature `features/cards/` (it must not grow the initial bundle):
| Route | Content |
|---|---|
| `/cards` | No card: request page. With a card: card home (card, figures, last statement, tabs Purchases / Statements) |
| `/cards/purchases/new` | Step 1 form → step 2 confirmation → step 3 result (the created purchase). Only "Confirmar" sends the POST |
| `/cards/statements/:number` | Statement detail with its lines |
| `/cards/pay` | Step 1 form → step 2 confirmation. Only "Confirmar" sends the POST |
| `/cards/payments/:id` | Payment detail with polling |

The user has at most one card: every page except the request page first reads `GET /api/cards` to get the `cardId`
(cached in the feature service for the session, cleared on logout). No card on a page other than `/cards` → redirect to
`/cards`.

Navigation (D-017-01):
- **Side navigation** (desktop): new item **"Tarjetas" / "Cards"** (Material Symbol `credit_card`), after "Préstamos"
  (eight items).
- **Bottom bar** (mobile): unchanged five items; the **"Más" / "More"** menu gets "Tarjetas" after "Préstamos"
  (Plazos fijos, Préstamos, Tarjetas). "Más" is highlighted on `/cards/**` too; the menu marks the current item.

## Request page (`/cards` without a card)
Short explanation ("Tarjeta de crédito en pesos, sin costo de emisión, aprobada al instante. Compras en 1, 3, 6 o 12
cuotas sin interés." / English equivalent; no limit figure, the API gives it only after issuing) and a button
"Pedir mi tarjeta" / "Get my card" (disabled while in flight, no double submit). 201 → the card home. 422
`ARS_ACCOUNT_REQUIRED` → inline message "Necesitás una cuenta en pesos para pedir la tarjeta" / "You need an ARS
account to get the card" with a link to `/accounts`. 409 `CARD_ALREADY_EXISTS` → reload and show the card home.

## Card home (`/cards` with a card) — D-017-02
- **Drawn card:** a card-shaped panel (credit-card aspect ratio, max width ~360 px, fully visible at 360 px) with the
  app name, "Crédito" / "Credit", `•••• 1234` (`last4`), "ARS" and the status chip (`ACTIVE` "Activa" / "Active",
  `BLOCKED` "Bloqueada" / "Blocked"). No full number, CVV, expiry or holder name (none exists). Decorative graphics are
  `aria-hidden`; the panel has an accessible name such as "Tarjeta de crédito terminada en 1234, activa". Text on the
  card meets WCAG AA contrast in light and dark themes.
- **Figures:** credit limit, available credit, debt ("Deuda total" / "Total debt") and unbilled installments ("Cuotas a
  facturar" / "Upcoming installments"), and "Próximo cierre" / "Next closing" (`nextClosingAt`).
- **Last statement block** (`lastStatement`):
  - `null` → "Tu primer resumen cierra el {date}" / "Your first statement closes on {date}".
  - Otherwise: number, closing date, due date, total balance, minimum payment, paid since closing, outstanding
    ("Saldo a pagar" / "Amount due"), and a chip: outstanding `0.00` → "Pagado" / "Paid"; else `minimumCovered` →
    "Mínimo cubierto" / "Minimum paid"; else due date in the past → "Vencido" / "Overdue"; else "Pendiente" / "Due".
    Link "Ver resumen" / "View statement" → `/cards/statements/:number`.
  - Button **"Pagar" / "Pay"** → `/cards/pay`, shown only when outstanding > 0.
- **Actions:** "Nueva compra" / "New purchase" → `/cards/purchases/new`.
- **BLOCKED (D-017-05):** a red (error-tone) banner at the top: "Tu tarjeta está bloqueada para compras porque no
  pagaste el mínimo del resumen vencido. Pagá al menos el mínimo para volver a usarla." / English equivalent, with a
  link "Pagar ahora" / "Pay now" → `/cards/pay`. "Nueva compra" is disabled with a visible reason next to it
  ("Bloqueada hasta que pagues el mínimo" / "Blocked until you pay the minimum"), also exposed to assistive technology.
  The banner uses `role="alert"` only when the status changes while on the page, otherwise a static region.
- **Tabs** "Compras" / "Purchases" and "Resúmenes" / "Statements" (Angular Material tabs or the project's existing tab
  pattern; keyboard accessible). The selected tab is kept in the query param `?tab=purchases|statements`.
  - **Purchases:** `GET /purchases`, newest first, paginated like the other lists (20 / 50 / 100). Each item: date,
    merchant name, category (translated label + an icon per category), amount, installments ("3 cuotas de $ 333,33" —
    the per-installment amount is `installmentRows[0].amount` from the API, "1 pago" / "Single payment" for 1), and
    billed progress "1/3 facturadas" / "1/3 billed" (from `billedInstallments`). Desktop: table; mobile (≤ 768 px):
    cards. Empty: "Todavía no hiciste compras" / "You haven't made any purchases yet" + "Nueva compra" (disabled if
    blocked).
  - **Statements:** `GET /statements`, newest first, paginated. Each item: number, closing date, due date, total
    balance, minimum payment; the row links to the detail. Empty: "Todavía no cerró ningún resumen" / "No statement has
    closed yet" + the next closing date.
- Loading skeleton and error state with "Reintentar" for the card and for each tab independently (UI-GUIDELINES).

## New purchase (`/cards/purchases/new`) — D-017-03
On load: `GET /api/cards` (+ card detail) and `GET /merchants` (skeleton, error state with "Reintentar"). A BLOCKED
card shows the blocked banner and no form.

### Step 1: form
- **Merchant:** select with the catalog (name + translated category, category icon), ordered as the API returns it.
- **Amount:** the same amount input as transfers/payments/loans (string, ≤ 2 decimals, > 0, formatted per language).
  Hint: "Disponible: $ …" (`availableCredit`). Above the available credit → field error "Supera tu disponible" /
  "Exceeds your available credit" (cents comparison, see below).
- **Installments:** segmented buttons / radio group with **1, 3, 6, 12** ("1 pago", "3 cuotas", …). There is no API for
  the options: they are a constant of the feature matching SPEC-016's default `installment-options`; a 422
  `INSTALLMENTS_NOT_OFFERED` is still mapped. Each option shows, when the amount is valid, the installment amount
  ("3 × $ 333,33"); when the last installment differs, a note "La última cuota es de $ 333,34" / "The last installment is
  $ 333.34". The preview is announced with `aria-live="polite"`. The text "sin interés" / "interest-free" is shown.
- **Minimum per installment:** with `n > 1` and `amount < n × 1.00` → field error on installments "Con {n} cuotas el
  monto mínimo es $ {n},00" / "With {n} installments the minimum amount is $ {n}.00" (mirrors 422
  `AMOUNT_TOO_LOW_FOR_INSTALLMENTS`).
- "Continuar" is enabled only with a valid form.

### Step 2: confirmation
Summary: merchant (name + category), amount, installments and installment amount (with the last-installment note),
"Se factura a partir del resumen que cierra el {nextClosingAt}" / English equivalent, available credit after the
purchase is **not** shown (it would need arithmetic). "Confirmar" sends the POST (disabled while in flight, no double
submit); "Volver" goes back keeping the values.

### Step 3: result
201 → a success panel with the purchase **as returned by the API**: merchant, amount, date, and the installment rows
(number, amount; "Se factura en el resumen N" when `statementNumber` is present, "Pendiente de facturar" otherwise).
Actions: "Ver mi tarjeta" / "View my card" → `/cards?tab=purchases` and "Otra compra" / "Another purchase" (empty form).
Focus moves to the success heading.

Errors (stay on step 2 or go back to step 1 with the field error): `MERCHANT_NOT_FOUND` on the merchant,
`INSTALLMENTS_NOT_OFFERED` / `AMOUNT_TOO_LOW_FOR_INSTALLMENTS` on installments, `INSUFFICIENT_CREDIT` on the amount,
`CARD_BLOCKED` → the blocked banner (and the card is reloaded), `VALIDATION_ERROR` per field, `CARD_NOT_FOUND` →
redirect to `/cards`.

## Statement detail (`/cards/statements/:number`)
Header: number, period (`periodStart` – `closingAt`), due date, previous balance, payments (shown as negative),
interest, charges, **total balance** (emphasised), minimum payment. If it is the last statement (same number as
`card.lastStatement.number`): its chip and outstanding as on the home, and "Pagar" when outstanding > 0.
**Lines** ordered by date as the API returns them:
- `INSTALLMENT`: date, merchant name, translated category icon/label, "Cuota 2 de 3" / "Installment 2 of 3" (or "1 pago"
  when `installments = 1`), amount.
- `PAYMENT`: date, "Pago recibido" / "Payment received", amount shown as negative (credit tone), link to
  `/cards/payments/:paymentId`.
- `INTEREST`: date, "Intereses de financiación" / "Financing interest", amount.
Desktop: table; mobile: compact rows without horizontal scroll. No lines → "Sin movimientos en este período" / "No
activity in this period". 404 `STATEMENT_NOT_FOUND` → "No encontramos ese resumen" + link to `/cards?tab=statements`.

## Pay (`/cards/pay`) — D-017-04
On load: card detail, `GET /api/accounts` and `GET /payments?page=0&size=1`.
- **Nothing to pay** (`lastStatement` null or outstanding `0.00`): no form; message "No tenés saldo para pagar" / "You
  have nothing to pay" + link to the card.
- **Payment in progress:** if the newest payment is `PENDING`, no form; message "Ya tenés un pago en proceso" / "You
  already have a payment in progress" + "Ver pago" → its detail. A 409 `PAYMENT_IN_PROGRESS` from the POST shows the
  same message (with "Ver pago" if the list now has a PENDING one).

### Step 1: form
- Context: statement number, due date, total balance, outstanding, minimum, and the blocked banner if `BLOCKED`.
- **What to pay** (radio group, keyboard accessible, each option with its amount):
  - "Saldo total" / "Total balance": `outstanding`. Default selection.
  - "Pago mínimo" / "Minimum payment": `remainingMinimum = min(outstanding, max(0, minimumPayment − paidSinceClosing))`
    (cents arithmetic). Shown only when `minimumCovered` is false and `remainingMinimum > 0`.
  - "Otro monto" / "Other amount": enables an amount input (same component), required, `0.01 ≤ amount ≤ outstanding`
    (field error "No puede superar el saldo a pagar" / "Cannot exceed the amount due").
  When total and minimum are equal, only "Saldo total" and "Otro monto" are shown.
- **Account:** select with the user's **ARS accounts only** (type, currency, grouped number, available balance). No ARS
  account → inline message and "Continuar" disabled. Preselected from `?account=<number>` when valid and ARS. If the
  chosen account's available balance is below the amount, a non-blocking warning "El saldo de la cuenta puede no
  alcanzar" / "The account balance may not be enough" (the backend decides).
- "Continuar" is enabled only with a valid form.

### Step 2: confirmation
Summary: what is paid (option label), amount, account, statement number and due date. "Confirmar" sends the POST
(disabled while in flight, no double submit); "Volver" keeps the values. 202 → `/cards/payments/:id`. Errors:
`ACCOUNT_NOT_FOUND` / `CURRENCY_NOT_SUPPORTED` on the account, `PAYMENT_EXCEEDS_BALANCE` on the amount (and the card is
reloaded, the outstanding may have changed), `NOTHING_TO_PAY` → the nothing-to-pay message, `PAYMENT_IN_PROGRESS` as
above, `VALIDATION_ERROR` per field.

## Payment detail (`/cards/payments/:id`)
Status chip: `PENDING` "Procesando…" / "Processing…", `COMPLETED` "Acreditado" / "Completed", `FAILED` "Rechazado" /
"Rejected", `REQUIRES_ATTENTION` "En revisión" / "Under review". Amount, account, created at, completed at when present.
- `COMPLETED`: "¡Listo! Registramos tu pago." + link "Ver mi tarjeta". If the card was `BLOCKED` and is now `ACTIVE`,
  "Tu tarjeta ya está habilitada para compras" / "Your card can be used for purchases again".
- `FAILED`: readable reason from the existing failure-reason map (`INSUFFICIENT_FUNDS`, …) + "Intentar de nuevo" →
  `/cards/pay?account=<number>`.
- `REQUIRES_ATTENTION`: neutral message as in payments/loans.
- **Polling:** while `PENDING`, poll every 1 s for at most 30 s (as `/transfers/:id`); then stop and show "Actualizar".
  Changes announced with `aria-live="polite"`.
- 404 `CARD_PAYMENT_NOT_FOUND` → "No encontramos ese pago" + link to the card.

## Money arithmetic in the frontend (D-017-06)
Only two calculations are allowed, both in one small pure helper of the feature (unit-tested), working on **integer
cents parsed from the API / input strings** (`BigInt` or safe integers; never `parseFloat`, `Number` on decimals or
floating point division of money):
1. **Installment preview**, the SPEC-016 split: `share = roundHalfEven(cents / n)`, installments 1..n−1 = `share`, the
   last = `cents − (n−1) × share`. It must match the SPEC-016 examples exactly (`1000.00`/3 → `333.33` ×2 + `333.34`;
   `100.00`/6 → `16.67` ×5 + `16.65`; `500.00`/12 → `41.67` ×11 + `41.63`; `250.00`/1 → `250.00`). It is a preview: the
   result screen shows the rows from the API.
2. **Remaining minimum** for the pay form, as written above.
Comparisons (amount vs available credit, vs outstanding, vs `n × 1.00`) also use cents. Everything else is shown as the
API sends it.

## Changes in existing screens
- **Navigation** (D-017-01): eighth side-nav item; "Tarjetas" in the "Más" menu.
- **Entry type label** (account ledger, movements list, movements type filter): `CARD_PAYMENT` "Pago de tarjeta" /
  "Card payment". The ledger description from the backend is shown as is.
- **Movements** (`/movements`): a movement with `cardPaymentId` shows a link "Ver pago" / "View payment" to
  `/cards/payments/:cardPaymentId` (like the other links).

## i18n (SPEC-009 rules)
- Keys under `cards.*` (and `layout.nav.cards`, `accounts.entryType.CARD_PAYMENT`, the eight merchant categories under
  `cards.category.*`), in **both** `en.json` and `es.json`; the parity test keeps passing. Merchant names are never
  translated.
- Plural forms for installments ("1 pago", "3 cuotas").
- New `errorCode`s in both files (only those not already there): `ARS_ACCOUNT_REQUIRED`, `CARD_ALREADY_EXISTS`,
  `CARD_NOT_FOUND`, `MERCHANT_NOT_FOUND`, `INSTALLMENTS_NOT_OFFERED`, `AMOUNT_TOO_LOW_FOR_INSTALLMENTS`, `CARD_BLOCKED`,
  `INSUFFICIENT_CREDIT`, `STATEMENT_NOT_FOUND`, `PAYMENT_IN_PROGRESS`, `NOTHING_TO_PAY`, `PAYMENT_EXCEEDS_BALANCE`,
  `CARD_PAYMENT_NOT_FOUND`, `CURRENCY_NOT_SUPPORTED`, `ACCOUNT_NOT_FOUND`; the "every errorCode has a message" test
  includes them.
- No hard-coded user-facing text (reviewer MAJOR).

## Unit tests (angular-dev)
- Cards service: requests and params of every endpoint; `cardId` cache cleared on logout.
- Money helper: the four split examples, odd cents, HALF_EVEN ties, remaining minimum (covered, partly paid, capped by
  outstanding), cents comparisons; no floating point.
- Request page: 201, `ARS_ACCOUNT_REQUIRED`, 409.
- Home: drawn card with accessible name, figures, last-statement block for `null` and each chip, "Pagar" only with
  outstanding > 0, BLOCKED banner + disabled "Nueva compra" with reason, tabs with query param, both lists (rendering,
  empty, error, pagination).
- Purchase: merchants and categories, available-credit and per-installment minimum validation, installment preview,
  confirmation, no double submit, result rows from the API, each `errorCode` mapped, blocked card without form.
- Statement detail: header, the three line types, payment link, empty lines, 404.
- Pay: nothing-to-pay, payment-in-progress (on load and on 409), options (minimum hidden when covered or equal to the
  total), other-amount validation, ARS-only accounts, low-balance warning, confirmation, errors mapped.
- Payment detail: chips, polling start/stop and 30 s cap, FAILED reason + retry link, unblocked message, 404.
- Navigation (eight side-nav items, "Tarjetas" in the "Más" menu, highlight on `/cards/...`), the `CARD_PAYMENT`
  label, filter option and movements link.

## Acceptance criteria
- AC-017-01 "Tarjetas" in the side navigation and in the mobile "Más" menu, with the active highlight.
- AC-017-02 Without a card the user can request one; `ARS_ACCOUNT_REQUIRED` and 409 handled.
- AC-017-03 The card home shows the drawn card (`•••• last4`, status), limit, available, debt, unbilled, next closing
  and the last statement block with the right chip (or the first-closing message).
- AC-017-04 A purchase goes form → confirmation → result; the POST is sent once, from the confirmation only; the
  installment preview matches the SPEC-016 split; the result shows the rows from the API.
- AC-017-05 Purchase validation in the form (available credit, minimum per installment) and every backend 422 on the
  right field.
- AC-017-06 BLOCKED: banner with "Pagar ahora", "Nueva compra" disabled with a visible reason, no purchase form.
- AC-017-07 Purchases and statements tabs, paginated, with the query param; statement detail with its three line types.
- AC-017-08 Pay: total / minimum / other with the right amounts and rules, ARS accounts only, nothing-to-pay and
  payment-in-progress handled; 202 opens the detail, which goes from "Procesando…" to "Acreditado" (or "Rechazado"
  with the reason) by polling.
- AC-017-09 Ledger and movements show "Pago de tarjeta"; the filter offers it; a card payment movement links to its
  detail.
- AC-017-10 No floating point on money: the only arithmetic is the cents helper (D-017-06), unit-tested.
- AC-017-11 Loading, empty and error states on every new screen; 404s handled.
- AC-017-12 Everything in English and Spanish, switching language live (SPEC-009); parity and errorCode tests pass.
- AC-017-13 No horizontal scroll at 360, 768 and 1280 px; the drawn card fits at 360 px; cards on mobile for lists.
- AC-017-14 Whole flow usable with the keyboard; visible labels; previews and status changes announced with
  `aria-live="polite"`; AA contrast on the drawn card.
- AC-017-15 `npm test` and `npm run build` pass within the current budget (the feature is lazy-loaded); no new
  dependencies in `package.json`.
- AC-017-16 ui-reviewer and spring-reviewer verdicts APPROVED.

## Manual check (ui-reviewer, documented in the PR)
Whole stack with cards-service in the `dev` profile (a statement every 30 minutes, due 10 minutes later): request the
card, make a purchase of `1000.00` in 3 (preview `333.33` / `333.34`), see it in the purchases tab; a purchase above the
available credit is rejected in the form. Optional (takes 30+ minutes): after the first closing, see the statement and
its lines, pay the minimum, see the payment go to "Acreditado" and the "Pago de tarjeta" movement with its link.

## Out of scope
Card PIN, freezing the card, more than one card, USD, cancelling a purchase, PDF statements, a payments history tab
(the payments appear in the statement lines and in movements), changing the limit, backend changes.

## Decisions (approved by the human, 2026-12-19)
- D-017-01 Navigation: "Tarjetas" is the eighth side-nav item; on mobile it goes in the "Más" menu after Préstamos.
- D-017-02 Home: a drawn card with the masked number and status, the figures (limit, available, debt), the last
  statement (total, minimum, due date) with "Pagar", and tabs Compras | Resúmenes.
- D-017-03 Purchase: form (merchant, amount, 1/3/6/12 with the installment amount shown live) → confirmation → result
  with the installment rows.
- D-017-04 Payment: radio Total / Mínimo / Otro monto + ARS account → confirmation → detail with polling.
- D-017-05 BLOCKED: red banner explaining why, with "Pagar ahora"; "Nueva compra" disabled with the reason.
- D-017-06 (coordinator, to confirm) The live installment preview and the remaining minimum are computed in the
  frontend with exact integer-cent arithmetic, because SPEC-016 has no quote endpoint and the minimum left to pay is
  not in the card body; the installment options 1/3/6/12 are a frontend constant for the same reason.
