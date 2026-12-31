# Event ingestion integration guide

SentinelOps accepts synchronous PostgreSQL-backed event writes at `POST /api/v1/events/ingest`. A key belongs to exactly one organization, service, and environment. The server derives all three identifiers from the key; callers cannot select another tenant or environment. Create a key from **Services → service → environment → Generate key**. The raw key is returned once and is not retrievable later.

Set the key in a secret manager or process environment. Never commit it, include it in a URL, print request headers, or attach it to client-side/browser telemetry. Rotate or revoke it from the environment configuration screen.

Do not send credentials, authorization headers, cookies, session tokens, passwords, or unnecessary personal data in messages, stack traces, tags, or metadata. SentinelOps bounds and stores submitted event content but does not infer or redact application-specific secrets. One-time create/rotate responses are marked `Cache-Control: no-store`.

## Request

Header: `X-SentinelOps-Key: $SENTINELOPS_API_KEY`

Content type: `application/json`. Maximum body: 256 KiB. Maximum message: 2,000 characters; stack trace: 48,000 characters; JSON metadata: 16 KiB; tags: 8 KiB combined. Metadata must be a JSON object. Event timestamps must be within the previous 365 days and no more than one day in the future.

```json
{
  "externalEventId": "checkout-req-8d3a",
  "eventType": "EXCEPTION",
  "severity": "HIGH",
  "message": "Payment authorization failed",
  "source": "payments-api",
  "environment": "PRODUCTION",
  "timestamp": "2026-12-31T08:12:45Z",
  "fingerprint": "PaymentGatewayTimeout",
  "exceptionName": "PaymentGatewayTimeout",
  "stackTrace": "PaymentGatewayTimeout: upstream timeout\\n  at authorize (payments.js:88)",
  "requestId": "req-8d3a",
  "traceId": "trace-2f20",
  "hostname": "payments-7d9f",
  "applicationVersion": "2026.12.31.1",
  "tags": ["checkout", "gateway"],
  "metadata": { "provider": "example", "attempt": 2 }
}
```

Supported `eventType`: `ERROR`, `EXCEPTION`, `WARNING`, `LOG`, `CUSTOM`. Supported `severity`: `CRITICAL`, `HIGH`, `MEDIUM`, `LOW`, `INFO`. `environment` is optional; if supplied it must match the environment bound to the key. `timestamp` defaults to the server receive time.

A first accepted event returns `202` with `{ "eventId": "…", "duplicate": false, "receivedAt": "…" }`. Repeating the same `externalEventId` under the same service and environment returns the original event ID with `duplicate: true`. The event body is not replaced. Without an external ID, each accepted request creates a new event.

Invalid/expired/revoked keys return `401`; paused services and inactive environments return `409`; archived services return `409`; invalid input returns `400`; oversized bodies return `413`; the per-key limiter returns `429`. The current limiter is in-process and permits 120 accepted attempts per key per minute per application instance. Use an upstream gateway limit when running multiple instances.

Paused service behavior: ingestion is rejected with `409 SERVICE_PAUSED`; no events are buffered. Archived services and inactive environments are also rejected. Events retain foreign-key references to their service/environment/key; environments with events cannot be deleted. Deactivate them instead. Production environments cannot be deleted even when empty.

## curl

```sh
export SENTINELOPS_API_KEY='sops_live_<key-id>_<secret>'

curl --fail-with-body --silent --show-error \
  -X POST 'http://localhost:8082/api/v1/events/ingest' \
  -H "X-SentinelOps-Key: ${SENTINELOPS_API_KEY}" \
  -H 'Content-Type: application/json' \
  -H 'X-Correlation-ID: checkout-test-001' \
  --data-binary @- <<'JSON'
{
  "externalEventId": "checkout-test-001",
  "eventType": "EXCEPTION",
  "severity": "HIGH",
  "message": "Payment authorization failed",
  "source": "payments-api",
  "environment": "DEVELOPMENT",
  "timestamp": "2026-12-31T08:12:45Z",
  "exceptionName": "PaymentGatewayTimeout",
  "stackTrace": "PaymentGatewayTimeout: upstream timeout\\n  at authorize (payments.js:88)",
  "requestId": "req-checkout-test-001",
  "tags": ["checkout"],
  "metadata": { "attempt": 2 }
}
JSON
```

Do not use the sample key literal. Generate and export a real key from a local SentinelOps workspace. For read/query APIs use the normal user access JWT, not the ingestion key:

```sh
curl --fail-with-body \
  'http://localhost:8082/api/v1/events?severity=HIGH&page=0&size=25' \
  -H "Authorization: Bearer ${SENTINELOPS_ACCESS_TOKEN}"
```

## Node.js

```js
const endpoint = process.env.SENTINELOPS_INGEST_URL ?? "http://localhost:8082/api/v1/events/ingest";
const apiKey = process.env.SENTINELOPS_API_KEY;
if (!apiKey) throw new Error("SENTINELOPS_API_KEY is required");

export async function sendException(error, requestId) {
  const response = await fetch(endpoint, {
    method: "POST",
    headers: { "content-type": "application/json", "x-sentinelops-key": apiKey },
    body: JSON.stringify({
      externalEventId: requestId,
      eventType: "EXCEPTION",
      severity: "HIGH",
      message: error.message.slice(0, 2000),
      source: "orders-api",
      timestamp: new Date().toISOString(),
      exceptionName: error.name,
      stackTrace: error.stack?.slice(0, 48000),
      requestId,
      tags: ["orders"],
      metadata: { operation: "create-order" },
    }),
  });
  if (!response.ok) throw new Error(`SentinelOps ingestion failed: ${response.status}`);
  return response.json();
}
```

## Java Spring Boot

Configure `SENTINELOPS_API_KEY` as an environment variable/secret and inject it. Avoid logging the request headers or the key.

```java
@Component
class SentinelOpsReporter {
    private final String endpoint = System.getenv().getOrDefault("SENTINELOPS_INGEST_URL", "http://localhost:8082/api/v1/events/ingest");
    private final String apiKey = requiredKey();
    private final RestClient client = RestClient.builder().build();

    void report(RuntimeException error, String requestId) {
        client.post().uri(endpoint).header("X-SentinelOps-Key", apiKey).contentType(MediaType.APPLICATION_JSON).body(Map.of(
                "eventType", "EXCEPTION", "severity", "HIGH",
                "message", error.getMessage(), "source", "orders-api",
                "timestamp", Instant.now().toString(), "exceptionName", error.getClass().getName(),
                "stackTrace", stack(error), "requestId", requestId,
                "tags", List.of("orders"), "metadata", Map.of("operation", "create-order")
        )).retrieve().toBodilessEntity();
    }
    private static String requiredKey() {
        String value = System.getenv("SENTINELOPS_API_KEY");
        if (value == null || value.isBlank()) throw new IllegalStateException("SENTINELOPS_API_KEY is required");
        return value;
    }
    private static String stack(Throwable error) {
        StringWriter out = new StringWriter(); error.printStackTrace(new PrintWriter(out));
        return out.toString().substring(0, Math.min(out.getBuffer().length(), 48000));
    }
}
```

Required imports include `java.time.Instant`, `java.util.*`, `java.io.*`, and Spring `RestClient`/`MediaType`.

## NestJS

```ts
@Injectable()
export class SentinelOpsReporter {
  private readonly key = process.env.SENTINELOPS_API_KEY;
  private readonly endpoint = process.env.SENTINELOPS_INGEST_URL ?? "http://localhost:8082/api/v1/events/ingest";
  constructor(private readonly http: HttpService) {
    if (!this.key) throw new Error("SENTINELOPS_API_KEY is required");
  }
  async report(error: Error, requestId: string) {
    const response = await firstValueFrom(this.http.post(this.endpoint, {
      externalEventId: requestId,
      eventType: "EXCEPTION",
      severity: "HIGH",
      message: error.message.slice(0, 2000),
      source: "orders-api",
      timestamp: new Date().toISOString(),
      exceptionName: error.name,
      stackTrace: error.stack?.slice(0, 48000),
      requestId,
      tags: ["orders"],
      metadata: { operation: "create-order" },
    }, { headers: { "X-SentinelOps-Key": this.key } }));
    return response.data;
  }
}
```

Import `HttpModule` from `@nestjs/axios` and `firstValueFrom` from `rxjs`. Install those packages only if the Nest application does not already use them.

## Tenant-safe querying

Authenticated endpoints use the active organization from the user access token and membership database check. They never accept an organization ID as authorization proof. Available reads:

- `GET /api/v1/services` (`search`, `status`, `page`, `size`, `sort`)
- `GET /api/v1/services/{serviceId}`
- `GET /api/v1/services/{serviceId}/environments`
- `GET /api/v1/services/{serviceId}/events`
- `GET /api/v1/events` (`serviceId`, `environmentId`, `severity`, `eventType`, `from`, `to`, `search`, `page`, `size`)
- `GET /api/v1/events/{eventId}` (includes stack trace and structured metadata)

Service/event list pages are database-paginated and newest-first for events. Event list responses omit stack traces and metadata; fetch an event detail only when needed. All event text is untrusted input and should be rendered as text, never HTML.
