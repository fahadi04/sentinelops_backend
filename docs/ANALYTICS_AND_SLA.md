# Analytics and SLA monitoring

## Metric definitions

All APIs accept `from` and `to` as ISO-8601 instants. The default period is the last 30 days; periods longer than 366 days are rejected. The interval is half-open (`from` inclusive, `to` exclusive). Trends and report timestamps use UTC because organizations do not yet have a persisted reporting timezone.

- Incident total and current status counts use incidents created in the selected period. `Open` means `TRIGGERED`, `ACKNOWLEDGED`, `INVESTIGATING`, or `REOPENED` at query time.
- Reopened is the count of `REOPENED` history events in the reporting period for those incidents.
- Volume change compares total incidents with the immediately preceding period of the same duration. It is unavailable when the previous period is empty.
- MTTA is the average of first `ACKNOWLEDGED` history time minus `incidents.first_seen`, for incidents with an acknowledgement. Pending acknowledgement is reported separately.
- First resolution time (first MTTR) is the average of first `RESOLVED` history time minus `incidents.first_seen`. Unresolved incidents are excluded and counted separately. Reopens do not replace this first-resolution measure.
- SLA compliance is the percentage of tracked incidents whose response and resolution both reached `MET`. No applicable tracked incidents yields an unavailable value, not zero.
- Escalation `queuedSteps` measures notification enqueue records. `deliveredNotifications` counts notification delivery rows with `SENT`; queued is not treated as delivered.
- Service event volume uses `events.received_at`. Incident counts and response metrics use incident records and history.

The overview cohort's status figures describe current status for incidents created during the period; they are not historical as-of snapshots. Severity is currently the platform's priority-like dimension; there is no separate incident priority field.

## SLA policy selection and evaluation

Policies are organization scoped and may optionally match service, environment, and severity. Matching policies are ordered by environment specificity, then service specificity, then severity specificity, then most recent effective date and creation time. The selected target values and policy name are snapshotted into `incident_sla_tracking`; later policy edits do not change existing tracking rows. New and edited policies cannot take effect in the past. Deleting a policy with tracking history disables it and retains it for foreign key/history integrity.

Response time is first acknowledgement minus first seen. First resolution is first resolve action minus first seen. Targets use continuous elapsed seconds in UTC. `timezone` is validated and stored for administration, but business-hours schedules, holidays, and pause/resume are not implemented. The configurable at-risk threshold defaults to 80% of the target (`SLA_AT_RISK_RATIO`); overdue work becomes `BREACHED`. A PostgreSQL-backed poller reselects pending work after restarts, takes an advisory lock, and updates at most 500 rows per poll. Status changes append `incident_sla_history`. At-risk and breach notifications reuse the notification engine with idempotency keys.

## Endpoints

- `GET /api/v1/analytics/overview`
- `GET /api/v1/analytics/incidents/trends`
- `GET /api/v1/analytics/incidents/distribution?dimension=severity|status|priority|service|environment|alertRule`
- `GET /api/v1/analytics/services`
- `GET /api/v1/analytics/escalations`
- `GET /api/v1/analytics/sla`
- `GET|POST /api/v1/sla-policies`, `GET|PATCH|DELETE /api/v1/sla-policies/{id}`, `POST /api/v1/sla-policies/{id}/enable|disable`
- `GET /api/v1/incidents/{id}/sla` and `/sla/history`
- `GET /api/v1/reports/incidents.csv` (organization scoped; operational role required; 10,000 row cap)

Policy writes require OWNER/ADMIN. Read APIs require an active organization membership. CSV values are quoted, quotes doubled, and formula-leading cells prefixed with an apostrophe.

## Current scope limits

Analytics has no responder/team metrics because the backend has no team membership model. PDF and asynchronous reports are not available. Business-hours and holiday calendars are not available. AI insights are not called from analytics requests. Service availability is not inferred from incident counts.
