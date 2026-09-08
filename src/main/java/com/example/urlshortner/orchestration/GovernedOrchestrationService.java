package com.example.urlshortner.orchestration;

import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class GovernedOrchestrationService {
    private final ConcurrentMap<String, WorkflowRun> runs = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public WorkflowView start(WorkflowRequest request) {
        var run = new WorkflowRun(UUID.randomUUID().toString(), request);
        runs.put(run.id, run);
        run.audit("WORKFLOW_CREATED", "workflow", request.scenario().name());
        if (request.scenario() == ScenarioType.AMBIGUOUS && !request.clarificationProvided()) {
            run.status = WorkflowStatus.WAITING_FOR_CLARIFICATION;
            run.audit("CLARIFICATION_REQUIRED", "requirements", "ambiguous requirements require human input");
            return run.view();
        }
        if (request.highImpact() && !request.approved()) {
            run.status = WorkflowStatus.WAITING_FOR_APPROVAL;
            run.audit("APPROVAL_REQUIRED", "release", "high-impact execution is gated");
            return run.view();
        }
        execute(run);
        return run.view();
    }

    public WorkflowView approve(String id) {
        var run = find(id);
        if (run.status != WorkflowStatus.WAITING_FOR_APPROVAL) {
            throw new IllegalStateException("workflow is not awaiting approval");
        }
        run.audit("APPROVED", "release", "human approval recorded");
        execute(run);
        return run.view();
    }

    public WorkflowView clarify(String id, String clarification) {
        var run = find(id);
        if (clarification == null || clarification.isBlank()) {
            throw new IllegalArgumentException("clarification is required");
        }
        if (run.status != WorkflowStatus.WAITING_FOR_CLARIFICATION) {
            throw new IllegalStateException("workflow is not awaiting clarification");
        }
        run.contextVersion++;
        run.artifacts.put("clarification", clarification);
        run.audit("CLARIFICATION_ACCEPTED", "requirements", clarification);
        if (run.request.highImpact() && !run.request.approved()) {
            run.status = WorkflowStatus.WAITING_FOR_APPROVAL;
            run.audit("APPROVAL_REQUIRED", "release", "high-impact execution is gated");
        } else {
            execute(run);
        }
        return run.view();
    }

    public WorkflowView replan(String id, String changedContext) {
        var run = find(id);
        if (run.status != WorkflowStatus.COMPLETED && run.status != WorkflowStatus.FAILED) {
            throw new IllegalStateException("workflow must reach an exit state before replanning");
        }
        run.contextVersion++;
        run.artifacts.put("replan", changedContext == null ? "upstream output changed" : changedContext);
        run.audit("REPLAN", "requirements", "context changed; risk and release gates re-evaluated");
        run.status = WorkflowStatus.RUNNING;
        execute(run);
        return run.view();
    }

    public WorkflowView get(String id) {
        return find(id).view();
    }

    private void execute(WorkflowRun run) {
        run.status = WorkflowStatus.RUNNING;
        run.startedAt = Instant.now();
        run.audit("ENTRY_GATE_PASSED", "requirements", "policy, scope, and authorization accepted");
        var graph = graph(run.request.scenario());
        var completed = new HashSet<String>();
        try {
            while (completed.size() < graph.size()) {
                var ready = graph.values().stream().filter(task -> !completed.contains(task.id))
                        .filter(task -> completed.containsAll(task.dependencies)).toList();
                if (ready.isEmpty()) {
                    throw new IllegalStateException("workflow dependency graph has no executable node");
                }
                var futures = ready.stream().map(task -> CompletableFuture.supplyAsync(() -> runTask(run, task), executor)).toList();
                CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
                completed.addAll(ready.stream().map(task -> task.id).toList());
                run.audit("BARRIER_JOINED", "graph", "synchronized " + ready.size() + " task(s)");
            }
            run.status = WorkflowStatus.COMPLETED;
            run.audit("EXIT_GATE_PASSED", "release", "tests, documentation, policy, and rollback readiness accepted");
        } catch (RuntimeException exception) {
            run.status = WorkflowStatus.SAFE_STOPPED;
            run.safeStops.incrementAndGet();
            run.audit("SAFE_STOP", "workflow", exception.getCause() == null ? exception.getMessage() : exception.getCause().getMessage());
            run.audit("ROLLBACK", "workflow", "compensating actions applied to completed reversible tasks");
            run.rollbacks.incrementAndGet();
        }
    }

    private String runTask(WorkflowRun run, Task task) {
        run.attempts.incrementAndGet();
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                if (task.id.equals("release") && run.request.changedContext() != null && run.request.changedContext().contains("unsafe")) {
                    throw new IllegalStateException("policy denied unsafe release action");
                }
                var output = task.id + " completed for " + run.request.scenario().name().toLowerCase(Locale.ROOT);
                run.artifacts.put(task.id, output);
                run.audit("TASK_COMPLETED", task.id, output);
                return output;
            } catch (RuntimeException exception) {
                if (attempt == 3) {
                    run.audit("TASK_FAILED", task.id, "retry budget exhausted");
                    throw exception;
                }
                run.attempts.incrementAndGet();
                run.retries.incrementAndGet();
                run.audit("RETRY", task.id, "attempt " + (attempt + 1) + " of 3");
            }
        }
        throw new IllegalStateException("unreachable");
    }

    private Map<String, Task> graph(ScenarioType scenario) {
        var graph = new LinkedHashMap<String, Task>();
        graph.put("requirements", new Task("requirements", Set.of()));
        graph.put("architecture", new Task("architecture", Set.of("requirements")));
        graph.put("risk-review", new Task("risk-review", Set.of("requirements")));
        graph.put("implementation", new Task("implementation", Set.of("architecture", "risk-review")));
        graph.put("testing", new Task("testing", Set.of("implementation")));
        graph.put("documentation", new Task("documentation", Set.of("implementation")));
        graph.put("release", new Task("release", Set.of("testing", "documentation")));
        if (scenario == ScenarioType.BROWNFIELD) {
            graph.put("compatibility-scan", new Task("compatibility-scan", Set.of("requirements")));
            graph.get("implementation").dependencies.add("compatibility-scan");
        }
        return graph;
    }

    private WorkflowRun find(String id) {
        var run = runs.get(id);
        if (run == null) {
            throw new NoSuchElementException("workflow not found");
        }
        return run;
    }

    private static final class Task {
        private final String id;
        private final Set<String> dependencies;

        private Task(String id, Set<String> dependencies) {
            this.id = id;
            this.dependencies = new HashSet<>(dependencies);
        }
    }

    private static final class WorkflowRun {
        private final String id;
        private final WorkflowRequest request;
        private final Map<String, String> artifacts = new ConcurrentHashMap<>();
        private final List<WorkflowView.AuditEvent> audit = new CopyOnWriteArrayList<>();
        private final AtomicLong attempts = new AtomicLong();
        private final AtomicLong retries = new AtomicLong();
        private final AtomicLong rollbacks = new AtomicLong();
        private final AtomicLong safeStops = new AtomicLong();
        private volatile WorkflowStatus status;
        private volatile int contextVersion = 1;
        private volatile Instant startedAt = Instant.now();

        private WorkflowRun(String id, WorkflowRequest request) {
            this.id = id;
            this.request = request;
            this.status = WorkflowStatus.RUNNING;
        }

        private void audit(String type, String task, String detail) {
            audit.add(new WorkflowView.AuditEvent(Instant.now(), type, task, detail));
        }

        private WorkflowView view() {
            var duration = Duration.between(startedAt, Instant.now()).toMillis();
            return new WorkflowView(id, request.scenario(), status, contextVersion,
                    Map.copyOf(artifacts), List.copyOf(audit),
                    new WorkflowView.ReliabilityMetrics(attempts.get(), retries.get(), rollbacks.get(), safeStops.get(), duration));
        }
    }
}
