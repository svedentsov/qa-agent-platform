package com.svedentsov.qa.agent.datageneration.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.datageneration.model.ConversationalAgentResponse;
import com.svedentsov.qa.agent.datageneration.model.ConversationalDataSession;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * L3 Specialist Agent для конверсационной генерации тестовых данных.
 * <p>
 * Реализует диалоговый интерфейс для создания тестовых данных:
 * - Анализ запросов пользователя на естественном языке
 * - Уточнение требований через clarifying questions
 * - Итеративное улучшение схемы и данных
 * - Генерация превью для валидации
 * - Интеграция с тест-кейсами
 * <p>
 * Основан на подходах Tonic.ai Fabricate и Microsoft Copilot Studio.
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3,
        category = AgentCategory.TESTING,
        tags = {"test-data", "conversational", "generation", "dialogue"},
        categories = {"TESTING", "DATA_GENERATION"}
)
public class TestDataConversationalAgent implements QaAgent {

    private static final String TEMPLATE_NAME = "test-data-conversational";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    public TestDataConversationalAgent(
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
    }

    @Override
    public String getName() {
        return "test-data-conversational";
    }

    @Override
    public String getDescription() {
        return "Конверсационный агент для генерации тестовых данных через диалог с пользователем.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Map<String, Object> payload = context.payload();
        return payload.containsKey("userMessage")
                || payload.containsKey("session")
                || (isExplicitInvocation(payload)
                && (hasText(payload.get("query")) || hasText(payload.get("task"))));
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String userMessage = firstText(
                context.payload().get("userMessage"),
                context.payload().get("query"),
                context.payload().get("task")
        );
        Object sessionValue = context.payload().get("session");
        ConversationalDataSession existingSession = sessionValue instanceof ConversationalDataSession sessionValueTyped
                ? sessionValueTyped
                : null;

        if (!hasText(userMessage)) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Test data conversation requires userMessage, query, or task text.",
                    Map.of("missingFields", List.of("userMessage"))
            ));
        }

        final ConversationalDataSession session = existingSession != null
                ? existingSession
                : createSessionFromChatHistory(context);

        // Добавляем сообщение пользователя в историю
        session.addMessage("user", userMessage);

        log.info("TestDataConversationalAgent: обработка сообщения для сессии {}", session.getSessionId());

        return processConversation(userMessage, session)
                .map(response -> {
                    // Обновляем сессию на основе ответа
                    updateSessionFromResponse(session, response);

                    // Добавляем ответ агента в историю
                    session.addMessage("assistant", response.getMessage());

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            response.getMessage(),
                            Map.of(
                                    "response", response,
                                    "session", session
                            )
                    );
                })
                .onErrorResume(e -> {
                    log.error("TestDataConversationalAgent: ошибка обработки", e);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка обработки запроса: " + e.getMessage(),
                            Map.of("error", e.getMessage())
                    ));
                });
    }

    /**
     * Обрабатывает диалог с пользователем.
     */
    private boolean isExplicitInvocation(Map<String, Object> payload) {
        Object requestedAgent = payload.get("requestedAgent");
        Object explicitAgentCall = payload.get("explicitAgentCall");
        return getName().equals(String.valueOf(requestedAgent))
                || Boolean.TRUE.equals(explicitAgentCall);
    }

    private String firstText(Object... values) {
        for (Object value : values) {
            if (hasText(value)) {
                return String.valueOf(value).trim();
            }
        }
        return null;
    }

    private boolean hasText(Object value) {
        return value != null && !String.valueOf(value).isBlank();
    }

    private Mono<ConversationalAgentResponse> processConversation(
            String userMessage,
            ConversationalDataSession session) {

        Map<String, Object> promptParams = buildPromptParams(userMessage, session);

        return llmClient.callWithTemplateForJson(TEMPLATE_NAME, promptParams, ModelCapability.BALANCED)
                .map(this::parseResponse)
                .flatMap(response -> {
                    // Если готов к генерации - генерируем превью
                    if (Boolean.TRUE.equals(response.getReadyForGeneration())
                            && response.getDataPreview() == null) {
                        return generatePreview(session, response);
                    }
                    return Mono.just(response);
                });
    }

    /**
     * Строит параметры для промпта.
     */
    private Map<String, Object> buildPromptParams(String userMessage, ConversationalDataSession session) {
        Map<String, Object> params = new HashMap<>();
        params.put("userMessage", userMessage);

        // История диалога
        if (session.getMessages() != null && !session.getMessages().isEmpty()) {
            List<Map<String, String>> history = session.getMessages().stream()
                    .map(msg -> Map.of(
                            "role", msg.getRole(),
                            "content", msg.getContent()
                    ))
                    .collect(Collectors.toList());
            params.put("conversationHistory", history);
        }

        // Текущая схема
        if (session.getProposedSchema() != null) {
            try {
                params.put("currentSchema", objectMapper.writeValueAsString(session.getProposedSchema()));
            } catch (JsonProcessingException e) {
                log.warn("Не удалось сериализовать схему", e);
            }
        }

        // Параметры генерации
        if (session.getGenerationParameters() != null && !session.getGenerationParameters().isEmpty()) {
            try {
                params.put("generationParameters", objectMapper.writeValueAsString(session.getGenerationParameters()));
            } catch (JsonProcessingException e) {
                log.warn("Не удалось сериализовать параметры генерации", e);
            }
        }

        // Превью данных
        if (session.getDataPreview() != null && !session.getDataPreview().isEmpty()) {
            try {
                params.put("generatedDataPreview", objectMapper.writeValueAsString(
                        session.getDataPreview().subList(0, Math.min(5, session.getDataPreview().size()))));
                params.put("generatedCount", session.getDataPreview().size());
            } catch (JsonProcessingException e) {
                log.warn("Не удалось сериализовать превью", e);
            }
        }

        return params;
    }

    /**
     * Парсит ответ LLM.
     */
    private ConversationalAgentResponse parseResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, ConversationalAgentResponse.class);
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить ответ LLM: {}", jsonResponse, e);
            return ConversationalAgentResponse.builder()
                    .action(ConversationalAgentResponse.ConversationAction.ERROR)
                    .error("Не удалось распарсить ответ: " + e.getMessage())
                    .message("Произошла ошибка при обработке запроса. Попробуйте переформулировать.")
                    .build();
        }
    }

    /**
     * Генерирует превью данных.
     */
    private Mono<ConversationalAgentResponse> generatePreview(
            ConversationalDataSession session,
            ConversationalAgentResponse response) {

        if (response.getProposedSchema() == null ||
                response.getProposedSchema().getFields() == null ||
                response.getProposedSchema().getFields().isEmpty()) {
            return Mono.just(response);
        }

        // Генерируем 5 записей для превью
        int previewCount = 5;

        return generateDataFromSchema(response.getProposedSchema(), previewCount)
                .map(previewData -> {
                    response.setDataPreview(previewData);
                    return response;
                })
                .onErrorResume(e -> {
                    log.warn("Не удалось сгенерировать превью", e);
                    return Mono.just(response);
                });
    }

    /**
     * Генерирует данные на основе схемы через LLM.
     */
    private Mono<List<Map<String, Object>>> generateDataFromSchema(
            ConversationalDataSession.DataSchema schema,
            int count) {

        // Строим описание схемы для LLM
        StringBuilder schemaDescription = new StringBuilder();
        schemaDescription.append("Generate ").append(count).append(" records with the following fields:\n\n");

        if (schema.getFields() != null) {
            for (ConversationalDataSession.FieldDefinition field : schema.getFields()) {
                schemaDescription.append("- ").append(field.getName());
                if (field.getType() != null) {
                    schemaDescription.append(" (").append(field.getType()).append(")");
                }
                if (field.getConstraints() != null && !field.getConstraints().isEmpty()) {
                    schemaDescription.append(" - constraints: ").append(field.getConstraints());
                }
                if (field.getSample() != null) {
                    schemaDescription.append(" - example: ").append(field.getSample());
                }
                schemaDescription.append("\n");
            }
        }

        Map<String, Object> promptParams = new HashMap<>();
        promptParams.put("schemaDescription", schemaDescription.toString());
        promptParams.put("recordCount", count);
        promptParams.put("fieldsJson", schema.getFields() != null ? schema.getFields().toString() : "[]");

        return llmClient.callWithTemplateForJson("test-data-generation", promptParams, ModelCapability.BALANCED)
                .map(this::parseGeneratedData)
                .onErrorResume(e -> {
                    log.warn("Не удалось сгенерировать данные через шаблон, пробуем напрямую", e);
                    return generateDataDirectly(schema, count);
                });
    }

    /**
     * Парсит сгенерированные данные из ответа LLM.
     */
    private List<Map<String, Object>> parseGeneratedData(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, new com.fasterxml.jackson.core.type.TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить сгенерированные данные: {}", jsonResponse, e);
            return List.of();
        }
    }

    /**
     * Генерирует данные напрямую через LLM без шаблона.
     */
    private Mono<List<Map<String, Object>>> generateDataDirectly(
            ConversationalDataSession.DataSchema schema,
            int count) {

        StringBuilder prompt = new StringBuilder();
        prompt.append("Generate exactly ").append(count).append(" test data records in JSON array format.\n");
        prompt.append("Each record should have the following fields:\n");

        if (schema.getFields() != null) {
            for (ConversationalDataSession.FieldDefinition field : schema.getFields()) {
                prompt.append("- ").append(field.getName());
                if (field.getType() != null) {
                    prompt.append(" (").append(field.getType()).append(")");
                }
                if (field.getConstraints() != null) {
                    prompt.append(" - ").append(field.getConstraints());
                }
                prompt.append("\n");
            }
        }

        prompt.append("\nReturn ONLY a valid JSON array with ").append(count).append(" objects, no other text.");

        return llmClient.callForJson(prompt.toString(), ModelCapability.BALANCED)
                .map(this::parseGeneratedData);
    }

    /**
     * Строит профиль данных из схемы.
     */
    private Map<String, Object> buildProfileFromSchema(ConversationalDataSession.DataSchema schema) {
        Map<String, Object> profile = new HashMap<>();
        Map<String, Object> columnProfiles = new HashMap<>();

        for (ConversationalDataSession.FieldDefinition field : schema.getFields()) {
            Map<String, Object> fieldProfile = new HashMap<>();
            fieldProfile.put("type", mapFieldType(field.getType()));
            if (field.getConstraints() != null) {
                fieldProfile.put("constraints", field.getConstraints());
            }
            if (field.getSample() != null) {
                fieldProfile.put("sample", field.getSample());
            }
            columnProfiles.put(field.getName(), fieldProfile);
        }

        profile.put("columnProfiles", columnProfiles);
        return profile;
    }

    /**
     * Маппит тип поля в тип профиля.
     */
    private String mapFieldType(String fieldType) {
        if (fieldType == null) return "string";
        return switch (fieldType.toLowerCase()) {
            case "email" -> "string";
            case "phone" -> "string";
            case "date" -> "date";
            case "number", "integer", "decimal" -> "numeric";
            case "boolean" -> "boolean";
            default -> "string";
        };
    }

    /**
     * Создаёт новую сессию.
     */
    private ConversationalDataSession createNewSession(AgentContext context) {
        Long userId = (Long) context.payload().getOrDefault("userId", 0L);
        UUID projectId = (UUID) context.payload().get("projectId");

        return ConversationalDataSession.builder()
                .sessionId(UUID.randomUUID())
                .userId(userId)
                .projectId(projectId)
                .status(ConversationalDataSession.SessionStatus.ACTIVE)
                .createdAt(java.time.Instant.now())
                .lastActivityAt(java.time.Instant.now())
                .build();
    }

    @SuppressWarnings("unchecked")
    private ConversationalDataSession createSessionFromChatHistory(AgentContext context) {
        ConversationalDataSession session = createNewSession(context);
        Object historyObject = context.payload().get("history");
        if (!(historyObject instanceof List<?> history)) {
            return session;
        }

        for (Object entry : history) {
            String role = null;
            String content = null;
            if (entry instanceof MessageDto message) {
                role = message.type();
                content = message.content();
            } else if (entry instanceof Map<?, ?> map) {
                Object roleValue = map.containsKey("type") ? map.get("type") : map.get("role");
                Object contentValue = map.get("content");
                role = roleValue != null ? String.valueOf(roleValue) : null;
                content = contentValue != null ? String.valueOf(contentValue) : null;
            }
            if (content != null && !content.isBlank()) {
                session.addMessage(normalizeRole(role), stripDirectCommand(content));
            }
        }
        return session;
    }

    private String normalizeRole(String role) {
        if (role == null) {
            return "user";
        }
        String normalized = role.toLowerCase();
        return normalized.contains("assistant") ? "assistant" : "user";
    }

    private String stripDirectCommand(String content) {
        String trimmed = content == null ? "" : content.trim();
        if (!trimmed.startsWith("/")) {
            return trimmed;
        }
        int separatorIndex = trimmed.indexOf(' ');
        if (separatorIndex < 0 || separatorIndex == trimmed.length() - 1) {
            return "";
        }
        return trimmed.substring(separatorIndex + 1).trim();
    }

    /**
     * Обновляет сессию на основе ответа.
     */
    private void updateSessionFromResponse(
            ConversationalDataSession session,
            ConversationalAgentResponse response) {

        if (response.getProposedSchema() != null) {
            session.setProposedSchema(response.getProposedSchema());
        }

        if (response.getGenerationParameters() != null) {
            session.updateParameters(response.getGenerationParameters());
        }

        if (response.getDataPreview() != null) {
            session.setDataPreview(response.getDataPreview());
        }

        // Обновляем статус
        if (response.getAction() == ConversationalAgentResponse.ConversationAction.GENERATION) {
            session.setStatus(ConversationalDataSession.SessionStatus.GENERATING);
        }
    }

    /**
     * Выполняет полную генерацию данных.
     */
    public Mono<AgentResult> generateFullDataset(ConversationalDataSession session) {
        if (!session.isReadyForGeneration()) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Сессия не готова к генерации. Уточните параметры.",
                    Map.of()
            ));
        }

        int recordCount = ((Number) session.getGenerationParameters()
                .getOrDefault("recordCount", 100)).intValue();

        return generateDataFromSchema(session.getProposedSchema(), recordCount)
                .map(data -> {
                    session.setGeneratedData(data);
                    session.setGeneratedCount(data.size());
                    session.setStatus(ConversationalDataSession.SessionStatus.COMPLETED);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            String.format("Сгенерировано %d записей", data.size()),
                            Map.of(
                                    "data", data,
                                    "count", data.size(),
                                    "session", session
                            )
                    );
                });
    }

    /**
     * Привязывает тест-кейс к сессии.
     */
    public void linkTestCase(ConversationalDataSession session, UUID testCaseId) {
        if (session.getLinkedTestCaseIds() == null) {
            session.setLinkedTestCaseIds(new java.util.ArrayList<>());
        }
        if (!session.getLinkedTestCaseIds().contains(testCaseId)) {
            session.getLinkedTestCaseIds().add(testCaseId);
        }
    }
}
