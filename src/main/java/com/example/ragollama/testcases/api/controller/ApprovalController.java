package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.agent.orchestration.model.PendingApproval;
import com.example.ragollama.testcases.application.service.TestCaseApprovalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * REST контроллер для управления утверждениями.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/approvals")
@RequiredArgsConstructor
@Tag(name = "Approval Management", description = "API для управления утверждениями")
public class ApprovalController {

    private final TestCaseApprovalService approvalService;

    @GetMapping("/pending")
    @Operation(summary = "Получить ожидающие утверждения")
    public Flux<PendingApproval> getPendingApprovals(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return approvalService.getPendingApprovals(userName);
    }

    @GetMapping("/projects/{projectId}/pending")
    @Operation(summary = "Получить ожидающие утверждения для проекта")
    public Flux<PendingApproval> getProjectPendingApprovals(@PathVariable UUID projectId) {
        return approvalService.getPendingApprovalsForProject(projectId);
    }

    @PostMapping("/{approvalId}/approve")
    @Operation(summary = "Утвердить запрос")
    public Mono<ResponseEntity<PendingApproval>> approveRequest(
            @PathVariable UUID approvalId,
            @RequestBody(required = false) String comments,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return approvalService.approve(approvalId, userName, comments)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{approvalId}/reject")
    @Operation(summary = "Отклонить запрос")
    public Mono<ResponseEntity<PendingApproval>> rejectRequest(
            @PathVariable UUID approvalId,
            @RequestBody String rejectionReason,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return approvalService.reject(approvalId, userName, rejectionReason)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/bulk-approve")
    @Operation(summary = "Массовое утверждение")
    public Mono<ResponseEntity<Long>> bulkApprove(
            @RequestBody List<UUID> approvalIds,
            @RequestBody(required = false) String comments,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return approvalService.bulkApprove(approvalIds, userName, comments)
                .map(ResponseEntity::ok);
    }
}