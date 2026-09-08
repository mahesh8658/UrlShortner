# Architecture and Engineering Summary

## Requirement normalization

The system has two bounded contexts:

1. The URL service creates, resolves, deactivates, and reports on short links. It validates HTTP(S) targets, rejects expired links, uses collision-safe random codes, supports custom aliases, and makes repeated creates safe with `Idempotency-Key`.
2. The governed orchestration service demonstrates controlled SDLC autonomy. It turns a scenario into a dependency graph, executes only after entry gates, records artifacts and decisions, and stops at human-controlled boundaries.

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
  Requirements --> Compatibility[Brownfield compatibility scan]
  Architecture --> Implementation[Implementation]
  Risk --> Implementation
  Compatibility --> Implementation
  Implementation --> Testing[Testing]
  Implementation --> Docs[Documentation]
  Testing --> Join[Fan-in barrier]
  Docs --> Join
  Join --> Release[Release gate]
  Release --> Done[Exit gate]
  Release -->|policy violation| Stop[Safe stop and rollback]
```

The engine uses a typed scenario and an explicit task graph. Architecture and risk review run in parallel; testing and documentation run in parallel; release cannot start until the synchronization barrier observes both. Brownfield adds a compatibility scan dependency. The audit stream records task completion, barriers, approvals, retries, policy decisions, safe stops, rollback, and exit gates.

## Governance and reliability

- Entry gates require a recognized scenario and, for ambiguous work, explicit clarification. High-impact work requires approval.
- A task has a bounded retry budget of three attempts. The retry event is audited.
- Unsafe release context is denied by policy. The workflow safe-stops and records a rollback/compensation event.
- `contextVersion` increments when clarification or replanning changes upstream context. Replanning is allowed only after an exit state so the previous decision lineage remains intact.
- Workflow views expose attempts, retries, rollback count, safe-stop count, duration, artifacts, and immutable-in-process audit records.
- Actuator exposes health/readiness and metrics endpoints. Correlation IDs, authentication, distributed rate limiting, tracing, and durable audit storage are production follow-ups.

## Required scenarios

### Greenfield
Requirements are normalized, architecture and risk are reviewed in parallel, implementation is followed by parallel testing/documentation, then the release gate executes.

### Brownfield
The compatibility scan is introduced after requirements and becomes a dependency of implementation. This protects existing behavior and makes migration impact explicit.

### Ambiguous
The workflow enters `WAITING_FOR_CLARIFICATION` and does not execute implementation until a human supplies clarification. If the work is also high impact, approval remains a second gate.

## Risks, assumptions, and limitations

- The prototype assumes a single process and trusted caller. Production requires identity, authorization, tenant isolation, and audit persistence.
- In-memory data disappears on restart and cannot coordinate across replicas. Use a transactional database, migrations, unique indexes, and an outbox for durable click events.
- Analytics are immediate counters rather than a durable event stream. This is acceptable for a runnable prototype but not for compliance-grade reporting.
- Redirects currently record referrer only. A production design should apply IP minimization, retention limits, consent policy, bot filtering, and privacy review.
- The bounded executor is suitable for demonstration; production orchestration needs durable queueing, leases, cancellation, timeout budgets, and operator runbooks.
- Code generation uses `SecureRandom`; abuse prevention still requires authentication, rate limiting, URL reputation checks, and operational alerting.

## Release readiness checklist

- `mvn clean test` passes.
- API validation and error contract are present.
- Orchestration scenarios and high-impact gates are covered by tests.
- Health/readiness endpoints are enabled.
- Persistence, authentication, distributed controls, and durable audit are explicit blockers before production release.
