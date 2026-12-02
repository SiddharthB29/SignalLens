# Event Schema and API Reference

**Status:** Current repository implementation (December 2026)<br>
**Ingestion API:** v1

This reference covers the event ingestion contract, consumer failure-group APIs, and the demo producer behavior.

## Submit an event

Send one JSON object per request to `POST http://localhost:8080/api/v1/events` with `Content-Type: application/json`.

```json
{
  "eventId": "evt-10001",
  "serviceName": "payment-service",
  "environment": "DEVELOPMENT",
  "occurredAt": "2026-10-25T06:30:00Z",
  "severity": "ERROR",
  "message": "Database connection timed out",
  "exceptionType": "SQLTransientConnectionException",
  "stackTrace": "Example stack trace",
  "traceId": "trace-abc123",
  "metadata": {
    "endpoint": "/api/payments",
    "region": "local"
  }
}
```

| Field | Type | Required | Implemented constraints and behavior |
| --- | --- | --- | --- |
| `eventId` | String | Yes | Non-blank; up to 100 characters; trimmed. Used as the Kafka key and consumer event identity. |
| `serviceName` | String | Yes | Non-blank; up to 100 characters; trimmed. |
| `environment` | Enum string | Yes | `DEVELOPMENT`, `STAGING`, or `PRODUCTION`; input is case-insensitive. |
| `occurredAt` | ISO 8601 date-time string | Yes | Parsed as `OffsetDateTime`; include `Z` or an explicit UTC offset. |
| `severity` | Enum string | Yes | `WARN`, `ERROR`, or `FATAL`; input is case-insensitive. |
| `message` | String | Yes | Non-blank; up to 2,000 characters; trimmed. |
| `exceptionType` | String or null | No | Up to 200 characters; trimmed; blank becomes null. |
| `stackTrace` | String or null | No | Up to 20,000 characters; supplied content is preserved. |
| `traceId` | String or null | No | Up to 128 characters; trimmed; blank becomes null. |
| `metadata` | JSON object or null | No | Up to 50 top-level entries and nesting depth 5. The whole request is also limited to 64 KiB. |

The request DTO maps to the Kafka event with these same fields. `receivedAt` is not accepted. The consumer records a processing timestamp as `processedAt`. Metadata is carried in the Kafka payload but is not currently persisted in the consumer's processed event entity or returned in occurrence responses.

## Ingestion responses

After Kafka acknowledges a successful send, the API responds `202 Accepted`:

```json
{
  "status": "accepted",
  "eventId": "evt-10001",
  "message": "Event published successfully"
}
```

| Status | Behavior |
| --- | --- |
| `400 Bad Request` | Invalid payload, malformed JSON, invalid enum, or invalid timestamp. Bean validation errors include a `fieldErrors` map; unreadable JSON gets a general message. |
| `413 Payload Too Large` | Request body exceeds 65,536 bytes. The filter checks both declared content length and bytes read. |
| `503 Service Unavailable` | Kafka send fails; the API does not return a successful acceptance response. |

The ingestion service has no authentication, authorization, or rate limiting. It has no durable producer-side idempotency ledger and does not compare payloads for repeated IDs. Repeated submissions may reach Kafka more than once; the consumer's PostgreSQL event ID constraint suppresses repeated database processing after a record has been stored. HTTP `202` does not mean that consumer processing or database persistence is complete.

## Failure group API

The API is served by the consumer at `http://localhost:8081`. List responses use Spring's paged DTO representation. `page` is zero-based; `size` defaults to 20 and must be from 1 to 100. At most one sort property may be specified.

### List groups

`GET /api/failure-groups`

Optional query parameters:

- `status`: `OPEN`, `ACKNOWLEDGED`, or `RESOLVED` (case-insensitive).
- `serviceName`: exact value match after trimming.
- `environment`: `DEVELOPMENT`, `STAGING`, or `PRODUCTION` (case-insensitive).
- `page`, `size`, and `sort`: pageable query parameters. Default sort is `lastSeenAt,desc`.

Allowed group sort fields: `id`, `serviceName`, `environment`, `status`, `firstSeenAt`, `lastSeenAt`, `occurrenceCount`.

Example: `GET /api/failure-groups?status=OPEN&page=0&size=20&sort=lastSeenAt,desc`.

### Get a group and occurrences

- `GET /api/failure-groups/{id}` returns `id`, `fingerprint`, `serviceName`, `environment`, `exceptionType`, `normalizedMessage`, `status`, `firstSeenAt`, `lastSeenAt`, and `occurrenceCount`.
- `GET /api/failure-groups/{id}/occurrences` returns a page of occurrences with `occurrenceId`, `eventId`, `serviceName`, `environment`, `severity`, `classification`, `message`, `occurredAt`, `processedAt`, `createdAt`, and `traceId`. Default sort is `occurredAt,desc`.

Allowed occurrence sort fields: `id`, `occurredAt`, `createdAt`.

### Change group status

Use `PATCH` with no request body:

- `/api/failure-groups/{id}/acknowledge`: `OPEN` → `ACKNOWLEDGED`.
- `/api/failure-groups/{id}/resolve`: `OPEN` or `ACKNOWLEDGED` → `RESOLVED`.
- `/api/failure-groups/{id}/reopen`: `RESOLVED` → `OPEN`.

Each returns the updated group object. IDs must be positive. Missing groups return 404, invalid IDs/filters/page/sort return 400, and unavailable status transitions return 409. Authentication and authorization are not implemented.

## Grouping and processing behavior

The consumer generates a SHA-256 fingerprint from service name, environment, exception type, and normalized message. Normalization strips outer whitespace, lowercases, and collapses whitespace. Numeric IDs and other changing message values are not removed, so messages that differ in those values can produce distinct groups. Different exception types also produce different fingerprints.

Processed events are keyed by `eventId`. A new occurrence is inserted once and increments its group's count. `firstSeenAt` and `lastSeenAt` track the minimum and maximum occurrence times. If a new occurrence arrives for a resolved group, the group becomes `OPEN` again. The consumer API's explicit status transitions are described above.

Severity maps to a display classification in stored events: `WARN` becomes `Warning`, `ERROR` becomes `Application Error`, and `FATAL` becomes `Critical Failure`.

## Demo producer

The `signallens-demo-app` runs by default on port `8082`; the optional second application configuration uses port `8083`. Both send events to `http://localhost:8080/api/v1/events`. Calling `/demo/failure` or `/demo/null-pointer` triggers an exception handled by its global exception handler, which logs the exception, submits an event, and returns a generic HTTP 500 response. The generated event includes a UUID, current offset timestamp, `DEVELOPMENT` environment, exception class, stack trace, and small metadata object. Submission failures are logged by the client and are not propagated back to the demo caller.

Additional demo endpoints are `/demo/case-normalization`, `/demo/case-normalization-lower`, `/demo/whitespace-normalization`, `/demo/numeric-variation`, `/demo/numeric-variation-second`, `/demo/exception-type-illegal-state`, and `/demo/exception-type-null-pointer`. They exercise message/exception grouping behavior; `/demo/severity-test` reports the same message at `WARN` and `ERROR`. These are diagnostic examples, not additional ingestion API operations.

## Kafka retry and dead-letter behavior

The consumer retries processing three times after the first failure, with exponential backoff starting at 1 second and capped at 4 seconds. After retries are exhausted, the recoverer publishes the record to `signallens.events.DLT` using the same partition number. The DLT topic is not provisioned in the current Compose file; it must be available with a compatible partition count or Kafka topic auto-creation must support it. Consumer processing uses database uniqueness guards but does not provide exactly-once semantics across Kafka and PostgreSQL.

## Security and operational limits

The local Compose file starts only Kafka. PostgreSQL must be supplied separately; the consumer expects `signallens` database, `signaladmin` user, `127.0.0.1:5432`, and password from `signallens_db_pswrd`. No authentication, authorization, secret redaction, or production secrets management is implemented. Avoid sending credentials or other secrets in messages, stack traces, or metadata.
