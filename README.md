# URL Shortener Agentic Engineering System

A Java 21 and Spring Boot prototype that turns a URL-shortener requirement into a reviewable engineering outcome. It includes the service APIs and a governed orchestration engine for greenfield, brownfield, and ambiguous work.

## Run

Prerequisites: Java 21 and Maven 3.9+.

```bash
mvn clean test
mvn spring-boot:run
```

The service listens on `http://localhost:8080`. Health and metrics are available at `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`, and `/actuator/metrics`.

## URL API

Create a URL:

```bash
curl -X POST http://localhost:8080/api/v1/urls \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-1' \
  -d '{"targetUrl":"https://example.com/path","expiresAt":"2030-01-01T00:00:00Z"}'
```

Redirect with `GET /{code}`. Inspect with `GET /api/v1/urls/{code}`, read click analytics with `GET /api/v1/urls/{code}/analytics`, and deactivate with `DELETE /api/v1/urls/{code}`.

The API rejects non-HTTP(S) targets, expired links, invalid aliases, duplicate aliases, and oversized idempotency keys. Redirect analytics are captured without making the redirect depend on a separate analytics request.

## Governed orchestration API

Start a workflow:

```bash
curl -X POST http://localhost:8080/api/v1/orchestrations \
  -H 'Content-Type: application/json' \
  -d '{"scenario":"GREENFIELD","highImpact":false,"approved":false,"clarificationProvided":false}'
```

Use `GET /api/v1/orchestrations/{id}` for audit, artifacts, state, context version, and reliability metrics. High-impact workflows pause at approval. Ambiguous workflows pause at clarification. Continue them with `POST /{id}/approve` or `POST /{id}/clarify`; replan a completed or stopped workflow with `POST /{id}/replan`.

## Architecture

See [docs/architecture.md](docs/architecture.md) for the dependency graph, gates, context lineage, policy controls, retry and rollback behavior, observability, scenarios, risks, and limitations.

## Validation

The test suite covers URL validation, idempotent creation, redirect analytics, graph fan-out/fan-in, brownfield compatibility work, ambiguous clarification, high-impact approval, and unsafe-action safe-stop with rollback audit evidence.

## Prototype trade-off

The repository boundary is intentionally represented by a thread-safe in-memory adapter so the prototype runs without external services. It is replaceable through `UrlRepository`; a production deployment should provide a transactional database implementation, migrations, durable event storage, authentication, distributed rate limiting, and an external metrics/tracing backend before serving multiple instances.
