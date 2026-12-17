# URL Shortener Agentic Engineering System

A Java 25 and Spring Boot prototype that turns a URL-shortener requirement into a reviewable engineering outcome. It includes service APIs and a governed orchestration engine for greenfield, brownfield, and ambiguous work.

## Run

Prerequisites: Java 25 and Maven 3.9+.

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
  -d '{
    "scenario":"GREENFIELD",
    "highImpact":false,
    "approved":false,
    "clarificationProvided":false,
    "requirementText":"Build a URL shortener with analytics and privacy controls."
  }'
```

Use `GET /api/v1/orchestrations/{id}` for the dependency graph, stage artifacts, audit lineage, state, context version, and reliability metrics. High-impact workflows pause at approval. Ambiguous workflows pause at clarification. Continue them with `POST /{id}/approve` or `POST /{id}/clarify`. Replan a completed or safe-stopped workflow with `POST /{id}/replan` and a `changedContext`; high-impact replans wait for fresh approval.

The workflow builds parallel design/review branches, joins them before implementation, and dynamically adds compatibility, security, and compliance reviews based on scenario and requirement context. Stages produce context-versioned engineering briefs, plans, checklists, and release decisions. Exhausted retries fall back to a safe stop; release policy denials are not retried. Reversible stage artifacts are compensated and recorded in the audit trail.

## Architecture

See [docs/architecture.md](docs/architecture.md) for the dependency graph, gates, context lineage, policy controls, retry and rollback behavior, observability, scenarios, risks, and limitations.

## Validation

The test suite covers URL validation, concurrent idempotency-key saves, end-to-end URL creation/redirect/analytics, graph fan-out/fan-in, context-driven replanning, brownfield compatibility work, ambiguous clarification, renewed high-impact approval, bounded retries, policy safe-stop, and artifact rollback.

## Prototype trade-off

The repository boundary is intentionally represented by a thread-safe in-memory adapter so the prototype runs without external services. Workflow stage artifacts are deterministic templates, not code produced by an external LLM/agent; policy checks are demonstrative phrase rules, not a security or compliance system. The adapter is replaceable through `UrlRepository`. A production deployment should provide a transactional database, migrations, durable event storage, authenticated/authorized approvals, formal policy evaluation, distributed rate limiting, and external metrics/tracing before serving multiple instances.
