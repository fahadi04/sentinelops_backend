# API conventions

Base path: `/api/v1`. JSON errors include `timestamp`, `status`, `code`, `message`, `details`, `path`, and `correlationId`. Validation errors use `VALIDATION_ERROR`. Send `X-Correlation-ID` with 1–100 ASCII letters, digits, periods, underscores, or hyphens; otherwise the server generates a UUID. Swagger UI is `/swagger-ui.html` and OpenAPI JSON is `/v3/api-docs`.

Login and registration return an access token in JSON and set `sentinelops_refresh` as an HttpOnly cookie. Send that cookie automatically for refresh, logout, switch, and leave. Browser writes must include the allowed Origin (browsers set it automatically). Do not copy refresh tokens into JavaScript storage.

## Endpoints

| Method | Path | Authorization | Purpose |
| --- | --- | --- | --- |
| POST | `/auth/register` | Public | Create user + initial OWNER organization |
| POST | `/auth/login` | Public | Authenticate and issue session |
| POST | `/auth/refresh` | Refresh cookie | Rotate refresh token and issue access token |
| POST | `/auth/logout` | Refresh cookie | Revoke session; 204 |
| GET | `/auth/me` | Access JWT | Current user and active membership |
| GET | `/organizations` | Access JWT | List caller memberships |
| POST | `/organizations` | Access JWT | Create organization (caller becomes OWNER); 201 |
| GET | `/organizations/current` | Member | Current organization |
| PATCH | `/organizations/current` | OWNER/ADMIN | Rename current organization |
| GET | `/organizations/current/members?page=0&size=25` | Member | Paginated member list |
| PATCH | `/organizations/current/members/{userId}/role` | OWNER/ADMIN | Change member role |
| DELETE | `/organizations/current/members/{userId}` | OWNER/ADMIN | Remove member; 204 |
| POST | `/organizations/switch` | Access JWT + refresh cookie | Switch to an authorized membership |
| POST | `/organizations/current/leave` | Member + refresh cookie | Leave organization; owner is protected; 204 |
| POST | `/organizations/current/invitations` | OWNER/ADMIN | Create invitation; token returned once; 201 |
| GET | `/organizations/current/invitations?page=0&size=25` | OWNER/ADMIN | Paginated invitations, without token |
| DELETE | `/organizations/current/invitations/{invitationId}` | OWNER/ADMIN | Cancel invitation; 204 |
| POST | `/invitations/accept` | Access JWT | Accept matching email invitation |

## Curl examples

```sh
API=http://localhost:8082/api/v1
ORIGIN=http://localhost:3000
COOKIE=/tmp/sentinelops-cookie.txt

# Register a user and initial organization (save accessToken from response)
curl -i -c "$COOKIE" -H "Origin: $ORIGIN" -H 'Content-Type: application/json' \
  -d '{"name":"Avery Singh","email":"avery@example.test","password":"Strong-Password-51!","organizationName":"Avery Operations"}' "$API/auth/register"

# Login (cookie jar receives rotating refresh cookie)
curl -i -c "$COOKIE" -H "Origin: $ORIGIN" -H 'Content-Type: application/json' \
  -d '{"email":"avery@example.test","password":"Strong-Password-51!"}' "$API/auth/login"

# Set ACCESS from the login/register JSON response
curl -H "Authorization: Bearer $ACCESS" "$API/auth/me"
curl -b "$COOKIE" -c "$COOKIE" -H "Origin: $ORIGIN" -X POST "$API/auth/refresh"
curl -b "$COOKIE" -H "Origin: $ORIGIN" -X POST "$API/auth/logout"

curl -H "Authorization: Bearer $ACCESS" -H 'Content-Type: application/json' \
  -d '{"name":"Secondary Operations"}' "$API/organizations"
curl -H "Authorization: Bearer $ACCESS" "$API/organizations"
curl -H "Authorization: Bearer $ACCESS" "$API/organizations/current"
curl -X PATCH -H "Authorization: Bearer $ACCESS" -H 'Content-Type: application/json' \
  -d '{"name":"Avery SRE"}' "$API/organizations/current"
curl -H "Authorization: Bearer $ACCESS" "$API/organizations/current/members?page=0&size=25"
curl -X PATCH -H "Authorization: Bearer $ACCESS" -H 'Content-Type: application/json' \
  -d '{"role":"RESPONDER"}' "$API/organizations/current/members/$MEMBER_USER_ID/role"
curl -X DELETE -H "Authorization: Bearer $ACCESS" "$API/organizations/current/members/$MEMBER_USER_ID"
curl -b "$COOKIE" -H "Origin: $ORIGIN" -H "Authorization: Bearer $ACCESS" -H 'Content-Type: application/json' \
  -d '{"organizationId":"00000000-0000-0000-0000-000000000000"}' "$API/organizations/switch"
curl -b "$COOKIE" -H "Origin: $ORIGIN" -H "Authorization: Bearer $ACCESS" -X POST "$API/organizations/current/leave"

curl -H "Authorization: Bearer $ACCESS" -H 'Content-Type: application/json' \
  -d '{"email":"teammate@example.test","role":"RESPONDER"}' "$API/organizations/current/invitations"
curl -H "Authorization: Bearer $ACCESS" "$API/organizations/current/invitations?page=0&size=25"
curl -X DELETE -H "Authorization: Bearer $ACCESS" "$API/organizations/current/invitations/$INVITATION_ID"
curl -H "Authorization: Bearer $INVITEE_ACCESS" -H 'Content-Type: application/json' \
  -d '{"token":"ONE_TIME_TOKEN_FROM_CREATE_RESPONSE"}' "$API/invitations/accept"
```

The role endpoint expects `{ "role": "RESPONDER" }` at `/organizations/current/members/{userId}/role`. Tokens and IDs in the examples are placeholders. For production, HTTPS and `AUTH_COOKIE_SECURE=true` are required.

## CORS and environment

`CORS_ALLOWED_ORIGINS` is a comma-separated list of exact origins. Credentialed CORS rejects wildcard origins. `JWT_SECRET_BASE64` must decode to at least 32 bytes. Other auth settings are documented in `.env.example` and `docs/LOCAL_SETUP.md`.

## Phase 5 endpoints

- Alert rules: `POST/GET /api/v1/alert-rules`, `GET/PATCH/DELETE /api/v1/alert-rules/{ruleId}`, and `POST .../{ruleId}/enable|disable`.
- Incidents: `GET /api/v1/incidents` with status, severity, serviceId, environmentId, assigneeId, search, page, size and sort filters; `GET /api/v1/incidents/{id}`.
- Lifecycle: `POST /api/v1/incidents/{id}/acknowledge|investigate|resolve|reopen`.
- Assignment: `POST /api/v1/incidents/{id}/assign` with `{ "userId": "..." }`; `DELETE /api/v1/incidents/{id}/assignee` unassigns.
- Collaboration: `GET/POST /api/v1/incidents/{id}/comments`, `PATCH/DELETE /api/v1/incidents/{id}/comments/{commentId}`, and `GET /api/v1/incidents/{id}/timeline`.

Alert rule writes require OWNER or ADMIN. Incident operations and private investigation notes require OWNER, ADMIN or RESPONDER. Members can read incident summaries and timelines; only active organization members can be assigned.

## Phase 6 endpoints

- Policies: `POST/GET /api/v1/escalation-policies`, `GET/PATCH/DELETE /api/v1/escalation-policies/{id}`, `POST .../{id}/enable|disable`. Create/update bodies include ordered `steps` with `{ "delaySeconds": 0, "userId": "..." }`; `serviceId` associates a service policy and `defaultPolicy` selects the organization default.
- Alert rule association: `PATCH /api/v1/alert-rules/{ruleId}/escalation-policy` with `{ "policyId": "..." }`; send `null` to clear it.
- Notifications: `GET /api/v1/notifications?page=0&size=25`, `GET /api/v1/notifications/unread-count`, `PATCH /api/v1/notifications/{id}/read`, `PATCH /api/v1/notifications/read-all`.
- Preferences: `GET/PATCH /api/v1/notification-preferences`. Updates are scoped to the authenticated user and active organization.
- Escalation timeline: `GET /api/v1/incidents/{id}/escalations`.

Policy writes require OWNER or ADMIN. Policy targets must be active members. Notification queries and preferences always use the authenticated user and organization claims validated by active membership.

## Phase 7 endpoints

- Analysis: `POST/GET /api/v1/incidents/{id}/ai-analysis`, `GET .../history?page=0&size=20`, and `POST .../retry`; retrieve an analysis with `GET /api/v1/ai-analysis/{analysisId}` and cancel pending work with `POST /api/v1/ai-analysis/{analysisId}/cancel`.
- Investigation assistant: `POST /api/v1/incidents/{id}/ai-chat` with `{ "message": "..." }`; retrieve conversation messages with `GET /api/v1/incidents/{id}/ai-chat` or `/ai-chat/history`.
- Similar incidents: `GET /api/v1/incidents/{id}/similar?limit=10` uses fingerprint and event evidence, never title alone.
- Usage: `GET /api/v1/ai/usage` is OWNER/ADMIN only.

Analysis and chat require OWNER, ADMIN or RESPONDER. Provider keys are backend-only. See [AI incident intelligence](AI_INCIDENT_INTELLIGENCE.md) for configuration, privacy, processing, and curl examples.
