package com.svedentsov.rag.prompt.api.controller;

import com.svedentsov.rag.prompt.application.dto.PromptCategoryRequest;
import com.svedentsov.rag.prompt.application.dto.PromptCategoryResponse;
import com.svedentsov.rag.prompt.application.service.PromptCategoryService;
import com.svedentsov.rag.shared.security.SecurityContextAccessor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST-контроллер для управления категориями промптов.
 */
@RestController
@RequestMapping("/api/v1/prompt-categories")
@RequiredArgsConstructor
@Tag(name = "Prompt Category Manager", description = "API для управления категориями промптов")
public class PromptCategoryController {

    private final PromptCategoryService categoryService;
    private final SecurityContextAccessor securityContext;

    /**
     * Получает все доступные категории.
     */
    @GetMapping
    @Operation(summary = "Получить все доступные категории")
    public Flux<PromptCategoryResponse> getAllCategories() {
        return securityContext.getCurrentUsername()
                .flatMapMany(categoryService::getAllCategories);
    }

    /**
     * Получает категорию по ID.
     */
    @GetMapping("/{id}")
    @Operation(summary = "Получить категорию по ID")
    public Mono<PromptCategoryResponse> getCategoryById(@PathVariable UUID id) {
        return securityContext.getCurrentUsername()
                .flatMap(userId -> categoryService.getCategoryById(id, userId));
    }

    /**
     * Создаёт новую категорию.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать новую категорию")
    public Mono<PromptCategoryResponse> createCategory(
            @Valid @RequestBody PromptCategoryRequest request) {
        return securityContext.getCurrentUsername()
                .flatMap(userId -> categoryService.createCategory(request, userId));
    }

    /**
     * Обновляет категорию.
     */
    @PutMapping("/{id}")
    @Operation(summary = "Обновить категорию")
    public Mono<PromptCategoryResponse> updateCategory(
            @PathVariable UUID id,
            @Valid @RequestBody PromptCategoryRequest request) {
        return securityContext.getCurrentUsername()
                .flatMap(userId -> categoryService.updateCategory(id, request, userId));
    }

    /**
     * Удаляет категорию.
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Удалить категорию")
    public Mono<Void> deleteCategory(@PathVariable UUID id) {
        return securityContext.getCurrentUsername()
                .flatMap(userId -> categoryService.deleteCategory(id, userId));
    }
}