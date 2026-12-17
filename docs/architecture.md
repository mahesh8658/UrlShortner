# Architecture and Engineering Summary

## Requirement normalization

The system has two bounded contexts:

1. The URL service creates, resolves, deactivates, and reports on short links. It validates HTTP(S) targets, rejects expired links, uses collision-safe random codes, supports custom aliases, and makes repeated creates safe with `Idempotency-Key`.
2. The governed orchestration service demonstrates controlled SDLC autonomy. It turns a scenario and requirement context into a dependency graph, executes only after entry gates, records context-versioned artifacts and decisions, and stops at human-controlled boundaries.

## URL data flow

```mermaid
flowchart LR
  Client --> UrlController
  UrlController --> ShortUrlService
  ShortUrlService --> UrlRepository
  ShortUrlService --> AnalyticsService
  Client --> RedirectController
  RedirectController --> ShortUrlService
  ShortUrlService --> AnalyticsService
  Actuator --> HealthAndMetrics
```

`InMemoryUrlRepository` is the replaceable persistence adapter. The service uses concurrent maps and atomic updates for this prototype; it must be replaced by a transactional store with a unique code index for multi-instance production use.

## Orchestration control flow

```mermaid
flowchart TD
  Start[Create workflow] --> Entry{Entry gate}
  Entry -->|ambiguous| Clarify[Human clarification]
  Entry -->|high impact| Approval[Human approval]
  Entry -->|accepted| Requirements[Requirements]
  Clarify --> Requirements
  Approval --> Requirements
  Requirements --> Architecture[Architecture]
  Requirements --> Risk[Risk review]
  Requirements -->|brownfield/legacy| Compatibility[Compatibility scan]
  Requirements -->|security context| Security[Security review]
  Requirements -->|privacy context| Compliance[Compliance review]
  Architecture --> Implementation[Implementation]
  Risk --> Implementation
  Compatibility -->|when added| Implementation
  Security -->|when added| Implementation
  Compliance -->|when added| Implementation
  Implementation --> Testing[Testing]
  Implementation --> Docs[Documentation]
  Testing --> Join[Fan-in barrier]
  Docs --> Join
  Join --> Release[Release gate]
  Security -->|when added| Release
  Compliance -->|when added| Release
  Release --> Done[Exit gate]
  Release -->|policy violation| Stop[Safe stop and rollback]
```

The engine uses a typed scenario and an explicit task graph exposed in the workflow view. Architecture and risk review run in parallel; testing and documentation run in parallel; release cannot start until the synchronization barrier observes both. Brownfield work, or context mentioning legacy APIs/existing systems/migrations, adds a compatibility scan. Security and privacy-related context adds corresponding review tasks and release dependencies.

Each stage receives the current requirement context and its dependency artifacts. It emits a structured, context-versioned engineering brief, design, risk/review checklist, implementation worklist, test plan, documentation checklist, or release decision. Replanning rebuilds the graph from the changed context and retains prior artifacts/audit entries by version. A failed high-impact replan returns to the human approval gate.

## Governance and reliability

- Entry gates require a recognized scenario and, for ambiguous work, explicit clarification. High-impact work requires approval.
- A task has a bounded retry budget of three attempts. Retries and exhausted budgets are audited; the fallback is a safe stop for human review, never a success-shaped placeholder.
- Release checks deny explicitly unsafe/unapproved change-control phrases, credential exposure/authentication bypass, and unsafe personal-data handling. Policy denials bypass retries, safe-stop the workflow, and are auditable.
- Rollback compensates stage artifacts produced in the stopped context, restores the latest prior-version artifacts, and records each compensation. It does not claim to undo external side effects.
- `contextVersion` increments when clarification or replanning changes upstream context. Audit events and artifacts retain their version; safe-stopped workflows may be replanned, and high-impact replans require fresh approval.
- Workflow views expose the dependency graph, attempts, retries, rollbacks, safe stops, stage success rate, retry/rollback frequency, mean recovery time, end-to-end latency, artifacts, and audit records.
- `successRate` is completed stages divided by planned stages for the current context. `retryFrequency` is retries divided by attempts; `rollbackFrequency` is rollbacks divided by safe stops. `mttrMillis` is the mean time from a safe stop to a successful replan; `endToEndLatencyMillis` runs from workflow creation to the current view.
- Actuator exposes health/readiness and metrics endpoints. Correlation IDs, authentication, distributed rate limiting, tracing, and durable audit storage are production follow-ups.

## Required scenarios

### Greenfield
Requirements are normalized, architecture and risk are reviewed in parallel, implementation is followed by parallel testing/documentation, then the release gate executes.

### Brownfield
The compatibility scan is introduced after requirements and becomes a dependency of implementation. This protects existing behavior and makes migration impact explicit.

### Ambiguous
The workflow enters `WAITING_FOR_CLARIFICATION` and does not execute implementation until a human supplies clarification. If the work is also high impact, approval remains a second gate.

## Risks, assumptions, and limitations

- The prototype assumes a single process and trusted caller. The phrase-based policy examples and caller-supplied approval flag demonstrate control flow only; production requires identity, authorization, tenant isolation, formal policy evaluation, and audit persistence.
- In-memory data disappears on restart and cannot coordinate across replicas. Use a transactional database, migrations, unique indexes, and an outbox for durable click events.
- Analytics are immediate counters rather than a durable event stream. This is acceptable for a runnable prototype but not for compliance-grade reporting.
- Redirects currently record referrer only. A production design should apply IP minimization, retention limits, consent policy, bot filtering, and privacy review.
- The bounded virtual-thread executor is suitable for demonstration; production orchestration needs durable queueing, leases, cancellation, timeout budgets, and operator runbooks.
- Stage artifacts are deterministic templates, not external agent/LLM execution or generated production code. A production agent runner needs provider integration, sandboxing, output verification, and approval-aware tool permissions.
- URL code generation uses `SecureRandom`; abuse prevention still requires authentication, rate limiting, URL reputation checks, and operational alerting.

## Release readiness checklist

- `mvn clean test` passes.
- API validation and error contract are present.
- Orchestration scenarios, dynamic plans, high-impact gates, retries, policy stops, and compensating artifact rollback are covered by tests.
- Health/readiness endpoints are enabled.
- Persistence, authentication, distributed controls, and durable audit are explicit blockers before production release.
