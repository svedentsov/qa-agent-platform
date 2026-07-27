package com.svedentsov.qa.issues.api.rest;

import com.svedentsov.qa.tms.infrastructure.security.CurrentUser;

import com.svedentsov.qa.issues.api.dto.IssueAssignmentDto;
import com.svedentsov.qa.issues.application.service.IssueAssignmentService;
import com.svedentsov.qa.issues.application.service.IssueProjectScopeAuthorizer;
import com.svedentsov.qa.issues.domain.entity.IssueAssignment;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST контроллер для назначений задач.
 */
@RestController
@RequestMapping("/api/v1/issues/{IssueId}/assignments")
@RequiredArgsConstructor
public class IssueAssignmentController {

    private final IssueAssignmentService assignmentService;
    private final IssueProjectScopeAuthorizer scopeAuthorizer;

    @GetMapping
    public Flux<IssueAssignmentDto> getAssignmentsByIssue(@PathVariable UUID IssueId) {
        return scopeAuthorizer.requireIssueAccess(IssueId)
                .thenMany(Flux.defer(() -> assignmentService.getAssignmentsByIssue(IssueId)));
    }

    @PostMapping
    public Mono<IssueAssignmentDto> assignIssue(@PathVariable UUID IssueId,
                                                @RequestBody IssueAssignmentDto assignmentDto,
                                                @CurrentUser String assignedBy) {
        // Extract fields from record - record uses accessor methods without "get" prefix
        return scopeAuthorizer.requireIssueAccess(IssueId)
                .then(Mono.defer(() -> assignmentService.assignIssue(
                        IssueId,
                        assignmentDto.assigneeId(),
                        assignmentDto.assigneeType(),
                        assignedBy,
                        assignmentDto.agentType()
                )));
    }

    @PutMapping("/{assignmentId}/status")
    public Mono<IssueAssignmentDto> updateAssignmentStatus(@PathVariable UUID IssueId,
                                                           @PathVariable UUID assignmentId,
                                                           @RequestParam String status,
                                                           @RequestBody(required = false) String result) {
        // Convert string status to enum
        IssueAssignment.AssignmentStatus assignmentStatus = IssueAssignment.AssignmentStatus.valueOf(status);
        return scopeAuthorizer.requireIssueAccess(IssueId)
                .then(Mono.defer(() -> assignmentService.updateAssignmentStatus(
                        assignmentId,
                        assignmentStatus,
                        result,
                        null
                )));
    }

    @DeleteMapping("/{assignmentId}")
    public Mono<Void> unassignIssue(@PathVariable UUID IssueId,
                                    @PathVariable UUID assignmentId,
                                    @CurrentUser String removedBy) {
        return scopeAuthorizer.requireIssueAccess(IssueId)
                .then(Mono.defer(() -> assignmentService.removeAssignment(assignmentId)));
    }
}
