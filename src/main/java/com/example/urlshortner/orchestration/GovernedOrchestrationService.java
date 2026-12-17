package com.example.urlshortner.orchestration;

import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class GovernedOrchestrationService {
    private static final int MAX_ATTEMPTS = 3;
    private static final int MAX_CONTEXT_LENGTH = 8192;
    private static final String DEFAULT_REQUIREMENT =
            "Build a URL shortener with core APIs, analytics, and reliability features.";

    private final ConcurrentMap<String, WorkflowRun> runs = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final StageOutputGenerator outputGenerator;

    public GovernedOrchestrationService() {
        this(GovernedOrchestrationService::generateStageArtifact);
    }

    GovernedOrchestrationService(StageOutputGenerator outputGenerator) {
        this.outputGenerator = Objects.requireNonNull(outputGenerator);
    }

    public WorkflowView start(WorkflowRequest request) {
        Objects.requireNonNull(request, "workflow request is required");
        var run = new WorkflowRun(UUID.randomUUID().toString(), request);
        assignPlan(run, graph(request.scenario(), run.currentContext));
        runs.put(run.id, run);
        run.audit("WORKFLOW_CREATED", "workflow", request.scenario().name());
        if (request.highImpact() && run.approvalGranted) {
            run.audit("APPROVED", "release", "approval recorded in the workflow request");
        }
        if (request.scenario() == ScenarioType.AMBIGUOUS && !request.clarificationProvided()) {
            run.status = WorkflowStatus.WAITING_FOR_CLARIFICATION;
            run.audit("CLARIFICATION_REQUIRED", "requirements", "ambiguous requirements require human input");
            return run.view();
        }
        if (request.highImpact() && !run.approvalGranted) {
            run.status = WorkflowStatus.WAITING_FOR_APPROVAL;
            run.audit("APPROVAL_REQUIRED", "release", "high-impact execution is gated");
            return run.view();
        }
        execute(run);
        return run.view();
    }

    public WorkflowView approve(String id) {
        var run = find(id);
        synchronized (run) {
            if (run.status != WorkflowStatus.WAITING_FOR_APPROVAL) {
                throw new IllegalStateException("workflow is not awaiting approval");
            }
            run.approvalGranted = true;
            run.audit("APPROVED", "release", "human approval recorded");
            execute(run);
            return run.view();
        }
    }

    public WorkflowView clarify(String id, String clarification) {
        var run = find(id);
        synchronized (run) {
            if (clarification == null || clarification.isBlank() || clarification.length() > 4096) {
                throw new IllegalArgumentException("clarification must contain 1-4096 characters");
            }
            if (run.status != WorkflowStatus.WAITING_FOR_CLARIFICATION) {
                throw new IllegalStateException("workflow is not awaiting clarification");
            }
            var nextContext = run.currentContext + "\nHuman clarification: " + clarification.trim();
            if (nextContext.length() > MAX_CONTEXT_LENGTH) {
                throw new IllegalArgumentException("combined workflow context must be at most 8192 characters");
            }
            run.contextVersion++;
            run.currentContext = nextContext;
            run.artifacts.put("clarification@v" + run.contextVersion, clarification.trim());
            assignPlan(run, graph(run.request.scenario(), run.currentContext));
            run.audit("CLARIFICATION_ACCEPTED", "requirements", clarification.trim());
            if (run.request.highImpact() && !run.approvalGranted) {
                run.status = WorkflowStatus.WAITING_FOR_APPROVAL;
                run.audit("APPROVAL_REQUIRED", "release", "high-impact execution is gated");
            } else {
                execute(run);
            }
            return run.view();
        }
    }

    public WorkflowView replan(String id, String changedContext) {
        var run = find(id);
        synchronized (run) {
            if (run.status != WorkflowStatus.COMPLETED
                    && run.status != WorkflowStatus.FAILED
                    && run.status != WorkflowStatus.SAFE_STOPPED
                    && run.status != WorkflowStatus.ROLLED_BACK) {
                throw new IllegalStateException("workflow must reach an exit state before replanning");
            }
            var nextContext = changedContext == null || changedContext.isBlank()
                    ? run.currentContext + "\nUpstream output changed; re-evaluate prior decisions."
                    : changedContext.trim();
            if (nextContext.length() > MAX_CONTEXT_LENGTH) {
                throw new IllegalArgumentException("changedContext must be at most 8192 characters");
            }
            run.contextVersion++;
            run.currentContext = nextContext;
            run.completedTasks.clear();
            run.artifacts.put("replan@v" + run.contextVersion, run.currentContext);
            run.audit("REPLAN", "requirements", "upstream context changed; dependency graph and artifacts regenerated");
            if (run.request.highImpact()) {
                run.approvalGranted = false;
                run.status = WorkflowStatus.WAITING_FOR_APPROVAL;
                run.audit("APPROVAL_REQUIRED", "release", "high-impact replanning requires fresh human approval");
                assignPlan(run, graph(run.request.scenario(), run.currentContext));
                return run.view();
            }
            execute(run);
            return run.view();
        }
    }

    public WorkflowView get(String id) {
        return find(id).view();
    }

    private void execute(WorkflowRun run) {
        run.status = WorkflowStatus.RUNNING;
        var graph = graph(run.request.scenario(), run.currentContext);
        assignPlan(run, graph);
        run.completedTasks.clear();
        run.audit("ENTRY_GATE_PASSED", "requirements", "scope and workflow entry checks accepted");
        var completed = new HashSet<String>();
        try {
            while (completed.size() < graph.size()) {
                var ready = graph.values().stream()
                        .filter(task -> !completed.contains(task.id))
                        .filter(task -> completed.containsAll(task.dependencies))
                        .toList();
                if (ready.isEmpty()) {
                    throw new IllegalStateException("workflow dependency graph has no executable node");
                }
                var futures = ready.stream()
                        .map(task -> CompletableFuture.supplyAsync(() -> runTask(run, task), executor))
                        .toList();
                CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
                completed.addAll(ready.stream().map(task -> task.id).toList());
                run.audit("BARRIER_JOINED", "graph", "synchronized " + ready.size() + " task(s)");
            }
            run.status = WorkflowStatus.COMPLETED;
            run.audit("EXIT_GATE_PASSED", "release", "tests, documentation, policy, and rollback readiness accepted");
            if (run.failureAt != null) {
                run.recordRecovery(Duration.between(run.failureAt, Instant.now()).toMillis());
                run.failureAt = null;
            }
        } catch (RuntimeException exception) {
            var failure = rootCause(exception);
            run.status = WorkflowStatus.SAFE_STOPPED;
            run.safeStops.incrementAndGet();
            run.failureAt = run.failureAt == null ? Instant.now() : run.failureAt;
            run.audit("SAFE_STOP", "workflow", failure.getMessage() == null
                    ? "workflow stopped for human review" : failure.getMessage());
            rollback(run, graph);
        }
    }

    private String runTask(WorkflowRun run, Task task) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            run.attempts.incrementAndGet();
            try {
                if (task.id.equals("release")) {
                    var denial = policyDenial(run.currentContext);
                    if (denial != null) {
                        run.audit("POLICY_DENIED", task.id, denial);
                        throw new PolicyViolationException(denial);
                    }
                    run.audit("POLICY_CHECK_PASSED", task.id, "security, compliance, and change-control checks passed");
                }
                var dependencies = new LinkedHashMap<String, String>();
                for (var dependency : task.dependencies) {
                    var artifact = run.artifacts.get(artifactKey(dependency, run.contextVersion));
                    if (artifact == null) {
                        throw new IllegalStateException("missing current-context artifact for " + dependency);
                    }
                    dependencies.put(dependency, artifact);
                }
                var output = outputGenerator.generate(task.id, run.request.scenario(), run.currentContext,
                        run.contextVersion, Map.copyOf(dependencies));
                if (output == null || output.isBlank()) {
                    throw new IllegalStateException("stage produced an empty artifact: " + task.id);
                }
                run.artifacts.put(artifactKey(task.id, run.contextVersion), output);
                run.artifacts.put(task.id, output);
                run.completedTasks.add(task.id);
                run.audit("TASK_COMPLETED", task.id, output);
                return output;
            } catch (PolicyViolationException exception) {
                throw exception;
            } catch (RuntimeException exception) {
                if (attempt == MAX_ATTEMPTS) {
                    run.audit("TASK_FAILED", task.id, "retry budget exhausted after " + MAX_ATTEMPTS + " attempts");
                    run.audit("FALLBACK_TO_SAFE_STOP", task.id,
                            "no safe stage fallback is available; preserve evidence and require human review");
                    throw exception;
                }
                run.retries.incrementAndGet();
                run.audit("RETRY", task.id, "attempt " + (attempt + 1) + " of " + MAX_ATTEMPTS);
            }
        }
        throw new IllegalStateException("unreachable");
    }

    private void rollback(WorkflowRun run, Map<String, Task> graph) {
        var compensated = 0;
        for (var task : graph.values()) {
            var currentKey = artifactKey(task.id, run.contextVersion);
            if (run.artifacts.remove(currentKey) != null) {
                compensated++;
                run.audit("COMPENSATION_APPLIED", task.id, "removed artifact produced by the stopped context");
            }
            var previousVersion = run.contextVersion - 1;
            String previousArtifact = null;
            for (var version = previousVersion; version > 0 && previousArtifact == null; version--) {
                previousArtifact = run.artifacts.get(artifactKey(task.id, version));
            }
            if (previousArtifact == null) {
                run.artifacts.remove(task.id);
            } else {
                run.artifacts.put(task.id, previousArtifact);
            }
        }
        run.completedTasks.clear();
        if (compensated > 0) {
            run.rollbacks.incrementAndGet();
            run.audit("ROLLBACK", "workflow", "compensated " + compensated + " reversible stage artifact(s)");
        } else {
            run.audit("ROLLBACK_NOT_REQUIRED", "workflow", "no stage artifacts were committed before the stop");
        }
    }

    private static void assignPlan(WorkflowRun run, Map<String, Task> plan) {
        run.plan.keySet().stream()
                .filter(taskId -> !plan.containsKey(taskId))
                .forEach(run.artifacts::remove);
        run.plan = plan;
    }

    private static String policyDenial(String context) {
        var normalized = context.toLowerCase(Locale.ROOT);
        if (normalized.contains("unsafe")
                || normalized.contains("bypass approval")
                || normalized.contains("skip approval")
                || normalized.contains("deploy without approval")) {
            return "CHANGE_CONTROL: unsafe or unapproved release action";
        }
        if (normalized.contains("expose credentials")
                || normalized.contains("commit secrets")
                || normalized.contains("disable authentication")) {
            return "SECURITY: credential exposure or authentication bypass";
        }
        if (normalized.contains("export pii")
                || normalized.contains("ignore consent")
                || normalized.contains("disable retention")) {
            return "COMPLIANCE: unsafe personal-data handling";
        }
        return null;
    }

    private static Map<String, Task> graph(ScenarioType scenario, String context) {
        var graph = new LinkedHashMap<String, Task>();
        graph.put("requirements", new Task("requirements", Set.of()));
        graph.put("architecture", new Task("architecture", Set.of("requirements")));
        graph.put("risk-review", new Task("risk-review", Set.of("requirements")));

        var normalized = context.toLowerCase(Locale.ROOT);
        var implementationDependencies = new LinkedHashSet<>(Set.of("architecture", "risk-review"));
        var releaseDependencies = new LinkedHashSet<>(Set.of("testing", "documentation"));
        if (scenario == ScenarioType.BROWNFIELD
                || containsAny(normalized, "legacy", "existing system", "existing api", "migration")) {
            graph.put("compatibility-scan", new Task("compatibility-scan", Set.of("requirements")));
            implementationDependencies.add("compatibility-scan");
        }
        if (containsAny(normalized, "security", "authentication", "credential", "secret")) {
            graph.put("security-review", new Task("security-review", Set.of("requirements")));
            implementationDependencies.add("security-review");
            releaseDependencies.add("security-review");
        }
        if (containsAny(normalized, "privacy", "personal data", "pii", "consent", "retention", "compliance")) {
            graph.put("compliance-review", new Task("compliance-review", Set.of("requirements")));
            implementationDependencies.add("compliance-review");
            releaseDependencies.add("compliance-review");
        }
        graph.put("implementation", new Task("implementation", implementationDependencies));
        graph.put("testing", new Task("testing", Set.of("implementation")));
        graph.put("documentation", new Task("documentation", Set.of("implementation")));
        graph.put("release", new Task("release", releaseDependencies));
        return graph;
    }

    private static boolean containsAny(String value, String... terms) {
        return Arrays.stream(terms).anyMatch(value::contains);
    }

    private static String generateStageArtifact(String taskId, ScenarioType scenario, String context,
                                                int contextVersion, Map<String, String> dependencies) {
        var inputLineage = dependencies.isEmpty() ? "none"
                : dependencies.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getKey() + " => " + summarizeArtifact(entry.getValue()))
                .reduce((left, right) -> left + "; " + right).orElse("none");
        var workProduct = switch (taskId) {
            case "requirements" -> "Normalized brief with the supplied intent, acceptance questions, and assumptions.";
            case "architecture" -> "Component, data-flow, and API/schema design covering service, repository, analytics, and orchestration boundaries.";
            case "risk-review" -> "Risk register covering validation, availability, data handling, policy controls, and recovery.";
            case "compatibility-scan" -> "Compatibility checklist for existing APIs, persisted data, and migration impact.";
            case "security-review" -> "Security checklist for input validation, authorization boundaries, secrets, and abuse controls.";
            case "compliance-review" -> "Privacy and retention checklist for analytics data, consent, and minimization.";
            case "implementation" -> "Implementation worklist mapped to the requirement and upstream design/review artifacts.";
            case "testing" -> "Validation plan covering unit, API, scenario, failure, and regression cases.";
            case "documentation" -> "Documentation checklist for setup, API contracts, architecture, trade-offs, and limitations.";
            case "release" -> "Final engineering summary with plan/rationale, artifacts, validation, risks/trade-offs, assumptions, limitations, and release decision.";
            default -> throw new IllegalArgumentException("unknown workflow stage: " + taskId);
        };
        return "Stage: " + taskId
                + "\nScenario: " + scenario
                + "\nContext version: " + contextVersion
                + "\nRequirement/context: " + context
                + "\nUpstream stages: " + inputLineage
                + "\nWork product: " + workProduct;
    }

    private static String summarizeArtifact(String artifact) {
        var summary = artifact.replaceAll("\\s+", " ").trim();
        return summary.length() <= 240 ? summary : summary.substring(0, 240) + "...";
    }

    private static String artifactKey(String taskId, int contextVersion) {
        return taskId + "@v" + contextVersion;
    }

    private static RuntimeException rootCause(RuntimeException exception) {
        var cause = exception;
        while (cause instanceof CompletionException && cause.getCause() instanceof RuntimeException nested) {
            cause = nested;
        }
        return cause;
    }

    private WorkflowRun find(String id) {
        var run = runs.get(id);
        if (run == null) {
            throw new NoSuchElementException("workflow not found");
        }
        return run;
    }

    private record Task(String id, Set<String> dependencies) {}

    @FunctionalInterface
    interface StageOutputGenerator {
        String generate(String taskId, ScenarioType scenario, String context,
                        int contextVersion, Map<String, String> dependencies);
    }

    private static final class PolicyViolationException extends RuntimeException {
        private PolicyViolationException(String message) {
            super(message);
        }
    }

    private static final class WorkflowRun {
        private final String id;
        private final WorkflowRequest request;
        private final Instant createdAt = Instant.now();
        private final Map<String, String> artifacts = new ConcurrentHashMap<>();
        private final List<WorkflowView.AuditEvent> audit = new CopyOnWriteArrayList<>();
        private final Set<String> completedTasks = ConcurrentHashMap.newKeySet();
        private final AtomicLong attempts = new AtomicLong();
        private final AtomicLong retries = new AtomicLong();
        private final AtomicLong rollbacks = new AtomicLong();
        private final AtomicLong safeStops = new AtomicLong();
        private final AtomicLong recoveryCount = new AtomicLong();
        private final AtomicLong totalRecoveryMillis = new AtomicLong();
        private volatile WorkflowStatus status = WorkflowStatus.RUNNING;
        private volatile int contextVersion = 1;
        private volatile String currentContext;
        private volatile boolean approvalGranted;
        private volatile Instant failureAt;
        private volatile Map<String, Task> plan = Map.of();

        private WorkflowRun(String id, WorkflowRequest request) {
            this.id = id;
            this.request = request;
            this.approvalGranted = request.approved();
            var suppliedContext = request.requirementText();
            if (suppliedContext == null || suppliedContext.isBlank()) {
                suppliedContext = request.changedContext();
            }
            this.currentContext = suppliedContext == null || suppliedContext.isBlank()
                    ? DEFAULT_REQUIREMENT : suppliedContext.trim();
        }

        private void audit(String type, String task, String detail) {
            audit.add(new WorkflowView.AuditEvent(Instant.now(), contextVersion, type, task, detail));
        }

        private void recordRecovery(long recoveryMillis) {
            recoveryCount.incrementAndGet();
            totalRecoveryMillis.addAndGet(recoveryMillis);
        }

        private WorkflowView view() {
            var now = Instant.now();
            var duration = Duration.between(createdAt, now).toMillis();
            var taskCount = plan.size();
            var successRate = taskCount == 0 ? 0.0 : (double) completedTasks.size() / taskCount;
            var attemptCount = attempts.get();
            var retryFrequency = attemptCount == 0 ? 0.0 : (double) retries.get() / attemptCount;
            var stopCount = safeStops.get();
            var rollbackFrequency = stopCount == 0 ? 0.0 : (double) rollbacks.get() / stopCount;
            var mttr = recoveryCount.get() == 0 ? 0 : totalRecoveryMillis.get() / recoveryCount.get();
            var dependencies = new LinkedHashMap<String, List<String>>();
            plan.forEach((taskId, task) -> dependencies.put(taskId, task.dependencies().stream().sorted().toList()));
            return new WorkflowView(id, request.scenario(), status, contextVersion,
                    Map.copyOf(dependencies), Map.copyOf(artifacts), List.copyOf(audit),
                    new WorkflowView.ReliabilityMetrics(attemptCount, retries.get(), rollbacks.get(),
                            stopCount, duration, successRate, retryFrequency, rollbackFrequency, mttr, duration));
        }
    }
}
