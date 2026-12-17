package com.example.urlshortner.api;

import com.example.urlshortner.orchestration.GovernedOrchestrationService;
import com.example.urlshortner.orchestration.WorkflowRequest;
import com.example.urlshortner.orchestration.WorkflowView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/orchestrations")
public class OrchestrationController {
    private final GovernedOrchestrationService service;

    public OrchestrationController(GovernedOrchestrationService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<WorkflowView> start(@Valid @RequestBody WorkflowRequest request) {
        return ResponseEntity.accepted().body(service.start(request));
    }

    @GetMapping("/{id}")
    public WorkflowView get(@PathVariable String id) {
        return service.get(id);
    }

    @PostMapping("/{id}/approve")
    public WorkflowView approve(@PathVariable String id) {
        return service.approve(id);
    }

    @PostMapping("/{id}/clarify")
    public WorkflowView clarify(@PathVariable String id, @Valid @RequestBody ClarificationRequest request) {
        return service.clarify(id, request.clarification());
    }

    @PostMapping("/{id}/replan")
    public WorkflowView replan(@PathVariable String id,
                               @Valid @RequestBody(required = false) ReplanRequest request) {
        return service.replan(id, request == null ? null : request.changedContext());
    }

    public record ClarificationRequest(@NotBlank @Size(max = 4096) String clarification) {}
    public record ReplanRequest(@Size(max = 8192) String changedContext) {}
}
