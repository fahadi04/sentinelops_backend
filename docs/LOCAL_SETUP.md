# Local setup

## Requirements

Java 21, Maven 3.9+, Node 22 LTS with npm, and Docker Engine/Compose v2. The project does not change the machine-wide Java selection.

Use Java 21 for Maven commands:

```sh
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk
export PATH="$JAVA_HOME/bin:$PATH"
java -version
```

## Backend services

Copy `backend/.env.example` to the ignored `backend/.env`, set local PostgreSQL credentials, and generate `JWT_SECRET_BASE64` with `openssl rand -base64 32`. The backend Compose project runs PostgreSQL on localhost:5437, Redis on localhost:6382, and the Spring API on localhost:8082. It keeps persistent named volumes under the backend Compose project.

```sh
cd backend
docker compose config
docker compose up -d --build
docker compose ps
```

Compose and Spring Boot both load `backend/.env`. Set `AUTH_COOKIE_SECURE=true` behind HTTPS in production and configure exact `CORS_ALLOWED_ORIGINS` values. Leave `AI_PROVIDER=none` and `AI_API_KEY` empty when the optional external provider is not configured.

## Run backend from Maven

```sh
cd backend
JAVA_HOME=/usr/lib/jvm/java-21-openjdk PATH=/usr/lib/jvm/java-21-openjdk/bin:$PATH mvn spring-boot:run
```

The backend runs at `http://localhost:8082`. Swagger UI: `http://localhost:8082/swagger-ui.html`.

## Run frontend

```sh
cd frontend
npm ci
npm run dev
```

The frontend runs at `http://localhost:3000`; its API base URL is `http://localhost:8082/api/v1` by default.

## Stop backend services

```sh
cd backend
docker compose down
```

This stops only the backend Compose project and preserves named data volumes. Do not use `down -v` unless you intentionally want to remove local SentinelOps data.

## Health checks and API

See [API conventions](API_CONVENTIONS.md) for curl examples. Readiness includes PostgreSQL. Phase 7 AI features require a configured external provider; otherwise the API returns `AI_PROVIDER_UNAVAILABLE` without creating fabricated results. See [AI incident intelligence](AI_INCIDENT_INTELLIGENCE.md) for configuration and privacy details.

## Checks

From `backend/`, run Maven verification with Java 21 and Docker available. From `frontend/`, run `npm run lint`, `npm run typecheck`, `npm test`, and `npm run build`. Browser-level Playwright coverage is not configured.
