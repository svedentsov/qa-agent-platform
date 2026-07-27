package com.svedentsov.qa.issues.api.rest;

import com.svedentsov.qa.tms.infrastructure.security.CurrentUser;

import com.svedentsov.qa.issues.api.dto.BulkIssueAssigneeRequest;
import com.svedentsov.qa.issues.api.dto.BulkIssueStatusRequest;
import com.svedentsov.qa.issues.api.dto.CreateIssueRequest;
import com.svedentsov.qa.issues.api.dto.IssueResponse;
import com.svedentsov.qa.issues.api.dto.UpdateIssueRequest;
import com.svedentsov.qa.issues.application.service.IssueCrudService;
import com.svedentsov.qa.issues.application.service.IssueProjectScopeAuthorizer;
import com.svedentsov.qa.issues.domain.model.IssueStatus;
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
    private final IssueProjectScopeAuthorizer scopeAuthorizer;

    @PostMapping
    public Mono<IssueResponse> createIssue(@RequestBody CreateIssueRequest request,
                                           @CurrentUser String createdBy) {
        return scopeAuthorizer.requireProjectAccess(request.projectId())
                .then(Mono.defer(() -> IssueService.createIssue(request, createdBy)));
    }

    @GetMapping("/{id}")
    public Mono<IssueResponse> getIssue(@PathVariable UUID id) {
        return scopeAuthorizer.requireIssueAccess(id)
                .then(Mono.defer(() -> IssueService.getIssue(id)));
    }

    @GetMapping("/project/{projectId}")
    public Flux<IssueResponse> getIssuesByProject(@PathVariable UUID projectId) {
        return scopeAuthorizer.requireProjectAccess(projectId)
                .thenMany(Flux.defer(() -> IssueService.getIssuesByProject(projectId)));
    }

    @GetMapping("/assignee/{assigneeId}")
    public Flux<IssueResponse> getIssuesByAssignee(@PathVariable UUID assigneeId) {
        return IssueService.getIssuesByAssignee(assigneeId)
                .filterWhen(response -> scopeAuthorizer.canAccessProject(response.projectId()));
    }

    @GetMapping("/status/{status}")
    public Flux<IssueResponse> getIssuesByStatus(@PathVariable IssueStatus status) {
        return IssueService.getIssuesByStatus(status)
                .filterWhen(response -> scopeAuthorizer.canAccessProject(response.projectId()));
    }

    @PutMapping("/{id}")
    public Mono<IssueResponse> updateIssue(@PathVariable UUID id,
                                           @RequestBody UpdateIssueRequest request,
                                           @CurrentUser String updatedBy) {
        return scopeAuthorizer.requireIssueAccess(id)
                .then(Mono.defer(() -> IssueService.updateIssue(id, request, updatedBy)));
    }

    @PatchMapping("/{id}/status")
    public Mono<IssueResponse> changeStatus(@PathVariable UUID id,
                                            @RequestParam IssueStatus status,
                                            @CurrentUser String changedBy) {
        return scopeAuthorizer.requireIssueAccess(id)
                .then(Mono.defer(() -> IssueService.changeStatus(id, status, changedBy)));
    }

    @DeleteMapping("/{id}")
    public Mono<Void> deleteIssue(@PathVariable UUID id,
                                  @CurrentUser String deletedBy) {
        return scopeAuthorizer.requireIssueAccess(id)
                .then(Mono.defer(() -> IssueService.deleteIssue(id, deletedBy)));
    }

    @PostMapping("/bulk/delete")
    public Mono<Void> bulkDeleteIssues(@RequestBody java.util.List<UUID> ids,
                                       @CurrentUser String deletedBy) {
        return scopeAuthorizer.requireIssuesAccess(ids)
                .then(Mono.defer(() -> IssueService.bulkDeleteIssues(ids, deletedBy)));
    }

    @PostMapping("/{id}/clone")
    public Mono<IssueResponse> cloneIssue(@PathVariable UUID id,
                                           @CurrentUser String createdBy) {
        return scopeAuthorizer.requireIssueAccess(id)
                .then(Mono.defer(() -> IssueService.cloneIssue(id, createdBy)));
    }

    @PostMapping("/bulk/status")
    public Mono<Void> bulkUpdateStatus(@RequestBody BulkIssueStatusRequest request,
                                        @CurrentUser String changedBy) {
        return scopeAuthorizer.requireIssuesAccess(request.ids())
                .then(Mono.defer(() -> IssueService.bulkUpdateStatus(request.ids(), request.status(), changedBy)));
    }

    @PostMapping("/bulk/assignee")
    public Mono<Void> bulkUpdateAssignee(@RequestBody BulkIssueAssigneeRequest request,
                                          @CurrentUser String changedBy) {
        return scopeAuthorizer.requireIssuesAccess(request.ids())
                .then(Mono.defer(() -> IssueService.bulkUpdateAssignee(
                        request.ids(),
                        request.assigneeId(),
                        changedBy
                )));
    }

    @PostMapping("/bulk/clone")
    public Mono<Void> bulkCloneIssues(@RequestBody java.util.List<UUID> ids,
                                      @CurrentUser String createdBy) {
        return scopeAuthorizer.requireIssuesAccess(ids)
                .then(Mono.defer(() -> IssueService.bulkCloneIssues(ids, createdBy)));
    }
}
