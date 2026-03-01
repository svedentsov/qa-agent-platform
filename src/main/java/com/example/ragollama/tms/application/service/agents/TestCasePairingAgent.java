package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.model.Priority;
import com.example.ragollama.tms.domain.model.TestType;
import com.example.ragollama.tms.domain.repository.TestCaseRelationshipRepository;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * L3 Specialist Agent: Анализирует тест-кейсы и находит пары для регрессионного тестирования.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 * 
 * @see AbstractLlmAgent
 * @see UnifiedLlmClient
 */
@Slf4j
@Component
@AgentMetadata(
        name = "test-case-pairing",
        description = "Находит пары тест-кейсов для регрессионного тестирования по зависимостям",
        level = AgentLevel.L3,
        categories = {"TESTING", "REGRESSION", "ANALYSIS"},
        requiresApproval = false
)
public class TestCasePairingAgent extends AbstractLlmAgent {

    private final TestCaseRepository testCaseRepository;
    private final TestCaseRelationshipRepository relationshipRepository;

    public TestCasePairingAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            TestCaseRepository testCaseRepository,
            TestCaseRelationshipRepository relationshipRepository,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentPromptBuilder promptBuilder) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, promptBuilder);
        this.testCaseRepository = testCaseRepository;
        this.relationshipRepository = relationshipRepository;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID testCaseId = extractTestCaseId(context);
        UUID projectId = extractProjectId(context);
        String pairingType = (String) context.getInputOrDefault("pairingType", "REGRESSION");

        if (testCaseId != null) {
            return findPairsForTestCase(testCaseId, pairingType, context);
        } else if (projectId != null) {
            return findAllPairsInProject(projectId, pairingType, context);
        } else {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "testCaseId or projectId is required"));
        }
    }

    private Mono<AgentResult> findPairsForTestCase(
            UUID testCaseId,
            String pairingType,
            AgentContext context) {

        return testCaseRepository.findById(testCaseId)
                .flatMap(sourceTestCase -> {
                    if (sourceTestCase.getId() == null) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "Test case not found: " + testCaseId));
                    }

                    return publishProgress(10, "Loading test case data", testCaseId, null)
                            .then(Mono.defer(() -> loadProjectTestCases(sourceTestCase.getProjectId())))
                            .flatMap(projectTestCases ->
                                    publishProgress(30, "Analyzing dependencies", testCaseId, null)
                                            .then(Mono.defer(() -> analyzePairs(sourceTestCase, projectTestCases, pairingType))))
                            .flatMap(pairs ->
                                    publishProgress(80, "Building recommendations", testCaseId, null)
                                            .thenReturn(buildPairingResult(sourceTestCase, pairs, pairingType)));
                });
    }

    private Mono<AgentResult> findAllPairsInProject(
            UUID projectId,
            String pairingType,
            AgentContext context) {

        return loadProjectTestCases(projectId)
                .flatMap(testCases ->
                        publishProgress(20, "Analyzing all pairs in project", null, projectId)
                                .then(Mono.defer(() -> analyzeAllPairs(testCases, pairingType))))
                .flatMap(allPairs ->
                        publishProgress(80, "Building project pairing report", null, projectId)
                                .thenReturn(buildProjectPairingResult(projectId, allPairs, pairingType)));
    }

    private Mono<List<TestCase>> loadProjectTestCases(UUID projectId) {
        if (projectId == null) {
            return testCaseRepository.findAll()
                    .take(100)
                    .collectList();
        }
        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .collectList();
    }

    private Mono<List<TestCasePair>> analyzePairs(
            TestCase sourceTestCase,
            List<TestCase> projectTestCases,
            String pairingType) {

        List<TestCasePair> pairs = new ArrayList<>();

        for (TestCase candidate : projectTestCases) {
            if (candidate.getId().equals(sourceTestCase.getId())) continue;

            TestCasePair pair = analyzePair(sourceTestCase, candidate, pairingType);
            if (pair != null && pair.getPairingScore() >= 0.5) {
                pairs.add(pair);
            }
        }

        pairs.sort((a, b) -> Double.compare(b.getPairingScore(), a.getPairingScore()));

        return Mono.just(pairs.stream().limit(10).collect(Collectors.toList()));
    }

    private Mono<List<TestCasePair>> analyzeAllPairs(
            List<TestCase> testCases,
            String pairingType) {

        List<TestCasePair> allPairs = new ArrayList<>();
        Set<String> processedPairs = new HashSet<>();

        for (int i = 0; i < testCases.size(); i++) {
            TestCase tc1 = testCases.get(i);

            for (int j = i + 1; j < testCases.size(); j++) {
                TestCase tc2 = testCases.get(j);

                String pairKey = createPairKey(tc1.getId(), tc2.getId());
                if (processedPairs.contains(pairKey)) continue;
                processedPairs.add(pairKey);

                TestCasePair pair = analyzePair(tc1, tc2, pairingType);
                if (pair != null && pair.getPairingScore() >= 0.6) {
                    allPairs.add(pair);
                }
            }
        }

        allPairs.sort((a, b) -> Double.compare(b.getPairingScore(), a.getPairingScore()));

        return Mono.just(allPairs);
    }

    private TestCasePair analyzePair(TestCase tc1, TestCase tc2, String pairingType) {
        TestCasePair pair = new TestCasePair();
        pair.setTestCase1Id(tc1.getId());
        pair.setTestCase1Title(tc1.getTitle());
        pair.setTestCase2Id(tc2.getId());
        pair.setTestCase2Title(tc2.getTitle());
        pair.setPairingType(pairingType);

        List<String> reasons = new ArrayList<>();
        double score = 0.0;

        double functionalSimilarity = calculateFunctionalSimilarity(tc1.getTitle(), tc2.getTitle());
        if (functionalSimilarity >= 0.3) {
            score += functionalSimilarity * 0.3;
            reasons.add("Общая функциональная область");
        }

        if (areComplementaryTypes(tc1.getType(), tc2.getType())) {
            score += 0.2;
            reasons.add("Комплементарные типы тестов: " + tc1.getType() + " + " + tc2.getType());
        }

        if (tc1.getPriority() == Priority.HIGH && tc2.getPriority() == Priority.HIGH) {
            score += 0.15;
            reasons.add("Оба тест-кейса высокого приоритета");
        }

        if (tc1.getProjectId() != null && tc1.getProjectId().equals(tc2.getProjectId())) {
            score += 0.1;
            reasons.add("Принадлежат одному проекту");
        }

        double dependencyScore = analyzeDependencyScore(tc1, tc2);
        if (dependencyScore > 0) {
            score += dependencyScore * 0.25;
            reasons.add("Имеют зависимости");
        }

        pair.setPairingScore(Math.min(1.0, score));
        pair.setPairingReasons(reasons);
        pair.setConfidence(calculateConfidence(score, reasons.size()));

        return pair;
    }

    private double calculateFunctionalSimilarity(String title1, String title2) {
        if (title1 == null || title2 == null) return 0.0;

        Set<String> words1 = extractKeywords(title1);
        Set<String> words2 = extractKeywords(title2);

        if (words1.isEmpty() || words2.isEmpty()) return 0.0;

        Set<String> intersection = new HashSet<>(words1);
        intersection.retainAll(words2);

        return (double) intersection.size() / Math.min(words1.size(), words2.size());
    }

    private Set<String> extractKeywords(String text) {
        if (text == null) return Collections.emptySet();

        Set<String> stopWords = Set.of("the", "a", "an", "and", "or", "but", "in", "on", "at",
                "to", "for", "of", "with", "by", "from", "is", "are", "was", "were", "be", "been",
                "и", "или", "в", "на", "с", "по", "для", "от", "к");

        return Arrays.stream(text.toLowerCase().split("[\\s\\-_,.:;]+"))
                .filter(w -> w.length() > 2)
                .filter(w -> !stopWords.contains(w))
                .collect(Collectors.toSet());
    }

    private boolean areComplementaryTypes(TestType type1, TestType type2) {
        if (type1 == null || type2 == null) return false;
        if (type1 == type2) return false;

        if ((type1 == TestType.POSITIVE && type2 == TestType.NEGATIVE) ||
                (type1 == TestType.NEGATIVE && type2 == TestType.POSITIVE)) {
            return true;
        }

        if ((type1 == TestType.API && type2 == TestType.UI) ||
                (type1 == TestType.UI && type2 == TestType.API)) {
            return true;
        }

        if ((type1 == TestType.E2E && type2 == TestType.INTEGRATION) ||
                (type1 == TestType.INTEGRATION && type2 == TestType.E2E)) {
            return true;
        }

        return false;
    }

    private double analyzeDependencyScore(TestCase tc1, TestCase tc2) {
        double score = 0.0;

        if (tc1.getPreconditions() != null && tc2.getPreconditions() != null) {
            double precondSimilarity = calculateFunctionalSimilarity(
                    tc1.getPreconditions(), tc2.getPreconditions());
            if (precondSimilarity > 0.5) {
                score += 0.3;
            }
        }

        if (tc1.getExpectedResult() != null && tc2.getPreconditions() != null) {
            double resultToPrecond = calculateFunctionalSimilarity(
                    tc1.getExpectedResult(), tc2.getPreconditions());
            if (resultToPrecond > 0.5) {
                score += 0.5;
            }
        }

        if (tc2.getExpectedResult() != null && tc1.getPreconditions() != null) {
            double resultToPrecond = calculateFunctionalSimilarity(
                    tc2.getExpectedResult(), tc1.getPreconditions());
            if (resultToPrecond > 0.5) {
                score += 0.5;
            }
        }

        return Math.min(1.0, score);
    }

    private double calculateConfidence(double score, int reasonsCount) {
        double confidence = score * 0.7;
        confidence += Math.min(0.3, reasonsCount * 0.1);
        return Math.min(1.0, confidence);
    }

    private String createPairKey(UUID id1, UUID id2) {
        UUID min = id1.compareTo(id2) < 0 ? id1 : id2;
        UUID max = id1.compareTo(id2) < 0 ? id2 : id1;
        return min + "-" + max;
    }

    private AgentResult buildPairingResult(
            TestCase sourceTestCase,
            List<TestCasePair> pairs,
            String pairingType) {

        Map<String, List<TestCasePair>> groupedPairs = pairs.stream()
                .collect(Collectors.groupingBy(p ->
                        p.getPairingReasons().isEmpty() ? "OTHER" : p.getPairingReasons().get(0)));

        List<String> recommendations = generateRecommendations(pairs);

        return resultBuilder(sourceTestCase.getId())
                .testCaseTitle(sourceTestCase.getTitle())
                .data("pairingType", pairingType)
                .data("recommendedPairs", pairs)
                .data("totalPairsFound", pairs.size())
                .data("groupedByReason", groupedPairs)
                .data("recommendations", recommendations)
                .analyzedAt()
                .metric("pairsFound", pairs.size())
                .metric("avgPairingScore", pairs.stream()
                        .mapToDouble(TestCasePair::getPairingScore)
                        .average()
                        .orElse(0.0))
                .buildWithTiming();
    }

    private AgentResult buildProjectPairingResult(
            UUID projectId,
            List<TestCasePair> allPairs,
            String pairingType) {

        Map<String, Long> reasonStats = allPairs.stream()
                .flatMap(p -> p.getPairingReasons().stream())
                .collect(Collectors.groupingBy(r -> r, Collectors.counting()));

        List<RegressionSetRecommendation> regressionSets = buildRegressionSets(allPairs);

        return resultBuilder()
                .projectId(projectId)
                .data("pairingType", pairingType)
                .data("allPairs", allPairs)
                .data("totalPairsFound", allPairs.size())
                .data("reasonStatistics", reasonStats)
                .data("topPairs", allPairs.stream().limit(20).collect(Collectors.toList()))
                .data("regressionSetRecommendations", regressionSets)
                .analyzedAt()
                .metric("totalPairs", allPairs.size())
                .metric("regressionSets", regressionSets.size())
                .buildWithTiming();
    }

    private List<String> generateRecommendations(List<TestCasePair> pairs) {
        List<String> recommendations = new ArrayList<>();

        if (!pairs.isEmpty()) {
            TestCasePair topPair = pairs.get(0);
            recommendations.add(String.format(
                    "Рекомендуется выполнять вместе с '%s' (score: %.2f)",
                    topPair.getTestCase2Title(), topPair.getPairingScore()));
        }

        long highPriorityPairs = pairs.stream()
                .filter(p -> p.getPairingScore() >= 0.7)
                .count();
        if (highPriorityPairs > 0) {
            recommendations.add(String.format(
                    "Найдено %d высокоприоритетных пар для совместного выполнения", highPriorityPairs));
        }

        return recommendations;
    }

    private List<RegressionSetRecommendation> buildRegressionSets(List<TestCasePair> allPairs) {
        List<RegressionSetRecommendation> sets = new ArrayList<>();
        Set<UUID> usedTestCases = new HashSet<>();

        for (TestCasePair pair : allPairs) {
            if (usedTestCases.contains(pair.getTestCase1Id()) ||
                    usedTestCases.contains(pair.getTestCase2Id())) {
                continue;
            }

            if (pair.getPairingScore() >= 0.7) {
                RegressionSetRecommendation set = new RegressionSetRecommendation();
                set.setSetId(UUID.randomUUID());
                set.setTestCaseIds(List.of(pair.getTestCase1Id(), pair.getTestCase2Id()));
                set.setTestCaseTitles(List.of(pair.getTestCase1Title(), pair.getTestCase2Title()));
                set.setReason(String.join(", ", pair.getPairingReasons()));
                set.setPriority(calculateSetPriority(pair));
                sets.add(set);

                usedTestCases.add(pair.getTestCase1Id());
                usedTestCases.add(pair.getTestCase2Id());
            }
        }

        return sets.stream().limit(10).collect(Collectors.toList());
    }

    private String calculateSetPriority(TestCasePair pair) {
        if (pair.getPairingScore() >= 0.8) return "HIGH";
        if (pair.getPairingScore() >= 0.6) return "MEDIUM";
        return "LOW";
    }

    @lombok.Data
    public static class TestCasePair {
        private UUID testCase1Id;
        private String testCase1Title;
        private UUID testCase2Id;
        private String testCase2Title;
        private String pairingType;
        private double pairingScore;
        private List<String> pairingReasons;
        private double confidence;
    }

    @lombok.Data
    public static class RegressionSetRecommendation {
        private UUID setId;
        private List<UUID> testCaseIds;
        private List<String> testCaseTitles;
        private String reason;
        private String priority;
    }
}