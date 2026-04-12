package com.svedentsov.qa.tms.agent.skills;

import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.tms.application.service.RequirementPersistenceService;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для извлечения требований из текста документа.
 * <p>
 * Использует LLM для анализа документа и извлечения структурированных требований.
 * Поддерживает различные типы источников: файлы, Knowledge Base, ручной ввод.
 * <p>
 * Рефакторинг:
 * - Использует RequirementPersistenceService для сохранения
 * - Использует JsonExtractorUtil для стабильного парсинга JSON
 * - Сохраняет метрики токенов и времени генерации
 */
@Slf4j
@Component
public class RequirementExtractionSkill extends AbstractSkill<RequirementExtractionSkill.Context> {

    public static final String NAME = "requirement-extraction";
    private static final String TEMPLATE_NAME = "requirement-extraction-prompt";

    private final RequirementPersistenceService persistenceService;

    public RequirementExtractionSkill(
            UnifiedLlmClient llmClient,
            JsonExtractorUtil jsonExtractorUtil,
            RequirementPersistenceService persistenceService) {
        super(llmClient, null, jsonExtractorUtil);
        this.persistenceService = persistenceService;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Извлекает структурированные требования из текста документа";
    }

    @Override
    public Mono<AgentSkillResult> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        log.info("Начало извлечения требований");
        log.info("Документ: '{}', projectId: {}, sourceType: {}", context.documentTitle(), context.projectId(), context.sourceType());
        log.info("Размер содержимого: {} символов", context.documentContent() != null ? context.documentContent().length() : 0);

        // Подготавливаем параметры для шаблона
        Map<String, Object> templateParams = new HashMap<>();
        templateParams.put("documentTitle", context.documentTitle());
        templateParams.put("documentContent", context.documentContent());
        templateParams.put("extractionMode", context.extractionMode());
        templateParams.put("modeInstructions", buildModeInstructions(context.extractionMode()));
        templateParams.put("requestedTypes", context.types() == null ? List.of() : context.types());
        templateParams.put("requestedPriority", context.priority());
        templateParams.put("requestedMaxRequirements", context.maxRequirements());

        long startTime = System.currentTimeMillis();

        log.info("Вызов LLM для анализа документа...");

        return callLlmWithTemplateForJsonWithTokenUsageCircuitBreaker(TEMPLATE_NAME, templateParams)
                .flatMap(response -> {
                    long durationMs = System.currentTimeMillis() - startTime;
                    log.info("LLM ответ получен: inputTokens={}, outputTokens={}, durationMs={}ms", response.promptTokens(), response.completionTokens(), durationMs);
                    return parseAndSaveRequirements(response.text(), context, response.promptTokens(), response.completionTokens(), durationMs);
                })
                .onErrorResume(e -> {
                    log.error("Ошибка при извлечении требований: {}", e.getMessage(), e);
                    return Mono.just(AgentSkillResult.failure(NAME, "Ошибка извлечения: " + e.getMessage()));
                });
    }

    /**
     * Парсит ответ LLM и сохраняет требования.
     */
    private Mono<AgentSkillResult> parseAndSaveRequirements(
            String jsonResponse,
            Context context,
            long inputTokens,
            long outputTokens,
            long durationMs) {

        log.info("Парсинг ответа LLM...");
        log.debug("JSON ответ (первые 1000 символов): {}",
                jsonResponse != null && jsonResponse.length() > 1000
                        ? jsonResponse.substring(0, 1000) + "..."
                        : jsonResponse);

        try {
            // Используем JsonExtractorUtil для стабильного извлечения JSON
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM");
                return Mono.just(AgentSkillResult.failure(NAME, "Не удалось извлечь JSON из ответа"));
            }

            log.debug("Очищенный JSON (первые 1000 символов): {}",
                    cleanedJson.length() > 1000 ? cleanedJson.substring(0, 1000) + "..." : cleanedJson);

            // Парсим JSON через JsonExtractorUtil
            Map<String, Object> result = jsonExtractorUtil.parseToMap(cleanedJson);
            log.debug("Распарсенный результат: keys={}", result.keySet());

            // Проверяем, не вернул ли LLM ошибку вместо требований
            if (result.containsKey("error")) {
                String errorMessage = String.valueOf(result.get("error"));
                log.warn("LLM вернул ошибку вместо требований: {}", errorMessage);
                return Mono.just(AgentSkillResult.failure(NAME,
                        "LLM не смог извлечь требования: " + errorMessage));
            }

            // Извлекаем список требований (поддерживаем разные ключи)
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> requirementsData = extractRequirementsList(result);

            // Извлекаем summary
            String summary = extractSummary(result);

            log.info("Найдено {} потенциальных требований", requirementsData.size());

            if (requirementsData.isEmpty()) {
                log.info("Требования не найдены в документе");
                return Mono.just(AgentSkillResult.success(NAME, Map.of(
                        "extractedCount", 0,
                        "requirementIds", List.of(),
                        "summary", summary
                )));
            }

            Set<String> allowedTypes = normalizeTypes(context.types());
            String forcedPriority = normalizePriority(context.priority());
            int maxRequirements = context.maxRequirements() != null && context.maxRequirements() > 0
                    ? context.maxRequirements()
                    : Integer.MAX_VALUE;

            // Преобразуем в RequirementItem с валидацией и применяем пользовательские параметры
            List<RequirementPersistenceService.RequirementItem> items = requirementsData.stream()
                    .map(this::createRequirementItem)
                    .filter(Objects::nonNull)
                    .filter(item -> allowedTypes.isEmpty() || allowedTypes.contains(normalizeType(item.type())))
                    .map(item -> applyPriority(item, forcedPriority))
                    .limit(maxRequirements)
                    .toList();

            log.info("Создано {} валидных требований для сохранения", items.size());

            // Логируем каждое требование
            for (int i = 0; i < items.size(); i++) {
                RequirementPersistenceService.RequirementItem item = items.get(i);
                log.info("Требование #{}: '{}' (тип: {}, приоритет: {})",
                        i + 1, item.title(), item.type(), item.priority());
            }

            // Сохраняем через PersistenceService с дедупликацией
            log.info("Сохранение требований в базу данных...");
            return persistenceService.saveRequirementsWithDeduplication(
                    items,
                    context.projectId(),
                    context.sourceId(),
                    context.sourceType(),
                    context.sourceReference(),
                    "requirement-extraction-skill",
                    inputTokens,
                    outputTokens,
                    durationMs,
                    new HashSet<>()
            ).map(savedRequirements -> {
                List<String> savedIds = savedRequirements.stream()
                        .map(r -> r.getId().toString())
                        .toList();

                log.info("Извлечение завершено. Успешно сохранено {} требований", savedRequirements.size());

                return AgentSkillResult.success(NAME, Map.of(
                        "extractedCount", savedRequirements.size(),
                        "requirementIds", savedIds,
                        "summary", summary,
                        "inputTokens", inputTokens,
                        "outputTokens", outputTokens,
                        "durationMs", durationMs
                ));
            });

        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage(), e);
            return Mono.just(AgentSkillResult.failure(NAME, "Ошибка парсинга: " + e.getMessage()));
        }
    }

    /**
     * Извлекает список требований из результата, поддерживая разные ключи.
     */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractRequirementsList(Map<String, Object> result) {
        Object requirements = result.get("requirements");
        if (requirements instanceof List<?> list) {
            return (List<Map<String, Object>>) list;
        }

        // Fallback на ключ "data"
        Object data = result.get("data");
        if (data instanceof List<?> list) {
            return (List<Map<String, Object>>) list;
        }

        return List.of();
    }

    /**
     * Извлекает summary из результата.
     */
    private String extractSummary(Map<String, Object> result) {
        Object summaryObj = result.get("summary");
        if (summaryObj instanceof String str) {
            return str;
        }
        if (summaryObj instanceof Map) {
            return "Извлечение завершено";
        }
        if (summaryObj == null) {
            return "Извлечение завершено";
        }
        return String.valueOf(summaryObj);
    }

    /**
     * Создаёт RequirementItem из данных LLM.
     */
    private RequirementPersistenceService.RequirementItem createRequirementItem(Map<String, Object> data) {
        try {
            // Поддерживаем разные форматы ключей для title
            // Приоритет: title > name > key > id > requirement > requirementText
            // name добавлен как fallback, т.к. некоторые LLM возвращают его вместо title
            String title = extractField(data, "title", "name", "key", "id", "requirement", "requirementText");
            if (title == null || title.isBlank()) {
                log.warn("Требование без title пропущено: {}", data);
                return null;
            }

            // Description: если нет, используем title
            String description = extractField(data, "description");
            if (description == null || description.isBlank()) {
                description = title;
            }

            String type = extractField(data, "type", "category");
            String priority = extractField(data, "priority");
            Object confidence = data.get("confidence");
            String sourceSnippet = extractField(data, "sourceSnippet");

            log.debug("Создание требования: title='{}', type={}, priority={}",
                    title, type, priority);

            return RequirementPersistenceService.RequirementItem.full(
                    title, description, type, priority,
                    parseConfidence(confidence),
                    sourceSnippet
            );

        } catch (Exception e) {
            log.warn("Ошибка создания требования из данных {}: {}", data, e.getMessage());
            return null;
        }
    }

    /**
     * Извлекает поле из Map с поддержкой нескольких ключей.
     */
    private String extractField(Map<String, Object> data, String... keys) {
        for (String key : keys) {
            Object value = data.get(key);
            if (value instanceof String str && !str.isBlank()) {
                return str.trim();
            }
        }
        return null;
    }

    /**
     * Преобразует confidence в числовое значение.
     * Поддерживает:
     * - Number (Float, Double, Integer и т.д.)
     * - String с числом ("0.85", "85")
     * - String с уровнем ("High", "Medium", "Low")
     */
    private float parseConfidence(Object confidence) {
        if (confidence == null) {
            return 0.7f;
        }

        // Если это число
        if (confidence instanceof Number num) {
            return num.floatValue();
        }

        // Если это строка
        if (confidence instanceof String str) {
            String normalized = str.trim().toLowerCase();

            // Проверяем текстовые уровни
            return switch (normalized) {
                case "high", "высокий", "высокая" -> 0.9f;
                case "medium", "средний", "средняя" -> 0.7f;
                case "low", "низкий", "низкая" -> 0.5f;
                default -> {
                    // Пробуем распарсить как число
                    try {
                        float value = Float.parseFloat(normalized);
                        // Если значение > 1, считаем что это проценты (85 -> 0.85)
                        if (value > 1.0f) {
                            yield value / 100.0f;
                        }
                        yield value;
                    } catch (NumberFormatException e) {
                        log.debug("Не удалось распарсить confidence '{}', используем значение по умолчанию", str);
                        yield 0.7f;
                    }
                }
            };
        }

        return 0.7f;
    }

    private String buildModeInstructions(String extractionMode) {
        String mode = extractionMode != null ? extractionMode.toUpperCase(Locale.ROOT) : "BALANCED";
        return switch (mode) {
            case "STRICT" ->
                    "РЕЖИМ STRICT: извлекай только явно сформулированные требования. " +
                    "Не выводи подразумеваемые требования. " +
                    "Объединяй похожие формулировки в одно атомарное требование. " +
                    "Используй confidence преимущественно 0.85-1.0.";
            case "MAX_COVERAGE" ->
                    "РЕЖИМ MAX_COVERAGE: извлекай как явные, так и обоснованно подразумеваемые требования. " +
                    "Сохраняй полноту покрытия, но не создавай явные дубликаты. " +
                    "Для менее явных требований используй confidence 0.55-0.8 и отмечай sourceSnippet.";
            default ->
                    "РЕЖИМ BALANCED: соблюдай баланс полноты и точности. " +
                    "Извлекай явные требования и только ключевые подразумеваемые, если они хорошо обоснованы. " +
                    "Избегай шумовых и дублирующих формулировок.";
        };
    }

    private Set<String> normalizeTypes(List<String> types) {
        if (types == null || types.isEmpty()) {
            return Set.of();
        }
        return types.stream()
                .filter(Objects::nonNull)
                .map(this::normalizeType)
                .filter(s -> !s.isBlank())
                .collect(java.util.stream.Collectors.toSet());
    }

    private String normalizeType(String type) {
        return type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizePriority(String priority) {
        if (priority == null || priority.isBlank()) {
            return null;
        }
        String value = priority.trim().toUpperCase(Locale.ROOT);
        return "AUTO".equals(value) ? null : value;
    }

    private RequirementPersistenceService.RequirementItem applyPriority(
            RequirementPersistenceService.RequirementItem item,
            String forcedPriority) {
        if (forcedPriority == null) {
            return item;
        }
        return RequirementPersistenceService.RequirementItem.full(
                item.title(),
                item.description(),
                item.type(),
                forcedPriority,
                parseConfidence(item.confidence()),
                item.sourceSnippet()
        );
    }

    // ==================== Context ====================

    public record Context(
            UUID projectId,
            String documentTitle,
            String documentContent,
            Requirement.SourceType sourceType,
            UUID sourceId,
            String sourceReference,
            String extractionMode,
            List<String> types,
            String priority,
            Integer maxRequirements
    ) {
        @SuppressWarnings("unchecked")
        public static Context fromMap(Map<String, Object> map) {
            UUID projectId = map.containsKey("projectId")
                    ? UUID.fromString((String) map.get("projectId"))
                    : null;
            String documentTitle = (String) map.getOrDefault("documentTitle", "Untitled Document");
            String documentContent = (String) map.getOrDefault("documentContent", "");
            String sourceTypeStr = (String) map.getOrDefault("sourceType", "MANUAL");
            Requirement.SourceType sourceType = Requirement.SourceType.valueOf(sourceTypeStr.toUpperCase());
            UUID sourceId = map.containsKey("sourceId")
                    ? UUID.fromString((String) map.get("sourceId"))
                    : null;
            String sourceReference = (String) map.get("sourceReference");
            String extractionMode = (String) map.getOrDefault("extractionMode", "BALANCED");

            List<String> types = List.of();
            Object typesRaw = map.get("types");
            if (typesRaw instanceof List<?> list) {
                types = list.stream()
                        .filter(Objects::nonNull)
                        .map(Object::toString)
                        .toList();
            }

            String priority = (String) map.get("priority");

            Integer maxRequirements = null;
            Object maxRaw = map.get("maxRequirements");
            if (maxRaw instanceof Number number) {
                maxRequirements = number.intValue();
            } else if (maxRaw instanceof String str && !str.isBlank()) {
                try {
                    maxRequirements = Integer.parseInt(str.trim());
                } catch (NumberFormatException ignored) {
                    maxRequirements = null;
                }
            }

            return new Context(
                    projectId,
                    documentTitle,
                    documentContent,
                    sourceType,
                    sourceId,
                    sourceReference,
                    extractionMode,
                    types,
                    priority,
                    maxRequirements
            );
        }
    }
}
