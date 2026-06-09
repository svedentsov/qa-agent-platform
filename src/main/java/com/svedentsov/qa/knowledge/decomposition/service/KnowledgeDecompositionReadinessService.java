package com.svedentsov.qa.knowledge.decomposition.service;

import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragment;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionAgentEvaluationSummaryDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionGoldenDatasetDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionGoldenDatasetEvaluationDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionPerformanceGuardrailsDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionQualitySummaryDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionQualityVerdictDto;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class KnowledgeDecompositionReadinessService {

    private final KnowledgeDecompositionGoldenDatasetCatalogService goldenDatasetCatalogService;

    public KnowledgeDecompositionQualityVerdictDto verdict(
            KnowledgeDecompositionQualitySummaryDto quality,
            List<KnowledgeAnalysisFragment> fragments) {

        List<String> actions = new ArrayList<>();
        int accepted = quality.reviewAcceptedCount() == null ? 0 : quality.reviewAcceptedCount();
        int total = quality.totalFragments();
        boolean hasAccepted = accepted > 0;
        boolean hasBlockingIssues = quality.blockingIssues() != null && !quality.blockingIssues().isEmpty();
        boolean readyForDrafts = hasAccepted
                && quality.averageTestability() >= 0.62
                && quality.citationIntegrity() >= 0.75
                && !KnowledgeDecompositionRun.QUALITY_FAIL.equals(quality.qualityStatus());
        boolean readyForPersist = hasAccepted
                && total > 0
                && quality.needsChangesCount() == 0
                && quality.reviewPendingCount() == 0
                && !hasBlockingIssues
                && quality.citationIntegrity() >= 0.90;

        if (quality.reviewPendingCount() > 0) {
            actions.add("Завершить ревью pending-фрагментов перед сохранением.");
        }
        if (quality.needsChangesCount() > 0) {
            actions.add("Исправить фрагменты со статусом NEEDS_CHANGES.");
        }
        if (quality.missingCitationCount() > 0) {
            actions.add("Добавить sourcePath/sourceSnippet для фрагментов без трассировки.");
        }
        if (quality.duplicateRate() > 0.08) {
            actions.add("Объединить или отклонить вероятные дубликаты.");
        }
        if (quality.lowTestabilityCount() > 0) {
            actions.add("Уточнить входные данные и ожидаемые результаты для низкотестируемых фрагментов.");
        }
        if (quality.categoryValidationIssueCount() != null && quality.categoryValidationIssueCount() > 0) {
            actions.add("Заполнить обязательные поля category payload перед сохранением.");
        }
        if (quality.missingCategoryCount() != null && quality.missingCategoryCount() > 0) {
            actions.add("Назначить категорию всем фрагментам без categoryKey.");
        }
        if (quality.recommendations() != null) {
            actions.addAll(quality.recommendations());
        }
        if (!hasAccepted) {
            actions.add("Принять минимум один тестируемый фрагмент для генерации тест-кейсов.");
        }

        String readiness;
        String message;
        if (readyForPersist) {
            readiness = "READY_FOR_TEST_DESIGN";
            message = "Декомпозиция готова к сохранению и генерации тест-кейсов.";
        } else if (readyForDrafts) {
            readiness = "READY_WITH_WARNINGS";
            message = "Можно генерировать черновики, но перед сохранением нужны правки ревью/трассировки.";
        } else if (total > 0 && !KnowledgeDecompositionRun.QUALITY_FAIL.equals(quality.qualityStatus())) {
            readiness = "NEEDS_HUMAN_REVIEW";
            message = "Результат требует ручного ревью перед генерацией тест-кейсов.";
        } else {
            readiness = "BLOCKED";
            message = "Декомпозиция пока не готова к использованию как источник тест-дизайна.";
        }

        return new KnowledgeDecompositionQualityVerdictDto(
                readiness,
                message,
                readyForDrafts,
                readyForPersist,
                actions.stream().distinct().toList()
        );
    }

    public KnowledgeDecompositionPerformanceGuardrailsDto performanceGuardrails(
            int sourceCharacters,
            List<KnowledgeAnalysisFragment> fragments) {

        int actualFragments = fragments == null ? 0 : fragments.size();
        int maxRecommendedFragments = sourceCharacters >= 100_000 ? 320 : sourceCharacters >= 50_000 ? 240 : 180;
        int recommendedMaxSectionChars = sourceCharacters >= 100_000 ? 6500 : sourceCharacters >= 50_000 ? 7500 : 9000;
        boolean largeDocument = sourceCharacters >= 100_000;
        boolean exceedsFragmentLimit = actualFragments > maxRecommendedFragments;
        boolean resumeRecommended = largeDocument || actualFragments > 120;

        List<String> warnings = new ArrayList<>();
        if (largeDocument) {
            warnings.add("Документ 100k+ символов: рекомендуется chunking, прогресс по этапам и возможность resume.");
        }
        if (exceedsFragmentLimit) {
            warnings.add("Количество фрагментов выше рекомендуемого лимита: проверьте гранулярность и merge-кандидаты.");
        }
        if (actualFragments == 0) {
            warnings.add("Фрагменты не найдены: повторите preview с другими настройками или включите структурный fallback.");
        }

        return new KnowledgeDecompositionPerformanceGuardrailsDto(
                sourceCharacters,
                actualFragments,
                maxRecommendedFragments,
                recommendedMaxSectionChars,
                largeDocument,
                exceedsFragmentLimit,
                resumeRecommended,
                warnings
        );
    }

    public KnowledgeDecompositionAgentEvaluationSummaryDto agentEvaluation(List<KnowledgeAnalysisFragment> fragments) {
        List<AgentSpec> specs = List.of(
                new AgentSpec("workflowExtractionSpecialist", "Процессы", fragment -> type(fragment).contains("WORKFLOW")),
                new AgentSpec("eventContractSpecialist", "События", fragment -> type(fragment).contains("EVENT") || type(fragment).contains("INTEGRATION")),
                new AgentSpec("apiContractSpecialist", "API", fragment -> "API_CONTRACT".equals(type(fragment))),
                new AgentSpec("configurationSpecialist", "Конфиги", fragment -> "CONFIGURATION".equals(type(fragment))),
                new AgentSpec("dataContractSpecialist", "Данные", fragment -> "DATA_CONTRACT".equals(type(fragment)) || "TEST_DATA".equals(type(fragment))),
                new AgentSpec("openQuestionDetector", "Открытые вопросы", fragment -> "OPEN_QUESTION".equals(type(fragment))),
                new AgentSpec("sourceCitationVerifier", "Цитирование", fragment -> !hasText(fragment.getSourceSnippet()) && !hasText(fragment.getSourcePath())),
                new AgentSpec("fragmentDeduplicationSpecialist", "Дедупликация", fragment -> hasText(fragment.getContentHash()))
        );

        List<KnowledgeDecompositionAgentEvaluationSummaryDto.AgentEvaluationRow> rows = specs.stream()
                .map(spec -> evaluateAgent(spec, fragments))
                .toList();

        List<String> recommendations = rows.stream()
                .filter(row -> "WATCH".equals(row.verdict()) || "REVIEW".equals(row.verdict()))
                .map(row -> row.agentName() + ": проверить качество сигналов и пороги настроек.")
                .toList();

        return new KnowledgeDecompositionAgentEvaluationSummaryDto(rows, recommendations);
    }

    public KnowledgeDecompositionGoldenDatasetEvaluationDto goldenEvaluation(
            String sourceText,
            KnowledgeDecompositionQualitySummaryDto quality,
            List<KnowledgeAnalysisFragment> fragments) {

        List<KnowledgeDecompositionGoldenDatasetDto> datasets = goldenDatasetCatalogService.loadDatasets();
        KnowledgeDecompositionGoldenDatasetDto matched = datasets.stream()
                .filter(dataset -> sourceMatches(sourceText, dataset.documentPattern()))
                .findFirst()
                .orElse(datasets.stream().findFirst().orElse(null));

        if (matched == null) {
            return new KnowledgeDecompositionGoldenDatasetEvaluationDto(
                    null,
                    null,
                    0.0,
                    List.of(),
                    0.0,
                    List.of(),
                    false,
                    false,
                    List.of("Эталонные наборы не настроены.")
            );
        }

        Set<String> actualTypes = fragments.stream()
                .map(this::type)
                .filter(type -> !type.isBlank())
                .collect(Collectors.toSet());
        List<String> expectedTypes = safeList(matched.expectedFragmentTypes());
        List<String> missing = expectedTypes.stream()
                .filter(expected -> !actualTypes.contains(expected))
                .toList();
        double expectedTypeCoverage = expectedTypes.isEmpty()
                ? 0.0
                : rounded((double) (expectedTypes.size() - missing.size()) / expectedTypes.size());
        Set<String> expectedCategories = safeList(matched.expectedCategoryKeys()).stream()
                .filter(this::hasText)
                .collect(Collectors.toSet());
        Set<String> actualCategories = fragments.stream()
                .map(KnowledgeAnalysisFragment::getCategoryKey)
                .filter(this::hasText)
                .collect(Collectors.toSet());
        List<String> missingCategories = expectedCategories.stream()
                .filter(expected -> !actualCategories.contains(expected))
                .sorted()
                .toList();
        double expectedCategoryCoverage = expectedCategories.isEmpty()
                ? 0.0
                : rounded((double) (expectedCategories.size() - missingCategories.size()) / expectedCategories.size());
        long traceable = fragments.stream()
                .filter(fragment -> hasText(fragment.getSourcePath()) || hasText(fragment.getSourceSnippet()))
                .count();
        boolean duplicatePassed = quality.duplicateRate() <= matched.maxDuplicateRate();
        boolean traceabilityPassed = traceable >= matched.minTraceableFragments();

        List<String> recommendations = new ArrayList<>();
        if (!missing.isEmpty()) {
            recommendations.add("Эталонные типы не найдены: " + String.join(", ", missing));
        }
        if (!missingCategories.isEmpty()) {
            recommendations.add("Эталонные категории не найдены: " + String.join(", ", missingCategories));
        }
        if (!duplicatePassed) {
            recommendations.add("Доля дубликатов выше эталонного порога.");
        }
        if (!traceabilityPassed) {
            recommendations.add("Недостаточно фрагментов с source traceability для эталона.");
        }

        return new KnowledgeDecompositionGoldenDatasetEvaluationDto(
                matched.id(),
                matched.name(),
                expectedTypeCoverage,
                missing,
                expectedCategoryCoverage,
                missingCategories,
                duplicatePassed,
                traceabilityPassed,
                recommendations
        );
    }

    private List<String> safeList(List<String> values) {
        return values == null ? List.of() : values;
    }

    private KnowledgeDecompositionAgentEvaluationSummaryDto.AgentEvaluationRow evaluateAgent(
            AgentSpec spec,
            List<KnowledgeAnalysisFragment> fragments) {

        List<KnowledgeAnalysisFragment> signals = fragments.stream().filter(spec.predicate()).toList();
        int lowConfidence = (int) signals.stream().filter(fragment -> score(fragment.getConfidence()) < 0.65).count();
        double averageConfidence = signals.isEmpty()
                ? 0.0
                : rounded(signals.stream().mapToDouble(fragment -> score(fragment.getConfidence())).average().orElse(0.0));
        int warningCount = (int) signals.stream()
                .filter(fragment -> score(fragment.getTestabilityScore()) < 0.55 || !hasText(fragment.getSourceSnippet()))
                .count();
        String verdict = signals.isEmpty()
                ? "NO_SIGNAL"
                : lowConfidence > Math.max(1, signals.size() / 3) ? "REVIEW"
                : warningCount > Math.max(1, signals.size() / 2) ? "WATCH"
                : "OK";

        return new KnowledgeDecompositionAgentEvaluationSummaryDto.AgentEvaluationRow(
                spec.key(),
                spec.name(),
                signals.size(),
                averageConfidence,
                lowConfidence,
                warningCount,
                verdict
        );
    }

    private boolean sourceMatches(String sourceText, String pattern) {
        if (!hasText(sourceText) || !hasText(pattern)) {
            return false;
        }
        String lower = sourceText.toLowerCase(Locale.ROOT);
        for (String token : pattern.toLowerCase(Locale.ROOT).split("\\|")) {
            if (hasText(token) && lower.contains(token.trim())) {
                return true;
            }
        }
        return false;
    }

    private String type(KnowledgeAnalysisFragment fragment) {
        return fragment.getFragmentType() == null
                ? ""
                : fragment.getFragmentType().trim().toUpperCase(Locale.ROOT);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private double score(Double value) {
        return value == null ? 0.0 : Math.max(0.0, Math.min(1.0, value));
    }

    private double rounded(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private record AgentSpec(
            String key,
            String name,
            Predicate<KnowledgeAnalysisFragment> predicate
    ) {
    }
}
