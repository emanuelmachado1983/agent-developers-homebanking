# frontend

Spec: `docs/specs/SPEC-005-frontend.md`. Design rules: `docs/UI-GUIDELINES.md` (ui-reviewer checks them on the running app).
The Angular project is created by angular-dev with the Angular CLI inside this folder; this file is kept at its root.

## Structure
```
src/app/
├── core/        auth (session, interceptor, guard), api client config, error → message mapping
├── shared/      reusable components (money display, account number, status chip), pipes
└── features/    auth/, accounts/, transfers/ — one folder per feature, lazy-loaded routes
```
- API models in `core/api/models.ts`, matching the backend specs exactly. No `any`.
- Amounts are strings from and to the API. Formatting only through the shared money pipe (`es-AR`). No arithmetic on amounts.
- One place maps `errorCode` → Spanish message.
- Talk only to the gateway (`environment.apiUrl`).

## Commands
`npm start` (4200) · `npm test -- --watch=false` · `npm run build`
