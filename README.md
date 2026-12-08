# homebanking

Homebanking built as microservices, as a portfolio project.

- **Backend:** Java 25, Spring Boot 4.1, hexagonal architecture in every service, H2 per service
- **Messaging:** Kafka only between services — orchestrated sagas with compensation, transactional outbox,
  idempotent consumers, retry topics and DLTs
- **Edge:** Spring Cloud Gateway (JWT validation, routing, correlation id)
- **Frontend:** Angular
- **Built with a team of Claude Code agents:** `spring-dev`, `spring-tester`, `spring-reviewer`, `angular-dev`
  (see `.claude/agents/` and `CLAUDE.md`). Every change goes through a PR reviewed and merged by a human.

## Documentation
- [Architecture](docs/ARCHITECTURE.md) · [Conventions](docs/CONVENTIONS.md) · [Events and sagas](docs/EVENTS.md) · [Roadmap](docs/ROADMAP.md)
- Specs: [docs/specs](docs/specs)

## Run locally
```bash
docker compose up -d                      # Kafka (9092) + Kafka UI (http://localhost:8090)
export JWT_SECRET="$(openssl rand -base64 48)"
./mvnw -pl services/users-service spring-boot:run
./mvnw -pl services/accounts-service spring-boot:run
./mvnw -pl services/transfers-service spring-boot:run
./mvnw -pl gateway spring-boot:run        # http://localhost:8080
cd frontend && npm install && npm start   # http://localhost:4200
```
