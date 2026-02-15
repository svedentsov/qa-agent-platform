package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.testcases.api.dto.TestCaseTemplateRequest;
import com.example.ragollama.testcases.api.dto.TestCaseTemplateResponse;
import com.example.ragollama.testcases.application.service.TestCaseTemplateService;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.entity.TestCaseTemplate;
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
 * REST контроллер для управления шаблонами тест-кейсов.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/test-cases/templates")
@RequiredArgsConstructor
@Tag(name = "Test Case Templates", description = "API для управления шаблонами тест-кейсов")
public class TestCaseTemplateController {

    private final TestCaseTemplateService templateService;

    @PostMapping
    @Operation(summary = "Создать новый шаблон")
    public Mono<ResponseEntity<TestCaseTemplateResponse>> createTemplate(
            @Valid @RequestBody TestCaseTemplateRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return templateService.createTemplate(request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @GetMapping
    @Operation(summary = "Получить все активные шаблоны")
    public Flux<TestCaseTemplateResponse> getAllTemplates() {
        return templateService.getAllActiveTemplates();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить шаблон по ID")
    public Mono<ResponseEntity<TestCaseTemplateResponse>> getTemplate(@PathVariable UUID id) {
        return templateService.getTemplate(id)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @GetMapping("/category/{category}")
    @Operation(summary = "Получить шаблоны по категории")
    public Flux<TestCaseTemplateResponse> getTemplatesByCategory(
            @PathVariable TestCaseTemplate.TemplateCategory category) {
        return templateService.getTemplatesByCategory(category);
    }

    @GetMapping("/type/{type}")
    @Operation(summary = "Получить шаблоны по типу теста")
    public Flux<TestCaseTemplateResponse> getTemplatesByType(
            @PathVariable TestCase.TestType type) {
        return templateService.getTemplatesByType(type);
    }

    @GetMapping("/default/{type}")
    @Operation(summary = "Получить шаблон по умолчанию для типа теста")
    public Mono<ResponseEntity<TestCaseTemplateResponse>> getDefaultTemplate(
            @PathVariable TestCase.TestType type) {
        return templateService.getDefaultTemplateForType(type)
                .map(ResponseEntity::ok)
                .onErrorReturn(ResponseEntity.notFound().build());
    }

    @PutMapping("/{id}")
    @Operation(summary = "Обновить шаблон")
    public Mono<ResponseEntity<TestCaseTemplateResponse>> updateTemplate(
            @PathVariable UUID id,
            @Valid @RequestBody TestCaseTemplateRequest request) {
        return templateService.updateTemplate(id, request)
                .map(ResponseEntity::ok);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Деактивировать шаблон")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deactivateTemplate(@PathVariable UUID id) {
        return templateService.deactivateTemplate(id);
    }
}
