package com.svedentsov.rag.prompt.api.controller;

import com.svedentsov.rag.prompt.application.dto.RenderPromptRequest;
import com.svedentsov.rag.prompt.application.dto.UserPromptCreateRequest;
import com.svedentsov.rag.prompt.application.dto.UserPromptResponse;
import com.svedentsov.rag.prompt.application.dto.UserPromptUpdateRequest;
import com.svedentsov.rag.prompt.application.service.UserPromptService;
import com.svedentsov.rag.shared.security.SecurityContextAccessor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * REST-контроллер для управления пользовательскими промптами.
 * Предоставляет API для создания, редактирования и использования пользовательских промптов.
 */
@RestController
@RequestMapping("/api/v1/prompts")
@RequiredArgsConstructor
@Tag(name = "User Prompt Manager", description = "API для управления пользовательскими промптами")
public class UserPromptManagementController {

    private final UserPromptService userPromptService;
    private final SecurityContextAccessor securityContext;

    /**
     * Получить список всех пользовательских промптов.
     */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Получить список всех пользовательских промптов")
    public Flux<UserPromptResponse> getAllPrompts(
            @Parameter(description = "Фильтр по категории")
            @RequestParam(required = false) UUID categoryId) {
        return securityContext.getCurrentUsername()
                .flatMapMany(userId -> {
                    if (categoryId != null) {
                        return userPromptService.getPromptsByCategory(userId, categoryId);
                    }
                    return userPromptService.getAllPrompts(userId);
                });
    }

    /**
     * Получить популярные промпты пользователя.
     */
    @GetMapping(value = "/popular", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Получить топ-10 популярных промптов")
    public Flux<UserPromptResponse> getPopularPrompts() {
        return securityContext.getCurrentUsername()
                .flatMapMany(userPromptService::getPopularPrompts);
    }

    /**
     * Поиск промптов по названию.
     */
    @GetMapping(value = "/search", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Поиск промптов по названию")
    public Flux<UserPromptResponse> searchPrompts(
            @Parameter(description = "Поисковый запрос")
            @RequestParam String query) {
        return securityContext.getCurrentUsername()
                .flatMapMany(userId -> userPromptService.searchPrompts(userId, query));
    }

    /**
     * Получить промпт по ID.
     */
    @GetMapping(value = "/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Получить промпт по ID")
    public Mono<UserPromptResponse> getPromptById(@PathVariable UUID id) {
        return securityContext.getCurrentUsername()
                .flatMap(userId -> userPromptService.getPromptById(id, userId));
    }

    /**
     * Создать новый промпт.
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать новый пользовательский промпт")
    public Mono<UserPromptResponse> createPrompt(
            @Valid @RequestBody UserPromptCreateRequest request) {
        return securityContext.getCurrentUsername()
                .flatMap(userId -> userPromptService.createPrompt(request, userId));
    }

    /**
     * Обновить промпт.
     */
    @PutMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Обновить пользовательский промпт")
    public Mono<UserPromptResponse> updatePrompt(
            @PathVariable UUID id,
            @Valid @RequestBody UserPromptUpdateRequest request) {
        return securityContext.getCurrentUsername()
                .flatMap(userId -> userPromptService.updatePrompt(id, request, userId));
    }

    /**
     * Удалить промпт.
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Удалить пользовательский промпт")
    public Mono<Void> deletePrompt(@PathVariable UUID id) {
        return securityContext.getCurrentUsername()
                .flatMap(userId -> userPromptService.deletePrompt(id, userId));
    }

    /**
     * Рендерить промпт с переменными.
     */
    @PostMapping(value = "/{id}/render", produces = MediaType.TEXT_PLAIN_VALUE)
    @Operation(summary = "Рендерить промпт с подстановкой переменных")
    public Mono<ResponseEntity<String>> renderPrompt(
            @PathVariable UUID id,
            @RequestBody(required = false) RenderPromptRequest request) {

        java.util.Map<String, Object> variables = (request != null && request.variables() != null)
                ? request.variables()
                : java.util.Collections.emptyMap();

        return securityContext.getCurrentUsername()
                .flatMap(userId -> userPromptService.renderPrompt(id, userId, variables))
                .map(ResponseEntity::ok)
                .onErrorResume(e -> Mono.just(ResponseEntity.badRequest().body(e.getMessage())));
    }

    /**
     * Увеличить счётчик использования промпта.
     */
    @PostMapping("/{id}/increment-usage")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Увеличить счётчик использования промпта")
    public Mono<Void> incrementUsage(@PathVariable UUID id) {
        return securityContext.getCurrentUsername()
                .flatMap(userId -> userPromptService.incrementUsage(id, userId));
    }

    /**
     * Извлечь переменные из текста промпта.
     */
    @PostMapping(value = "/extract-variables", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Извлечь переменные из текста промпта")
    public Mono<java.util.List<String>> extractVariables(@RequestBody String content) {
        return Mono.just(userPromptService.extractVariables(content));
    }
}