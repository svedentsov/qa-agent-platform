package com.svedentsov.rag.tms.api.controller;

import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.tms.agent.api.controller.AbstractAgentController;
import com.svedentsov.rag.tms.agent.service.AgentContextBuilder;
import com.svedentsov.rag.tms.agent.service.AgentExecutionService;
import com.svedentsov.rag.prompt.application.dto.UserPromptResponse;
import com.svedentsov.rag.prompt.application.service.UserPromptService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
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
@Tag(name = "AI Chat", description = "API для AI-чата и анализа")
public class AIChatController extends AbstractAgentController {

    private static final String CHAT_AGENT = "tms-chat";
    private final UserPromptService userPromptService;

    public AIChatController(
            AgentExecutionService agentExecutionService,
            AgentContextBuilder contextBuilder,
            UserPromptService userPromptService) {
        super(agentExecutionService, contextBuilder);
        this.userPromptService = userPromptService;
    }

    // ==================== Chat with Tests ====================

    @PostMapping("/chat")
    @Operation(summary = "Чат с тест-кейсами",
            description = "Диалоговый AI для работы с тест-кейсами на естественном языке")
    public Mono<ResponseEntity<AgentResult>> chatWithTests(
            @Valid @RequestBody ChatRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        log.info("Chat request from user {}: {}", userName, request.message());

        AgentContext context = contextBuilder.forChat(
                AgentContextBuilder.ChatParams.builder()
                        .message(request.message())
                        .projectId(request.projectId())
                        .conversationId(request.conversationId())
                        .history(request.history())
                        .userName(userName)
                        .language(request.language())
                        .build()
        );

        return executeWithContext(CHAT_AGENT, context);
    }

    @PostMapping("/projects/{projectId}/chat")
    @Operation(summary = "Чат в контексте проекта")
    public Mono<ResponseEntity<AgentResult>> chatInProjectContext(
            @PathVariable UUID projectId,
            @Valid @RequestBody ChatRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forChat(
                AgentContextBuilder.ChatParams.builder()
                        .message(request.message())
                        .projectId(projectId)
                        .conversationId(request.conversationId())
                        .history(request.history())
                        .userName(userName)
                        .language(request.language())
                        .build()
        );

        return executeWithContext(CHAT_AGENT, context);
    }

    // ==================== AI Bot Assistant ====================

    @PostMapping("/assistant")
    @Operation(summary = "AI-помощник",
            description = "Интеллектуальный помощник для навигации и ответов на вопросы о системе")
    public Mono<ResponseEntity<AgentResult>> askAssistant(
            @Valid @RequestBody AssistantRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        log.info("Assistant question from user {}: {}", userName, request.question());

        AgentContext context = contextBuilder.forChat(
                AgentContextBuilder.ChatParams.builder()
                        .message(request.question())
                        .projectId(request.projectId())
                        .userName(userName)
                        .language(request.language())
                        .build()
        );

        return executeWithContext(CHAT_AGENT, context);
    }

    @GetMapping("/assistant/topics")
    @Operation(summary = "Получить список тем для AI-помощника")
    public Mono<ResponseEntity<List<String>>> getAssistantTopics() {
        List<String> topics = List.of(
                "Запуск тестов",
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

        AgentContext context = contextBuilder.forChat(
                AgentContextBuilder.ChatParams.builder()
                        .message("Покажи сводку по проекту")
                        .projectId(projectId)
                        .userName(userName)
                        .language("ru")
                        .build()
        );

        return executeWithContext(CHAT_AGENT, context);
    }

    @PostMapping("/quick-coverage")
    @Operation(summary = "Быстрая проверка покрытия")
    public Mono<ResponseEntity<AgentResult>> getQuickCoverage(
            @RequestParam UUID projectId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forChat(
                AgentContextBuilder.ChatParams.builder()
                        .message("Покажи покрытие тестами")
                        .projectId(projectId)
                        .userName(userName)
                        .language("ru")
                        .build()
        );

        return executeWithContext(CHAT_AGENT, context);
    }

    @PostMapping("/quick-duplicates")
    @Operation(summary = "Быстрый поиск дубликатов")
    public Mono<ResponseEntity<AgentResult>> findQuickDuplicates(
            @RequestParam UUID projectId,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forChat(
                AgentContextBuilder.ChatParams.builder()
                        .message("Найди дубликаты тест-кейсов")
                        .projectId(projectId)
                        .userName(userName)
                        .language("ru")
                        .build()
        );

        return executeWithContext(CHAT_AGENT, context);
    }

    // ==================== User Prompts Integration ====================

    @GetMapping("/prompts")
    @Operation(summary = "Получить сохранённые промпты пользователя",
            description = "Возвращает список всех сохранённых промптов пользователя")
    public Flux<UserPromptResponse> getUserPrompts(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return userPromptService.getAllPrompts(userName);
    }

    @GetMapping("/prompts/popular")
    @Operation(summary = "Получить популярные промпты пользователя")
    public Flux<UserPromptResponse> getPopularPrompts(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return userPromptService.getPopularPrompts(userName);
    }

    @PostMapping("/chat/prompt/{promptId}")
    @Operation(summary = "Чат с использованием сохранённого промпта",
            description = "Выполняет чат с предварительно сохранённым промптом, подставляя переменные")
    public Mono<ResponseEntity<AgentResult>> chatWithPrompt(
            @PathVariable UUID promptId,
            @Valid @RequestBody PromptChatRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        log.info("Chat with prompt {} from user {}", promptId, userName);

        return userPromptService.renderPrompt(promptId, userName, request.variables())
                .flatMap(renderedMessage -> {
                    AgentContext context = contextBuilder.forChat(
                            AgentContextBuilder.ChatParams.builder()
                                    .message(renderedMessage)
                                    .projectId(request.projectId())
                                    .conversationId(request.conversationId())
                                    .history(request.history())
                                    .userName(userName)
                                    .language(request.language())
                                    .build()
                    );
                    return executeWithContext(CHAT_AGENT, context);
                })
                .doOnSuccess(result -> userPromptService.incrementUsage(promptId, userName).subscribe());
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

    public record PromptChatRequest(
            Map<String, Object> variables,
            UUID projectId,
            String conversationId,
            List<Map<String, String>> history,
            String language
    ) {
    }
}
