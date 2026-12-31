# Phase tracker

## Phase 1 — Foundation

- [x] Monorepo structure and documented local development flow
- [x] Spring Boot API base path, version information, error envelope, validation handler, correlation IDs
- [x] Actuator health/readiness, OpenAPI, environment-based profiles and CORS
- [x] PostgreSQL-only Compose service with dedicated volume and health check
- [x] Next.js App Router responsive shell and CI jobs

## Phase 2 — Authentication, tenancy, and RBAC (implementation complete; repository check pending)

- [x] BCrypt registration/login, short-lived signed access JWT, rotating hashed refresh cookie, logout, current-user API
- [x] Additive V2 Flyway schema for users, organizations, memberships, refresh sessions, invitations
- [x] Multi-organization create/list/switch, settings, member directory, leave
- [x] Centralized backend membership/role checks and method-level authorization
- [x] Hashed expiring invitation issue/accept/cancel flows
- [x] Login, registration, protected dashboard, organization settings, member/invitation UI
- [x] Testcontainers integration scenarios and frontend lint/typecheck/test/build verification
- [x] Runtime smoke for registration, login, refresh, logout, switching, invitations, RBAC, tenant isolation, and owner protection
- [x] V2 applied and verified in local PostgreSQL with disposable smoke accounts removed
- [x] Phase 1 info and health endpoints verified after security changes
- [ ] Git status preservation check (the active workspace has no usable Git metadata; `git status` reports that it is not a repository)

## Scope boundary

Phase 7 adds AI incident analysis and intelligence. Analytics and teams remain future feature work. The small in-process login/register and event-ingestion limiters need a distributed gateway/shared-store implementation for multi-instance production.

## Phase 3 — Enterprise frontend shell and settings

- [x] Responsive authenticated workspace shell, grouped navigation, organization switcher, profile menu, theme control, and logout
- [x] TanStack Query organization, member, and invitation services with tenant-scoped keys; auth transitions clear cached tenant data
- [x] Dashboard overview with explicit unavailable states where analytics, incidents, service health, and activity APIs do not exist
- [x] Route foundations for incidents, services, alerts, teams, escalation policies, and analytics
- [x] Organization settings, member directory and role/removal controls, invitation issue/cancel flows, and profile view backed by Phase 2 APIs
- [x] Shared UI primitives, responsive styling, loading/error/empty states, and accessible removal confirmation
- [x] Frontend lint, strict typecheck, test, and production build verification
- [ ] Browser-level responsive verification (Playwright is not currently part of the frontend dependencies; sandbox denied binding the local preview server)

### Phase 3 API boundary

Incident lifecycle, service health checks, alerting, teams, escalation policies, analytics, and organization activity APIs are not implemented. Phase 4 provides service inventory and events only. The dashboard continues to show unavailable states for incident metrics, service health, and organization activity. Profile editing remains unavailable because there is no profile update endpoint.

## Phase 4 — Service management and event ingestion

- [x] Flyway V3 services, environments, scoped API keys, events, foreign keys, uniqueness constraints, and query indexes
- [x] Tenant-scoped service CRUD/status/search/page/sort and environment CRUD/activation with production/historical protections
- [x] Secure 256-bit API-key generation, SHA-256 storage, one-time raw-key create/rotate response, metadata listing, expiry, and revocation
- [x] API-key authenticated synchronous event ingestion, bounded JSON payloads, structured event persistence, duplicate external-ID idempotency, and per-key rate limit
- [x] Tenant-scoped event list/detail filters with database pagination and stack traces omitted from list responses
- [x] Frontend service inventory/detail/configuration, environments, API-key lifecycle UI, and event explorer/detail
- [x] Curl, Java Spring, Node.js, and NestJS integration examples; Postman service/event groups
- [x] Backend integration suite and Testcontainers migration execution
- [x] Frontend lint, typecheck, tests, and production build
- [x] End-to-end curl: register, create service/environments/key, ingest event, verify PostgreSQL and filtered/detail reads, revoke, and verify cross-tenant rejection

### Phase 4 runtime policies

Paused services reject events with `409 SERVICE_PAUSED`; inactive environments and archived services also reject ingestion. Event rows preserve service/environment/key references. Service names (case-insensitive) and slugs are unique per organization; environment slugs are unique per service. API keys are environment-scoped. The 120-per-minute limit is in-memory per process and requires gateway/shared storage for multi-instance deployments.

## Phase 5 — Alert rules and incident management (implementation in progress)

Implemented V4 rule, outbox and incident schema; validated rule CRUD; asynchronous PostgreSQL outbox evaluation; fingerprint grouping, event attachment and bounded resolved-incident reopening; tenant-scoped incident filters; lifecycle transitions; active-member assignment; OWNER/ADMIN/RESPONDER investigation comments; timeline; and API-backed `/alerts`, `/incidents` and incident-detail pages. Flyway V4 and the real event-to-incident path have been exercised on PostgreSQL 17 Testcontainers. The integration scenario verifies repeated-event deduplication, event attachment, assignment, comments, timeline, and the full lifecycle. Remaining verification includes a dedicated concurrent-ingestion test and HTTP-level cross-tenant/RBAC coverage. Rule thresholds use database event windows; the worker polls PostgreSQL in-process and is designed for multi-instance at-least-once processing.

## Phase 6 — Escalation and notification engine (implementation in progress)

V5 introduces ordered user escalation policies, service/default policy selection, alert-rule association, immutable execution snapshots, PostgreSQL due-time polling with `SKIP LOCKED`, stop-on-ack/resolution, restart-safe execution rows, escalation history, in-app notifications, user preferences and read/unread APIs. The frontend includes policy configuration, notification inbox/bell and preference settings. Email remains suppressed because no provider adapter or credentials are configured. Remaining checks include full HTTP/RBAC coverage, delayed-step/restart/concurrent scheduler tests and SMTP adapter delivery verification.

## Phase 7 — AI incident intelligence (implementation in progress)

V6 adds tenant-scoped versioned analyses, durable retryable PostgreSQL jobs, incident-scoped chat history, and AI usage records. The backend has an OpenAI-compatible provider boundary, disabled-by-default configuration, sanitized context assembly, structured-response validation, per-organization analysis limits, per-user chat rate limits, tenant-scoped similarity matching, and responder/admin APIs. The frontend incident detail includes analysis, chat, and similar-incident panels; OWNER/ADMIN users have an AI usage page. The current environment has no provider credentials, so real external model execution cannot be verified and the API correctly reports `AI_PROVIDER_UNAVAILABLE`. Remaining work includes integration and cross-tenant tests, multi-worker concurrency coverage, provider failure/timeout tests, external-provider verification after credentials are configured, and deployment-specific retention/privacy review.

## Phase 8 — Analytics and SLA monitoring (implementation in progress)

V7 adds organization-scoped SLA policies, immutable per-incident target snapshots, status transition history, and indexes. Analytics APIs aggregate incident/history/event/escalation/notification/SLA records in SQL; `/analytics` and the dashboard use real API data; owners/admins can configure policies; `/reports` downloads bounded formula-safe incident CSV. MTTA uses first acknowledgement minus first seen, first MTTR uses first resolve minus first seen, and reopened actions are separately counted. SLA targets use continuous elapsed time and at-risk notifications reuse the existing notification engine. Verified with a Testcontainers event-to-incident-to-SLA lifecycle and frontend tests/build. Business-hours/holiday calculations, team/responder analytics, PDF/asynchronous reports, a separate priority field, and AI-generated analytics insights are not implemented; availability is not inferred from incidents.
