package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.testcases.api.dto.CreateTestCaseRequest;
import com.example.ragollama.testcases.api.dto.ReviewTestCaseRequest;
import com.example.ragollama.testcases.api.dto.TestCaseResponse;
import com.example.ragollama.testcases.api.dto.UpdateTestCaseRequest;
import com.example.ragollama.testcases.application.service.TestCaseCrudService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST контроллер для CRUD операций с тест-кейсами.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms")
@RequiredArgsConstructor
@Tag(name = "Test Case CRUD", description = "API для управления тест-кейсами")
public class TestCaseCrudController {

    private final TestCaseCrudService testCaseCrudService;

    // ==================== Short paths for UI ====================
    // Using regex to match UUID pattern and avoid conflicts with other routes

    @PostMapping
    @Operation(summary = "Создать тест-кейс")
    public Mono<ResponseEntity<TestCaseResponse>> createTestCaseShort(
            @Valid @RequestBody CreateTestCaseRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return testCaseCrudService.createTestCase(request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @GetMapping("/{id:[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}}")
    @Operation(summary = "Получить тест-кейс по ID")
    public Mono<ResponseEntity<TestCaseResponse>> getTestCaseShort(@PathVariable UUID id) {
        return testCaseCrudService.getTestCase(id)
                .map(ResponseEntity::ok);
    }

    @PutMapping("/{id:[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}}")
    @Operation(summary = "Обновить тест-кейс")
    public Mono<ResponseEntity<TestCaseResponse>> updateTestCaseShort(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateTestCaseRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return testCaseCrudService.updateTestCase(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{id:[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}}/review")
    @Operation(summary = "Ревью тест-кейса")
    public Mono<ResponseEntity<TestCaseResponse>> reviewTestCaseShort(
            @PathVariable UUID id,
            @Valid @RequestBody ReviewTestCaseRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return testCaseCrudService.reviewTestCase(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @DeleteMapping("/{id:[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}}")
    @Operation(summary = "Удалить тест-кейс")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteTestCaseShort(@PathVariable UUID id) {
        return testCaseCrudService.deleteTestCase(id);
    }

    // ==================== Long paths ====================

    @PostMapping("/test-cases")
    @Operation(summary = "Создать тест-кейс вручную")
    public Mono<ResponseEntity<TestCaseResponse>> createTestCase(
            @Valid @RequestBody CreateTestCaseRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return testCaseCrudService.createTestCase(request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @GetMapping("/test-cases/{id}")
    @Operation(summary = "Получить тест-кейс по ID")
    public Mono<ResponseEntity<TestCaseResponse>> getTestCase(@PathVariable UUID id) {
        return testCaseCrudService.getTestCase(id)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/projects/{projectId}/test-cases")
    @Operation(summary = "Получить тест-кейсы проекта")
    public Flux<TestCaseResponse> getTestCasesByProject(@PathVariable UUID projectId) {
        return testCaseCrudService.getTestCasesByProject(projectId);
    }

    @GetMapping("/drafts/{draftId}/test-cases")
    @Operation(summary = "Получить тест-кейсы, созданные из черновика")
    public Flux<TestCaseResponse> getTestCasesByDraft(@PathVariable UUID draftId) {
        return testCaseCrudService.getTestCasesByDraft(draftId);
    }

    @PutMapping("/test-cases/{id}")
    @Operation(summary = "Обновить тест-кейс")
    public Mono<ResponseEntity<TestCaseResponse>> updateTestCase(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateTestCaseRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return testCaseCrudService.updateTestCase(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/test-cases/{id}/review")
    @Operation(summary = "Ревью тест-кейса (финальное одобрение)")
    public Mono<ResponseEntity<TestCaseResponse>> reviewTestCase(
            @PathVariable UUID id,
            @Valid @RequestBody ReviewTestCaseRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return testCaseCrudService.reviewTestCase(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @DeleteMapping("/test-cases/{id}")
    @Operation(summary = "Удалить тест-кейс")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteTestCase(@PathVariable UUID id) {
        return testCaseCrudService.deleteTestCase(id);
    }
}