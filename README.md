# SignalLens

SignalLens is an incident monitoring backend with a sample producer application. It accepts application error events, publishes them to Kafka, processes them asynchronously, and groups matching failures for investigation and status management.

## What is implemented

- `services/event-ingestion`: `POST /api/v1/events`, request validation, a 64 KiB request limit, Kafka publishing, and HTTP error responses.
- `services/event-consumer`: Kafka consumption, bounded retries and dead-letter publishing, PostgreSQL event persistence, failure fingerprinting/grouping, paginated query APIs, and group status transitions.
- `signallens-demo-app`: sample Spring Boot application that reports unhandled exceptions to SignalLens and provides endpoints to generate representative failures.
- `infrastructure/docker/docker-compose.yml`: local single-node Kafka broker.

There is no frontend, gateway, authentication/authorization, rate limiting, Redis, AI investigation, or telemetry stack in the current repository.

## Repository layout

```text
docs/                       Architecture and API reference
infrastructure/docker/      Local Kafka Compose configuration
services/event-ingestion/   Event HTTP API and Kafka producer
services/event-consumer/    Kafka consumer, persistence, failure APIs
signallens-demo-app/         Sample event-producing applications
```

## Requirements

- Java 25
- Docker with Docker Compose
- PostgreSQL reachable at `127.0.0.1:5432`

## Local setup

Start Kafka from the repository root:

```powershell
docker compose -f infrastructure/docker/docker-compose.yml up -d
```

The Compose file provisions Kafka at `localhost:9092`; it does not provision PostgreSQL. Create a PostgreSQL database named `signallens` with a user/password, then set the `signallens_db_pswrd` environment variable to that user's password. The consumer configuration currently expects username `signaladmin` and database `signallens` at `127.0.0.1:5432`. Hibernate creates or updates tables on startup (`ddl-auto=update`).

Run each backend service from its directory:

```powershell
cd services/event-ingestion
./mvnw spring-boot:run
```

```powershell
cd services/event-consumer
./mvnw spring-boot:run
```

Run the demo producer on port `8082`:

```powershell
cd signallens-demo-app
./mvnw spring-boot:run
```

An alternate application configuration is provided in `application-service-b.properties` for a second demo instance on port `8083`. Both demo configurations send events to `http://localhost:8080/api/v1/events`.

Run a module's tests using `./mvnw test` from its directory. Consumer and ingestion integration tests use containerized dependencies and may require Docker.

## Try the demo

- `GET http://localhost:8082/demo/failure` raises a sample exception. The demo's global exception handler reports it to SignalLens and returns an HTTP 500 response.
- `GET http://localhost:8082/demo/null-pointer` reports a null-pointer failure.
- `GET http://localhost:8082/demo/severity-test` sends the same message with `WARN` and `ERROR` severities.
- Other demo endpoints exercise case, whitespace, numeric-message, and exception-type variations for grouping behavior.

The consumer's failure group API is on port `8081` at `/api/failure-groups`. See [docs/event-schema.md](docs/event-schema.md) for request fields, endpoints, and response behavior, and [docs/architecture.md](docs/architecture.md) for the service and data flow details.

## Current limitations

HTTP `202 Accepted` confirms Kafka acknowledged publishing, not that PostgreSQL processing has completed. The local Kafka setup is a single broker. PostgreSQL must be provided separately. Authentication, authorization, producer-side durable idempotency, secret redaction, frontend, and production deployment configuration are not implemented.
