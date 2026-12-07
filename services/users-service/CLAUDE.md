# users-service

Spec: `docs/specs/SPEC-001-users.md`. Port 8081. Owns users and credentials; issues JWTs.

## What makes this service critical
- Passwords: BCrypt only. The hash never leaves the service (not in DTOs, logs, events or errors).
- Login must not reveal whether an email exists: same status, body and (roughly) same response time for unknown email
  and wrong password (run BCrypt against a dummy hash when the user doesn't exist).
- `JWT_SECRET` from the environment; fail at startup if missing or shorter than 32 chars. Token claims: `sub`, `iat`, `exp`, `iss` only.
- `UserRegistered.v1` goes through the outbox in the same transaction as the insert: a rolled-back registration publishes nothing.
- Email uniqueness is case-insensitive: normalise to lowercase before checking and storing (and have a unique constraint).
- DNI is personal data: never in the token, events or logs.

## Domain model hints
`User` validates its own invariants (email format, name length, DNI digits). Password hashing is a port
(`PasswordHasher`) implemented in an adapter, so the domain doesn't depend on Spring Security.
