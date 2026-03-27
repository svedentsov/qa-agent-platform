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

        try {
            String cleanedJson = extractJson(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM");
                return Mono.just(AgentSkillResult.failure(NAME, "Не удалось извлечь JSON из ответа"));
            }

            Map<String, Object> result = objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });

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

            // Создаём сущности требований
            List<Requirement> requirements = requirementsData.stream()
                    .map(data -> createRequirement(data, context))
                    .filter(Objects::nonNull)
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
            String title = (String) data.get("title");
            String description = (String) data.get("description");
            String typeStr = (String) data.getOrDefault("type", "FUNCTIONAL");
            String priorityStr = (String) data.getOrDefault("priority", "MEDIUM");
            Double confidence = ((Number) data.getOrDefault("confidence", 0.7)).doubleValue();

            if (title == null || title.isBlank()) {
                return null;
            }

            return Requirement.builder()
                    .projectId(context.projectId())
                    .title(title)
                    .description(description != null ? description : "")
                    .type(Requirement.RequirementType.valueOf(typeStr.toUpperCase()))
                    .priority(Requirement.RequirementPriority.valueOf(priorityStr.toUpperCase()))
                    .sourceType(context.sourceType())
                    .sourceId(context.sourceId())
                    .sourceReference(context.sourceReference())
                    .confidence(confidence.floatValue())
                    .status(Requirement.RequirementStatus.NEW)
                    .createdBy("requirement-extraction-agent")
                    .build();

        } catch (Exception e) {
            log.warn("Ошибка создания требования: {}", e.getMessage());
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
            UUID projectId = map.containsKey("projectId")
                    ? UUID.fromString((String) map.get("projectId")) : null;

            String documentTitle = (String) map.getOrDefault("documentTitle", "Untitled Document");
            String documentContent = (String) map.getOrDefault("documentContent", "");

            String sourceTypeStr = (String) map.getOrDefault("sourceType", "MANUAL");
            Requirement.SourceType sourceType = Requirement.SourceType.valueOf(sourceTypeStr.toUpperCase());

            UUID sourceId = map.containsKey("sourceId")
                    ? UUID.fromString((String) map.get("sourceId")) : null;

            String sourceReference = (String) map.get("sourceReference");

            return new Context(projectId, documentTitle, documentContent, sourceType, sourceId, sourceReference);
        }
    }
}