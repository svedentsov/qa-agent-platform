package com.svedentsov.rag.tms.agent.skills;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.shared.llm.UnifiedLlmClient;
import com.svedentsov.rag.shared.util.JsonExtractorUtil;
import com.svedentsov.rag.tms.agent.tools.AgentTool;
import com.svedentsov.rag.tms.domain.requirement.entity.Requirement;
import com.svedentsov.rag.tms.domain.requirement.repository.RequirementRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для извлечения требований из текста документа.
 * <p>
 * Использует LLM для анализа документа и извлечения структурированных требований.
 * Поддерживает различные типы источников: файлы, Knowledge Base, ручной ввод.
 */
@Slf4j
@Component
public class RequirementExtractionSkill extends AbstractSkill<RequirementExtractionSkill.Context> {

    public static final String NAME = "requirement-extraction";
    private static final String TEMPLATE_NAME = "requirement-extraction-prompt";

    private final RequirementRepository requirementRepository;

    public RequirementExtractionSkill(
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            RequirementRepository requirementRepository) {
        super(llmClient, objectMapper, jsonExtractorUtil);
        this.requirementRepository = requirementRepository;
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

        long startTime = System.currentTimeMillis();

        log.info("Вызов LLM для анализа документа...");

        return callLlmWithTemplateForJsonWithTokenUsageCircuitBreaker(TEMPLATE_NAME, templateParams)
                .flatMap(response -> {
                    long durationMs = System.currentTimeMillis() - startTime;
                    log.info("LLM ответ получен: inputTokens={}, outputTokens={}, durationMs={}ms",
                            response.promptTokens(), response.completionTokens(), durationMs);

                    return parseAndSaveRequirements(response.text(), context);
                })
                .onErrorResume(e -> {
                    log.error("Ошибка при извлечении требований: {}", e.getMessage(), e);
                    return Mono.just(AgentSkillResult.failure(NAME, "Ошибка извлечения: " + e.getMessage()));
                });
    }

    private Mono<AgentSkillResult> parseAndSaveRequirements(String jsonResponse, Context context) {
        log.info("Парсинг ответа LLM...");
        log.debug("JSON ответ (первые 1000 символов): {}", 
                jsonResponse != null && jsonResponse.length() > 1000 
                        ? jsonResponse.substring(0, 1000) + "..." 
                        : jsonResponse);

        try {
            String cleanedJson = extractJson(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM");
                return Mono.just(AgentSkillResult.failure(NAME, "Не удалось извлечь JSON из ответа"));
            }

            log.debug("Очищенный JSON (первые 1000 символов): {}", 
                    cleanedJson.length() > 1000 ? cleanedJson.substring(0, 1000) + "..." : cleanedJson);

            Map<String, Object> result = objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
            
            log.debug("Распарсенный результат: keys={}", result.keySet());

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> requirementsData = (List<Map<String, Object>>) result.getOrDefault("requirements", List.of());

            // Безопасное извлечение summary - LLM может вернуть как строку, так и объект
            Object summaryObj = result.get("summary");
            String summary;
            if (summaryObj instanceof String) {
                summary = (String) summaryObj;
            } else if (summaryObj instanceof Map) {
                // Если LLM вернул summary как объект, конвертируем в JSON-строку
                summary = objectMapper.writeValueAsString(summaryObj);
            } else if (summaryObj == null) {
                summary = "Извлечение завершено";
            } else {
                summary = String.valueOf(summaryObj);
            }

            log.info("Найдено {} потенциальных требований", requirementsData.size());

            if (requirementsData.isEmpty()) {
                log.info("Требования не найдены в документе");
                return Mono.just(AgentSkillResult.success(NAME, Map.of(
                        "extractedCount", 0,
                        "requirementIds", List.of(),
                        "summary", "Требования не найдены в документе"
                )));
            }

            // Создаём сущности требований с дедупликацией по title
            Set<String> seenTitles = new HashSet<>();
            List<Requirement> requirements = requirementsData.stream()
                    .map(data -> createRequirement(data, context))
                    .filter(Objects::nonNull)
                    .filter(req -> {
                        String titleLower = req.getTitle().toLowerCase().trim();
                        if (seenTitles.contains(titleLower)) {
                            log.debug("Дубликат требования пропущен: '{}'", req.getTitle());
                            return false;
                        }
                        seenTitles.add(titleLower);
                        return true;
                    })
                    .toList();

            log.info("Создано {} сущностей требований для сохранения", requirements.size());

            // Логируем каждое требование
            for (int i = 0; i < requirements.size(); i++) {
                Requirement req = requirements.get(i);
                log.info("Требование #{}: '{}' (тип: {}, приоритет: {}, уверенность: {})",
                        i + 1, req.getTitle(), req.getType(), req.getPriority(), req.getConfidence());
            }

            // Сохраняем в БД
            log.info("Сохранение требований в базу данных...");
            return requirementRepository.saveAll(requirements)
                    .collectList()
                    .map(savedRequirements -> {
                        List<String> savedIds = savedRequirements.stream()
                                .map(r -> r.getId().toString())
                                .toList();

                        log.info("Извлечение завершено. Успешно сохранено {} требований", savedRequirements.size());

                        return AgentSkillResult.success(NAME, Map.of(
                                "extractedCount", savedRequirements.size(),
                                "requirementIds", savedIds,
                                "summary", summary
                        ));
                    });

        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage(), e);
            return Mono.just(AgentSkillResult.failure(NAME, "Ошибка парсинга: " + e.getMessage()));
        }
    }

    private Requirement createRequirement(Map<String, Object> data, Context context) {
        try {
            log.debug("Создание требования из данных: {}", data);
            
            // Поддерживаем оба формата: title и requirement
            String title = (String) data.get("title");
            if (title == null || title.isBlank()) {
                title = (String) data.get("requirement");
            }
            
            // description может быть отдельным полем или совпадать с title
            String description = (String) data.get("description");
            if (description == null || description.isBlank()) {
                description = title; // Используем title как описание, если description нет
            }
            
            // type может называться type или category
            Object typeObj = data.get("type");
            if (typeObj == null) {
                typeObj = data.get("category");
            }
            
            Object priorityObj = data.get("priority");
            Object confidenceObj = data.get("confidence");

            if (title == null || title.isBlank()) {
                log.warn("Требование без title пропущено: {}", data);
                return null;
            }

            // Безопасное извлечение type
            String typeStr = "FUNCTIONAL";
            if (typeObj != null) {
                String rawType = typeObj.toString().toUpperCase();
                // Нормализуем возможные значения из промпта к enum значениям
                if (rawType.contains("ФУНКЦИОНАЛЬН") || rawType.equals("FUNCTIONAL")) {
                    typeStr = "FUNCTIONAL";
                } else if (rawType.contains("НЕФУНКЦИОНАЛЬН") || rawType.equals("NON_FUNCTIONAL") || rawType.equals("NONFUNCTIONAL")) {
                    typeStr = "NON_FUNCTIONAL";
                } else if (rawType.contains("БИЗНЕС") || rawType.contains("BUSINESSRULE") || rawType.equals("BUSINESS_RULE") || rawType.equals("BUSINESS")) {
                    typeStr = "BUSINESS_RULE";
                } else if (rawType.contains("ОГРАНИЧЕН") || rawType.equals("CONSTRAINT")) {
                    typeStr = "CONSTRAINT";
                } else if (rawType.contains("SECURITY") || rawType.contains("БЕЗОПАСН")) {
                    typeStr = "SECURITY";
                } else if (rawType.contains("PERFORMANCE") || rawType.contains("ПРОИЗВОДИТ")) {
                    typeStr = "PERFORMANCE";
                } else if (rawType.contains("USABILITY") || rawType.contains("УДОБСТВ")) {
                    typeStr = "USABILITY";
                } else if (rawType.contains("AVAILABILITY") || rawType.contains("ДОСТУПНОСТ") || rawType.contains("SLA")) {
                    typeStr = "AVAILABILITY";
                }
            }

            // Безопасное извлечение priority
            String priorityStr = "MEDIUM";
            if (priorityObj != null) {
                priorityStr = priorityObj.toString().toUpperCase();
                // Убираем лишние кавычки, если есть
                priorityStr = priorityStr.replace("\"", "").replace("'", "");
                // Нормализуем возможные значения
                if (priorityStr.contains("КРИТИЧ") || priorityStr.equals("CRITICAL")) {
                    priorityStr = "CRITICAL";
                } else if (priorityStr.contains("ВЫСОК") || priorityStr.equals("HIGH")) {
                    priorityStr = "HIGH";
                } else if (priorityStr.contains("СРЕДН") || priorityStr.equals("MEDIUM")) {
                    priorityStr = "MEDIUM";
                } else if (priorityStr.contains("НИЗК") || priorityStr.equals("LOW")) {
                    priorityStr = "LOW";
                } else if (priorityStr.contains("ОПЦИОНАЛ") || priorityStr.contains("ОПЦИОН") || priorityStr.equals("OPTIONAL")) {
                    priorityStr = "OPTIONAL";
                }
            }

            // Безопасное извлечение confidence
            float confidence = 0.7f;
            if (confidenceObj instanceof Number) {
                confidence = ((Number) confidenceObj).floatValue();
            } else if (confidenceObj != null) {
                try {
                    confidence = Float.parseFloat(confidenceObj.toString());
                } catch (NumberFormatException e) {
                    log.debug("Не удалось распарсить confidence: {}", confidenceObj);
                }
            }

            log.debug("Создание требования: title='{}', type={}, priority={}, confidence={}", 
                    title, typeStr, priorityStr, confidence);

            return Requirement.builder()
                    .projectId(context.projectId())
                    .title(title)
                    .description(description != null ? description : "")
                    .type(Requirement.RequirementType.valueOf(typeStr))
                    .priority(Requirement.RequirementPriority.valueOf(priorityStr))
                    .sourceType(context.sourceType())
                    .sourceId(context.sourceId())
                    .sourceReference(context.sourceReference())
                    .confidence(confidence)
                    .status(Requirement.RequirementStatus.NEW)
                    .createdBy("requirement-extraction-agent")
                    .build();

        } catch (Exception e) {
            log.warn("Ошибка создания требования из данных {}: {}", data, e.getMessage());
            return null;
        }
    }

    // ==================== Context ====================

    public record Context(
            UUID projectId,
            String documentTitle,
            String documentContent,
            Requirement.SourceType sourceType,
            UUID sourceId,
            String sourceReference
    ) {
        @SuppressWarnings("unchecked")
        public static Context fromMap(Map<String, Object> map) {
            UUID projectId = map.containsKey("projectId") ? UUID.fromString((String) map.get("projectId")) : null;
            String documentTitle = (String) map.getOrDefault("documentTitle", "Untitled Document");
            String documentContent = (String) map.getOrDefault("documentContent", "");
            String sourceTypeStr = (String) map.getOrDefault("sourceType", "MANUAL");
            Requirement.SourceType sourceType = Requirement.SourceType.valueOf(sourceTypeStr.toUpperCase());
            UUID sourceId = map.containsKey("sourceId") ? UUID.fromString((String) map.get("sourceId")) : null;
            String sourceReference = (String) map.get("sourceReference");
            return new Context(projectId, documentTitle, documentContent, sourceType, sourceId, sourceReference);
        }
    }
}
