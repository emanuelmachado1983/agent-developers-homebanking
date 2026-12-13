# frontend

Spec: `docs/specs/SPEC-005-frontend.md`; languages: `docs/specs/SPEC-009-i18n.md`. Design rules: `docs/UI-GUIDELINES.md` (ui-reviewer checks them on the running app).
The Angular project is created by angular-dev with the Angular CLI inside this folder; this file is kept at its root.

## Structure
```
src/app/
├── core/        auth (session, interceptor, guard), api client config, error → key mapping, i18n (language service, Material intl)
├── shared/      reusable components (money display, account number, status chip), pipes
└── features/    auth/, accounts/, transfers/ — one folder per feature, lazy-loaded routes
```
- API models in `core/api/models.ts`, matching the backend specs exactly. No `any`.
- Amounts are strings from and to the API. Formatting only through the shared money and date-time pipes, which follow the
  active language (`es` → `es-AR`, `en` → `en-US`). No arithmetic on amounts. Never a fixed `'es-AR'` or `date: 'dd/MM…'`.
- One place maps `errorCode` → translation key (`errors.<CODE>`).

## Texts (i18n, Transloco)
- **No user-facing text hard-coded** in templates, components, services or pipes (labels, buttons, `aria-label`,
  tooltips, snackbars, validation messages, Material intl). Everything goes through Transloco.
- Keys live in `public/assets/i18n/en.json` and `es.json`, **always both** (a test checks they have the same keys).
- Keys are hierarchical by feature: `common.*`, `layout.*`, `auth.*`, `accounts.*`, `transfers.*`, `movements.*`,
  `shared.*`, `material.*`, `validation.*`, `errors.<ERROR_CODE>`. Example: `transfers.confirm.button`,
  `errors.INSUFFICIENT_FUNDS`. Use params (`{{amount}}`), never concatenate translated pieces.
- Spanish with voseo; English plain and direct. The language is owned by `core/i18n/language.service.ts`.
- Talk only to the gateway (`environment.apiUrl`).

## Commands
`npm start` (4200) · `npm test -- --watch=false` · `npm run build`
