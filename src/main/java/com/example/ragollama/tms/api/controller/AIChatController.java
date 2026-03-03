package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.application.service.agents.AIBotAssistant;
import com.example.ragollama.tms.application.service.agents.ChatWithTestsAgent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST контроллер для AI-чат функций.
 * <p>
 * Предоставляет эндпоинты для:
 * - Chat with Tests - диалог с тест-кейсами
 * - AI Bot Assistant - помощник по системе
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/ai")
@RequiredArgsConstructor
@Tag(name = "AI Chat", description = "API для AI-чата и анализа")
public class AIChatController {

    private final ChatWithTestsAgent chatWithTestsAgent;
    private final AIBotAssistant aiBotAssistant;

    // ==================== Chat with Tests ====================

    @PostMapping("/chat")
    @Operation(summary = "Чат с тест-кейсами",
            description = "Диалоговый AI для работы с тест-кейсами на естественном языке")
    public Mono<ResponseEntity<AgentResult>> chatWithTests(
            @Valid @RequestBody ChatRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        log.info("Chat request from user {}: {}", userName, request.message());

        AgentContext context = AgentContext.builder()
                .input("message", request.message())
                .input("projectId", request.projectId())
                .input("conversationId", request.conversationId())
                .input("history", request.history())
                .input("userName", userName)
                .input("language", request.language() != null ? request.language() : "ru")
                .build();

        return chatWithTestsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/projects/{projectId}/chat")
    @Operation(summary = "Чат в контексте проекта")
    public Mono<ResponseEntity<AgentResult>> chatInProjectContext(
            @PathVariable UUID projectId,
            @Valid @RequestBody ChatRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = AgentContext.builder()
                .input("message", request.message())
                .input("projectId", projectId)
                .input("conversationId", request.conversationId())
                .input("history", request.history())
                .input("userName", userName)
                .input("language", request.language() != null ? request.language() : "ru")
                .build();

        return chatWithTestsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== AI Bot Assistant ====================

    @PostMapping("/assistant")
    @Operation(summary = "AI-помощник",
            description = "Интеллектуальный помощник для навигации и ответов на вопросы о системе")
    public Mono<ResponseEntity<AgentResult>> askAssistant(
            @Valid @RequestBody AssistantRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        log.info("Assistant question from user {}: {}", userName, request.question());

        AgentContext context = AgentContext.builder()
                .input("question", request.question())
                .input("projectId", request.projectId())
                .input("userName", userName)
                .input("language", request.language() != null ? request.language() : "ru")
                .build();

        return aiBotAssistant.execute(context)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/assistant/topics")
    @Operation(summary = "Получить список тем для AI-помощника")
    public Mono<ResponseEntity<List<String>>> getAssistantTopics() {
        List<String> topics = List.of(
                "Запуск тестов",
                "Интеграция с Jira",
                "Создание тест-кейсов",
                "Тест-планы",
                "AI-функции",
                "Фильтрация и поиск",
                "Отчеты",
                "Лучшие практики"
        );
        return Mono.just(ResponseEntity.ok(topics));
    }

    // ==================== Quick Actions ====================

    @PostMapping("/quick-summary")
    @Operation(summary = "Быстрая сводка по проекту")
    public Mono<ResponseEntity<AgentResult>> getQuickSummary(
            @RequestParam UUID projectId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = AgentContext.builder()
                .input("message", "Покажи сводку по проекту")
                .input("projectId", projectId)
                .input("userName", userName)
                .input("language", "ru")
                .build();

        return chatWithTestsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/quick-coverage")
    @Operation(summary = "Быстрая проверка покрытия")
    public Mono<ResponseEntity<AgentResult>> getQuickCoverage(
            @RequestParam UUID projectId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = AgentContext.builder()
                .input("message", "Покажи покрытие тестами")
                .input("projectId", projectId)
                .input("userName", userName)
                .input("language", "ru")
                .build();

        return chatWithTestsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/quick-duplicates")
    @Operation(summary = "Быстрый поиск дубликатов")
    public Mono<ResponseEntity<AgentResult>> findQuickDuplicates(
            @RequestParam UUID projectId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = AgentContext.builder()
                .input("message", "Найди дубликаты тест-кейсов")
                .input("projectId", projectId)
                .input("userName", userName)
                .input("language", "ru")
                .build();

        return chatWithTestsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== DTO Records ====================

    public record ChatRequest(
            String message,
            UUID projectId,
            String conversationId,
            List<Map<String, String>> history,
            String language
    ) {
    }

    public record AssistantRequest(
            String question,
            UUID projectId,
            String language
    ) {
    }
}