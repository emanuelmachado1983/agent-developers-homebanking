# homebanking

Homebanking built as microservices: Spring Boot 4.1 (Java 25), hexagonal architecture, Kafka between services
(orchestrated sagas, outbox, DLT), Spring Cloud Gateway in front, Angular frontend. Portfolio project.

This project is built by a team of agents. The main session is the **coordinator**; the work is done by the subagents
in `.claude/agents/`. A human reviews and merges every PR.

## Read before working
- `docs/ARCHITECTURE.md` – services, communication rules, hexagonal layout, messaging reliability, security
- `docs/CONVENTIONS.md` – errors, money, naming, secrets
- `docs/EVENTS.md` – **the contract between services** (topics, messages, saga). Never change it without the human.
- `docs/ROADMAP.md` – stages
- `docs/UI-GUIDELINES.md` – frontend design rules
- Each module has its own `CLAUDE.md` with the rules specific to that service. Read it before touching the module.
- `docs/specs/SPEC-00X-*.md` – the task. If a spec and the code disagree, the spec wins. If a spec is ambiguous, stop and ask.

## Repository layout
```
libs/contracts  libs/messaging  libs/testing
services/users-service  services/accounts-service  services/transfers-service  services/movements-service
services/fixed-deposits-service  services/payments-service  services/loans-service  services/cards-service
gateway/  frontend/  docs/  docker-compose.yml
```

## Commands
- Kafka + Kafka UI: `docker compose up -d` (UI at http://localhost:8090)
- All backend tests: `./mvnw clean verify` (PowerShell: `.\mvnw.cmd clean verify`). Tests use `@EmbeddedKafka`, no Docker needed.
- One module (and what it depends on): `./mvnw -pl services/accounts-service -am verify`
- One test class: `./mvnw -pl services/accounts-service -am test -Dtest=DebitAccountServiceTest -Dsurefire.failIfNoSpecifiedTests=false`
- Run a service: `./mvnw -pl services/accounts-service spring-boot:run`
- users-service and gateway need `JWT_SECRET` (≥ 32 chars) in the environment.
- Frontend: `cd frontend && npm install && npm start` / `npm test` / `npm run build` (Node ≥ 20.19)

## Running the whole stack (local dev)
| Piece | Port | How |
|---|---|---|
| Kafka + Kafka UI | 9092 / 8090 | `docker compose up -d` (the only things in Docker) |
| users-service | 8081 | `./mvnw -pl services/users-service spring-boot:run` (needs `JWT_SECRET`) |
| accounts-service | 8082 | `./mvnw -pl services/accounts-service spring-boot:run` |
| transfers-service | 8083 | `./mvnw -pl services/transfers-service spring-boot:run` |
| movements-service | 8084 | `./mvnw -pl services/movements-service spring-boot:run` (from SPEC-006 on) |
| fixed-deposits-service | 8085 | `./mvnw -pl services/fixed-deposits-service spring-boot:run` (from SPEC-010 on; add `-Dspring-boot.run.profiles=dev` for 1 day = 1 minute) |
| payments-service | 8086 | `./mvnw -pl services/payments-service spring-boot:run` (from SPEC-012 on) |
| loans-service | 8087 | `./mvnw -pl services/loans-service spring-boot:run` (from SPEC-014 on; add `-Dspring-boot.run.profiles=dev` for 1 day = 1 minute, an installment every 30 minutes) |
| cards-service | 8089 | `./mvnw -pl services/cards-service spring-boot:run` (from SPEC-016 on; add `-Dspring-boot.run.profiles=dev` for 1 day = 1 minute, a statement every 30 minutes, due 10 minutes later) |
| gateway | **8088** (8080 is taken on the dev machine) | `./mvnw -pl gateway spring-boot:run` (same `JWT_SECRET`) |
| frontend | 4200 | `cd frontend && npm start` (`environment.ts` points to `http://localhost:8088/api`) |

- Run `./mvnw -DskipTests install` once first, so the modules resolve `libs/*`.
- **JDK 25 is required at run time.** `spring-boot:run` forks the JVM from `JAVA_HOME`. If that points to an older JDK,
  the service dies with `UnsupportedClassVersionError ... class file version 69.0`. Export `JAVA_HOME` (and `PATH`)
  to a JDK 25 before starting the services.
- Generate a random `JWT_SECRET` for each run (e.g. `openssl rand -hex 32`). Restarting the gateway or users-service
  with a new secret invalidates the sessions that are open.
- Start the services in the background and wait until every port is listening (or until a log shows `APPLICATION FAILED`
  or `BUILD FAILURE`) before calling ui-reviewer.
- Every service uses **H2 in memory**: restarting a service loses its data (users, accounts, transfers).
- Memory: no JVM has a heap cap, and each service takes about 250–400 MB. Before adding many more services, cap the
  heap (`-Xmx256m`) or run the jars directly instead of `spring-boot:run`, which adds a Maven JVM per service.
  With six services, what worked on the dev machine with about 3.4 GB free: `./mvnw -DskipTests install`, then
  `java -Xmx200m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -jar <module>/target/<name>-0.0.1-SNAPSHOT.jar`
  per service (plus `npm start`). A full `./mvnw clean verify` while the stack runs can run out of memory.

## Non-negotiable rules
- **Services talk to each other only through Kafka.** No HTTP client between services, no shared DB.
- **Hexagonal:** domain has no framework imports; ArchUnit tests enforce it. Never disable or weaken an ArchUnit rule.
- **Outbox** for every message produced; **idempotent** consumers; business rejections are replies, not DLT.
- **Money:** `BigDecimal`/`Money`, scale 2, HALF_EVEN, strings in JSON. Never `double`/`float`.
- **accounts-service is the only owner of balances.** Every balance change = ledger entry + event, same transaction, pessimistic lock.
- **Ownership:** the user is always `X-User-Id` (set by the gateway). Another user's resource → 404.
- **Secrets** only from environment variables.
- Don't add dependencies without asking the human (except what SPEC-000 lists).
- Don't change `docs/` (specs, contracts) — propose changes to the human instead.

## Testing conventions
- JUnit 5 + AssertJ. REST with MockMvc. Kafka with `@EmbeddedKafka` + Awaitility for async assertions.
- Integration tests: `@SpringBootTest` + `@ActiveProfiles("test")`. Test values in `src/test/resources/application-test.yml`.
- Test names describe behaviour: `debit_withInsufficientFunds_repliesRejectedAndKeepsBalance`.
- Each acceptance criterion has at least one test, with a comment `// AC-003-09`.

## Team workflow (coordinator)
Setup: create the feature branch from an up-to-date main:
`git checkout main && git pull && git checkout -b feature/spec-00X-<name>`

**A round = one pass of the developer + the full verification chain.** The chain stops at the first rejection.

Backend specs (000–004, 006, 008):
```
spring-dev  ->  spring-tester  ->  spring-reviewer
                  REJECTED?          CHANGES REQUESTED?
                  -> next round      -> next round
```
Frontend specs (005, 007):
```
angular-dev  ->  (npm test + build pass)  ->  ui-reviewer  +  spring-reviewer   (in parallel)
                                              either CHANGES REQUESTED? -> next round
```
For the frontend, ui-reviewer and spring-reviewer run **in parallel** in every round (both are read-only). The round
is approved only if both APPROVE. Otherwise the next round gets the BLOCKER+MAJOR findings of both.
Rules:
- Each round starts with the developer receiving **all** open findings (tester failures and/or reviewer BLOCKER+MAJOR).
- Every round runs the **whole chain again** from the first verifier: a fix for the reviewer goes through the tester again.
- **Maximum 3 rounds in total** for a spec (tester and reviewer rejections count together).
  If there is no full approval after round 3, stop, don't open a PR, and report to the human: open findings and your
  opinion on whether the problem is the code or the spec.
  Only the human can authorise extra rounds, possibly with a different model for the developer (passed as the Agent `model`
  override for that round only, not by editing the agent file). Write in the PR that they were authorised.
- MINOR findings never block; list them in the PR description.
- When every verifier APPROVES: push the branch and open the PR. At the end, give a summary of each round.
- Before calling ui-reviewer, make sure the stack is running (Kafka, the services, gateway with `JWT_SECRET`, and
  `npm start` in `frontend/`), in the background. If you can't start it, ask the human to start it.
- One spec per branch and per PR. Don't start a spec until the specs it depends on are merged.
- The frontend has no tester agent yet (planned: Playwright e2e). angular-dev writes unit tests; ui-reviewer checks the
  running app; spring-reviewer checks the code.
- Browser checks use the Playwright MCP (`.mcp.json`; on Windows the command is `npx.cmd`). ui-reviewer and angular-dev
  have its tools. Agent definitions (`.claude/agents/*.md`) and MCP servers load at session start: after changing them,
  the human must restart Claude Code before a subagent sees the change.
- Subagents report what they did; check it before moving on: `git log`, `git status`, that `package.json` has no new
  dependencies, `npm test` / `npm run build` or `./mvnw verify` again.
- Parallel work (after SPEC-000 is merged): one git worktree per spec, e.g. `git worktree add ../hb-accounts -b feature/spec-003-accounts`, one Claude session per worktree.

## Git workflow
- **The coordinator** creates the branch (`feature/...`) before delegating. All subagents work on that same branch.
- **Subagents** never create or switch branches and never push. If they find themselves on `main`, they do not commit and they report it.
- Commit messages start with the agent name: `spring-dev: implement debit command`, `spring-tester: add saga tests for SPEC-004`.
- **Push and PR are done only by the coordinator**, only after approval: `git push -u origin <branch>` and `gh pr create --base main`.
  The PR description includes: spec id, what was implemented, test results, reviewer verdict and any MINOR findings left open.
- **Never** push to `main` and **never** merge PRs. The human reviews the PR and merges it.
- `.claude/settings.json` denies pushes to `main`, force pushes and `gh pr merge`. Don't try to work around a denied
  command (e.g. with `git -C`, `sh -c` or another spelling): stop and report it.
- The human may push to `main` directly. Before creating a feature branch, always `git pull` on main.
- Once the PR is open, the human may merge it at any moment. Before pushing more commits to a PR branch, check
  `gh pr view <n> --json state`. If it is already `MERGED`, the new commits go on a new branch from main and a new PR.
- Small changes the human asks for directly (outside a spec) go on a `chore/<name>` branch from main with their own PR.

## Status
- **Stage 1 (SPEC-000 to 005) is done and merged** (the last one is PR #12, SPEC-005 frontend).
- **Stage 2 (SPEC-006 to 008) is done and merged**: movements-service as a CQRS read model (PR #15), the frontend
  statement screen (PR #17) and transfer saga timeouts (PR #19).
- **SPEC-009 i18n is done and merged** (PR #21): the frontend in English and Spanish with Transloco, ES/EN selector,
  formats per language. No hard-coded user-facing text (a reviewer MAJOR).
- **Stage 3 (SPEC-010 and 011) is done and merged**: fixed-deposits-service with constitution and payout sagas,
  maturity job, saga timeouts, rates per currency and term, configurable day length (PR #23), and the frontend
  "Plazos fijos" screens in en/es (PR #24). Only non-cancellable deposits; pre-cancellable ones come later.
- **Stage 4 (SPEC-012 to 017) is done and merged**, each a new service with its saga, `<service>.replies` topic and
  SPEC-008 timeouts, plus its en/es frontend:
  - payments-service, bill payments against a configurable biller catalog (PR #26), and the "Pagos" screens (PR #27);
  - loans-service, ARS personal loans with French amortization and auto-debited installments that go OVERDUE when
    funds are missing (PR #28), and the "Préstamos" screens with a simulator (PR #29);
  - cards-service, one ARS credit card per user with simulated purchases in installments, statements, card payments
    and BLOCKED when the minimum is not covered (PR #30), and the "Tarjetas" screens (PR #31).
- Next: pre-cancellable fixed deposits (`docs/ROADMAP.md`) or the maintenance PR, as the human decides. A new spec
  is drafted by the coordinator and approved by the human before any development.
- Pending technical debt (for a future maintenance PR):
  - open MINOR findings listed in PRs #12, #15, #17 and #19;
  - SPEC-007 says "Extracción" where the app label is "Retiro";
  - SPEC-008 should state that `timeout(stepAttempts)` uses the attempt count after the increment;
  - `GlobalRetrySettingsIntegrationTest` in `libs/messaging` is timing-sensitive and failed once under load.
  - frontend initial bundle (974 kB after SPEC-017): the budget was raised to 1 MB warning / 2 MB error as a stopgap;
    reduce it (more lazy loading, check what goes in the initial chunk) and bring the budget back down;
  - open MINOR findings listed in PR #21 (SPEC-009), PR #23 (SPEC-010) and PR #24 (SPEC-011);
  - `fixed-deposits.replies` is a string in two services: add `Topics.FIXED_DEPOSITS_REPLIES` to `libs/contracts`
    (and update the contracts test that expects 5 constants);
  - the manual end-to-end check of SPEC-010 was not run, and the `PAID` / `MATURING` states and the payout entry
    were never seen on screen: check them with the `dev` profile (a 30-day deposit pays out after 30 minutes).
  - open MINOR findings listed in PRs #26 to #31 (Stage 4);
  - the manual end-to-end checks of SPEC-012 and SPEC-016 were not run, nor a whole-repo `./mvnw clean verify` after
    SPEC-016;
  - SPEC-017 has a partial UI review (the dev machine lacked memory for the 40-minute wait): the statement detail,
    pay page, payment detail, BLOCKED banner and the "Ver pago" link on a `CARD_PAYMENT` movement are not verified on
    screen yet. Check them with the `dev` profile (statement closes 30 minutes after the card is issued, falls due
    10 minutes later);
  - cards-service has no test racing statement closing against a purchase or a payment;
  - loan descriptions from the backend show in English in the Spanish UI.
- Local memory: Docker's WSL VM (`vmmem`) took about 3.9 GB for Kafka, and Claude Code killed the background stack
  twice for low memory during the 40-minute SPEC-017 wait. For long waits, start Claude Code with
  `CLAUDE_CODE_DISABLE_BG_SHELL_PRESSURE_REAP=1` and/or cap WSL memory in `.wslconfig`.
