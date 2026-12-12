# SPEC-007 – frontend: unified statement ("Movimientos")

Depends on: SPEC-005 (frontend), SPEC-006 (movements-service, through the gateway). Folder `frontend/`.
**`docs/UI-GUIDELINES.md` is part of this spec**, as in SPEC-005. No new npm dependencies.

## Goal
One screen with every money movement of the user across all their accounts: filters by account, dates and type, totals
per currency for the period, and, for transfers, the other account and how the transfer ended. It uses only
`GET /api/movements`, `GET /api/movements/summary` (SPEC-006) and `GET /api/accounts` (SPEC-003, for the account filter).

## Route and navigation
- New private route `/movements`, lazy-loaded, in `features/movements/`.
- New navigation item **"Movimientos"** (Material Symbol `receipt_long`), between "Cuentas" and "Transferencias", in the
  side navigation and in the bottom navigation (see Q-2).
- Account detail (`/accounts/:number`) gets a link **"Ver todos los movimientos"** → `/movements?account=<number>`. Its
  ledger stays as it is (see Q-3).

## Filters
| Filter | Control | URL query param | Sent to the API as |
|---|---|---|---|
| Account | select: "Todas las cuentas" + the user's accounts (type, currency, grouped number) | `account` | `accountNumber` |
| Period | date range picker (`mat-date-range-input`, `provideNativeDateAdapter`, `es-AR`, max = today) plus presets "Últimos 7 días", "Últimos 30 días", "Este mes", "Mes anterior" | `from`, `to` as local dates `YYYY-MM-DD` | `from`, `to` as UTC instants (see below) |
| Type | multi-select with the entry labels already used in the app ("Depósito", "Extracción", "Transferencia enviada", "Transferencia recibida", "Devolución de transferencia") | `type` (repeatable) | `entryType` (repeatable) |

- The filters live in the **URL**: reloading, sharing the link or going back keeps them. Changing a filter replaces the
  URL (no history entry per keystroke) and goes back to the first page.
- Default when the URL has no period: **the last 30 days including today** (see Q-1).
- "Limpiar filtros" resets to the default.
- An `account` in the URL that the API answers with 404 `ACCOUNT_NOT_FOUND` → message "No encontramos esa cuenta"
  and the account filter goes back to "Todas las cuentas". Malformed URL params (bad date, unknown type, `from` > `to`)
  are ignored and replaced by the default; no request with them is sent.

### Local days → UTC instants (D-006-02)
The backend only takes UTC instants and a half-open range `[from, to)`. The frontend owns the conversion, in **one pure
function** in `features/movements/` (e.g. `toUtcRange(fromDay, toDay)`), with unit tests:
- `from` = 00:00 **local time of the browser** of the first day, as `toISOString()`.
- `to` = 00:00 local time of the **day after** the last day, as `toISOString()` (so the whole last day is included).
- Example in Argentina (UTC−3): 01/12/2026 to 12/12/2026 → `from=2026-12-01T03:00:00.000Z`, `to=2026-12-13T03:00:00.000Z`.
- No time zone is hard-coded: the browser's zone is used. No date arithmetic on strings and no new date library.

## Summary
Above the list, one card per currency from `GET /api/movements/summary` with the same filters: **Ingresos**
(credits), **Egresos** (debits), **Neto** (with sign and color: green positive, red negative, plus `+`/`−`), and the
number of movements. ARS first, then USD; only currencies with movements. Amounts through the shared money pipe.
No arithmetic on amounts in the frontend: the numbers are shown as the API returns them.

## List
Newest first, paginated like the other lists of the app (page size 20, `mat-paginator` with 20 / 50 / 100).
Each movement shows:
- Date and time in local time (`12/12/2026 14:03`).
- Account: type and currency label ("Caja de ahorro ARS") and the grouped account number. If `accountType` is `null`
  (read model still catching up), only the grouped number.
- The entry label and the `description` when there is one.
- Amount with sign and color by `direction` (`+ $ 1.500,00` green for `CREDIT`, `− $ 150,00` red for `DEBIT`), right-aligned
  on desktop. The balance after the movement (`balanceAfter`) in a secondary style.
- For transfers (`transfer` not null): the counterparty account ("A 0000 000 002" for `TRANSFER_OUT`, "De 0000 000 001"
  for `TRANSFER_IN`, "Devolución de la transferencia a …" for `TRANSFER_REVERSAL`), or "Procesando…" while the counterparty is
  `null`; the status chip (`IN_PROGRESS` "Procesando…", `COMPLETED` "Completada", `FAILED` "Fallida"), reusing
  `transfer-status-chip` with the new `IN_PROGRESS` value; and a link to `/transfers/:transferId`.
- Desktop: table. Mobile (≤ 768 px): cards. Same data in both.

## States (UI-GUIDELINES)
- Loading: skeleton rows for the list and the summary; filters stay usable.
- Empty with the default period: "Todavía no tenés movimientos" + "Ir a mis cuentas". Empty with filters: "No hay
  movimientos con estos filtros" + "Limpiar filtros".
- Error: readable message from the `errorCode` map + "Reintentar". The list and the summary fail independently (the list
  can be shown without the summary).
- An **"Actualizar"** button reloads list and summary: the statement is eventually consistent (it can lag about a second
  behind a deposit or a transfer).

## Unit tests (angular-dev)
- `toUtcRange`: start and end of day, a range of one day, month and year boundaries.
- Movements service: query params (repeated `entryType`, optional params left out, paging).
- URL ↔ filters: reading valid and malformed params, default period, "Limpiar filtros".
- Component: summary and list rendering (sign, color class, counterparty text per entry type, `accountType` null,
  `IN_PROGRESS`), empty and error states, `ACCOUNT_NOT_FOUND` handling.

## Acceptance criteria
- AC-007-01 "Movimientos" in the navigation (desktop and mobile) opens `/movements` with the last 30 days of every account,
  newest first.
- AC-007-02 Movements of every account of the user appear in one list; each shows date/time local, account, label,
  description, signed and colored amount and balance after.
- AC-007-03 Filters by account, period (picker and presets) and type change list and summary together; they are kept in
  the URL and survive a reload and the back button.
- AC-007-04 The request sends `from`/`to` as UTC instants of local midnights, the end being the day after the last day
  (`toUtcRange` unit tests; checked in the network panel by ui-reviewer).
- AC-007-05 Summary per currency (Ingresos, Egresos, Neto, count) matches the API; ARS and USD are never mixed.
- AC-007-06 Transfer movements show the counterparty, the status chip and a link to the transfer; `IN_PROGRESS` shows
  "Procesando…".
- AC-007-07 "Ver todos los movimientos" on the account detail opens `/movements` filtered by that account.
- AC-007-08 Loading, empty (with and without filters) and error states as described; list and summary fail independently.
- AC-007-09 Unknown account in the URL → "No encontramos esa cuenta" and the filter is reset; malformed params fall back
  to the default without a request with them.
- AC-007-10 No horizontal scroll at 360, 768 and 1280 px; cards on mobile.
- AC-007-11 Filters, paginator and links usable with the keyboard only; the date range picker has visible labels;
  list updates announced with `aria-live="polite"`.
- AC-007-12 `npm test` and `npm run build` pass; no new dependencies in `package.json`.
- AC-007-13 ui-reviewer verdict APPROVED (and spring-reviewer for the code, as in the frontend workflow).

## Out of scope
Export (CSV/PDF), text search, printing, charts, infinite scroll, changes to the backend.

## Open questions for the human
- Q-1 **Default period.** Recommendation: last 30 days including today (what home banking apps usually show; the list is
  never huge). Alternatives: the current month; or no period (everything).
- Q-2 **Navigation.** Recommendation: a fourth item "Movimientos" between "Cuentas" and "Transferencias" (the bottom bar
  still fits at 360 px with 4 items). Alternative: no new item, only reachable from the accounts screen.
- Q-3 **Account detail ledger.** Recommendation: keep it (it comes from accounts-service, the source of truth, and is
  always up to date) and add the "Ver todos los movimientos" link. Alternative: replace it with the movements list
  filtered by that account (one list component less, but eventually consistent right after a deposit).
