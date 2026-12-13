# SPEC-009 – frontend: English and Spanish (i18n)

Depends on: SPEC-005 and SPEC-007 (frontend). Folder `frontend/`. **`docs/UI-GUIDELINES.md` is part of this spec.**
New npm dependency approved by the human: **Transloco** (`@jsverse/transloco`, a version compatible with the installed
Angular 19). No other new dependency.
Where SPEC-005 and SPEC-007 quote Spanish texts or the `es-AR` format, those are now the `es` translations and formats;
this spec adds `en` and wins over them on language and formatting.

## Goal
The homebanking can be used in **English (`en`)** and **Spanish (`es`, Argentina, voseo)**. The user picks the language
in the app bar; the choice is kept in the browser and changes every text, number and date at once, without reloading.

## Survey (state before this spec)
- **Backend:** every `ProblemDetail` `title`/`detail` is already in English (the `GlobalExceptionHandler` of the four
  services: `"Validation error"` or the HTTP reason phrase; the gateway's `ProblemResponses`: `"Unauthorized"`,
  `"Service Unavailable"`). No Spanish text is returned by any service. **The backend is out of scope**: no Java change.
- **Frontend:** every user-facing text is Spanish and hard-coded, in about 27 files (≈ 220 texts):

| Folder / file | What is there today |
|---|---|
| `core/errors/error-messages.ts` | `errorCode` → message (15 codes), transfer failure reason, per-field backend errors (8 fields), defaults |
| `core/i18n/spanish-intl.ts` | Material paginator and stepper texts (Spanish only) |
| `core/layout/shell.component.ts` | app bar, navigation items, logout, skip link |
| `core/auth/error.interceptor.ts`, `session-expired.service.ts` | "Tu sesión expiró" and similar |
| `features/auth/pages/login`, `register` | titles, labels, validation messages, buttons, links |
| `features/accounts/account-labels.ts` | account type, entry type and currency labels |
| `features/accounts/pages/account-list`, `account-detail` | titles, empty states, table headers, actions |
| `features/accounts/dialogs/open-account`, `money-movement` | dialog titles, labels, validation, buttons, snackbars |
| `features/transfers/pages/new-transfer` | stepper labels, form labels, validation, confirmation, "Transferir $ …" |
| `features/transfers/pages/transfer-status`, `transfer-list` | status texts, next steps, table headers, empty state |
| `features/movements/*` | filters, presets, summary, table, `movement-presentation.ts` ("A …", "De …"), `es-ar-date-adapter.ts` |
| `shared/components/*` | status chip labels, empty/error state defaults, "Copiar número de cuenta" |
| `shared/pipes/money.pipe.ts` | hard-coded `es-AR` |
| templates `date: 'dd/MM/yyyy HH:mm'` | fixed date format (account detail, movements) |
| `app.config.ts` | `LOCALE_ID` fixed to `es-AR` |
| `src/index.html` | `<html lang="es">`, boot loader "Cargando…" |

## Language selection
- Supported languages: `en`, `es`. Nothing else.
- **Initial language**, in this order:
  1. the value saved in `localStorage` (key `hb.lang`), if it is `en` or `es`;
  2. otherwise `navigator.language`: if it starts with `es` (case-insensitive) → `es`; anything else → `en`.
  Examples: `es-AR` → es, `es` → es, `en-US` → en, `fr` → en, empty/undefined → en.
- **No detection by IP** or by any request to a server.
- **Selector** in the app bar, visible on every screen including login and register (which have no app bar today: they
  get the same selector in a corner of the page). Shows `ES` / `EN`, current one marked; keyboard usable, with an
  accessible name ("Language" / "Idioma") and `aria-pressed` or equivalent on the current one.
- Choosing a language: saves it in `localStorage` (it wins over the browser from then on), changes the active language
  **without reloading** (forms keep what was typed), and sets `<html lang>` to `en` or `es`.
- One service owns this: `core/i18n/language.service.ts` (detection, persistence, `<html lang>`, active language as a
  signal or observable). Components never read `localStorage` or `navigator.language` for this.

## Translations (Transloco)
- Files: `frontend/public/assets/i18n/en.json` and `frontend/public/assets/i18n/es.json` (served at `/assets/i18n/*.json`).
  Loaded with Transloco's HTTP loader. Fallback language `en`; a missing key must never show a raw key in production:
  the parity test below prevents it.
- **Hierarchical keys by feature**, lowerCamelCase segments; `errors` uses the backend codes as they are:

| Prefix | Examples |
|---|---|
| `common.*` | `common.actions.retry`, `common.actions.cancel`, `common.loading`, `common.language.label` |
| `layout.*` | `layout.nav.accounts`, `layout.nav.movements`, `layout.nav.transfers`, `layout.logout`, `layout.skipLink` |
| `auth.login.*`, `auth.register.*`, `auth.session.*` | `auth.login.title`, `auth.login.submit`, `auth.session.expired` |
| `accounts.*` | `accounts.list.title`, `accounts.type.CAJA_AHORRO`, `accounts.entryType.WITHDRAWAL`, `accounts.currency.USD`, `accounts.openDialog.submit`, `accounts.moneyDialog.depositTitle` |
| `transfers.*` | `transfers.new.title`, `transfers.form.amount.label`, `transfers.confirm.button` (with param `{{amount}}`), `transfers.status.COMPLETED`, `transfers.list.empty` |
| `movements.*` | `movements.filters.presets.last7Days`, `movements.summary.net`, `movements.counterparty.to` (param `{{account}}`) |
| `shared.*` | `shared.accountNumber.copy`, `shared.statusChip.IN_PROGRESS` |
| `material.*` | `material.paginator.nextPage`, `material.paginator.range` (params), `material.stepper.optional` |
| `validation.*` | `validation.required`, `validation.amountFormat`, `validation.amountTooLarge`, `validation.email` |
| `errors.*` | `errors.INSUFFICIENT_FUNDS`, `errors.default`, `errors.field.amount`, `errors.field.default`, `errors.transfer.default` |

- Interpolation with Transloco params (`{{amount}}`), never string concatenation of translated pieces.
- **No user-facing text hard-coded** in a template or in a component/service/pipe: labels, buttons, headings,
  placeholders, `aria-label`s, `matTooltip`s, snackbar texts, validation messages, Material intl texts and default inputs
  of shared components. Allowed literals: the language codes `ES`/`EN` in the selector, currency codes, symbols (`$`, `−`, `+`)
  and product name "Homebanking".
- Enum → label maps (`account-labels.ts`, status chip, entry types) become maps to **keys**.
- `core/errors/error-messages.ts` stays the single place that maps `errorCode` → **key** (`errors.<CODE>`, falling back
  to `errors.default`). The backend `title`/`detail` are never shown to the user.

### errorCode list (all must exist in both files)
`VALIDATION_ERROR`, `UNAUTHORIZED`, `NOT_FOUND`, `USER_NOT_FOUND`, `ACCOUNT_NOT_FOUND`, `DESTINATION_NOT_FOUND`,
`TRANSFER_NOT_FOUND`, `EMAIL_ALREADY_EXISTS`, `DNI_ALREADY_EXISTS`, `ACCOUNT_ALREADY_EXISTS`, `INSUFFICIENT_FUNDS`,
`SAME_ACCOUNT`, `CURRENCY_MISMATCH`, `NOT_ACCOUNT_OWNER`, `SERVICE_UNAVAILABLE` (the current front table) plus the generic
ones the services return: `BAD_REQUEST`, `METHOD_NOT_ALLOWED`, `NOT_ACCEPTABLE`, `UNSUPPORTED_MEDIA_TYPE`,
`INTERNAL_ERROR`. They live in one exported constant (e.g. `KNOWN_ERROR_CODES` in `core/errors/`) used by the mapping
and by the tests.

## Formats
Formatting follows the **active language**, not `LOCALE_ID` (which cannot change at runtime). Pipes that format must
update when the language changes (pure pipes with the language as an argument, or impure/signal-based pipes).

| | `es` | `en` |
|---|---|---|
| Amount ARS | `$ 1.500,50` | `ARS 1,500.50` |
| Amount USD | `US$ 100,00` | `USD 100.00` |
| Date + time (local time) | `12/12/2026 22:30` | `Dec 12, 2026, 10:30 PM` |
| Date only (date picker input) | `12/12/2026` (day/month/year) | `12/12/2026` read as **month/day/year** (`en-US`) |
| Amount input decimal separator | `,` | `.` |

- Always 2 decimals; the space between currency and number is a non-breaking space; tabular figures as today.
- `shared/pipes/money.pipe.ts`: `es` → `es-AR` (as today); `en` → `en-US` with the currency **code** before the number.
- A shared date-time pipe (e.g. `shared/pipes/date-time.pipe.ts`) replaces every `date: 'dd/MM/yyyy HH:mm'`.
  Register `es-AR` and `en-US` locale data.
- The Material date adapter of the movements filters follows the language (`es` keeps today's dd/mm/yyyy and Monday
  as first day; `en` uses `en-US` and Sunday), and the date picker texts (`MatDatepickerIntl`) are translated.
- **Amount input:** in `es` the decimal separator is `,`; in `en` it is `.`. No thousands separators in either.
  Typing the other separator is a validation error with a message that says which separator to use
  (`validation.amountFormat`). What is sent to the API does not change: a string with `.` and 2 decimals.
  Changing the language while an amount is typed revalidates the field.
- The amount placeholder/hint shows the right example (`0,00` / `0.00`).

## Copy
- Spanish: Argentina, **voseo**, short and direct (as today: existing Spanish texts move to `es.json` unchanged,
  except obvious typos).
- English: plain and direct, second person, no banking jargon. "Savings account" (`CAJA_AHORRO`), "Checking account"
  (`CUENTA_CORRIENTE`), "Transfer", "Deposit", "Withdrawal", "Movements". Same name for the same thing everywhere.

## Folders to migrate
Everything in the survey table, i.e. `core/` (errors, i18n, layout, auth), `features/auth`, `features/accounts`,
`features/transfers`, `features/movements`, `shared/`, `app.config.ts`, `src/index.html`. The Spanish-only
`core/i18n/spanish-intl.ts` becomes language-aware intl classes reading the translations (paginator, stepper, date picker).
`src/index.html`: the boot loader shown before Angular starts keeps only the spinner, with an accessible name in both
languages ("Cargando… / Loading…"); `lang` is set by the language service as soon as the app starts.

## Unit tests (angular-dev)
- Parity: a test that **fails if `en.json` and `es.json` don't have exactly the same set of keys** (all levels), and if
  any value is empty.
- Error codes: every code of `KNOWN_ERROR_CODES` has `errors.<CODE>` in both files; unknown code → `errors.default`.
- Language detection: `es-AR` → es, `es` → es, `en-US` → en, `fr` → en; saved `localStorage` value wins over
  `navigator.language`; an invalid saved value is ignored.
- Selector persistence: choosing a language saves it in `localStorage`, changes the active language and sets `<html lang>`.
- Money pipe and date-time pipe: the examples of the Formats table in both languages.
- Amount validator / normalizer: `1500,50` valid in es and `1500.50` valid in en (both sent as `"1500.50"`); `1500.50`
  invalid in es and `1500,50` invalid in en.
- Existing tests keep passing; tests that asserted Spanish texts use the `es` translations (Transloco testing module).

## Review scope (to aim at one round)
- **ui-reviewer** reviews ONLY, **in English, at 1280 px**: login, accounts (list and detail), the **complete transfer
  flow** (form → confirmation → status), one error screen (e.g. insufficient funds or an unknown account) and the
  language selector (switching EN ↔ ES on one screen without reload, `<html lang>`). Other screens and other widths are
  out of its scope for this spec.
- **spring-reviewer** does not read the whole frontend: it searches for hard-coded texts with Grep (Spanish characters,
  quoted capitalised words in templates/TS, `aria-label="`, `matTooltip="`, `date: '`, `'es-AR'`), and reviews the
  `errorCode` → key mapping, the language service and the money/date/amount formats.
- New review criterion for both: **a hard-coded user-facing text in a template or component is MAJOR.**

## Acceptance criteria
- AC-009-01 First visit with `navigator.language` `es-AR` or `es` → Spanish; `en-US`, `fr` or anything else → English. No IP detection.
- AC-009-02 The ES/EN selector is in the app bar (and on login/register); the choice is saved in `localStorage` and wins over the browser on the next visit.
- AC-009-03 Changing the language updates every text, amount and date on the current screen without reloading, keeps typed form values, and sets `<html lang>`.
- AC-009-04 A unit test fails if `en.json` and `es.json` don't have the same keys (or a value is empty).
- AC-009-05 Every `errorCode` of the list has a message in both languages (tested); unknown codes show `errors.default`.
- AC-009-06 Amounts: es `$ 1.500,50` / `US$ 100,00`; en `ARS 1,500.50` / `USD 100.00`. Dates: es `12/12/2026 22:30`; en `Dec 12, 2026, 10:30 PM`.
- AC-009-07 Amount inputs accept `,` in es and `.` in en, and always send `"1500.50"` to the API.
- AC-009-08 No hard-coded user-facing text in templates, components, services or pipes (spring-reviewer Grep check).
- AC-009-09 Spanish texts use voseo; English texts are plain and consistent (same name for the same thing).
- AC-009-10 Backend `ProblemDetail` `title`/`detail` are English and never shown to the user; `errorCode` unchanged; Kafka untouched.
- AC-009-11 `npm test` and `npm run build` pass; the only new dependency in `package.json` is Transloco.
- AC-009-12 ui-reviewer (reduced scope above) and spring-reviewer verdicts APPROVED.

## Out of scope
Backend changes (already English), Kafka messages, languages other than en/es, server-side language preference
(user profile), detection by IP, translating data typed by users (transfer descriptions), the `attentionReason` codes
(not shown by the frontend today).

## Decisions (made by the coordinator during the overnight run; listed in the PR)
- D-009-01 Translation files under `frontend/public/assets/i18n/` (Angular 19 serves `public/`), so the URL is `/assets/i18n/*.json`.
- D-009-02 `localStorage` key `hb.lang`; an invalid stored value is ignored.
- D-009-03 Amount input is strict per language (es only `,`, en only `.`), no thousands separators, to avoid reading
  `1.500` as 1.5 in Spanish.
- D-009-04 The date picker in English reads month/day/year (`en-US`) and starts the week on Sunday.
- D-009-05 USD in English is `USD 100.00` (currency code, like `ARS 1,500.50`).
- D-009-06 The generic backend codes (`BAD_REQUEST`, `METHOD_NOT_ALLOWED`, `NOT_ACCEPTABLE`, `UNSUPPORTED_MEDIA_TYPE`,
  `INTERNAL_ERROR`) are added to the translated list, so "every errorCode" covers what the services can return.
- D-009-07 Login and register (no app bar) show the selector in a corner of the page.
