# gateway

Spec: `docs/specs/SPEC-002-gateway.md`. Port 8080. Spring Cloud Gateway Server **WebFlux** (reactive: no blocking calls,
no servlet APIs, no `@RestControllerAdvice` from Spring MVC).

## What makes this module critical
- It is the **only** entry point. Every service trusts `X-User-Id` because of it.
- Always **remove** client-sent `X-User-Id` (on every route, public ones too) before adding the one from the token.
- Validate signature, `exp` and `iss`. Any doubt → 401, the request never reaches the service.
- No business logic here: routing, authentication, correlation id, CORS. Nothing else.
- Hexagonal rules don't apply to this module (it has no domain); ArchUnit is not required here.
