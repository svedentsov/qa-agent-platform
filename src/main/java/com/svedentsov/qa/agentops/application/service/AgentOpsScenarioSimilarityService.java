package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsGeneratedScenario;
import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsScenarioSimilarityLink;
import com.svedentsov.qa.agentops.domain.scenariogenerator.repository.AgentOpsScenarioSimilarityLinkRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsScenarioSimilarityService {

    private static final BigDecimal DUPLICATE_THRESHOLD = new BigDecimal("0.35");

    private final AgentOpsScenarioSimilarityLinkRepository similarityLinkRepository;

    public SimilaritySummary evaluate(
            AgentOpsScenarioGenerationCandidate candidate,
            List<AgentOpsGeneratedScenario> generatedScenarios,
            List<AgentOpsPackageScenario> packageScenarios
    ) {
        List<SimilarityCandidate> similarities = new ArrayList<>();
        String candidateText = candidateText(candidate);
        Set<String> candidateTokens = tokens(candidateText);

        for (AgentOpsGeneratedScenario scenario : safeList(generatedScenarios)) {
            String scenarioText = String.join(" ",
                    safeText(scenario.getTitle()),
                    safeText(scenario.getDescription()),
                    safeText(scenario.getScenarioType())
            );
            BigDecimal score = score(candidateTokens, candidate.title(), scenarioText, scenario.getTitle());
            if (score.compareTo(DUPLICATE_THRESHOLD) >= 0) {
                similarities.add(SimilarityCandidate.builder()
                        .similarScenarioId(scenario.getId())
                        .score(score)
                        .reason("Семантически похожие название, тип проверки или теги")
                        .build());
            }
        }

        for (AgentOpsPackageScenario scenario : safeList(packageScenarios)) {
            String scenarioText = String.join(" ",
                    safeText(scenario.getName()),
                    safeText(scenario.getDescription()),
                    safeText(scenario.getCode())
            );
            BigDecimal score = score(candidateTokens, candidate.title(), scenarioText, scenario.getName());
            if (score.compareTo(DUPLICATE_THRESHOLD) >= 0) {
                similarities.add(SimilarityCandidate.builder()
                        .similarPackageScenarioId(scenario.getId())
                        .score(score)
                        .reason("Семантически похож на опубликованный сценарий пакета")
                        .build());
            }
        }

        List<SimilarityCandidate> top = similarities.stream()
                .sorted(Comparator.comparing(SimilarityCandidate::score).reversed())
                .limit(5)
                .toList();
        BigDecimal maxScore = top.stream()
                .map(SimilarityCandidate::score)
                .findFirst()
                .orElse(BigDecimal.ZERO)
                .setScale(4, RoundingMode.HALF_UP);
        return new SimilaritySummary(maxScore, top.size(), top);
    }

    public Mono<List<AgentOpsScenarioSimilarityLink>> saveLinks(UUID scenarioId, SimilaritySummary summary) {
        if (scenarioId == null || summary == null || summary.items().isEmpty()) {
            return Mono.just(List.of());
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return Flux.fromIterable(summary.items())
                .map(item -> AgentOpsScenarioSimilarityLink.builder()
                        .id(UUID.randomUUID())
                        .scenarioId(scenarioId)
                        .similarScenarioId(item.similarScenarioId())
                        .similarPackageScenarioId(item.similarPackageScenarioId())
                        .similarityScore(item.score())
                        .reason(item.reason())
                        .createdAt(now)
                        .build())
                .concatMap(similarityLinkRepository::save)
                .collectList();
    }

    private BigDecimal score(Set<String> candidateTokens, String candidateTitle, String targetText, String targetTitle) {
        Set<String> targetTokens = tokens(targetText);
        BigDecimal tokenScore = jaccard(candidateTokens, targetTokens);
        BigDecimal titleScore = titleSimilarity(candidateTitle, targetTitle);
        BigDecimal semanticScore = charNgramDice(candidateTitle + " " + String.join(" ", candidateTokens), targetTitle + " " + targetText);
        BigDecimal containmentScore = containment(candidateTokens, targetTokens);
        return tokenScore.multiply(new BigDecimal("0.42"))
                .add(titleScore.multiply(new BigDecimal("0.28")))
                .add(semanticScore.multiply(new BigDecimal("0.20")))
                .add(containmentScore.multiply(new BigDecimal("0.10")))
                .min(BigDecimal.ONE)
                .setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal jaccard(Set<String> left, Set<String> right) {
        if (left.isEmpty() || right.isEmpty()) {
            return BigDecimal.ZERO;
        }
        Set<String> intersection = new LinkedHashSet<>(left);
        intersection.retainAll(right);
        Set<String> union = new LinkedHashSet<>(left);
        union.addAll(right);
        return BigDecimal.valueOf(intersection.size())
                .divide(BigDecimal.valueOf(union.size()), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal titleSimilarity(String left, String right) {
        String a = normalize(left);
        String b = normalize(right);
        if (a.isEmpty() || b.isEmpty()) {
            return BigDecimal.ZERO;
        }
        if (a.equals(b)) {
            return BigDecimal.ONE;
        }
        int distance = levenshtein(a, b);
        int max = Math.max(a.length(), b.length());
        return BigDecimal.ONE.subtract(BigDecimal.valueOf(distance)
                        .divide(BigDecimal.valueOf(max), 6, RoundingMode.HALF_UP))
                .max(BigDecimal.ZERO);
    }

    private BigDecimal containment(Set<String> left, Set<String> right) {
        if (left.isEmpty() || right.isEmpty()) {
            return BigDecimal.ZERO;
        }
        Set<String> intersection = new LinkedHashSet<>(left);
        intersection.retainAll(right);
        int smaller = Math.min(left.size(), right.size());
        return BigDecimal.valueOf(intersection.size())
                .divide(BigDecimal.valueOf(smaller), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal charNgramDice(String left, String right) {
        Set<String> leftNgrams = charNgrams(left);
        Set<String> rightNgrams = charNgrams(right);
        if (leftNgrams.isEmpty() || rightNgrams.isEmpty()) {
            return BigDecimal.ZERO;
        }
        Set<String> intersection = new LinkedHashSet<>(leftNgrams);
        intersection.retainAll(rightNgrams);
        return BigDecimal.valueOf(2L * intersection.size())
                .divide(BigDecimal.valueOf(leftNgrams.size() + rightNgrams.size()), 6, RoundingMode.HALF_UP);
    }

    private Set<String> charNgrams(String value) {
        String normalized = normalize(value).replaceAll("[^\\p{L}\\p{N}]+", " ");
        if (normalized.length() < 3) {
            return normalized.isBlank() ? Set.of() : Set.of(normalized);
        }
        Set<String> result = new LinkedHashSet<>();
        for (int index = 0; index <= normalized.length() - 3; index++) {
            String ngram = normalized.substring(index, index + 3);
            if (!ngram.isBlank()) {
                result.add(ngram);
            }
        }
        return result;
    }

    private int levenshtein(String left, String right) {
        int[] costs = new int[right.length() + 1];
        for (int j = 0; j < costs.length; j++) {
            costs[j] = j;
        }
        for (int i = 1; i <= left.length(); i++) {
            costs[0] = i;
            int previous = i - 1;
            for (int j = 1; j <= right.length(); j++) {
                int current = costs[j];
                costs[j] = Math.min(
                        Math.min(costs[j] + 1, costs[j - 1] + 1),
                        previous + (left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1)
                );
                previous = current;
            }
        }
        return costs[right.length()];
    }

    private Set<String> tokens(String value) {
        String normalized = normalize(value);
        if (normalized.isBlank()) {
            return Set.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String token : normalized.split("[^\\p{L}\\p{N}]+")) {
            if (token.length() >= 3) {
                result.add(token);
            }
        }
        return result;
    }

    private String candidateText(AgentOpsScenarioGenerationCandidate candidate) {
        if (candidate == null) {
            return "";
        }
        return String.join(" ",
                safeText(candidate.title()),
                safeText(candidate.description()),
                safeText(candidate.scenarioType()),
                String.join(" ", safeList(candidate.tags())),
                String.join(" ", safeList(candidate.riskTags()))
        );
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        return normalized.trim();
    }

    private String safeText(String value) {
        return value == null ? "" : value;
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values.stream().filter(Objects::nonNull).toList();
    }

    @Builder
    public record SimilarityCandidate(
            UUID similarScenarioId,
            UUID similarPackageScenarioId,
            BigDecimal score,
            String reason
    ) {
    }

    public record SimilaritySummary(
            BigDecimal maxScore,
            int duplicateCount,
            List<SimilarityCandidate> items
    ) {
    }
}
