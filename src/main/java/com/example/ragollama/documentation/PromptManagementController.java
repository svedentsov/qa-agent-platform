package com.example.ragollama.documentation;

import com.example.ragollama.documentation.dto.PromptSummaryDto;
import com.example.ragollama.shared.prompts.PromptService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/api/v1/prompts")
@RequiredArgsConstructor
@Tag(name = "Prompt Manager", description = "API для просмотра и редактирования системных промптов")
public class PromptManagementController {

    private final PromptService promptService;

    /**
     * Возвращает список промптов с их содержимым для поиска на клиенте.
     */
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Получить список всех доступных промптов с контентом")
    public Mono<List<PromptSummaryDto>> listPrompts() {
        return promptService.getAllPromptsWithContent().collectList();
    }

    @GetMapping("/{name}")
    @Operation(summary = "Получить исходный код промпта")
    public Mono<String> getPromptContent(@PathVariable String name) {
        return promptService.getPromptSource(name);
    }

    @PutMapping("/{name}")
    @Operation(summary = "Сохранить/Обновить промпт")
    public Mono<Void> savePrompt(@PathVariable String name, @RequestBody @Valid UpdatePromptRequest request) {
        return promptService.savePrompt(name, request.content());
    }

    @DeleteMapping("/{name}")
    @Operation(summary = "Сбросить промпт к заводским настройкам (удалить из БД)")
    public Mono<Void> resetPrompt(@PathVariable String name) {
        return promptService.resetPrompt(name);
    }

    public record UpdatePromptRequest(@NotBlank String content) {}
}
