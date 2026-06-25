package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.core.AgentDomain;
import com.svedentsov.qa.tms.agent.core.AgentMode;
import com.svedentsov.qa.tms.agent.core.TmsAgentConfiguration;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.ChatContextRetrievalSkill;
import com.svedentsov.qa.tms.agent.skills.ChatIntentClassificationSkill;
import com.svedentsov.qa.tms.agent.skills.ChatResponseGenerationSkill;
import com.svedentsov.qa.tms.agent.skills.TestCaseGenerationSkill;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * L3 Агент для чата с тест-кейсами и AI-помощника.
 * <p>
 * Объединяет функциональность:
 * - Chat with Tests - диалог с тест-кейсами
 * - AI Bot Assistant - помощник по системе
 * <p>
 * Режимы работы:
 * - CHAT - диалог с тест-кейсами проекта
 * - ASSISTANT - AI-помощник по системе
 */
@Slf4j
@Component
public class TmsChatAgent extends UnifiedTmsAgent {

    // Режимы работы
    public static final String MODE_CHAT = "CHAT";
    public static final String MODE_ASSISTANT = "ASSISTANT";

    public TmsChatAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                TmsAgentConfiguration.builder()
                        .domain(AgentDomain.CHAT)
                        .name("tms-chat")
                        .promptTemplateName("chat-with-tests")
                        .description("Агент для чата с тест-кейсами и AI-помощника")
                        .skills(List.of(
                                ChatIntentClassificationSkill.NAME,
                                ChatContextRetrievalSkill.NAME,
                                ChatResponseGenerationSkill.NAME,
                                TestCaseGenerationSkill.NAME
                        ))
                        .defaultMode(AgentMode.ADAPTIVE)
                        .enrichmentConfig(TmsAgentConfiguration.EnrichmentConfig.builder()
                                .adaptiveEnabled(true)
                                .ragEnabled(true)
                                .historyEnabled(true)
                                .examplesEnabled(true)
                                .build())
                        .executionConfig(TmsAgentConfiguration.ExecutionConfig.defaultConfig())
                        .build(),
                strategyResolver);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        String message = (String) context.getInput("message");
        String question = (String) context.getInput("question");
        UUID projectId = extractProjectId(context);
        String userName = (String) context.getInput("userName");
        String language = (String) context.getInputOrDefault("language", "ru");

        // Определяем режим работы
        boolean isAssistantMode = question != null;
        String query = isAssistantMode ? question : message;

        log.info("TmsChatAgent: mode={}, projectId={}, userName={}",
                isAssistantMode ? MODE_ASSISTANT : MODE_CHAT, projectId, userName);

        // Анализируем интент и определяем действие
        ChatIntent intent = analyzeIntent(query);

        // Обогащаем контекст для UnifiedTmsAgent
        context = enrichContextForIntent(context, intent, query, projectId, language, isAssistantMode);

        return super.doExecute(context)
                .map(result -> enrichResultWithIntent(result, intent, language));
    }

    @Override
    public Object createSkillContext(String skillName, AgentContext context, UUID testCaseId, UUID projectId) {
        String query = String.valueOf(context.getInputOrDefault("query", context.getInputOrDefault("message", "")));
        ChatIntent intent = ChatIntent.valueOf(String.valueOf(context.getInputOrDefault("intent", ChatIntent.GENERAL.name())));
        com.svedentsov.qa.tms.agent.support.ChatIntent supportIntent = toSupportIntent(intent);

        return switch (skillName) {
            case ChatIntentClassificationSkill.NAME -> new ChatIntentClassificationSkill.Input(query);
            case ChatContextRetrievalSkill.NAME -> new ChatContextRetrievalSkill.Input(query, supportIntent, projectId, testCaseId);
            case ChatResponseGenerationSkill.NAME -> new ChatResponseGenerationSkill.Input(query, supportIntent, null);
            case TestCaseGenerationSkill.NAME -> new TestCaseGenerationSkill.Context(
                    query,
                    List.of("POSITIVE", "NEGATIVE", "EDGE_CASE"),
                    5,
                    "Generated from tms-chat request",
                    projectId
            );
            default -> super.createSkillContext(skillName, context, testCaseId, projectId);
        };
    }

    private com.svedentsov.qa.tms.agent.support.ChatIntent toSupportIntent(ChatIntent intent) {
        return switch (intent) {
            case SUMMARY -> com.svedentsov.qa.tms.agent.support.ChatIntent.SUMMARY;
            case COVERAGE -> com.svedentsov.qa.tms.agent.support.ChatIntent.COVERAGE;
            case DUPLICATES -> com.svedentsov.qa.tms.agent.support.ChatIntent.DUPLICATES;
            case GENERATION -> com.svedentsov.qa.tms.agent.support.ChatIntent.CREATE;
            case SEARCH -> com.svedentsov.qa.tms.agent.support.ChatIntent.SEARCH;
            case ANALYSIS, QUALITY -> com.svedentsov.qa.tms.agent.support.ChatIntent.GENERAL;
            case HELP, GENERAL -> com.svedentsov.qa.tms.agent.support.ChatIntent.GENERAL;
        };
    }

    /**
     * Анализирует интент пользователя.
     */
    private ChatIntent analyzeIntent(String query) {
        if (query == null || query.isBlank()) {
            return ChatIntent.GENERAL;
        }

        String lower = query.toLowerCase();

        if (lower.contains("сводк") || lower.contains("summary")) {
            return ChatIntent.SUMMARY;
        }
        if (lower.contains("покрыти") || lower.contains("coverage")) {
            return ChatIntent.COVERAGE;
        }
        if (lower.contains("дубликат") || lower.contains("duplicate")) {
            return ChatIntent.DUPLICATES;
        }
        if (lower.contains("создай") || lower.contains("create") || lower.contains("генерир")) {
            return ChatIntent.GENERATION;
        }
        if (lower.contains("найд") || lower.contains("find") || lower.contains("поиск")) {
            return ChatIntent.SEARCH;
        }
        if (lower.contains("анализ") || lower.contains("analysis")) {
            return ChatIntent.ANALYSIS;
        }
        if (lower.contains("качеств") || lower.contains("quality")) {
            return ChatIntent.QUALITY;
        }
        if (lower.contains("помощ") || lower.contains("help") || lower.contains("?")) {
            return ChatIntent.HELP;
        }

        return ChatIntent.GENERAL;
    }

    /**
     * Обогащает контекст на основе интента.
     */
    private AgentContext enrichContextForIntent(
            AgentContext context,
            ChatIntent intent,
            String query,
            UUID projectId,
            String language,
            boolean isAssistantMode) {

        Map<String, Object> modifiedPayload = new HashMap<>(context.payload() != null ? context.payload() : Map.of());

        // Определяем skill на основе интента
        String skillName = resolveSkillNameFromIntent(intent);
        modifiedPayload.put("skillName", skillName);
        modifiedPayload.put("query", query);
        modifiedPayload.put("projectId", projectId);
        modifiedPayload.put("language", language);
        modifiedPayload.put("chatMode", isAssistantMode ? MODE_ASSISTANT : MODE_CHAT);
        modifiedPayload.put("mode", AgentMode.SINGLE.name());
        modifiedPayload.put("intent", intent.name());

        return AgentContext.builder()
                .payload(modifiedPayload)
                .build();
    }

    /**
     * Определяет имя skill на основе интента.
     */
    private String resolveSkillNameFromIntent(ChatIntent intent) {
        return switch (intent) {
            case SUMMARY, COVERAGE, SEARCH, ANALYSIS, QUALITY -> ChatContextRetrievalSkill.NAME;
            case GENERATION -> TestCaseGenerationSkill.NAME;
            case DUPLICATES, HELP, GENERAL -> ChatResponseGenerationSkill.NAME;
        };
    }

    /**
     * Обогащает результат информацией об интенте.
     */
    private AgentResult enrichResultWithIntent(AgentResult result, ChatIntent intent, String language) {
        if (result.data() != null) {
            Map<String, Object> data = new HashMap<>(result.data());
            data.put("intent", intent.name());
            data.put("language", language);

            return new AgentResult(
                    result.agentName(),
                    result.status(),
                    result.summary(),
                    data
            );
        }
        return result;
    }

    /**
     * Интенты чата.
     */
    public enum ChatIntent {
        SUMMARY,      // Сводка по проекту
        COVERAGE,     // Покрытие тестами
        DUPLICATES,   // Поиск дубликатов
        GENERATION,   // Генерация тест-кейсов
        SEARCH,       // Поиск
        ANALYSIS,     // Анализ
        QUALITY,      // Качество
        HELP,         // Помощь
        GENERAL       // Общий запрос
    }
}
