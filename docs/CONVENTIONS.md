# Conventions (apply to every service and spec)

## REST API
- Public base path (through the gateway): `/api`. JSON only. Dates/times ISO-8601 UTC (`Instant`).
- The gateway forwards paths unchanged: `/api/accounts/**` on the gateway is `/api/accounts/**` on accounts-service.
- Protected endpoints read the user from the `X-User-Id` header (set by the gateway). Missing header → 401.
- Operations that need other services return `202 Accepted` + `Location` header + a body with `id` and `status`.
- Paginated lists take `?page=0&size=20` (`size` capped at 100), newest first, and return
  `{ "content": [...], "page": 0, "size": 20, "totalElements": 57, "totalPages": 3 }`.

## Errors
RFC 7807 `ProblemDetail` (`application/problem+json`) from one `@RestControllerAdvice` per service (in `adapter/in/web`):
```json
{ "type": "about:blank", "title": "Insufficient funds", "status": 422,
  "detail": "Account 0000000001 does not have enough balance", "errorCode": "INSUFFICIENT_FUNDS" }
```
- 400 validation errors add `"errors": [{"field": "amount", "message": "must be greater than 0"}]`.
- Never include stack traces, SQL, class names or other users' data.
- `title` and `detail` are **always in English** and are for developers and logs. The user never sees them: the frontend
  translates the `errorCode` (and field names in `errors[]`) into the active language (SPEC-009). Never change an
  `errorCode` without updating the frontend translations.

| Status | When |
|---|---|
| 400 `VALIDATION_ERROR` | Malformed body or invalid field |
| 401 `UNAUTHORIZED` | Missing/invalid/expired token, missing `X-User-Id`, wrong login credentials |
| 404 `<X>_NOT_FOUND` | Resource doesn't exist **or belongs to another user** (identical response) |
| 404 `NOT_FOUND` | Gateway: authenticated request to a path with no route |
| 409 `<X>_ALREADY_EXISTS` | Unique data already used |
| 422 `<BUSINESS_CODE>` | Valid request that breaks a business rule |
| 503 `SERVICE_UNAVAILABLE` | Gateway: the target service is down or doesn't answer in time |

## Money
- `BigDecimal`, scale 2, `RoundingMode.HALF_EVEN`. DB columns `DECIMAL(19,2)`. In domain code use a `Money` value object
  (amount + currency) that rejects invalid values on creation.
- In JSON (REST and Kafka) amounts are **strings**: `"1500.50"`. Responses always use exactly 2 decimals.
  A request that sends the amount as a JSON number is rejected with 400 (floating point never touches money).
- A requested amount is valid only if: present, `> 0`, at most 2 decimals, `<= 1000000.00`.
  More than 2 decimals → 400, never rounded silently.
- Currencies: `ARS`, `USD`. No operation mixes currencies.
- Compare with `compareTo`, never `equals`. Never `double`/`float` for money, anywhere.

## Persistence
- One H2 in-memory DB per service. `spring.jpa.open-in-view=false`. `ddl-auto=create-drop` for now.
- Balance updates use a pessimistic write lock. Never read-modify-write a balance without a lock.

## Secrets
- Only from environment variables (`JWT_SECRET`, ...). Never in `application.yml`, tests (except
  `src/test/resources/application-test.yml` with obviously fake values) or docker-compose.

## Logging
- Log `correlationId` and `messageId` (MDC). Never log passwords, tokens, full request bodies, personal data (email, DNI, full name) or full card/account data of other users.

## Naming
- Services: `<name>-service`, packages `com.homebanking.<name>`.
- Topics: `<owner>.<kind>` → `accounts.commands`, `accounts.events`, `transfers.replies`. Retry/DLT: `<topic>-retry-N`, `<topic>-dlt`.
- Message types: `<Name>.v<version>` in the `messageType` header (e.g. `DebitAccount.v1`).
