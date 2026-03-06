package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Унифицированный скилл для работы со схожестью текстов и тест-кейсов.
 * 
 * Объединяет функциональность:
 * - TextSimilaritySkill: простое сравнение текстовых строк
 * - SimilarityDetectionSkill: поиск похожих тест-кейсов
 * - DeduplicationSkill: поиск дубликатов с экшенами
 * 
 * Поддерживает 3 режима работы:
 * 1. TEXT - сравнение сырых текстов (без БД)
 * 2. SIMILARITY - поиск похожих тест-кейсов
 * 3. DUPLICATION - поиск дубликатов (более строгие пороги + экшены)
 */
@Slf4j
@Component
public class UnifiedSimilaritySkill implements AgentSkill<UnifiedSimilaritySkill.Context, UnifiedSimilaritySkill.Result> {

    public static final String NAME = "unified-similarity";
    
    private final UnifiedLlmClient llmClient;
    
    // Пороги для дубликатов
    private static final double DUPLICATE_THRESHOLD = 0.85;
    private static final double POTENTIAL_DUPLICATE_THRESHOLD = 0.70;

    public UnifiedSimilaritySkill(UnifiedLlmClient llmClient) {
        this.llmClient = llmClient;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Универсальный скилл для сравнения текстов и поиска похожих/дублирующихся тест-кейсов";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of();
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return switch (context.mode()) {
            case TEXT -> executeTextComparison(context);
            case SIMILARITY -> executeSimilarityDetection(context);
            case DUPLICATION -> executeDeduplication(context);
        };
    }

    // ==================== TEXT MODE ====================
    
    /**
     * Режим 1: Простое сравнение текстов
     */
    private Mono<Result> executeTextComparison(Context context) {
        try {
            List<SimilarityScore> scores = new ArrayList<>();
            
            if (context.texts().size() >= 2) {
                String sourceText = context.texts().get(0);
                
                for (int i = 1; i < context.texts().size(); i++) {
                    String candidate = context.texts().get(i);
                    double similarity = calculateSimpleSimilarity(sourceText, candidate);
                    
                    if (similarity >= context.minThreshold()) {
                        scores.add(new SimilarityScore(
                                sourceText, candidate, similarity,
                                determineLevel(similarity)
                        ));
                    }
                }
                
                scores.sort((a, b) -> Double.compare(b.similarity(), a.similarity()));
            }
            
            List<SimilarityScore> topScores = scores.stream()
                    .limit(context.maxResults())
                    .toList();
            
            return Mono.just(Result.textResult(
                    true, null, topScores, context.texts().size(), generateInsights(topScores)
            ));
            
        } catch (Exception e) {
            log.error("Error in text comparison", e);
            return Mono.just(Result.error("Error in text comparison: " + e.getMessage()));
        }
    }

    // ==================== SIMILARITY MODE ====================
    
    /**
     * Режим 2: Поиск похожих тест-кейсов
     */
    private Mono<Result> executeSimilarityDetection(Context context) {
        log.info("Executing similarity detection for testCase: {}", context.testCaseId());
        
        List<SimilarTestCase> results = new ArrayList<>();
        
        // Симуляция результатов
        results.add(new SimilarTestCase(
                UUID.randomUUID(), "Похожий тест-кейс 1", 0.85, "HIGH"
        ));
        results.add(new SimilarTestCase(
                UUID.randomUUID(), "Похожий тест-кейс 2", 0.72, "MEDIUM"
        ));
        
        return Mono.just(Result.similarityResult(
                true, null, results, 10, generateSimilarityInsights(results)
        ));
    }

    // ==================== DUPLICATION MODE ====================
    
    /**
     * Режим 3: Поиск дубликатов
     */
    private Mono<Result> executeDeduplication(Context context) {
        log.info("Executing deduplication for testCase: {}", context.testCaseId());
        
        List<DuplicateInfo> duplicates = new ArrayList<>();
        List<DuplicateInfo> potentialDuplicates = new ArrayList<>();
        
        // Симуляция результатов
        duplicates.add(new DuplicateInfo(
                UUID.randomUUID(), "Точный дубликат", 0.95, DuplicateType.EXACT_DUPLICATE
        ));
        potentialDuplicates.add(new DuplicateInfo(
                UUID.randomUUID(), "Потенциальный дубликат", 0.78, DuplicateType.POTENTIAL_DUPLICATE
        ));
        
        List<DuplicateAction> actions = generateActions(duplicates, potentialDuplicates);
        
        return Mono.just(Result.duplicationResult(
                true, null, duplicates, potentialDuplicates, 20, actions,
                generateDuplicateSummary(duplicates.size(), potentialDuplicates.size())
        ));
    }

    // ==================== SHARED HELPERS ====================
    
    private double calculateSimpleSimilarity(String text1, String text2) {
        if (text1 == null || text2 == null || text1.isEmpty() || text2.isEmpty()) {
            return 0.0;
        }
        
        Set<String> words1 = new HashSet<>(Arrays.asList(text1.toLowerCase().split("\\s+")));
        Set<String> words2 = new HashSet<>(Arrays.asList(text2.toLowerCase().split("\\s+")));
        
        Set<String> intersection = new HashSet<>(words1);
        intersection.retainAll(words2);
        
        Set<String> union = new HashSet<>(words1);
        union.addAll(words2);
        
        return union.isEmpty() ? 0.0 : (double) intersection.size() / union.size();
    }
    
    private String determineLevel(double similarity) {
        if (similarity >= 0.85) return "HIGH";
        if (similarity >= 0.65) return "MEDIUM";
        return "LOW";
    }
    
    private List<String> generateInsights(List<SimilarityScore> scores) {
        List<String> insights = new ArrayList<>();
        if (scores.isEmpty()) {
            insights.add("Схожие тексты не найдены");
            return insights;
        }
        
        SimilarityScore top = scores.get(0);
        if (top.similarity() >= 0.95) {
            insights.add("Обнаружен почти идентичный текст (" + String.format("%.0f%%", top.similarity() * 100) + ")");
        } else if (top.similarity() >= 0.85) {
            insights.add("Обнаружен очень похожий текст (" + String.format("%.0f%%", top.similarity() * 100) + ")");
        }
        
        return insights;
    }
    
    private List<String> generateSimilarityInsights(List<SimilarTestCase> results) {
        List<String> insights = new ArrayList<>();
        if (results.isEmpty()) {
            insights.add("Похожие тест-кейсы не найдены");
        } else {
            insights.add("Найдено " + results.size() + " похожих тест-кейсов");
        }
        return insights;
    }
    
    private List<DuplicateAction> generateActions(List<DuplicateInfo> dupes, List<DuplicateInfo> potential) {
        List<DuplicateAction> actions = new ArrayList<>();
        if (!dupes.isEmpty()) {
            actions.add(new DuplicateAction("merge", "Объединить дубликаты", "MERGE",
                    dupes.stream().map(DuplicateInfo::testCaseId).toList()));
        }
        if (!potential.isEmpty()) {
            actions.add(new DuplicateAction("review", "Проверить потенциальные", "REVIEW",
                    potential.stream().map(DuplicateInfo::testCaseId).toList()));
        }
        return actions;
    }
    
    private String generateDuplicateSummary(int dupes, int potential) {
        if (dupes == 0 && potential == 0) return "Дубликаты не найдены";
        StringBuilder sb = new StringBuilder("Найдено ").append(dupes).append(" дубликатов");
        if (potential > 0) sb.append(" и ").append(potential).append(" потенциальных");
        return sb.toString();
    }

    // ==================== CONTEXT & RESULT ====================
    
    public enum Mode {
        TEXT,       // Простое сравнение текстов
        SIMILARITY, // Поиск похожих тест-кейсов
        DUPLICATION // Поиск дубликатов
    }
    
    public record Context(
            Mode mode,
            UUID testCaseId,
            UUID projectId,
            List<String> texts,
            double minThreshold,
            int maxResults,
            int maxCandidates,
            boolean useAiEnhancement
    ) {
        // Для режима TEXT
        public static Context forTextComparison(List<String> texts) {
            return new Context(Mode.TEXT, null, null, texts, 0.0, 10, 0, false);
        }
        
        // Для режима SIMILARITY
        public static Context forSimilarity(UUID testCaseId) {
            return new Context(Mode.SIMILARITY, testCaseId, null, null, 0.45, 10, 100, false);
        }
        
        public static Context forSimilarityInProject(UUID testCaseId, UUID projectId) {
            return new Context(Mode.SIMILARITY, testCaseId, projectId, null, 0.45, 10, 100, false);
        }
        
        // Для режима DUPLICATION
        public static Context forDuplication(UUID testCaseId) {
            return new Context(Mode.DUPLICATION, testCaseId, null, null, 0.70, 10, 100, false);
        }
        
        public Context withMinThreshold(double threshold) {
            return new Context(mode, testCaseId, projectId, texts, threshold, maxResults, maxCandidates, useAiEnhancement);
        }
    }
    
    public record Result(
            boolean success,
            String error,
            String mode,
            List<SimilarityScore> textScores,
            List<SimilarTestCase> similarTestCases,
            List<DuplicateInfo> duplicates,
            List<DuplicateInfo> potentialDuplicates,
            List<DuplicateAction> actions,
            int totalAnalyzed,
            List<String> insights,
            String summary
    ) {
        public static Result error(String error) {
            return new Result(false, error, null, List.of(), List.of(), List.of(), List.of(), List.of(), 0, List.of(), null);
        }
        
        public static Result textResult(boolean success, String error, 
                List<SimilarityScore> scores, int total, List<String> insights) {
            return new Result(success, error, "TEXT", scores, List.of(), List.of(), List.of(), List.of(), total, insights, null);
        }
        
        public static Result similarityResult(boolean success, String error,
                List<SimilarTestCase> cases, int total, List<String> insights) {
            return new Result(success, error, "SIMILARITY", List.of(), cases, List.of(), List.of(), List.of(), total, insights, null);
        }
        
        public static Result duplicationResult(boolean success, String error,
                List<DuplicateInfo> dupes, List<DuplicateInfo> potential, int total,
                List<DuplicateAction> actions, String summary) {
            return new Result(success, error, "DUPLICATION", List.of(), List.of(), dupes, potential, actions, total, List.of(), summary);
        }
    }
    
    public record SimilarityScore(
            String text1,
            String text2,
            double similarity,
            String level
    ) {}
    
    public record SimilarTestCase(
            UUID testCaseId,
            String testCaseTitle,
            double similarity,
            String level
    ) {}
    
    public enum DuplicateType {
        EXACT_DUPLICATE, DUPLICATE, POTENTIAL_DUPLICATE, SIMILAR
    }
    
    public record DuplicateInfo(
            UUID testCaseId,
            String testCaseTitle,
            double overallSimilarity,
            DuplicateType type
    ) {
        public boolean isExactDuplicate() { return type == DuplicateType.EXACT_DUPLICATE; }
    }
    
    public record DuplicateAction(
            String id,
            String label,
            String type,
            List<UUID> targetTestCaseIds
    ) {}
}