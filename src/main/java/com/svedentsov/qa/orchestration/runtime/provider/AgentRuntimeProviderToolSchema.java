package com.svedentsov.qa.orchestration.runtime.provider;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON-схема нативных для провайдера описаний инструментов для нативного для модели планировщика.
 *
 * <p>Это внешняя граница провайдера языковой модели: на выходе остаются map-структуры,
 * ожидаемые {@link com.svedentsov.qa.shared.llm.LlmRequestOptions}, но правила
 * построения target enum, required-полей и русских описаний больше не живут в
 * request factory.</p>
 */
public final class AgentRuntimeProviderToolSchema {

    private static final int MAX_VISIBLE_CAPABILITIES = 60;

    private AgentRuntimeProviderToolSchema() {
    }

    public static List<Map<String, Object>> definitions(AgentCapabilityCatalog catalog) {
        return Arrays.stream(AgentRuntimeDecisionType.values())
                .map(type -> definition(type, catalog))
                .map(AgentRuntimeImmutableMaps::copyNestedNullableValues)
                .toList();
    }

    private static Map<String, Object> definition(AgentRuntimeDecisionType type, AgentCapabilityCatalog catalog) {
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("name", type.name());
        tool.put("description", toolDescription(type, catalog));
        tool.put("parameters", parameters(type, catalog));
        tool.put("strict", false);
        return tool;
    }

    private static Map<String, Object> parameters(AgentRuntimeDecisionType type, AgentCapabilityCatalog catalog) {
        Map<String, Object> properties = new LinkedHashMap<>();
        Map<String, Object> targetSchema = targetSchema(type, catalog);
        if (!targetSchema.isEmpty()) {
            properties.put("target", targetSchema);
        }
        properties.put("query", stringProperty("Короткий запрос или инструкция для выбранной возможности."));
        properties.put("answer", stringProperty("Финальный пользовательский ответ для решения финального ответа."));
        properties.put("rationale", stringProperty("Короткая причина выбранного следующего действия среды выполнения."));
        properties.put("summary", stringProperty());
        properties.put("content", stringProperty());
        properties.put("limit", integerProperty(1));
        properties.put("approvalTtlSeconds", integerProperty(1));
        properties.put("approver", stringProperty());

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        parameters.put("properties", properties);
        if (type == AgentRuntimeDecisionType.FINAL_ANSWER) {
            parameters.put("required", List.of("answer"));
        } else if (requiresTarget(type) && properties.containsKey("target")) {
            parameters.put("required", List.of("target"));
        }
        parameters.put("additionalProperties", true);
        return parameters;
    }

    private static Map<String, Object> targetSchema(AgentRuntimeDecisionType type, AgentCapabilityCatalog catalog) {
        List<String> targets = targetEnum(type, catalog);
        if (!requiresTarget(type) && targets.isEmpty()) {
            return stringProperty("Необязательная цель возможности, навыка, агента или конвейера, когда это полезно.");
        }
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "string");
        schema.put("description", targetDescription(type, catalog));
        if (!targets.isEmpty()) {
            schema.put("enum", targets);
        }
        return schema;
    }

    private static Map<String, Object> stringProperty() {
        return stringProperty(null);
    }

    private static Map<String, Object> stringProperty(String description) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "string");
        if (description != null && !description.isBlank()) {
            schema.put("description", description);
        }
        return schema;
    }

    private static Map<String, Object> integerProperty(int minimum) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "integer");
        schema.put("minimum", minimum);
        return schema;
    }

    private static List<String> targetEnum(AgentRuntimeDecisionType type, AgentCapabilityCatalog catalog) {
        if (catalog == null) {
            return List.of();
        }
        return switch (type) {
            case CALL_AGENT, DELEGATE_TASK -> catalog.allCapabilities().stream()
                    .filter(capability -> capability.availability().isAvailable())
                    .filter(capability -> capability.type() == AgentCapabilityType.SYSTEM_AGENT
                            || capability.type() == AgentCapabilityType.TOOL_AGENT
                            || capability.type() == AgentCapabilityType.CUSTOM_AGENT)
                    .map(AgentCapability::name)
                    .sorted()
                    .limit(MAX_VISIBLE_CAPABILITIES)
                    .toList();
            case CALL_PIPELINE -> catalog.allCapabilities().stream()
                    .filter(capability -> capability.availability().isAvailable())
                    .filter(capability -> capability.type() == AgentCapabilityType.PIPELINE)
                    .map(AgentCapability::name)
                    .sorted()
                    .limit(MAX_VISIBLE_CAPABILITIES)
                    .toList();
            case SKILL_VIEW, SKILL_UPDATE_PROPOSE -> catalog.allCapabilities().stream()
                    .filter(capability -> capability.availability().isAvailable())
                    .filter(capability -> capability.type() == AgentCapabilityType.SKILL)
                    .map(AgentCapability::name)
                    .sorted()
                    .limit(MAX_VISIBLE_CAPABILITIES)
                    .toList();
            case CAPABILITY_DESCRIBE -> catalog.allCapabilities().stream()
                    .map(AgentCapability::name)
                    .sorted()
                    .limit(MAX_VISIBLE_CAPABILITIES)
                    .toList();
            default -> List.of();
        };
    }

    private static boolean requiresTarget(AgentRuntimeDecisionType type) {
        return type == AgentRuntimeDecisionType.CALL_AGENT
                || type == AgentRuntimeDecisionType.DELEGATE_TASK
                || type == AgentRuntimeDecisionType.CALL_PIPELINE
                || type == AgentRuntimeDecisionType.SKILL_VIEW
                || type == AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE
                || type == AgentRuntimeDecisionType.CAPABILITY_DESCRIBE;
    }

    private static String targetDescription(AgentRuntimeDecisionType type, AgentCapabilityCatalog catalog) {
        String base = switch (type) {
            case CALL_AGENT, DELEGATE_TASK -> "Один доступный исполняемый системный, инструментальный или пользовательский агент из замороженного каталога этого хода.";
            case CALL_PIPELINE -> "Один доступный конвейер из замороженного каталога этого хода.";
            case SKILL_VIEW, SKILL_UPDATE_PROPOSE -> "Один выбранный id навыка из замороженного каталога этого хода.";
            case CAPABILITY_DESCRIBE -> "Одно имя возможности из замороженного каталога этого хода.";
            default -> "Цель возможности, навыка, агента или конвейера, когда она нужна типу решения.";
        };
        if (catalog == null) {
            return base;
        }
        return base + " Профиль каталога=" + catalog.profile().name()
                + ", поколение=" + catalog.generation()
                + ", отпечатокНабораИнструментов=" + catalog.toolsetFingerprint()
                + ", toolsetFingerprint=" + catalog.toolsetFingerprint() + ".";
    }

    private static String toolDescription(AgentRuntimeDecisionType type, AgentCapabilityCatalog catalog) {
        String description = switch (type) {
            case FINAL_ANSWER -> "Вернуть финальный пользовательский ответ, когда больше не нужны вызовы возможностей среды выполнения.";
            case CAPABILITY_SEARCH -> "Искать в каталоге возможностей среды выполнения перед выбором конкретной возможности.";
            case CAPABILITY_DESCRIBE -> "Проверить одну известную возможность перед решением о ее выполнении.";
            case SESSION_SEARCH -> "Искать предыдущий контекст сессии, когда компактной памяти недостаточно.";
            case SKILL_VIEW -> "Загрузить полное содержимое выбранного навыка среды выполнения.";
            case MEMORY_PROPOSE -> "Предложить запись в долговременную память для ревью вместо прямой записи.";
            case SKILL_UPDATE_PROPOSE -> "Предложить переиспользуемое обновление навыка для ревью.";
            case CALL_AGENT -> "Вызвать перечисленного исполняемого системного, инструментального или пользовательского агента.";
            case DELEGATE_TASK -> "Делегировать одну изолированную специализированную подзадачу только для чтения.";
            case CALL_PIPELINE -> "Вызвать перечисленный исполняемый конвейер.";
            case CALL_RAG -> "Запросить дополнительные проектные, файловые или знаниевые доказательства.";
            case FALLBACK_TO_WORKFLOW -> "Вернуться к прежнему рабочему процессу, когда цикл агентского режима не может безопасно продолжаться.";
        };
        if (catalog == null) {
            return description;
        }
        return description + " Используй только замороженный набор инструментов хода: профиль=" + catalog.profile().name()
                + ", поколение=" + catalog.generation()
                + ", отпечаток=" + catalog.toolsetFingerprint()
                + ", toolsetFingerprint=" + catalog.toolsetFingerprint() + ".";
    }
}
