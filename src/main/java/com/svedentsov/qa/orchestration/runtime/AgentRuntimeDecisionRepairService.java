package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolCallAdapter;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;

import java.util.Locale;
import java.util.Map;

/**
 * Разбирает ответ нативного для модели планировщика и превращает некорректные решения
 * в контролируемый сигнал исправления агентской среды.
 *
 * <p>Сервис держит в одном месте извлечение JSON, адаптацию нативных структур вызова инструментов провайдера
 * и диагностику исправления. Это оставляет основной планировщик
 * ответственным только за порядок детерминированных правил, вызов модели и резервный сценарий.</p>
 */
final class AgentRuntimeDecisionRepairService {

    private static final int RAW_RESPONSE_PREVIEW_LIMIT = 500;

    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final AgentRuntimePlannerDecisionMapper decisionMapper;
    private final AgentRuntimeProviderToolCallAdapter providerToolCallAdapter;

    AgentRuntimeDecisionRepairService(
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentRuntimePlannerDecisionMapper decisionMapper
    ) {
        this.objectMapper = objectMapper == null ? new ObjectMapper() : objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil == null
                ? new JsonExtractorUtil(this.objectMapper)
                : jsonExtractorUtil;
        this.decisionMapper = decisionMapper == null
                ? new AgentRuntimePlannerDecisionMapper(new AgentRuntimePlannerCapabilityLookup())
                : decisionMapper;
        this.providerToolCallAdapter = new AgentRuntimeProviderToolCallAdapter(this.objectMapper);
    }

    AgentRuntimeDecision parseDecision(String response, AgentRuntimeState state) {
        try {
            if (looksLikeContentPolicyBlock(response)) {
                throw repair(
                        "Планировщик вернул детерминированный отказ по политике контента.",
                        AgentRuntimeDecisionRepairDetails.contentPolicyBlock(abbreviate(response)).toMap()
                );
            }
            String json = jsonExtractorUtil.extractJsonBlock(response);
            JsonNode root = objectMapper.readTree(json);
            if (root == null || !root.isObject()) {
                throw repair(
                        "Планировщик вернул некорректное JSON-решение.",
                        AgentRuntimeDecisionRepairDetails.invalidDecisionObject(
                                "Ожидался JSON-объект решения, получено "
                                        + (root == null ? "null" : root.getNodeType().name()),
                                abbreviate(response)
                        ).toMap()
                );
            }
            AgentRuntimePlannerDecisionDto dto = providerToolCallAdapter.providerNativeDecision(root);
            if (dto == null) {
                dto = objectMapper.treeToValue(root, AgentRuntimePlannerDecisionDto.class);
            }
            return decisionMapper.toDecision(dto, state.catalog());
        } catch (AgentRuntimePlannerRepairException error) {
            throw error;
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw repair(
                    "Планировщик вернул некорректное JSON-решение.",
                    AgentRuntimeDecisionRepairDetails.invalidJson(error, abbreviate(response)).toMap()
            );
        }
    }

    private boolean looksLikeContentPolicyBlock(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        return normalized.contains("content policy")
                || normalized.contains("safety policy")
                || normalized.contains("policy violation")
                || normalized.contains("blocked by policy");
    }

    private AgentRuntimePlannerRepairException repair(String summary, Map<String, Object> details) {
        return new AgentRuntimePlannerRepairException(summary, details);
    }

    private String abbreviate(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.length() <= RAW_RESPONSE_PREVIEW_LIMIT) {
            return trimmed;
        }
        return trimmed.substring(0, RAW_RESPONSE_PREVIEW_LIMIT) + "...";
    }
}
