# SentinelOps API

Run the entire backend stack from `backend/` with Docker Compose. It starts PostgreSQL 17, Redis 7, and the Spring Boot API. Compose and Spring Boot read the ignored `.env` file in this directory. Keep SMTP settings disabled until a provider is configured.

```sh
docker compose up -d --build
docker compose ps
docker compose logs -f api
```

To run the API from Maven against the same Compose PostgreSQL, use `mvn spring-boot:run`. Stop services without deleting data using `docker compose down`; do not add `-v` unless you intend to remove stored database/cache data. Tests use their own disposable PostgreSQL container.

PostgreSQL is available on localhost port configured by `POSTGRES_PORT` (default 5437); Redis on `REDIS_PORT` (default 6382). Redis is provisioned for backend use but the application does not yet depend on it. The API listens on `http://localhost:8082`. Swagger UI: `http://localhost:8082/swagger-ui.html`. Flyway applies database migrations V1–V7 at startup. Alerting, escalations, notifications, AI analysis, and SLA tracking use durable PostgreSQL polling. The project uses Flyway SQL migrations; it has no Prisma schema or Prisma migration workflow.

AI analysis and incident chat use optional external OpenAI-compatible or Anthropic providers. The default is disabled; configure backend-only credentials and limits in `backend/.env`. See [AI incident intelligence](docs/AI_INCIDENT_INTELLIGENCE.md) for API usage, processing/retry behavior, privacy controls, and provider configuration. AI suggestions are advisory and require human approval.

Organization-scoped analytics, response metrics, SLA policies and CSV incident exports are documented in [Analytics and SLA monitoring](docs/ANALYTICS_AND_SLA.md). Configure `SLA_AT_RISK_RATIO` and `SLA_POLL_INTERVAL_MS` in the backend environment. SLA targets currently use continuous elapsed time; business-hours calendars are not implemented.
