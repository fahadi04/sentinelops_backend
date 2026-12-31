# AI incident intelligence

## Architecture

The AI boundary is `AiProvider`; business services depend on that interface. `OpenAiCompatibleProvider` speaks the OpenAI chat completions API and accepts an OpenAI-compatible base URL and model. Provider credentials stay in the backend environment. The shipped default is `AI_PROVIDER=none`, so API calls return an explicit `AI_PROVIDER_UNAVAILABLE` response until an external provider is configured. No local model is installed and no response is fabricated.

Analysis requests take a tenant-scoped snapshot of incident data, redact credentials and personal contact details, and enqueue a PostgreSQL job. `AiAnalysisScheduler` submits bounded work to a dedicated executor; workers claim due jobs using `FOR UPDATE SKIP LOCKED` and an organization advisory lock enforces concurrent-job limits across instances. The job and versioned analysis survive restarts. Transient provider and malformed-structure failures retry with exponential delays, up to `AI_RETRY_LIMIT`. The latest status is visible in the incident panel. Chat is incident and organization scoped and calls the provider synchronously with a 30 second default timeout.

## Context and privacy

Context includes the incident and alert rule, newest attached events, matching fingerprint incidents, recent investigation comments, and history. Event messages, stack traces, comments, and all other incident text are treated as untrusted data in the provider instructions. The context collector excludes arbitrary JSON metadata, limits event/comment/history counts and total serialized size, trims large fields, deduplicates repeated event samples, and redacts bearer credentials, common credential fields, and email addresses. Only the authenticated organization’s rows are selected. Provider credentials and raw provider response bodies are not logged or returned to the frontend. AI output remains advisory; production changes require human review and execution.

## Configuration

Add these values to `backend/.env` (never to the frontend env):

```dotenv
AI_PROVIDER=openai-compatible
AI_BASE_URL=https://api.openai.com/v1
AI_API_KEY=replace-with-provider-key
AI_OPENAI_MODEL=gpt-4o-mini
AI_MAX_OUTPUT_TOKENS=1600
AI_REQUEST_TIMEOUT_SECONDS=30
AI_RETRY_LIMIT=3
AI_MAX_CONTEXT_CHARACTERS=12000
AI_MAX_REQUESTS_PER_ORGANIZATION_PER_DAY=100
AI_MAX_CONCURRENT_JOBS=2
AI_MAX_CHAT_REQUESTS_PER_USER_PER_MINUTE=10
AI_POLL_DELAY_MS=1000
AI_WORKER_ENABLED=true
AI_RETENTION_ENABLED=true
AI_RETENTION_DAYS=90
AI_RETENTION_CRON=0 30 3 * * *
```

For Anthropic, set `AI_PROVIDER=anthropic`, `AI_API_KEY`, and optionally `AI_ANTHROPIC_BASE_URL` and `AI_ANTHROPIC_MODEL` (default `claude-sonnet-4-5`). OpenAI-compatible providers use `AI_BASE_URL` and `AI_OPENAI_MODEL`.

Use `AI_PROVIDER=none` and an empty key to disable calls. The configured provider must support chat completions and JSON mode. `AI_MAX_CONCURRENT_JOBS` limits queued plus processing jobs per organization. Token usage is recorded when the provider returns it. Cost remains unavailable because pricing is not configured. `AI_MAX_REQUESTS_PER_ORGANIZATION_PER_DAY` limits new analysis versions; chat has a separate database-backed per-user minute rate limit. Terminal analysis snapshots, conversation history, and usage records are purged after `AI_RETENTION_DAYS` (90 days by default); set `AI_RETENTION_DAYS=0` to disable automated AI data retention cleanup.

## API examples

```sh
API=http://localhost:8082/api/v1
# ACCESS is the active organization member access JWT.
curl -X POST -H "Authorization: Bearer $ACCESS" "$API/incidents/$INCIDENT_ID/ai-analysis"
curl -H "Authorization: Bearer $ACCESS" "$API/incidents/$INCIDENT_ID/ai-analysis"
curl -H "Authorization: Bearer $ACCESS" "$API/incidents/$INCIDENT_ID/ai-analysis/history?page=0&size=20"
curl -X POST -H "Authorization: Bearer $ACCESS" "$API/incidents/$INCIDENT_ID/ai-analysis/retry"
curl -X POST -H "Authorization: Bearer $ACCESS" -H 'Content-Type: application/json' \
  -d '{"message":"Which event is most relevant, and what should I inspect next?"}' \
  "$API/incidents/$INCIDENT_ID/ai-chat"
curl -H "Authorization: Bearer $ACCESS" "$API/incidents/$INCIDENT_ID/ai-chat/history?page=0&size=50"
curl -H "Authorization: Bearer $ACCESS" "$API/incidents/$INCIDENT_ID/similar?limit=10"
curl -H "Authorization: Bearer $ACCESS" "$API/ai/usage"
```

Analysis and chat require OWNER, ADMIN, or RESPONDER membership. Usage is limited to OWNER and ADMIN. All lookups are bound to the caller’s active organization. A `503 AI_PROVIDER_UNAVAILABLE` means the backend has no external provider credentials configured.

## Tests

Automated tests use isolated fakes or provider-disabled configuration; they do not count as real provider verification. To test a configured external provider, set backend-only credentials and exercise the curl examples with a real incident. Do not include real customer secrets in test events. The backend currently does not include a fake provider profile; provider adapter unit tests and sanitized-context tests run without credentials.
