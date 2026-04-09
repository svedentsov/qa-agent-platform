package com.svedentsov.rag.issues.api.rest;

import com.svedentsov.rag.issues.api.dto.IssueAssignmentDto;
import com.svedentsov.rag.issues.application.service.IssueAssignmentService;
import com.svedentsov.rag.issues.domain.entity.IssueAssignment;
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

    @GetMapping
    public Flux<IssueAssignmentDto> getAssignmentsByIssue(@PathVariable UUID IssueId) {
        return assignmentService.getAssignmentsByIssue(IssueId);
    }

    @PostMapping
    public Mono<IssueAssignmentDto> assignIssue(@PathVariable UUID IssueId,
                                                @RequestBody IssueAssignmentDto assignmentDto,
                                                @RequestHeader("X-User-Id") String assignedBy) {
        // Extract fields from record - record uses accessor methods without "get" prefix
        return assignmentService.assignIssue(
                IssueId,
                assignmentDto.assigneeId(),
                assignmentDto.assigneeType(),
                assignedBy,
                assignmentDto.agentType()
        );
    }

    @PutMapping("/{assignmentId}/status")
    public Mono<IssueAssignmentDto> updateAssignmentStatus(@PathVariable UUID IssueId,
                                                           @PathVariable UUID assignmentId,
                                                           @RequestParam String status,
                                                           @RequestBody(required = false) String result) {
        // Convert string status to enum
        IssueAssignment.AssignmentStatus assignmentStatus = IssueAssignment.AssignmentStatus.valueOf(status);
        return assignmentService.updateAssignmentStatus(assignmentId, assignmentStatus, result, null);
    }

    @DeleteMapping("/{assignmentId}")
    public Mono<Void> unassignIssue(@PathVariable UUID IssueId,
                                    @PathVariable UUID assignmentId,
                                    @RequestHeader("X-User-Id") String removedBy) {
        return assignmentService.removeAssignment(assignmentId);
    }
}
