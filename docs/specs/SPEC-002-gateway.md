# SPEC-002 – gateway

Depends on: SPEC-000 (and SPEC-001 to test end to end). Port 8088. Spring Cloud Gateway Server WebFlux.

## Routes
| Path | Target |
|---|---|
| `/api/auth/**`, `/api/users/**` | users-service `${USERS_URL:http://localhost:8081}` |
| `/api/accounts/**` | accounts-service `${ACCOUNTS_URL:http://localhost:8082}` |
| `/api/transfers/**` | transfers-service `${TRANSFERS_URL:http://localhost:8083}` |

Paths are forwarded unchanged.

## Security
- Public: `POST /api/auth/register`, `POST /api/auth/login`, `GET /actuator/health`. Everything else requires a valid JWT.
- JWT validation: HS256 with `JWT_SECRET`, checks signature, `exp` and `iss = homebanking-users`.
- The gateway **always removes** incoming `X-User-Id` headers (also on public routes) and, for authenticated requests,
  adds `X-User-Id` = token `sub`.
- 401 responses are `ProblemDetail` with `errorCode: UNAUTHORIZED`.

## Other filters
- `X-Correlation-Id`: kept if the client sends a valid UUID, otherwise generated; forwarded to the service and returned in the response.
- CORS: allow origin `${FRONTEND_ORIGIN:http://localhost:4200}`, methods GET/POST/PUT/DELETE/OPTIONS, headers `Authorization`, `Content-Type`, `X-Correlation-Id`; expose `Location`, `X-Correlation-Id`.
- If a target service is down: 503 `ProblemDetail` with `errorCode: SERVICE_UNAVAILABLE` (no stack trace).

## Acceptance criteria
Tests use a mock backend (e.g. WireMock or a `MockWebServer`) instead of the real services.
- AC-002-01 Each route forwards to the right service with the same path, method, query and body.
- AC-002-02 Protected route without token / with invalid signature / expired / wrong issuer → 401, backend not called.
- AC-002-03 With a valid token, the backend receives `X-User-Id` = `sub`.
- AC-002-04 A client-sent `X-User-Id` never reaches the backend (on public and protected routes).
- AC-002-05 Register and login work without a token.
- AC-002-06 Correlation id: generated when missing, preserved when sent, present in backend request and response.
- AC-002-07 CORS preflight from `http://localhost:4200` succeeds; from another origin it is rejected.
- AC-002-08 Backend down → 503 `SERVICE_UNAVAILABLE`.

## Out of scope
Rate limiting, circuit breakers, service discovery.

## Decisions (approved by the human, 2026-12-08)
- D-002-01 The gateway adds only `spring-security-oauth2-jose` (the same JOSE library users-service uses to sign,
  SPEC-001 D-001-01), **not** the Spring Security starter. One global filter verifies the token with it: HS256 only
  (any other `alg`, including `none`, → 401), signature with `JWT_SECRET`, `exp`, `iss = homebanking-users`.
  The gateway fails at startup if `JWT_SECRET` is missing or shorter than 32 characters, as users-service does.
- D-002-02 Tests use a fake backend built with Reactor Netty (already on the classpath); no new test library.
- D-002-03 No clock-skew leeway: a token whose `exp` is in the past is rejected. A token without `sub`, or whose `sub`
  is not a UUID, → 401.

## Decisions (approved by the human, 2026-12-09)
- D-002-04 A token without `exp` → 401.
- D-002-05 `X-Correlation-Id` is returned on forwarded requests and on gateway errors (401, 404, 503); CORS preflights
  and CORS rejections answered by the CORS filter don't need it.
- D-002-06 Timeouts to the services: connect 2 s, response 10 s (configurable with `GATEWAY_CONNECT_TIMEOUT_MS` /
  `GATEWAY_RESPONSE_TIMEOUT`). A service that doesn't answer in time → 503 `SERVICE_UNAVAILABLE`, like a service that
  is down.
- D-002-07 An authenticated request to a path with no route → 404 ProblemDetail `errorCode: NOT_FOUND`. Without a valid
  token any non-public path is 401 first (the gateway doesn't reveal which routes exist).
