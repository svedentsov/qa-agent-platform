package com.svedentsov.qa.tms.agent.skills;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.application.service.TraceabilityService;
import com.svedentsov.qa.tms.domain.integration.entity.DocumentRegistry;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink;
import com.svedentsov.qa.tms.domain.integration.repository.DocumentRegistryRepository;
import com.svedentsov.qa.tms.domain.integration.repository.TraceabilityLinkRepository;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Skill for creating traceability links between requirements, knowledge pages and documents.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TraceabilityAnalysisSkill implements AgentSkill<TraceabilityAnalysisSkill.Context> {

    public static final String NAME = "traceability-analysis";
    private static final String TEMPLATE_NAME = "traceability-analysis-prompt";

    private static final float AUTO_LINK_THRESHOLD = 0.7f;
    private static final float MIN_CONFIDENCE_THRESHOLD = 0.5f;

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final PromptService promptService;
    private final TestCaseRepository testCaseRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final DocumentRegistryRepository documentRegistryRepository;
    private final TraceabilityLinkRepository traceabilityLinkRepository;
    private final TraceabilityService traceabilityService;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Builds traceability links for requirements and test cases using knowledge pages and documents.";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of();
    }

    @Override
    public Mono<AgentSkillResult> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return switch (context.mode()) {
            case SINGLE -> analyzeSingleTestCase(context);
            case BATCH -> analyzeBatchTestCases(context);
            case COVERAGE -> analyzeCoverage(context);
        };
    }

    private Mono<AgentSkillResult> analyzeSingleTestCase(Context context) {
        UUID testCaseId = context.testCaseId();
        log.info("Traceability analysis for single test case {} with project {}", testCaseId, context.projectId());

        return testCaseRepository.findById(testCaseId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Test case not found: " + testCaseId)))
                .flatMap(testCase -> loadRequirementCandidates(context.projectId(), context.requirementTypes())
                        .collectList()
                        .flatMap(candidates -> analyzeTestCaseWithCandidates(testCase, candidates, context)));
    }

    private Mono<AgentSkillResult> analyzeBatchTestCases(Context context) {
        List<UUID> testCaseIds = context.testCaseIds();
        log.info("Batch traceability for {} test cases", testCaseIds.size());

        return Flux.fromIterable(testCaseIds)
                .flatMap(testCaseId -> testCaseRepository.findById(testCaseId)
                        .switchIfEmpty(Mono.fromRunnable(() ->
                                log.warn("Test case not found: {}", testCaseId))))
                .collectList()
                .flatMap(testCases -> {
                    if (testCases.isEmpty()) {
                        return Mono.just(AgentSkillResult.failure(NAME, "No test cases found for analysis"));
                    }

                    return loadRequirementCandidates(context.projectId(), context.requirementTypes())
                            .collectList()
                            .flatMap(candidates -> analyzeBatchWithCandidates(testCases, candidates, context));
                });
    }

    private Mono<AgentSkillResult> analyzeCoverage(Context context) {
        log.info("Coverage analysis for project {}", context.projectId());
        return loadRequirementCandidates(context.projectId(), context.requirementTypes())
                .collectList()
                .flatMap(requirements -> testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(context.projectId())
                        .collectList()
                        .flatMap(testCases -> analyzeCoverageWithRequirements(requirements, testCases, context)));
    }

    private Mono<AgentSkillResult> analyzeTestCaseWithCandidates(TestCase testCase, List<RequirementCandidate> candidates, Context context) {
        if (candidates.isEmpty()) {
            return Mono.just(AgentSkillResult.failure(NAME, "No requirement candidates found for analysis"));
        }
        Map<String, Object> templateParams = buildTemplateParams("SINGLE", List.of(toTestCaseInfo(testCase)), candidates, context);
        return callLlmAndProcessResult(templateParams, List.of(testCase), candidates, context);
    }

    private Mono<AgentSkillResult> analyzeBatchWithCandidates(List<TestCase> testCases, List<RequirementCandidate> candidates, Context context) {
        if (candidates.isEmpty()) {
            return Mono.just(AgentSkillResult.failure(NAME, "No requirement candidates found for analysis"));
        }
        List<TestCaseInfo> testCaseInfos = testCases.stream().map(this::toTestCaseInfo).toList();
        Map<String, Object> templateParams = buildTemplateParams("BATCH", testCaseInfos, candidates, context);
        return callLlmAndProcessResult(templateParams, testCases, candidates, context);
    }

    private Mono<AgentSkillResult> analyzeCoverageWithRequirements(List<RequirementCandidate> requirements, List<TestCase> testCases, Context context) {
        if (requirements.isEmpty()) {
            return Mono.just(AgentSkillResult.failure(NAME, "No requirement candidates found for coverage analysis"));
        }
        List<TestCaseInfo> testCaseInfos = testCases.stream().map(this::toTestCaseInfo).toList();
        Map<String, Object> templateParams = buildTemplateParams("COVERAGE", testCaseInfos, requirements, context);
        return callLlmAndProcessResult(templateParams, testCases, requirements, context);
    }

    private Mono<AgentSkillResult> callLlmAndProcessResult(Map<String, Object> templateParams,
                                                           List<TestCase> testCases,
                                                           List<RequirementCandidate> candidates,
                                                           Context context) {
        long startTime = System.currentTimeMillis();
        return llmClient.callWithTemplateForJsonWithTokenUsage(
                        TEMPLATE_NAME, templateParams, ModelCapability.BALANCED)
                .flatMap(response -> {
                    long durationMs = System.currentTimeMillis() - startTime;
                    log.info("LLM call completed: inputTokens={}, outputTokens={}, durationMs={}",
                            response.promptTokens(), response.completionTokens(), durationMs);
                    return parseAndProcessResponse(response.text(), testCases, candidates, context);
                })
                .onErrorResume(e -> {
                    log.error("LLM call failed for traceability: {}", e.getMessage(), e);
                    return Mono.just(AgentSkillResult.failure(NAME, "Error processing traceability: " + e.getMessage()));
                });
    }

    private Mono<AgentSkillResult> parseAndProcessResponse(String jsonResponse,
                                                          List<TestCase> testCases,
                                                          List<RequirementCandidate> candidates,
                                                          Context context) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                return Mono.just(AgentSkillResult.failure(NAME, "Failed to parse JSON from LLM response"));
            }

            Map<String, Object> result = objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> linksData = (List<Map<String, Object>>) result.getOrDefault("links", List.of());

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> pendingData = (List<Map<String, Object>>) result.getOrDefault("pendingApproval", List.of());

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> uncoveredData = (List<Map<String, Object>>) result.getOrDefault("uncoveredRequirements", List.of());

            String summary = (String) result.getOrDefault("summary", "Traceability processing completed");

            Map<UUID, TestCase> testCaseMap = testCases.stream()
                    .collect(Collectors.toMap(TestCase::getId, tc -> tc));
            Map<UUID, RequirementCandidate> candidateMap = candidates.stream()
                    .collect(Collectors.toMap(RequirementCandidate::id, c -> c));

            return processLinks(linksData, testCaseMap, candidateMap, context.confidenceThreshold(), true, context.createdBy())
                    .flatMap(createdLinks ->
                            processLinks(pendingData, testCaseMap, candidateMap, context.confidenceThreshold(), true, context.createdBy())
                                    .map(pendingLinks -> buildFinalResult(
                                            createdLinks,
                                            pendingLinks,
                                            uncoveredData,
                                            testCases.size(),
                                            summary))
                    );

        } catch (Exception e) {
            log.error("Error while parsing LLM response: {}", e.getMessage(), e);
            return Mono.just(AgentSkillResult.failure(NAME, "Error parsing response: " + e.getMessage()));
        }
    }

    private Mono<List<LinkInfo>> processLinks(List<Map<String, Object>> linksData,
                                            Map<UUID, TestCase> testCaseMap,
                                            Map<UUID, RequirementCandidate> candidateMap,
                                            float defaultThreshold,
                                            boolean autoCreate,
                                            String createdBy) {
        if (linksData == null || linksData.isEmpty()) {
            return Mono.just(List.of());
        }

        return Flux.fromIterable(linksData)
                .flatMap(linkData -> {
                    try {
                        UUID testCaseId = UUID.fromString((String) linkData.get("testCaseId"));
                        UUID requirementId = UUID.fromString((String) linkData.get("requirementId"));
                        String requirementType = (String) linkData.get("requirementType");
                        String linkType = (String) linkData.get("linkType");
                        Double confidence = ((Number) linkData.get("confidence")).doubleValue();
                        String reason = (String) linkData.get("reason");
                        String evidence = (String) linkData.get("evidence");

                        if (!testCaseMap.containsKey(testCaseId) || !candidateMap.containsKey(requirementId)) {
                            return Mono.empty();
                        }
                        if (confidence < defaultThreshold) {
                            return Mono.empty();
                        }

                        LinkInfo linkInfo = new LinkInfo(
                                testCaseId,
                                requirementId,
                                requirementType,
                                linkType,
                                confidence.floatValue(),
                                reason,
                                evidence
                        );

                        if (autoCreate && confidence >= AUTO_LINK_THRESHOLD) {
                            return createTraceabilityLink(linkInfo, testCaseMap.get(testCaseId), createdBy)
                                    .thenReturn(linkInfo);
                        }
                        return Mono.just(linkInfo);
                    } catch (Exception e) {
                        log.warn("Failed to process link data: {}", e.getMessage());
                        return Mono.empty();
                    }
                })
                .collectList();
    }

    private Mono<Void> createTraceabilityLink(LinkInfo linkInfo, TestCase testCase, String createdBy) {
        String actor = createdBy == null || createdBy.isBlank() ? "traceability-agent" : createdBy;

        if ("KNOWLEDGE_PAGE".equalsIgnoreCase(linkInfo.requirementType())) {
            return traceabilityService.linkTestCaseToKnowledgePage(
                            linkInfo.testCaseId(),
                            linkInfo.requirementId(),
                            TraceabilityLink.LinkType.valueOf(linkInfo.linkType()),
                            actor
                    )
                    .then();
        }

        TraceabilityLink forwardLink = TraceabilityLink.builder()
                .sourceEntityType(TraceabilityLink.EntityType.TEST_CASE)
                .sourceEntityId(linkInfo.testCaseId())
                .targetEntityType(mapRequirementType(linkInfo.requirementType()))
                .targetEntityId(linkInfo.requirementId())
                .linkType(TraceabilityLink.LinkType.valueOf(linkInfo.linkType()))
                .confidence(linkInfo.confidence())
                .isManual(false)
                .context(buildContextJson(linkInfo))
                .createdBy(actor)
                .validFrom(OffsetDateTime.now())
                .build();

        TraceabilityLink reverseLink = TraceabilityLink.builder()
                .sourceEntityType(mapRequirementType(linkInfo.requirementType()))
                .sourceEntityId(linkInfo.requirementId())
                .targetEntityType(TraceabilityLink.EntityType.TEST_CASE)
                .targetEntityId(linkInfo.testCaseId())
                .linkType(getReverseLinkType(linkInfo.linkType()))
                .confidence(linkInfo.confidence())
                .isManual(false)
                .context(buildContextJson(linkInfo))
                .createdBy(actor)
                .validFrom(OffsetDateTime.now())
                .build();

        return traceabilityLinkRepository.save(forwardLink)
                .then(traceabilityLinkRepository.save(reverseLink))
                .doOnSuccess(v -> log.info("Created traceability links: {} -> {} ({})",
                        linkInfo.testCaseId(), linkInfo.requirementId(), linkInfo.linkType()))
                .then();
    }

    private Json buildContextJson(LinkInfo linkInfo) {
        try {
            Map<String, String> context = new HashMap<>();
            context.put("reason", linkInfo.reason());
            context.put("evidence", linkInfo.evidence());
            return Json.of(objectMapper.writeValueAsString(context));
        } catch (Exception e) {
            return Json.of("{}");
        }
    }

    private TraceabilityLink.EntityType mapRequirementType(String type) {
        return switch (type.toUpperCase()) {
            case "KNOWLEDGE_PAGE" -> TraceabilityLink.EntityType.KNOWLEDGE_PAGE;
            case "DOCUMENT" -> TraceabilityLink.EntityType.DOCUMENT;
            case "REQUIREMENT" -> TraceabilityLink.EntityType.REQUIREMENT;
            default -> TraceabilityLink.EntityType.KNOWLEDGE_PAGE;
        };
    }

    private TraceabilityLink.LinkType getReverseLinkType(String forwardType) {
        return switch (forwardType) {
            case "VALIDATES" -> TraceabilityLink.LinkType.TESTED_BY;
            case "COVERS" -> TraceabilityLink.LinkType.COVERED_BY;
            case "DERIVED_FROM" -> TraceabilityLink.LinkType.REFERENCES;
            default -> TraceabilityLink.LinkType.RELATED_TO;
        };
    }

    private Flux<RequirementCandidate> loadRequirementCandidates(UUID projectId, List<String> requirementTypes) {
        Flux<RequirementCandidate> knowledgePages = hasRequirementType(requirementTypes, "KNOWLEDGE_PAGE")
                ? knowledgePageRepository.findTraceabilityCandidatePages()
                .map(page -> new RequirementCandidate(
                        page.getId(),
                        page.getTitle(),
                        truncateContent(page.getContent(), 500),
                        "KNOWLEDGE_PAGE",
                        page.getRequirementType(),
                        page.getRequirementPriority(),
                        page.getClassificationConfidence()
                ))
                : Flux.empty();

        Flux<RequirementCandidate> documents = hasRequirementType(requirementTypes, "DOCUMENT")
                ? loadDocumentCandidates(projectId)
                : Flux.empty();

        return Flux.concat(knowledgePages, documents);
    }

    private Flux<RequirementCandidate> loadDocumentCandidates(UUID projectId) {
        Flux<DocumentRegistry> source = projectId != null
                ? documentRegistryRepository.findImportedByProject(projectId)
                : Flux.empty();

        return source.collectList()
                .flatMapMany(list -> {
                    if (!list.isEmpty()) {
                        return Flux.fromIterable(list);
                    }
                    return documentRegistryRepository.findAllActive();
                })
                .map(document -> new RequirementCandidate(
                        document.getId(),
                        document.getTitle(),
                        truncateContent(document.getContent(), 500),
                        "DOCUMENT",
                        null,
                        null,
                        null
                ))
                .onErrorResume(error -> {
                    log.warn("Failed to load document candidates: {}", error.getMessage());
                    return Flux.empty();
                });
    }

    private boolean hasRequirementType(List<String> requirementTypes, String expectedType) {
        return requirementTypes.stream()
                .anyMatch(type -> expectedType.equalsIgnoreCase(type));
    }

    private Map<String, Object> buildTemplateParams(String mode,
                                                    List<TestCaseInfo> testCases,
                                                    List<RequirementCandidate> candidates,
                                                    Context context) {

        Map<String, Object> params = new HashMap<>();
        params.put("mode", mode);
        params.put("confidenceThreshold", String.valueOf(context.confidenceThreshold()));
        params.put("maxLinks", context.maxLinks());
        params.put("createdBy", context.createdBy());

        if ("SINGLE".equals(mode) && !testCases.isEmpty()) {
            params.put("testCase", testCases.get(0));
        } else {
            params.put("testCases", testCases);
        }

        if ("COVERAGE".equals(mode)) {
            params.put("projectId", context.projectId() != null ? context.projectId().toString() : "all");
        }

        params.put("requirementCandidates", candidates);
        return params;
    }

    private TestCaseInfo toTestCaseInfo(TestCase tc) {
        List<TestCaseStep> steps = new ArrayList<>();
        if (tc.getStepsJson() != null && tc.getStepsJson().asString() != null) {
            try {
                steps = objectMapper.readValue(tc.getStepsJson().asString(),
                        objectMapper.getTypeFactory().constructCollectionType(List.class, TestCaseStep.class));
            } catch (Exception e) {
                log.debug("Failed to parse test case steps {}: {}", tc.getId(), e.getMessage());
            }
        }

        return new TestCaseInfo(
                tc.getId().toString(),
                tc.getTitle(),
                tc.getDescription(),
                steps
        );
    }

    private String truncateContent(String content, int maxLength) {
        if (content == null) return "";
        return content.length() > maxLength ? content.substring(0, maxLength) + "..." : content;
    }

    private AgentSkillResult buildFinalResult(
            List<LinkInfo> createdLinks,
            List<LinkInfo> pendingLinks,
            List<Map<String, Object>> uncoveredData,
            int totalAnalyzed,
            String summary) {

        List<UncoveredRequirement> uncovered = uncoveredData.stream()
                .map(data -> new UncoveredRequirement(
                        (String) data.get("id"),
                        (String) data.get("title"),
                        (String) data.get("type")
                ))
                .toList();

        return AgentSkillResult.success(NAME, Map.of(
                "createdLinks", createdLinks,
                "pendingApproval", pendingLinks,
                "uncoveredRequirements", uncovered,
                "totalAnalyzed", totalAnalyzed,
                "createdCount", createdLinks.size(),
                "pendingCount", pendingLinks.size(),
                "summary", summary
        ));
    }

    public enum AnalysisMode {
        SINGLE, BATCH, COVERAGE
    }

    public record Context(
            AnalysisMode mode,
            UUID testCaseId,
            List<UUID> testCaseIds,
            UUID projectId,
            List<String> requirementTypes,
            float confidenceThreshold,
            int maxLinks,
            String createdBy
    ) {
        public static Context forSingle(UUID testCaseId, UUID projectId) {
            return new Context(AnalysisMode.SINGLE, testCaseId, null, projectId,
                    List.of("KNOWLEDGE_PAGE", "DOCUMENT"), MIN_CONFIDENCE_THRESHOLD, 5, null);
        }

        public static Context forBatch(List<UUID> testCaseIds, UUID projectId) {
            return new Context(AnalysisMode.BATCH, null, testCaseIds, projectId,
                    List.of("KNOWLEDGE_PAGE", "DOCUMENT"), MIN_CONFIDENCE_THRESHOLD, 5, null);
        }

        public static Context forCoverage(UUID projectId) {
            return new Context(AnalysisMode.COVERAGE, null, null, projectId,
                    List.of("KNOWLEDGE_PAGE", "DOCUMENT"), MIN_CONFIDENCE_THRESHOLD, 5, null);
        }

        @SuppressWarnings("unchecked")
        public static Context fromMap(Map<String, Object> map) {
            AnalysisMode mode = parseMode(map.get("mode"));
            UUID testCaseId = parseUuid(map.get("testCaseId"));
            List<UUID> testCaseIds = parseUuidList(map.get("testCaseIds"));
            UUID projectId = parseUuid(map.get("projectId"));
            List<String> requirementTypes = parseRequirementTypes(map.get("requirementTypes"));
            float confidenceThreshold = parseFloat(map.get("confidenceThreshold"));
            int maxLinks = parseMaxLinks(map.get("maxLinks"));
            String createdBy = parseCreatedBy(map.get("createdBy"));

            return new Context(mode, testCaseId, testCaseIds, projectId, requirementTypes, confidenceThreshold, maxLinks, createdBy);
        }

        private static AnalysisMode parseMode(Object modeValue) {
            if (modeValue == null) {
                return AnalysisMode.SINGLE;
            }
            try {
                return AnalysisMode.valueOf(modeValue.toString().trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                return AnalysisMode.SINGLE;
            }
        }

        private static List<String> parseRequirementTypes(Object value) {
            if (!(value instanceof List<?> list) || list.isEmpty()) {
                return List.of("KNOWLEDGE_PAGE", "DOCUMENT");
            }
            return list.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .map(s -> s.toUpperCase(Locale.ROOT))
                    .distinct()
                    .toList();
        }

        private static UUID parseUuid(Object value) {
            if (value == null) {
                return null;
            }
            if (value instanceof UUID uuid) {
                return uuid;
            }
            if (value instanceof String str && !str.isBlank()) {
                return UUID.fromString(str);
            }
            return null;
        }

        private static List<UUID> parseUuidList(Object value) {
            if (!(value instanceof List<?> list)) {
                return null;
            }
            return list.stream()
                    .map(item -> {
                        if (item instanceof UUID uuid) {
                            return uuid;
                        }
                        if (item instanceof String str) {
                            try {
                                return UUID.fromString(str);
                            } catch (IllegalArgumentException ignored) {
                                return null;
                            }
                        }
                        return null;
                    })
                    .filter(Objects::nonNull)
                    .toList();
        }

        private static float parseFloat(Object value) {
            if (value == null) {
                return MIN_CONFIDENCE_THRESHOLD;
            }
            if (value instanceof Number number) {
                return number.floatValue();
            }
            if (value instanceof String str) {
                try {
                    return Float.parseFloat(str);
                } catch (NumberFormatException ignored) {
                    return MIN_CONFIDENCE_THRESHOLD;
                }
            }
            return MIN_CONFIDENCE_THRESHOLD;
        }

        private static int parseMaxLinks(Object value) {
            if (value == null) {
                return 5;
            }
            if (value instanceof Number number) {
                return number.intValue();
            }
            if (value instanceof String str) {
                try {
                    return Integer.parseInt(str);
                } catch (NumberFormatException ignored) {
                    return 5;
                }
            }
            return 5;
        }

        private static String parseCreatedBy(Object value) {
            if (value instanceof String str) {
                String trimmed = str.trim();
                return trimmed.isBlank() ? null : trimmed;
            }
            return null;
        }
    }

    public record LinkInfo(
            UUID testCaseId,
            UUID requirementId,
            String requirementType,
            String linkType,
            float confidence,
            String reason,
            String evidence
    ) {
    }

    public record UncoveredRequirement(
            String id,
            String title,
            String type
    ) {
    }

    public record RequirementCandidate(
            UUID id,
            String title,
            String snippet,
            String type,
            String requirementType,
            String priority,
            Double classificationConfidence
    ) {
    }

    public record TestCaseInfo(
            String id,
            String title,
            String description,
            List<TestCaseStep> steps
    ) {
    }
}
