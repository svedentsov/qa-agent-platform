package com.svedentsov.qa.prompt.api.controller;

import com.svedentsov.qa.prompt.api.dto.PromptSummaryDto;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * REST-контроллер для управления системными промптами.
 * Предоставляет API для просмотра и редактирования шаблонов системных промптов.
 * Системные промпты загружаются из .ftl файлов и могут быть переопределены в БД.
 */
@RestController
@RequestMapping("/api/v1/system-prompts")
@RequiredArgsConstructor
@Tag(name = "System Prompt Manager", description = "API для управления системными промптами")
public class SystemPromptController {

    private final PromptService promptService;
    private final SecurityContextAccessor securityContext;

    /**
     * Получить список всех доступных системных промптов с контентом.
     */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Получить список всех системных промптов с контентом")
    public Mono<List<PromptSummaryDto>> listPrompts() {
        return promptService.getAllPromptsWithContent().collectList();
    }

    /**
     * Получить исходный код системного промпта по имени.
     */
    @GetMapping(value = "/{name}", produces = MediaType.TEXT_PLAIN_VALUE)
    @Operation(summary = "Получить исходный код системного промпта")
    public Mono<String> getPromptContent(@PathVariable String name) {
        return promptService.getPromptSource(name)
                .onErrorResume(IllegalArgumentException.class, e -> Mono.just(""));
    }

    /**
     * Сохранить/Обновить системный промпт.
     */
    @PutMapping("/{name}")
    @Operation(summary = "Сохранить/Обновить системный промпт")
    public Mono<Void> savePrompt(@PathVariable String name, @RequestBody @Valid UpdatePromptRequest request) {
        return securityContext.getCurrentUsername()
                .flatMap(userId -> promptService.savePrompt(name, request.content()));
    }

    /**
     * Сбросить системный промпт к заводским настройкам (удалить из БД).
     */
    @DeleteMapping("/{name}")
    @Operation(summary = "Сбросить системный промпт к заводским настройкам (удалить из БД)")
    public Mono<Void> resetPrompt(@PathVariable String name) {
        return securityContext.getCurrentUsername()
                .flatMap(userId -> promptService.resetPrompt(name));
    }

    /**
     * Запрос на обновление содержимого промпта.
     */
    public record UpdatePromptRequest(@NotBlank String content) {
    }
}
