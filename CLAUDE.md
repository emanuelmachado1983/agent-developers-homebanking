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
services/users-service  services/accounts-service  services/transfers-service
gateway/  frontend/  docs/  docker-compose.yml
```

## Commands
- Kafka + Kafka UI: `docker compose up -d` (UI at http://localhost:8090)
- All backend tests: `./mvnw clean verify` (PowerShell: `.\mvnw.cmd clean verify`). Tests use `@EmbeddedKafka`, no Docker needed.
- One module (and what it depends on): `./mvnw -pl services/accounts-service -am verify`
- One test class: `./mvnw -pl services/accounts-service -am test -Dtest=DebitAccountServiceTest -Dsurefire.failIfNoSpecifiedTests=false`
- Run a service: `./mvnw -pl services/accounts-service spring-boot:run`
- users-service and gateway need `JWT_SECRET` (≥ 32 chars) in the environment.
- Frontend: `cd frontend && npm install && npm start` / `npm test` / `npm run build`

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

Backend specs (000–004):
```
spring-dev  ->  spring-tester  ->  spring-reviewer
                  REJECTED?          CHANGES REQUESTED?
                  -> next round      -> next round
```
Frontend spec (005):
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
- MINOR findings never block; list them in the PR description.
- When every verifier APPROVES: push the branch and open the PR. At the end, give a summary of each round.
- Before calling ui-reviewer, make sure the stack is running (Kafka, the 3 services, gateway with `JWT_SECRET`, and
  `npm start` in `frontend/`), in the background. If you can't start it, ask the human to start it.
- One spec per branch and per PR. Don't start a spec until the specs it depends on are merged.
- The frontend has no tester agent yet (planned: Playwright e2e). angular-dev writes unit tests; ui-reviewer checks the
  running app; spring-reviewer checks the code.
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
