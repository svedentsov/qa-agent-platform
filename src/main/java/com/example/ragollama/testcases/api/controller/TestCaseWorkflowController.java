package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.testcases.application.service.WorkflowQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * REST контроллер для workflow операций.
 */
@Slf4j
@RestController("testCaseWorkflowController")
@RequestMapping("/api/v1/tms")
@RequiredArgsConstructor
@Tag(name = "Workflow Management", description = "API для управления workflow")
public class TestCaseWorkflowController {

    private final WorkflowQueryService workflowQueryService;

    @GetMapping("/pending-reviews")
    @Operation(summary = "Получить количество ожидающих ревью")
    public Mono<ResponseEntity<Long>> getPendingReviews(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return workflowQueryService.countPendingReviews(userName)
                .map(ResponseEntity::ok);
    }
}