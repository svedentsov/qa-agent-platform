package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.domain.Artifact;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRunEvent;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidationResult;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactGoldenDatasetDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactGoldenEvaluationDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactGoldenValidationExpectationDto;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunEventRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRunRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidationResultRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ArtifactGoldenEvaluationService {

    private static final double QUALITY_SCORE_TOLERANCE = 0.01d;

    private final ArtifactRunRepository runRepository;
    private final ArtifactRepository artifactRepository;
    private final ArtifactValidationResultRepository validationResultRepository;
    private final ArtifactRunEventRepository runEventRepository;
    private final ArtifactGoldenDatasetCatalogService datasetCatalogService;
    private final ArtifactJsonMapper jsonMapper;

    public Flux<ArtifactGoldenDatasetDto> listDatasets() {
        return datasetCatalogService.listDatasets();
    }

    public Mono<ArtifactGoldenEvaluationDto> evaluateRun(UUID runId, String datasetId) {
        if (runId == null) {
            return Mono.error(new IllegalArgumentException("runId is required."));
        }
        return runRepository.findById(runId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Artifact run not found: " + runId)))
                .flatMap(run -> Mono.zip(
                                artifactRepository.findFirstByRunIdOrderByCreatedAtDesc(runId)
                                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Artifact not found for run: " + runId))),
                                validationResultRepository.findByRunIdOrderByCreatedAtAsc(runId).collectList()
                        )
                        .flatMap(tuple -> datasetFor(run, datasetId)
                                .map(dataset -> evaluate(run, tuple.getT1(), tuple.getT2(), dataset))))
                .flatMap(evaluation -> saveEvaluationEvent(evaluation).thenReturn(evaluation));
    }

    private Mono<ArtifactGoldenDatasetDto> datasetFor(ArtifactRun run, String datasetId) {
        List<ArtifactGoldenDatasetDto> datasets = datasetCatalogService.loadDatasets();
        return datasets.stream()
                .filter(dataset -> hasText(datasetId)
                        ? equalsIgnoreCase(dataset.id(), datasetId.trim())
                        : equalsIgnoreCase(dataset.artifactType(), run.getArtifactType()))
                .findFirst()
                .map(Mono::just)
                .orElseGet(() -> Mono.error(new ResourceNotFoundException(
                        "Golden dataset not found for artifactType=" + defaultString(run.getArtifactType())
                                + ", datasetId=" + defaultString(datasetId))));
    }

    private ArtifactGoldenEvaluationDto evaluate(
            ArtifactRun run,
            Artifact artifact,
            List<ArtifactValidationResult> validationResults,
            ArtifactGoldenDatasetDto dataset) {

        PayloadEvaluation payload = evaluatePayload(dataset.expectedPayload(), jsonMapper.toMap(artifact.getPayloadJson()));
        MarkdownEvaluation markdown = evaluateMarkdown(dataset.expectedMarkdownContains(), artifact.getRenderedMarkdown());
        ValidationEvaluation validation = evaluateValidation(dataset.expectedValidationResults(), validationResults);
        QualityEvaluation quality = evaluateQuality(dataset.expectedRun(), run);

        double score = round2(payload.score() * 0.4d
                + markdown.coverage() * 0.25d
                + validation.coverage() * 0.25d
                + quality.score() * 0.1d);
        String verdict = verdict(score, payload, markdown, validation, quality);
        List<String> recommendations = recommendations(payload, markdown, validation, quality);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("expectedPayloadKeys", payload.expectedCount());
        summary.put("matchedPayloadKeys", payload.matchedCount());
        summary.put("expectedMarkdownFragments", markdown.expectedCount());
        summary.put("matchedMarkdownFragments", markdown.matchedCount());
        summary.put("expectedValidationResults", validation.expectedCount());
        summary.put("matchedValidationResults", validation.matchedCount());
        summary.put("qualityScore", quality.score());
        summary.put("goldenEvaluationVersion", "artifact-golden-eval/v1");

        return new ArtifactGoldenEvaluationDto(
                run.getId(),
                artifact.getId(),
                dataset.id(),
                dataset.name(),
                dataset.artifactType(),
                verdict,
                score,
                round2(payload.score()),
                payload.missingKeys(),
                payload.changedKeys(),
                round2(markdown.coverage()),
                markdown.missingFragments(),
                round2(validation.coverage()),
                validation.missingResults(),
                validation.changedResults(),
                quality.runStatusMatched(),
                quality.qualityStatusMatched(),
                quality.qualityScorePassed(),
                recommendations,
                summary
        );
    }

    private Mono<ArtifactRunEvent> saveEvaluationEvent(ArtifactGoldenEvaluationDto evaluation) {
        ArtifactRunEvent event = ArtifactRunEvent.builder()
                .runId(evaluation.runId())
                .stage("GOLDEN_EVALUATION")
                .status(ArtifactRunEvent.STATUS_COMPLETED)
                .message("Artifact run evaluated against a golden dataset.")
                .payloadJson(jsonMapper.toJson(Map.of(
                        "datasetId", evaluation.datasetId(),
                        "datasetName", evaluation.datasetName(),
                        "verdict", evaluation.verdict(),
                        "score", evaluation.score(),
                        "payloadMatchScore", evaluation.payloadMatchScore(),
                        "markdownCoverage", evaluation.markdownCoverage(),
                        "validationCoverage", evaluation.validationCoverage(),
                        "recommendations", evaluation.recommendations()
                )))
                .build();
        return runEventRepository.save(event);
    }

    private PayloadEvaluation evaluatePayload(Map<String, Object> expectedPayload, Map<String, Object> actualPayload) {
        Map<String, Object> expected = expectedPayload == null ? Map.of() : expectedPayload;
        Map<String, Object> actual = actualPayload == null ? Map.of() : actualPayload;
        List<String> missing = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        int matched = 0;
        for (Map.Entry<String, Object> entry : expected.entrySet()) {
            if (!actual.containsKey(entry.getKey())) {
                missing.add(entry.getKey());
                continue;
            }
            if (matchesExpectedSubset(entry.getValue(), actual.get(entry.getKey()))) {
                matched++;
            } else {
                changed.add(entry.getKey());
            }
        }
        double score = expected.isEmpty() ? 1.0d : matched / (double) expected.size();
        return new PayloadEvaluation(expected.size(), matched, score, missing, changed);
    }

    @SuppressWarnings("unchecked")
    private boolean matchesExpectedSubset(Object expected, Object actual) {
        if (expected instanceof Map<?, ?> expectedMap) {
            if (!(actual instanceof Map<?, ?> actualMap)) {
                return false;
            }
            Map<String, Object> actualByKey = new LinkedHashMap<>();
            actualMap.forEach((key, value) -> actualByKey.put(String.valueOf(key), value));
            for (Map.Entry<?, ?> entry : expectedMap.entrySet()) {
                String key = String.valueOf(entry.getKey());
                if (!actualByKey.containsKey(key) || !matchesExpectedSubset(entry.getValue(), actualByKey.get(key))) {
                    return false;
                }
            }
            return true;
        }
        if (expected instanceof List<?> expectedList) {
            if (!(actual instanceof List<?> actualList)) {
                return false;
            }
            if (expectedList.isEmpty()) {
                return actualList.isEmpty();
            }
            if (actualList.size() < expectedList.size()) {
                return false;
            }
            for (int index = 0; index < expectedList.size(); index++) {
                if (!matchesExpectedSubset(expectedList.get(index), actualList.get(index))) {
                    return false;
                }
            }
            return true;
        }
        return Objects.equals(expected, actual);
    }

    private MarkdownEvaluation evaluateMarkdown(List<String> expectedFragments, String actualMarkdown) {
        List<String> expected = expectedFragments == null ? List.of() : expectedFragments;
        String markdown = defaultString(actualMarkdown);
        List<String> missing = expected.stream()
                .filter(fragment -> !markdown.contains(defaultString(fragment)))
                .toList();
        int matched = expected.size() - missing.size();
        double coverage = expected.isEmpty() ? 1.0d : matched / (double) expected.size();
        return new MarkdownEvaluation(expected.size(), matched, coverage, missing);
    }

    private ValidationEvaluation evaluateValidation(
            List<ArtifactGoldenValidationExpectationDto> expectations,
            List<ArtifactValidationResult> actualResults) {

        List<ArtifactGoldenValidationExpectationDto> expected = expectations == null ? List.of() : expectations;
        Map<String, ArtifactValidationResult> actualByKey = new LinkedHashMap<>();
        for (ArtifactValidationResult result : actualResults == null ? List.<ArtifactValidationResult>of() : actualResults) {
            actualByKey.put(validationKey(result.getValidatorKey(), result.getFieldPath()), result);
        }

        List<String> missing = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        int matched = 0;
        for (ArtifactGoldenValidationExpectationDto expectation : expected) {
            String key = validationKey(expectation.validatorKey(), expectation.fieldPath());
            ArtifactValidationResult actual = actualByKey.get(key);
            if (actual == null) {
                missing.add(key);
                continue;
            }
            if (matchesValidation(expectation, actual)) {
                matched++;
            } else {
                changed.add(key);
            }
        }
        double coverage = expected.isEmpty() ? 1.0d : matched / (double) expected.size();
        return new ValidationEvaluation(expected.size(), matched, coverage, missing, changed);
    }

    private boolean matchesValidation(ArtifactGoldenValidationExpectationDto expected, ArtifactValidationResult actual) {
        return optionalEquals(expected.status(), actual.getStatus())
                && optionalEquals(expected.severity(), actual.getSeverity())
                && (expected.blocking() == null || Objects.equals(expected.blocking(), actual.getBlocking()));
    }

    private QualityEvaluation evaluateQuality(Map<String, Object> expectedRun, ArtifactRun actualRun) {
        Map<String, Object> expected = expectedRun == null ? Map.of() : expectedRun;
        Boolean runStatusMatched = matchOptionalText(expected.get("status"), actualRun.getStatus());
        Boolean qualityStatusMatched = matchOptionalText(expected.get("qualityStatus"), actualRun.getQualityStatus());
        Boolean qualityScorePassed = matchOptionalScore(expected.get("qualityScore"), actualRun.getQualityScore());
        List<Boolean> checks = new ArrayList<>();
        if (runStatusMatched != null) {
            checks.add(runStatusMatched);
        }
        if (qualityStatusMatched != null) {
            checks.add(qualityStatusMatched);
        }
        if (qualityScorePassed != null) {
            checks.add(qualityScorePassed);
        }
        double score = checks.isEmpty()
                ? 1.0d
                : checks.stream().filter(Boolean::booleanValue).count() / (double) checks.size();
        return new QualityEvaluation(score, runStatusMatched, qualityStatusMatched, qualityScorePassed);
    }

    private String verdict(
            double score,
            PayloadEvaluation payload,
            MarkdownEvaluation markdown,
            ValidationEvaluation validation,
            QualityEvaluation quality) {

        boolean exactEnough = payload.missingKeys().isEmpty()
                && payload.changedKeys().isEmpty()
                && markdown.missingFragments().isEmpty()
                && validation.missingResults().isEmpty()
                && validation.changedResults().isEmpty()
                && !Boolean.FALSE.equals(quality.runStatusMatched())
                && !Boolean.FALSE.equals(quality.qualityStatusMatched())
                && !Boolean.FALSE.equals(quality.qualityScorePassed());
        if (score >= 0.95d && exactEnough) {
            return "PASS";
        }
        if (score >= 0.8d && validation.coverage() >= 0.8d) {
            return "REQUIRES_REVIEW";
        }
        return "FAIL";
    }

    private List<String> recommendations(
            PayloadEvaluation payload,
            MarkdownEvaluation markdown,
            ValidationEvaluation validation,
            QualityEvaluation quality) {

        List<String> recommendations = new ArrayList<>();
        if (!payload.missingKeys().isEmpty()) {
            recommendations.add("Fill missing payload keys: " + String.join(", ", payload.missingKeys()));
        }
        if (!payload.changedKeys().isEmpty()) {
            recommendations.add("Review changed payload keys against golden expectations: " + String.join(", ", payload.changedKeys()));
        }
        if (!markdown.missingFragments().isEmpty()) {
            recommendations.add("Restore expected markdown evidence fragments.");
        }
        if (!validation.missingResults().isEmpty() || !validation.changedResults().isEmpty()) {
            recommendations.add("Review validator results before promoting this run.");
        }
        if (Boolean.FALSE.equals(quality.runStatusMatched()) || Boolean.FALSE.equals(quality.qualityStatusMatched())
                || Boolean.FALSE.equals(quality.qualityScorePassed())) {
            recommendations.add("Run quality status or score is below the golden threshold.");
        }
        if (recommendations.isEmpty()) {
            recommendations.add("Golden evaluation passed; candidate is eligible for regression promotion.");
        }
        return recommendations;
    }

    private String validationKey(String validatorKey, String fieldPath) {
        return defaultString(validatorKey) + ":" + defaultString(fieldPath);
    }

    private boolean optionalEquals(String expected, String actual) {
        return !hasText(expected) || equalsIgnoreCase(expected, actual);
    }

    private Boolean matchOptionalText(Object expected, String actual) {
        if (expected == null || !hasText(String.valueOf(expected))) {
            return null;
        }
        return equalsIgnoreCase(String.valueOf(expected), actual);
    }

    private Boolean matchOptionalScore(Object expected, Double actual) {
        if (expected == null) {
            return null;
        }
        double threshold;
        try {
            threshold = Double.parseDouble(String.valueOf(expected));
        } catch (NumberFormatException ignored) {
            return null;
        }
        return actual != null && actual + QUALITY_SCORE_TOLERANCE >= threshold;
    }

    private double round2(double value) {
        return Math.round(value * 100.0d) / 100.0d;
    }

    private boolean equalsIgnoreCase(String left, String right) {
        return left != null && right != null && left.equalsIgnoreCase(right);
    }

    private String defaultString(String value) {
        return value == null ? "" : value;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record PayloadEvaluation(
            int expectedCount,
            int matchedCount,
            double score,
            List<String> missingKeys,
            List<String> changedKeys
    ) {
    }

    private record MarkdownEvaluation(
            int expectedCount,
            int matchedCount,
            double coverage,
            List<String> missingFragments
    ) {
    }

    private record ValidationEvaluation(
            int expectedCount,
            int matchedCount,
            double coverage,
            List<String> missingResults,
            List<String> changedResults
    ) {
    }

    private record QualityEvaluation(
            double score,
            Boolean runStatusMatched,
            Boolean qualityStatusMatched,
            Boolean qualityScorePassed
    ) {
    }
}
