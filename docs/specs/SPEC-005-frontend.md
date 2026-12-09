# SPEC-005 – Angular frontend

Depends on: SPEC-001 to 004 (talks only to the gateway). Folder `frontend/`. Dev server port 4200.
**`docs/UI-GUIDELINES.md` is part of this spec**: visual design, states, accessibility and banking flows must follow it.

## Stack
Angular latest stable, standalone components, signals, new control flow (`@if`, `@for`), reactive forms,
Angular Material, `HttpClient` with functional interceptors. Gateway URL from `environment.ts` (`http://localhost:8088`).
Created with the Angular CLI (routing, SCSS) inside the existing `frontend/` folder, keeping `frontend/CLAUDE.md`.
If `ng new` refuses a non-empty folder, generate it in a temporary folder and move the files in.

## Screens
| Route | Content |
|---|---|
| `/register` | Register form (email, full name, DNI, password) with the same validations as SPEC-001; shows 409 errors on the right field |
| `/login` | Login form; generic error message on 401 |
| `/accounts` | List of the user's accounts (number, type, currency, balance). Button "Open account" (type + currency) |
| `/accounts/:number` | Account detail + paginated ledger. Deposit and withdrawal dialogs |
| `/transfers/new` | Step 1: source (user's accounts, with available balance), destination account number, amount, description. Step 2: confirmation. Only "Confirmar" sends the POST |
| `/transfers/:id` | Transfer status. Polls `GET /api/transfers/{id}` every 1 s until a final state (max 30 s), then shows result |
| `/transfers` | Paginated list of sent and received transfers |

## Behaviour
- Token kept in memory and `sessionStorage` (survives reload, cleared when the tab closes). Interceptor adds
  `Authorization: Bearer`. Any 401 → clear session and go to `/login`. Route guard for all private routes.
- Amounts are sent as strings with 2 decimals; inputs reject more than 2 decimals. Format amounts with currency
  (`$ 1.500,50` for ARS, `US$ 100,00` for USD — locale `es-AR`).
- `ProblemDetail` errors shown with a readable message per `errorCode`; field errors shown next to the field.
- After a transfer POST (202), navigate to `/transfers/:id`. Show `PENDING` as "Procesando…".
- UI texts in Spanish.

## Acceptance criteria
- AC-005-01 A new user can register, log in and see the ARS savings account created automatically.
- AC-005-02 Private routes redirect to `/login` without a session; logout clears the session.
- AC-005-03 Open account, deposit and withdraw update the balance shown without reloading the page.
- AC-005-04 A transfer shows "Procesando…" and then "Completada" or the failure reason ("Saldo insuficiente", ...).
- AC-005-05 Validation errors from the backend appear next to the right field.
- AC-005-06 `ng test` passes; services and interceptors have unit tests; `ng build` has no errors.
- AC-005-07 A transfer is only sent after the confirmation step; submit buttons can't be pressed twice while a request is in flight.
- AC-005-08 All screens work without horizontal scroll at 360, 768 and 1280 px.
- AC-005-09 The transfer flow can be completed with the keyboard only.
- AC-005-10 Every data screen has loading, empty and error states as described in UI-GUIDELINES.md.
- AC-005-11 ui-reviewer verdict APPROVED.

## Out of scope
E2E tests (Playwright, later with a dedicated tester agent), i18n, dark mode, mobile-specific layouts.
