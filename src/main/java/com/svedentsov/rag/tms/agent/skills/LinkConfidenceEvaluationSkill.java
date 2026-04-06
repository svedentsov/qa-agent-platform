package com.svedentsov.rag.tms.agent.skills;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.shared.llm.UnifiedLlmClient;
import com.svedentsov.rag.shared.util.JsonExtractorUtil;
import com.svedentsov.rag.tms.agent.tools.AgentTool;
import com.svedentsov.rag.tms.api.dto.TestCaseStep;
import com.svedentsov.rag.tms.domain.requirement.entity.Requirement;
import com.svedentsov.rag.tms.domain.requirement.repository.RequirementRepository;
import com.svedentsov.rag.tms.domain.testcase.entity.TestCase;
import com.svedentsov.rag.tms.domain.testcase.repository.TestCaseRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для оценки уверенности связи между требованием и тест-кейсом.
 * <p>
 * Использует LLM для анализа семантического соответствия и возвращает
 * оценку уверенности, тип связи и обоснование.
 */
@Slf4j
@Component
public class LinkConfidenceEvaluationSkill extends AbstractSkill<LinkConfidenceEvaluationSkill.Context> {

    public static final String NAME = "link-confidence-evaluation";
    private static final String TEMPLATE_NAME = "link-confidence-evaluation-prompt";

    private final RequirementRepository requirementRepository;
    private final TestCaseRepository testCaseRepository;

    public LinkConfidenceEvaluationSkill(
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            RequirementRepository requirementRepository,
            TestCaseRepository testCaseRepository) {
        super(llmClient, objectMapper, jsonExtractorUtil);
        this.requirementRepository = requirementRepository;
        this.testCaseRepository = testCaseRepository;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Оценивает уверенность связи между требованием и тест-кейсом";
    }

    @Override
    public Mono<AgentSkillResult> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        log.info("Оценка связи: требование={}, тест-кейс={}",
                context.requirementId(), context.testCaseId());

        return Mono.zip(
                        requirementRepository.findById(context.requirementId()),
                        testCaseRepository.findById(context.testCaseId())
                )
                .flatMap(tuple -> {
                    Requirement requirement = tuple.getT1();
                    TestCase testCase = tuple.getT2();
                    return performEvaluation(requirement, testCase);
                })
                .switchIfEmpty(Mono.just(AgentSkillResult.failure(NAME,
                        "Требование или тест-кейс не найдены")));
    }

    private Mono<AgentSkillResult> performEvaluation(Requirement requirement, TestCase testCase) {
        Map<String, Object> templateParams = new HashMap<>();
        templateParams.put("requirement", toRequirementMap(requirement));
        templateParams.put("testCase", toTestCaseMap(testCase));

        long startTime = System.currentTimeMillis();

        return callLlmWithTemplateForJsonWithTokenUsageCircuitBreaker(TEMPLATE_NAME, templateParams)
                .flatMap(response -> {
                    long durationMs = System.currentTimeMillis() - startTime;
                    log.info("LLM call completed: inputTokens={}, outputTokens={}, durationMs={}",
                            response.promptTokens(), response.completionTokens(), durationMs);

                    return parseEvaluationResponse(response.text());
                })
                .onErrorResume(e -> {
                    log.error("Ошибка при оценке связи: {}", e.getMessage(), e);
                    return Mono.just(AgentSkillResult.failure(NAME,
                            "Ошибка оценки: " + e.getMessage()));
                });
    }

    private Mono<AgentSkillResult> parseEvaluationResponse(String jsonResponse) {
        try {
            String cleanedJson = extractJson(jsonResponse);
            if (cleanedJson.isEmpty()) {
                return Mono.just(AgentSkillResult.failure(NAME,
                        "Не удалось извлечь JSON из ответа"));
            }

            Map<String, Object> result = objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });

            float confidence = ((Number) result.getOrDefault("confidence", 0.5f)).floatValue();
            String linkType = (String) result.getOrDefault("linkType", "RELATED");
            String reason = (String) result.getOrDefault("reason", "");
            String evidence = (String) result.getOrDefault("evidence", "");

            return Mono.just(AgentSkillResult.success(NAME, Map.of(
                    "confidence", confidence,
                    "linkType", linkType,
                    "reason", reason,
                    "evidence", evidence
            )));

        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage(), e);
            return Mono.just(AgentSkillResult.failure(NAME, "Ошибка парсинга: " + e.getMessage()));
        }
    }

    private Map<String, Object> toRequirementMap(Requirement req) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", req.getId().toString());
        map.put("title", req.getTitle());
        map.put("description", req.getDescription());
        map.put("type", req.getType().name());
        map.put("priority", req.getPriority().name());
        return map;
    }

    private Map<String, Object> toTestCaseMap(TestCase tc) {
        List<String> steps = new ArrayList<>();
        if (tc.getStepsJson() != null && tc.getStepsJson().asString() != null) {
            try {
                List<TestCaseStep> stepObjects = objectMapper.readValue(
                        tc.getStepsJson().asString(),
                        objectMapper.getTypeFactory().constructCollectionType(List.class, TestCaseStep.class)
                );
                steps = stepObjects.stream()
                        .map(TestCaseStep::action)
                        .filter(Objects::nonNull)
                        .toList();
            } catch (Exception e) {
                log.debug("Не удалось распарсить шаги тест-кейса {}: {}", tc.getId(), e.getMessage());
            }
        }

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", tc.getId().toString());
        map.put("title", tc.getTitle());
        map.put("description", tc.getDescription());
        map.put("steps", steps);
        return map;
    }

    // ==================== Context ====================

    public record Context(
            UUID requirementId,
            UUID testCaseId
    ) {
        @SuppressWarnings("unchecked")
        public static Context fromMap(Map<String, Object> map) {
            UUID requirementId = map.containsKey("requirementId")
                    ? UUID.fromString((String) map.get("requirementId")) : null;
            UUID testCaseId = map.containsKey("testCaseId")
                    ? UUID.fromString((String) map.get("testCaseId")) : null;

            return new Context(requirementId, testCaseId);
        }
    }
}
