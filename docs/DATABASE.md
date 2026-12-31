# Database

PostgreSQL 17 Alpine runs in the dedicated Compose project `sentinelops`, container `sentinelops-postgres`, host bind `127.0.0.1:5437`, network `sentinelops-internal`, and volume `sentinelops-postgres-data`. Credentials come from ignored `admin/.env`; never commit real values.

Flyway owns schema evolution. V1 is the Phase 1 foundation and must remain unchanged after application. V2 adds UUID `users`, `organizations`, `organization_memberships`, `refresh_tokens`, and `organization_invitations` with foreign keys, status checks, unique constraints, partial uniqueness for pending invitations, and tenant lookup indexes. Timestamp columns use `TIMESTAMPTZ`. Hibernate runs with `ddl-auto=validate`.

Registration persists the user, organization, OWNER membership, and first refresh session in one transaction. Refresh token rows contain SHA-256 hashes only; a row lock serializes refresh rotation and reuse revokes its family. Invitation rows store hashes only, and accepted/cancelled/expired states prevent reuse. Organization owners and refresh-token organization references use `RESTRICT`; membership, user refresh-token, and organization invitation children have explicit cascades. Invitation inviter deletion is restricted and accepted-user deletion nulls the optional reference.

## Migration workflow

On application startup, Flyway validates and applies pending migrations. For an existing database, take the normal environment backup first, deploy the app with the same configured database, and inspect `flyway_schema_history`. Never edit an applied migration. `mvn test` starts an isolated PostgreSQL 17 Testcontainer and does not use the local Compose volume.

```sh
docker compose --env-file admin/.env -f admin/compose.yaml ps
curl -i http://localhost:8082/actuator/health/readiness
```

Do not run destructive schema reset commands against the local or shared database.

## Phase 5

Flyway V4 adds organization-owned `alert_rules`, normalized service/environment rule scopes, `incidents`, event attachments, assignment history, comments, immutable timeline rows and a PostgreSQL alert outbox. Active incident fingerprints have a partial unique index; the evaluator also takes an advisory transaction lock to serialize concurrent matches. Outbox event IDs are unique, event attachments are unique per incident/event, and common incident filters have supporting indexes. JSONB is limited to rule event/severity selections and safe timeline metadata.

## Phase 6

V5 adds escalation policies, ordered step targets, execution snapshots, escalation history, per-member notification preferences, in-app notifications and channel delivery tracking. Execution snapshots preserve the schedule when a policy changes. Due executions use a partial index and row locking; notification idempotency is unique within an organization/user. The migration leaves V1–V4 unchanged.

V6 adds organization and incident scoped AI analyses with JSONB sanitized context snapshots and validated results, durable retry jobs, incident scoped conversation messages with evidence references, and provider/model/token/duration usage records. A unique active-context index and an advisory transaction lock protect duplicate analysis enqueueing. Jobs use row locking with `SKIP LOCKED`; stale processing claims become eligible for restart recovery. Provider secrets are environment configuration and are never stored in these tables.
