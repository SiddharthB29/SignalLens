# SignalLens Architecture

**Status:** Current repository implementation (December 2026).

## System overview

SignalLens has three Spring Boot applications: the event ingestion API, the event consumer and failure management API, and a demo producer app. Kafka connects ingestion to consumer processing. The consumer stores events, occurrences, and failure groups in PostgreSQL.

```text
Demo producer (8082 / optional second instance 8083)
       │ POST /api/v1/events
       ▼
Event ingestion (8080) ──► Kafka topic: signallens.events
                                     │
                                     ▼
                           Event consumer + APIs (8081)
                                     │
                                     ▼
                                PostgreSQL
                                     ▲
                    GET/PATCH /api/failure-groups
```

## Applications and responsibilities

### Event ingestion

`services/event-ingestion` exposes `POST /api/v1/events`. It parses and validates the payload, normalizes selected string fields, enforces a 64 KiB request-body limit, and publishes a JSON event to Kafka using `eventId` as the record key. It returns `202 Accepted` when Kafka's send future succeeds, `503 Service Unavailable` on a publish failure, `400 Bad Request` for malformed or invalid input, and `413 Payload Too Large` for oversized requests.

This service has no authentication, rate limiting, persistent acceptance ledger, or duplicate payload comparison. A Kafka key selects a partition; it does not deduplicate producer submissions.

### Kafka

`infrastructure/docker/docker-compose.yml` provisions one Apache Kafka 4.1.1 broker at `localhost:9092`, with three partitions and a named data volume. The shared input topic is `signallens.events`; the consumer group is `signallens-event-consumer`. The consumer's dead-letter publisher targets `signallens.events.DLT` and preserves the source record's partition number. The Compose file does not provision PostgreSQL.

### Event consumer and database

`services/event-consumer` runs both the Kafka listener and the failure-group REST API on port `8081`. PostgreSQL must be installed or otherwise provided separately and reachable at `127.0.0.1:5432`; the default database and user are `signallens` and `signaladmin`. The database password is read from `signallens_db_pswrd`. Hibernate is configured with `ddl-auto=update` and SQL logging enabled.

On delivery, the consumer classifies severities as `Warning`, `Application Error`, or `Critical Failure`. It writes a processed event keyed by `eventId`, then writes an occurrence and updates or creates a failure group in transactional service calls. Database uniqueness constraints and `INSERT ... ON CONFLICT DO NOTHING` protect against repeated event IDs. The occurrence and group updates happen only when the processed event is newly inserted.

Failure group fingerprints are SHA-256 hashes over service name, environment, exception type, and normalized message. Normalization strips outer whitespace, lowercases, and collapses whitespace. It does not remove changing numbers, IDs, or other variable values. New groups begin `OPEN`. A new occurrence reopens a `RESOLVED` group and updates the first/last seen values and occurrence count.

### Consumer retry and dead-letter handling

The consumer configures a `DefaultErrorHandler` with three retries after the initial delivery. The exponential backoff starts at 1 second, doubles between attempts, and is capped at 4 seconds. After retries are exhausted, `DeadLetterPublishingRecoverer` publishes to `signallens.events.DLT` at the same partition number as the source record. The recoverer fails if the Kafka send result fails. The DLT topic is not explicitly provisioned by Compose; Kafka topic auto-creation must be enabled or the topic must be created with enough partitions for the source partition mapping.

This is at-least-once style processing with database duplicate guards, not an exactly-once guarantee across Kafka and PostgreSQL. No transactional outbox or distributed transaction ties the HTTP acceptance and consumer database commit together.

### Demo producer

`signallens-demo-app` demonstrates reporting exceptions from an application to the ingestion API. The default configuration runs on port `8082`, identifies the producer as `signallens-demo-app`, and targets `http://localhost:8080/api/v1/events`. A second properties file configures a second instance on port `8083` with service name `signallens-demo-service-b`.

The global exception handler logs unhandled exceptions, reports them with a generated UUID, timestamp, stack trace, environment `DEVELOPMENT`, and metadata, then returns a generic HTTP 500 response to its caller. The reporting client logs submission failures and does not propagate them to the caller. The `/demo` endpoints generate sample failures and controlled message/severity variations.

## Failure management API

The consumer exposes:

- `GET /api/failure-groups`: paginated list with optional status, service name, and environment filters.
- `GET /api/failure-groups/{id}`: one group.
- `GET /api/failure-groups/{id}/occurrences`: paginated occurrence history.
- `PATCH /api/failure-groups/{id}/acknowledge`: `OPEN` to `ACKNOWLEDGED`.
- `PATCH /api/failure-groups/{id}/resolve`: `OPEN` or `ACKNOWLEDGED` to `RESOLVED`.
- `PATCH /api/failure-groups/{id}/reopen`: `RESOLVED` to `OPEN`.

Pages default to 20 rows and allow at most 100. Sort properties are allowlisted, and only one sort field is accepted. A new occurrence can also reopen a resolved group asynchronously. The API does not implement authentication or authorization.

## Event lifecycle

1. A producer sends a JSON event to the ingestion API.
2. The API validates it and waits for the Kafka producer result before returning `202`.
3. The consumer receives the event and processes it; failures are retried and eventually sent to the DLT.
4. On successful processing, the event and failure grouping data are committed to PostgreSQL.
5. Clients query groups and occurrences or change group status through the consumer API.

The HTTP response only confirms broker acknowledgement. The event can still be awaiting consumption or database persistence when the producer receives `202`.

## Local runtime topology and gaps

Applications are configured to use `localhost` endpoints, so the expected local arrangement is to run Spring Boot applications on the host, Kafka in Compose, and PostgreSQL as a separate local service. There is no frontend, gateway, Redis, authentication provider, AI/RAG component, tracing/metrics stack, schema migration tool, or production deployment configuration in the repository.
