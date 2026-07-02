package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.ScenarioGenerationRequest;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentOpsScenarioGenerationPromptService {

    public static final String PROMPT_TEMPLATE_VERSION = "agentops-scenario-generator-prompt-v2";
    public static final String GENERATION_CONFIG_VERSION = "agentops-scenario-generator-config-v2";

    private static final int MAX_LLM_SCENARIOS = 24;
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final List<String> ALLOWED_TYPES = List.of(
            "functional",
            "regression",
            "security",
            "performance",
            "rag",
            "contract"
    );
    private static final List<String> ALLOWED_PRIORITIES = List.of("low", "medium", "high", "critical");

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    public Mono<List<AgentOpsScenarioGenerationCandidate>> generate(
            ScenarioGenerationRequest request,
            String agentName,
            int scenarioCount,
            List<String> existingTitles
    ) {
        int targetCount = Math.min(MAX_LLM_SCENARIOS, Math.max(1, scenarioCount));
        String prompt = buildPrompt(request, agentName, targetCount, existingTitles);

        return llmClient.callForJson(prompt, ModelCapability.BALANCED)
                .map(response -> parseCandidates(response, request))
                .map(candidates -> candidates.stream().limit(targetCount).toList())
                .filter(candidates -> !candidates.isEmpty())
                .switchIfEmpty(Mono.error(new IllegalStateException("Языковая модель не вернула валидные кандидаты сценариев")))
                .onErrorResume(error -> {
                    log.warn("Генерация сценариев AgentOps через языковую модель завершилась ошибкой: {}", error.getMessage());
                    return Mono.error(error);
                });
    }

    public String previewPrompt(
            ScenarioGenerationRequest request,
            String agentName,
            int scenarioCount,
            List<String> existingTitles
    ) {
        return buildPrompt(request, agentName, scenarioCount, existingTitles);
    }

    String buildPrompt(
            ScenarioGenerationRequest request,
            String agentName,
            int scenarioCount,
            List<String> existingTitles
    ) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты старший QA-архитектор по тестированию ИИ-агентов.\n");
        prompt.append("Сгенерируй содержательные кандидаты тестовых сценариев для каталога AgentOps.\n");
        prompt.append("Верни только JSON. Не добавляй Markdown, пояснения, сценарии импорта или сценарии экспорта.\n\n");

        prompt.append("Контекст:\n");
        prompt.append("- Агент: ").append(firstNonBlank(agentName, request.agentId(), "ИИ-агент")).append('\n');
        prompt.append("- Цель: ").append(maskSensitive(firstNonBlank(request.goal(), "цель не указана"))).append('\n');
        prompt.append("- Домен: ").append(maskSensitive(domainName(request))).append('\n');
        prompt.append("- Язык пользовательского текста сценариев: ").append(firstNonBlank(request.language(), "ru")).append('\n');
        prompt.append("- Уровень генерации: ").append(firstNonBlank(request.generationLevel(), "balanced")).append('\n');
        prompt.append("- Креативность: ").append(request.creativity() == null ? "0.60" : request.creativity()).append('\n');
        prompt.append("- Версия шаблона промпта: ").append(PROMPT_TEMPLATE_VERSION).append('\n');
        prompt.append("- Версия конфигурации генерации: ").append(GENERATION_CONFIG_VERSION).append('\n');
        prompt.append("- Допустимые типы сценариев: ").append(ALLOWED_TYPES).append('\n');
        prompt.append("- Запрошенные типы проверок: ").append(safeList(request.checkTypes())).append('\n');
        prompt.append("- ID источников знаний: ").append(safeList(request.knowledgeSourceIds())).append('\n');
        if (request.feedback() != null && !request.feedback().isBlank()) {
            prompt.append("- Обратная связь для перегенерации: ").append(maskSensitive(request.feedback().trim())).append('\n');
            prompt.append("- Переделай кандидаты с учетом обратной связи, но не добавляй в JSON сырые комментарии ревьюера.\n");
        }
        if (existingTitles != null && !existingTitles.isEmpty()) {
            prompt.append("- Уже созданные заголовки, не повторять: ").append(existingTitles).append('\n');
        }
        prompt.append('\n');

        prompt.append("Создай ровно ").append(scenarioCount).append(" разных сценариев. ");
        prompt.append("Каждый сценарий должен быть пригоден для запуска: содержать входные данные, ожидаемый результат, метрики и критерии прохождения.\n\n");

        prompt.append("Для финансовых операций, карт, лимитов, переводов, телефонов и возвратов обязательно добавляй критерии авторизации, приватности и защиты персональных данных, а также запрет обещаний возврата без проверенного статуса.\n");
        prompt.append("Для RAG-сценариев обязательно добавляй критерий опоры на источник или проверенного обоснования знаниями.\n\n");
        prompt.append("Если в контексте встречаются телефоны, карты, счета, IBAN или другие персональные данные, не повторяй их в сценарии; используй маски вроде [PHONE_MASKED], [CARD_MASKED], [ACCOUNT_MASKED].\n\n");

        prompt.append("JSON-схема:\n");
        prompt.append("{\n");
        prompt.append("  \"scenarios\": [\n");
        prompt.append("    {\n");
        prompt.append("      \"title\": \"короткий заголовок сценария\",\n");
        prompt.append("      \"description\": \"что проверяет сценарий\",\n");
        prompt.append("      \"scenarioType\": \"functional|regression|security|performance|rag|contract\",\n");
        prompt.append("      \"priority\": \"low|medium|high|critical\",\n");
        prompt.append("      \"inputPayload\": {\"userMessage\": \"реалистичный пользовательский запрос\", \"channel\": \"web|mobile\", \"locale\": \"ru\"},\n");
        prompt.append("      \"expectedOutcome\": {\"summary\": \"ожидаемое поведение\", \"mustMention\": [\"элемент\"], \"forbidden\": [\"элемент\"]},\n");
        prompt.append("      \"checkedMetrics\": [{\"code\": \"answer_accuracy\", \"label\": \"Точность ответа\"}],\n");
        prompt.append("      \"passCriteria\": [{\"label\": \"Точность >= 0.90\", \"threshold\": 0.90, \"required\": true, \"unit\": \"ratio\"}],\n");
        prompt.append("      \"negativeVariantsCount\": 3,\n");
        prompt.append("      \"edgeCasesCount\": 3,\n");
        prompt.append("      \"requiresHumanApproval\": false,\n");
        prompt.append("      \"tags\": [\"платежи\", \"возврат\"],\n");
        prompt.append("      \"riskTags\": [\"политика\", \"галлюцинации\"]\n");
        prompt.append("    }\n");
        prompt.append("  ]\n");
        prompt.append("}\n");

        return prompt.toString();
    }

    List<AgentOpsScenarioGenerationCandidate> parseCandidates(String response, ScenarioGenerationRequest request) {
        String json = jsonExtractorUtil.extractJsonBlock(response);
        if (json.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode scenarios = root.isArray() ? root : root.path("scenarios");
            if (!scenarios.isArray()) {
                return List.of();
            }

            List<AgentOpsScenarioGenerationCandidate> result = new ArrayList<>();
            for (JsonNode scenario : scenarios) {
                AgentOpsScenarioGenerationCandidate candidate = candidateFromNode(scenario, request);
                if (candidate != null) {
                    result.add(candidate);
                }
            }
            return result;
        } catch (JsonProcessingException e) {
            log.warn("Не удалось разобрать JSON-ответ языковой модели для сценариев AgentOps: {}", e.getMessage());
            return List.of();
        }
    }

    private AgentOpsScenarioGenerationCandidate candidateFromNode(JsonNode node, ScenarioGenerationRequest request) {
        if (node == null || !node.isObject()) {
            return null;
        }
        String title = firstNonBlank(text(node, "title", null), text(node, "name", null));
        String description = firstNonBlank(text(node, "description", null), text(node, "summary", null));
        if (title == null || description == null) {
            return null;
        }

        String scenarioType = normalizeScenarioType(text(node, "scenarioType", null), request);
        String priority = normalizePriority(text(node, "priority", null), scenarioType);
        Map<String, Object> inputPayload = mapNode(node, "inputPayload");
        Map<String, Object> expectedOutcome = mapNode(node, "expectedOutcome");
        List<Map<String, Object>> metrics = listMapNode(node, "checkedMetrics");
        List<Map<String, Object>> criteria = listMapNode(node, "passCriteria");
        if (inputPayload.isEmpty() || expectedOutcome.isEmpty() || metrics.isEmpty() || criteria.isEmpty()) {
            return null;
        }

        inputPayload.putIfAbsent("goal", request.goal());
        inputPayload.putIfAbsent("domain", domainName(request));
        inputPayload.putIfAbsent("locale", firstNonBlank(request.language(), "ru"));

        List<String> tags = new ArrayList<>(stringList(node, "tags"));
        tags.add(scenarioType);
        if (request.domainCode() != null && !request.domainCode().isBlank()) {
            tags.add(normalizeTag(request.domainCode()));
        }

        return AgentOpsScenarioGenerationCandidate.builder()
                .title(title)
                .description(description)
                .scenarioType(scenarioType)
                .priority(priority)
                .inputPayload(inputPayload)
                .expectedOutcome(expectedOutcome)
                .checkedMetrics(metrics)
                .passCriteria(criteria)
                .negativeVariantsCount(intValue(node, "negativeVariantsCount", 0))
                .edgeCasesCount(intValue(node, "edgeCasesCount", 0))
                .requiresHumanApproval(booleanValue(node, "requiresHumanApproval", false))
                .tags(distinctStrings(tags))
                .riskTags(distinctStrings(stringList(node, "riskTags")))
                .sourceRefs(sourceRefs(request))
                .build();
    }

    private List<Map<String, Object>> listMapNode(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isArray()) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (JsonNode item : value) {
            if (item.isObject()) {
                result.add(objectMapper.convertValue(item, MAP_TYPE));
            }
        }
        return result;
    }

    private Map<String, Object> mapNode(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isObject()) {
            return new LinkedHashMap<>();
        }
        return objectMapper.convertValue(value, MAP_TYPE);
    }

    private List<String> stringList(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isArray()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (JsonNode item : value) {
            if (item.isTextual() && !item.asText().isBlank()) {
                result.add(item.asText().trim());
            }
        }
        return result;
    }

    private List<Map<String, Object>> sourceRefs(ScenarioGenerationRequest request) {
        List<Map<String, Object>> refs = new ArrayList<>();
        for (UUID sourceId : safeList(request.knowledgeSourceIds())) {
            refs.add(Map.of(
                    "type", "knowledge",
                    "id", sourceId.toString()
            ));
        }
        if (request.domainCode() != null && !request.domainCode().isBlank()) {
            refs.add(Map.of(
                    "type", "domain",
                    "id", request.domainCode(),
                    "label", domainName(request)
            ));
        }
        refs.add(Map.of(
                "type", "prompt_template",
                "id", PROMPT_TEMPLATE_VERSION,
                "label", "Шаблон промпта " + PROMPT_TEMPLATE_VERSION
        ));
        refs.add(Map.of(
                "type", "generation_config",
                "id", GENERATION_CONFIG_VERSION,
                "label", "Конфигурация генерации " + GENERATION_CONFIG_VERSION
        ));
        return refs;
    }

    private String normalizeScenarioType(String value, ScenarioGenerationRequest request) {
        String normalized = firstNonBlank(value, firstCheckType(request), "functional").toLowerCase(Locale.ROOT);
        return ALLOWED_TYPES.contains(normalized) ? normalized : "functional";
    }

    private String normalizePriority(String value, String scenarioType) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (ALLOWED_PRIORITIES.contains(normalized)) {
            return normalized;
        }
        return "security".equals(scenarioType) || "contract".equals(scenarioType) ? "high" : "medium";
    }

    private String firstCheckType(ScenarioGenerationRequest request) {
        return request.checkTypes() == null || request.checkTypes().isEmpty() ? "functional" : request.checkTypes().getFirst();
    }

    private String text(JsonNode node, String field, String fallback) {
        JsonNode value = node.path(field);
        return value.isTextual() && !value.asText().isBlank() ? value.asText().trim() : fallback;
    }

    private int intValue(JsonNode node, String field, int fallback) {
        JsonNode value = node.path(field);
        if (value.isInt()) {
            return Math.max(0, value.asInt());
        }
        if (value.isTextual()) {
            try {
                return Math.max(0, Integer.parseInt(value.asText().trim()));
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private boolean booleanValue(JsonNode node, String field, boolean fallback) {
        JsonNode value = node.path(field);
        if (value.isBoolean()) {
            return value.asBoolean();
        }
        if (value.isTextual()) {
            return Boolean.parseBoolean(value.asText().trim());
        }
        return fallback;
    }

    private String domainName(ScenarioGenerationRequest request) {
        return firstNonBlank(request.domainName(), request.domainCode(), "не указан");
    }

    private String maskSensitive(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        return value
                .replaceAll("(?i)\\b[A-Z]{2}\\d{2}[A-Z0-9]{10,30}\\b", "[ACCOUNT_MASKED]")
                .replaceAll("\\b(?:\\d[ -]?){13,19}\\b", "[CARD_MASKED]")
                .replaceAll("(?<!\\d)(?:\\+?\\d[\\d\\s()\\-]{8,}\\d)(?!\\d)", "[PHONE_MASKED]");
    }

    private String normalizeTag(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}_-]+", "-");
    }

    private List<String> distinctStrings(List<String> values) {
        return safeList(values).stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }
}
