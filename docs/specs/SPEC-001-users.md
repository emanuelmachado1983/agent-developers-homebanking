# SPEC-001 – users-service: registration, login, JWT

Depends on: SPEC-000. Port 8081.

## Domain: `User`
| Field | Rules |
|---|---|
| id | UUID, generated |
| email | required, valid, unique case-insensitive (stored lowercase), max 254 |
| fullName | required, 2–100 chars, trimmed |
| dni | required, 7–8 digits, unique |
| passwordHash | BCrypt; never leaves the service |
| registeredAt | Instant |

Password: 8–72 chars, at least one letter and one digit.

## Endpoints
### `POST /api/auth/register` (public)
`{ "email", "fullName", "dni", "password" }`
- 201 → `{ "id", "email", "fullName", "registeredAt" }`
- 400 `VALIDATION_ERROR` · 409 `EMAIL_ALREADY_EXISTS` · 409 `DNI_ALREADY_EXISTS`
- In the same transaction: outbox message `UserRegistered.v1` on `users.events` (key userId).

### `POST /api/auth/login` (public)
`{ "email", "password" }`
- 200 → `{ "accessToken", "tokenType": "Bearer", "expiresIn": 900 }`
- 401 `UNAUTHORIZED`, identical body whether the email doesn't exist or the password is wrong.

### `GET /api/users/me` (protected, `X-User-Id`)
- 200 → `{ "id", "email", "fullName", "registeredAt" }` · 401 without `X-User-Id` · 404 `USER_NOT_FOUND` if the id doesn't exist.

## JWT
HS256 with `JWT_SECRET` (≥ 32 chars; the service must fail to start without it). Claims: `sub` = userId, `iat`, `exp`
(`app.jwt.expiration-minutes`, default 15), `iss` = `homebanking-users`. No personal data in the token.

## Acceptance criteria
- AC-001-01 Valid registration → 201; response has no `password`, `passwordHash` or `dni`.
- AC-001-02 Stored password is a BCrypt hash.
- AC-001-03 Duplicate email in any letter case → 409 `EMAIL_ALREADY_EXISTS`; duplicate DNI → 409 `DNI_ALREADY_EXISTS`.
- AC-001-04 Invalid fields → 400 with each failing field in `errors`.
- AC-001-05 Successful registration publishes exactly one `UserRegistered.v1` with correct payload and envelope headers.
- AC-001-06 Failed registration (400/409) publishes nothing.
- AC-001-07 Login OK → token with `sub` = userId, signed with `JWT_SECRET`, expiring in 15 min.
- AC-001-08 Wrong password and unknown email → identical 401 responses.
- AC-001-09 `/api/users/me` with a valid `X-User-Id` → 200; without it → 401.

## Out of scope
Refresh tokens, logout, password reset, email verification, 2FA, login rate limiting.

## Decisions (approved by the human, 2026-12-08)
- D-001-01 Allowed extra dependencies for users-service: `spring-security-crypto` (BCrypt only; **not** the full
  `spring-boot-starter-security`) and `spring-security-oauth2-jose` (`NimbusJwtEncoder`, HS256). The gateway will use the
  same JOSE library to validate tokens in SPEC-002. Nothing else beyond SPEC-000 D-10.
- D-001-02 Password limit is **72 characters** (8–72). Because BCrypt only uses the first 72 bytes, a password whose
  UTF-8 encoding exceeds 72 bytes is also rejected at registration with 400 `VALIDATION_ERROR` (only possible with
  non-ASCII characters). At login, a password over 72 characters or 72 bytes never reaches BCrypt: it answers the same
  401 `UNAUTHORIZED` as a wrong password (never 500).
- D-001-03 Wrong login credentials use the error code `UNAUTHORIZED`, as in `docs/CONVENTIONS.md`
  (not `INVALID_CREDENTIALS`).
- D-001-04 Email, DNI and full name are personal data: they never appear in logs (application, framework or SQL logs),
  including on errors and registration races.
