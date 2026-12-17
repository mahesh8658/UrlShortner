# URL Shortener Agentic Engineering System

A Java 25 and Spring Boot prototype that turns a URL-shortener requirement into a reviewable engineering outcome. It includes service APIs and a governed orchestration engine for greenfield, brownfield, and ambiguous work.

## Run locally

Prerequisites: Java 25 and Maven 3.9+. On macOS, use one Terminal window to start the application:

```bash
cd /path/to/UrlShortner
mvn spring-boot:run
```

Keep that terminal open. The service listens at `http://localhost:8080`. In a second Terminal window, check that it is ready:

```bash
curl http://localhost:8080/actuator/health
```

Health and metrics are available at `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`, and `/actuator/metrics`.

## URL API

Run the following commands in the same second Terminal window. This creates a short URL for Walmart, saves the returned code in `$CODE`, and prints the new short URL:

```bash
KEY="walmart-$(uuidgen)"
RESPONSE=$(curl -sS --fail-with-body -X POST http://localhost:8080/api/v1/urls \
  -H 'Content-Type: application/json' \
  -H "Idempotency-Key: $KEY" \
  -d '{"targetUrl":"https://www.walmart.com"}')
printf '%s\n' "$RESPONSE"
CODE=$(printf '%s' "$RESPONSE" | python3 -c 'import json,sys; print(json.load(sys.stdin)["code"])')
echo "Short URL: http://localhost:8080/$CODE"
```

Use the saved code to inspect the URL, view click analytics, and test the redirect:

```bash
curl "http://localhost:8080/api/v1/urls/$CODE"
curl "http://localhost:8080/api/v1/urls/$CODE/analytics"
curl -i "http://localhost:8080/$CODE"
open "http://localhost:8080/$CODE"
```

The redirect is a `302` response. Opening it in a browser follows the redirect to the target URL. A redirect increments the click count, so check analytics after testing it.

Deactivate a short URL:

```bash
curl -i -X DELETE "http://localhost:8080/api/v1/urls/$CODE"
```

Deleting a URL deactivates its code; it does not free or reactivate that code. To create another short URL for the same target, run the create commands again. They generate a new idempotency key and short code. Reusing an idempotency key returns its original URL, even if that URL has since been deactivated.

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
