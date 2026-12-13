# UI guidelines (frontend)

The reference for `angular-dev` when building and for `ui-reviewer` when judging. "Looks nice" is not a criterion:
every finding must point to a rule in this file (or to an obvious usability problem with a concrete user impact).

## Visual identity
- **Angular Material 3** with one custom theme (`frontend/src/styles/_theme.scss`). No other component library.
- Colors (Material theme tokens, never hex values inside components):
  - Primary: deep blue (`#1F4E8C` as seed). Used for main actions and the app bar.
  - Credits/positive amounts: green; debits/negative amounts: red. Never color as the only signal (also a `+` / `−` sign).
  - Errors: theme `error` color. Warnings: amber.
- Typography: Roboto (Material default). Amounts and account numbers use tabular figures (`font-variant-numeric: tabular-nums`).
- Spacing on an 8 px grid (8, 16, 24, 32). No magic numbers.
- Icons: Material Symbols only.

## Layout
- App bar (logo/name, user name, logout) + side navigation on desktop, bottom/drawer navigation on mobile.
- Content max width 1200 px, centered. One primary action per screen, visually dominant.
- Must work at **360 px** (mobile), **768 px** (tablet) and **1280 px** (desktop): no horizontal scroll, no cut text,
  tables become cards/lists on mobile.

## Money and data
Formats follow the active language (SPEC-009), never a fixed locale:

| | Spanish (`es`) | English (`en`) |
|---|---|---|
| Amount ARS | `$ 1.500,50` | `ARS 1,500.50` |
| Amount USD | `US$ 100,00` | `USD 100.00` |
| Date + time | `07/12/2026 10:35` | `Dec 7, 2026, 10:35 AM` |
| Date input | day/month/year | month/day/year |
| Amount input decimal separator | `,` | `.` |

- Always 2 decimals. Right-aligned in tables.
- Account numbers shown grouped for readability (`0000 001 234`), copyable with one click.
- Dates always in the user's local time.
- Balance on the accounts screen is the most prominent element of each account card.

## States (every screen that loads data)
- **Loading:** skeletons or a progress bar, never a blank screen. Buttons show a spinner and are disabled while submitting
  (no double submit — critical for money operations).
- **Empty:** message + the action that fixes it (e.g. "Todavía no tenés transferencias" / "You have no transfers yet" +
  "Nueva transferencia" / "New transfer").
- **Error:** readable message in the active language from the `errorCode` (never the backend `title`/`detail`, raw JSON or
  technical text); retry when it makes sense.
- **Success:** snackbar confirmation for quick actions; result screen for transfers.

## Banking-specific flows
- **Transfer = 3 steps:** form → **confirmation** (source, destination, amount, description, "Confirmar") → status screen.
  Nothing is sent before "Confirmar".
- Show the available balance of the selected source account while typing the amount; warn before submitting if the amount
  is greater than the balance.
- Withdrawals and transfers show the amount and currency in the confirm button: "Transferir $ 1.500,00" / "Transfer ARS 1,500.00".
- Transfer status: `PENDING` "Procesando…" with progress indicator; `COMPLETED` success screen; `FAILED` reason in plain
  language ("Saldo insuficiente" / "Insufficient funds") and what to do next.
- Session expired (401) → message "Tu sesión expiró" / "Your session expired" on the login screen, not a silent redirect.

## Forms
- Every field has a visible label (not only a placeholder). Required fields marked.
- Validation on blur and on submit, message under the field. Backend field errors shown on the same field.
- Amount inputs: numeric keyboard on mobile (`inputmode="decimal"`), decimal separator of the active language (`,` in
  Spanish, `.` in English), max 2 decimals.
- Password fields with show/hide toggle.

## Accessibility (WCAG 2.1 AA)
- Text contrast ≥ 4.5:1 (≥ 3:1 for large text and UI components).
- Everything usable with keyboard only; visible focus; logical tab order; dialogs trap focus and close with Esc.
- Icon-only buttons have `aria-label`. Form errors are announced (`aria-live` / `mat-error`).
- Status changes (transfer processing → completed) announced with `aria-live="polite"`.
- Touch targets ≥ 44×44 px on mobile.

## Copy
Two languages (SPEC-009): English (`en`) and Spanish (`es`). Initial language from the browser (`es*` → Spanish, anything
else → English); the ES/EN selector in the app bar wins and is saved in the browser. Switching never reloads the page.
- Spanish (Argentina), voseo, short and direct: "Ingresá el monto", "Tu transferencia se acreditó".
- English: plain and direct, second person, no jargon: "Enter the amount", "Your transfer was completed".
- Same name for the same thing everywhere, in each language ("Caja de ahorro" / "Savings account", "Cuenta corriente" /
  "Checking account", "Transferencia" / "Transfer").
- **No hard-coded user-facing text** in templates or components: every text (including `aria-label`, tooltips, snackbars,
  validation messages) comes from `frontend/public/assets/i18n/{en,es}.json`. A hard-coded text is a MAJOR finding.
