package com.svedentsov.rag.issues.api.rest;

import com.svedentsov.rag.issues.api.dto.CreateIssueRequest;
import com.svedentsov.rag.issues.api.dto.IssueResponse;
import com.svedentsov.rag.issues.api.dto.UpdateIssueRequest;
import com.svedentsov.rag.issues.application.service.IssueCrudService;
import com.svedentsov.rag.issues.domain.model.IssueStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST контроллер для управления задачами.
 */
@RestController
@RequestMapping("/api/v1/issues")
@RequiredArgsConstructor
public class IssueController {

    private final IssueCrudService IssueService;

    @PostMapping
    public Mono<IssueResponse> createIssue(@RequestBody CreateIssueRequest request,
                                           @RequestHeader("X-User-Id") String createdBy) {
        return IssueService.createIssue(request, createdBy);
    }

    @GetMapping("/{id}")
    public Mono<IssueResponse> getIssue(@PathVariable UUID id) {
        return IssueService.getIssue(id);
    }

    @GetMapping("/project/{projectId}")
    public Flux<IssueResponse> getIssuesByProject(@PathVariable UUID projectId) {
        return IssueService.getIssuesByProject(projectId);
    }

    @GetMapping("/assignee/{assigneeId}")
    public Flux<IssueResponse> getIssuesByAssignee(@PathVariable UUID assigneeId) {
        return IssueService.getIssuesByAssignee(assigneeId);
    }

    @GetMapping("/status/{status}")
    public Flux<IssueResponse> getIssuesByStatus(@PathVariable IssueStatus status) {
        return IssueService.getIssuesByStatus(status);
    }

    @PutMapping("/{id}")
    public Mono<IssueResponse> updateIssue(@PathVariable UUID id,
                                           @RequestBody UpdateIssueRequest request,
                                           @RequestHeader("X-User-Id") String updatedBy) {
        return IssueService.updateIssue(id, request, updatedBy);
    }

    @PatchMapping("/{id}/status")
    public Mono<IssueResponse> changeStatus(@PathVariable UUID id,
                                            @RequestParam IssueStatus status,
                                            @RequestHeader("X-User-Id") String changedBy) {
        return IssueService.changeStatus(id, status, changedBy);
    }

    @DeleteMapping("/{id}")
    public Mono<Void> deleteIssue(@PathVariable UUID id,
                                  @RequestHeader("X-User-Id") String deletedBy) {
        return IssueService.deleteIssue(id, deletedBy);
    }

    @PostMapping("/bulk/delete")
    public Mono<Void> bulkDeleteIssues(@RequestBody java.util.List<UUID> ids,
                                       @RequestHeader("X-User-Id") String deletedBy) {
        return IssueService.bulkDeleteIssues(ids, deletedBy);
    }

    @PostMapping("/{id}/clone")
    public Mono<IssueResponse> cloneIssue(@PathVariable UUID id,
                                           @RequestHeader("X-User-Id") String createdBy) {
        return IssueService.cloneIssue(id, createdBy);
    }

    @PostMapping("/bulk/status")
    public Mono<Void> bulkUpdateStatus(@RequestBody java.util.List<UUID> ids,
                                        @RequestParam IssueStatus status,
                                        @RequestHeader("X-User-Id") String changedBy) {
        return IssueService.bulkUpdateStatus(ids, status, changedBy);
    }

    @PostMapping("/bulk/assignee")
    public Mono<Void> bulkUpdateAssignee(@RequestBody java.util.List<UUID> ids,
                                          @RequestParam String assigneeId,
                                          @RequestHeader("X-User-Id") String changedBy) {
        return IssueService.bulkUpdateAssignee(ids, assigneeId, changedBy);
    }

    @PostMapping("/bulk/clone")
    public Mono<Void> bulkCloneIssues(@RequestBody java.util.List<UUID> ids,
                                      @RequestHeader("X-User-Id") String createdBy) {
        return IssueService.bulkCloneIssues(ids, createdBy);
    }
}
