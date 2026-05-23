package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ClaimGroundingEvaluationService {

    private static final Pattern TOKEN_PATTERN = Pattern.compile("[\\p{L}\\p{N}]{3,}");
    private static final Set<String> STOP_WORDS = Set.of(
            "это", "как", "или", "для", "при", "что", "если", "так", "его", "еще", "уже", "над", "под",
            "the", "and", "for", "with", "that", "this", "are", "was", "were", "from", "into", "than"
    );
    private static final Set<String> NEGATION_MARKERS = Set.of(
            "не", "нет", "нельзя", "запрещ", "отсутств", "невозмож", "not", "no", "never", "without", "forbidden"
    );

    public ClaimGroundingResult evaluate(RagAnswer answer, List<SourceCitation> citations, List<Document> documents) {
        String answerText = answer == null ? null : answer.answer();
        List<String> claims = splitClaims(answerText);
        List<GroundingSource> sources = sources(citations, documents);
        List<ClaimGroundingDecision> decisions = new ArrayList<>();
        for (int index = 0; index < claims.size(); index++) {
            decisions.add(evaluateClaim(index + 1, claims.get(index), sources));
        }
        return new ClaimGroundingResult(decisions, summarize(decisions));
    }

    private ClaimGroundingDecision evaluateClaim(int index, String claim, List<GroundingSource> sources) {
        Set<String> claimTokens = tokens(claim);
        Match bestMatch = sources.stream()
                .map(source -> new Match(source, lexicalCoverage(claimTokens, tokens(source.snippet()))))
                .max((left, right) -> Double.compare(left.score(), right.score()))
                .orElse(null);
        GroundingSource source = bestMatch == null ? null : bestMatch.source();
        double coverage = bestMatch == null ? 0.0 : bestMatch.score() * 100.0;
        boolean contradiction = source != null
                && coverage >= 35.0
                && hasNegation(claim) != hasNegation(source.snippet());
        String status;
        if (contradiction) {
            status = "contradicted";
        } else if (coverage >= 58.0) {
            status = "supported";
        } else if (coverage >= 24.0) {
            status = "partial";
        } else {
            status = "unsupported";
        }

        return ClaimGroundingDecision.builder()
                .claimIndex(index)
                .claimText(claim)
                .relationStatus(status)
                .coveragePercent(percent(coverage))
                .confidencePercent(percent(confidence(status, coverage)))
                .hallucinationRiskPercent(percent(hallucinationRisk(status, coverage)))
                .supportStrength(supportStrength(status, coverage))
                .conflictRisk(conflictRisk(status))
                .primarySource(source)
                .matchedSnippet(source == null ? null : source.snippet())
                .unsupportedReason(reason(status, coverage))
                .metadata(metadata(status, coverage, source))
                .build();
    }

    private ClaimGroundingSummary summarize(List<ClaimGroundingDecision> decisions) {
        int total = decisions.size();
        int supported = count(decisions, "supported");
        int partial = count(decisions, "partial");
        int unsupported = count(decisions, "unsupported");
        int contradicted = count(decisions, "contradicted");
        double denominator = Math.max(1, total);
        double citationCoverage = decisions.stream().filter(decision -> decision.primarySource() != null).count() / denominator * 100.0;
        double groundingAccuracy = (supported + partial * 0.5) / denominator * 100.0;
        double unsupportedRate = (unsupported + contradicted) / denominator * 100.0;
        double consistency = decisions.stream()
                .mapToDouble(decision -> switch (decision.conflictRisk()) {
                    case "high" -> 55.0;
                    case "medium" -> 78.0;
                    default -> 96.0;
                })
                .average()
                .orElse(100.0);
        return new ClaimGroundingSummary(
                total,
                supported,
                partial,
                unsupported,
                contradicted,
                percent(citationCoverage),
                percent(groundingAccuracy),
                percent(unsupportedRate),
                percent(consistency)
        );
    }

    private List<String> splitClaims(String answer) {
        if (answer == null || answer.isBlank()) {
            return List.of();
        }
        String normalized = answer
                .replace("\r", "\n")
                .replace("•", ". ")
                .replace(";", ". ");
        String[] parts = normalized.split("(?<=[.!?])\\s+|\\n+");
        List<String> claims = new ArrayList<>();
        for (String part : parts) {
            String claim = part.replaceFirst("^[-*\\d.)\\s]+", "").trim();
            if (claim.length() >= 20) {
                claims.add(trimSentence(claim));
            }
        }
        if (claims.isEmpty() && normalized.trim().length() >= 12) {
            claims.add(trimSentence(normalized.trim()));
        }
        return claims;
    }

    private List<GroundingSource> sources(List<SourceCitation> citations, List<Document> documents) {
        List<GroundingSource> result = new ArrayList<>();
        List<SourceCitation> safeCitations = citations == null ? List.of() : citations;
        for (int index = 0; index < safeCitations.size(); index++) {
            SourceCitation citation = safeCitations.get(index);
            result.add(new GroundingSource(
                    index + 1,
                    citation.sourceName(),
                    citation.textSnippet(),
                    citation.chunkId(),
                    citation.similarityScore(),
                    citation.metadata() == null ? Map.of() : citation.metadata()
            ));
        }
        if (!result.isEmpty()) {
            return result;
        }
        List<Document> safeDocuments = documents == null ? List.of() : documents;
        for (int index = 0; index < safeDocuments.size(); index++) {
            Document document = safeDocuments.get(index);
            Map<String, Object> metadata = document.getMetadata() == null ? Map.of() : new LinkedHashMap<>(document.getMetadata());
            result.add(new GroundingSource(
                    index + 1,
                    firstNonBlank(asText(metadata.get("sourceName")), asText(metadata.get("fileName")), "Документ " + (index + 1)),
                    document.getText(),
                    firstNonBlank(asText(metadata.get("chunkId")), asText(metadata.get("id"))),
                    number(metadata.get("score")),
                    metadata
            ));
        }
        return result;
    }

    private double lexicalCoverage(Set<String> claimTokens, Set<String> sourceTokens) {
        if (claimTokens.isEmpty() || sourceTokens.isEmpty()) {
            return 0.0;
        }
        int overlap = 0;
        for (String token : claimTokens) {
            if (sourceTokens.contains(token)) {
                overlap++;
            }
        }
        double claimCoverage = overlap / (double) claimTokens.size();
        double sourceCoverage = overlap / (double) Math.min(Math.max(1, sourceTokens.size()), Math.max(1, claimTokens.size() * 3));
        return Math.min(1.0, claimCoverage * 0.78 + sourceCoverage * 0.22);
    }

    private Set<String> tokens(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        Set<String> result = new HashSet<>();
        Matcher matcher = TOKEN_PATTERN.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String token = matcher.group();
            if (!STOP_WORDS.contains(token)) {
                result.add(token);
            }
        }
        return result;
    }

    private boolean hasNegation(String text) {
        String normalized = text == null ? "" : text.toLowerCase(Locale.ROOT);
        return NEGATION_MARKERS.stream().anyMatch(normalized::contains);
    }

    private String supportStrength(String status, double coverage) {
        if ("supported".equals(status) && coverage >= 70.0) {
            return "strong";
        }
        if ("partial".equals(status) || coverage >= 35.0) {
            return "medium";
        }
        if ("unsupported".equals(status) || "contradicted".equals(status)) {
            return "weak";
        }
        return "none";
    }

    private String conflictRisk(String status) {
        return switch (status) {
            case "contradicted" -> "high";
            case "partial" -> "medium";
            default -> "low";
        };
    }

    private String reason(String status, double coverage) {
        return switch (status) {
            case "supported" -> null;
            case "partial" -> "Найдено частичное совпадение с источником: " + Math.round(coverage) + "%.";
            case "contradicted" -> "Источник совпадает по теме, но содержит противоположную модальность/отрицание.";
            default -> "Не найден источник с достаточным лексическим покрытием утверждения.";
        };
    }

    private double confidence(String status, double coverage) {
        return switch (status) {
            case "supported" -> Math.max(coverage, 72.0);
            case "partial" -> Math.min(72.0, Math.max(coverage, 45.0));
            case "contradicted" -> Math.min(90.0, Math.max(coverage + 12.0, 60.0));
            case "unsupported" -> Math.max(35.0, 100.0 - coverage);
            default -> Math.min(coverage, 40.0);
        };
    }

    private double hallucinationRisk(String status, double coverage) {
        double missingCoverage = 100.0 - coverage;
        double risk = switch (status) {
            case "supported" -> missingCoverage * 0.18;
            case "partial" -> 22.0 + missingCoverage * 0.35;
            case "unsupported" -> 55.0 + missingCoverage * 0.35;
            case "contradicted" -> 75.0 + missingCoverage * 0.15;
            default -> 40.0 + missingCoverage * 0.25;
        };
        return Math.max(0.0, Math.min(100.0, risk));
    }

    private Map<String, Object> metadata(String status, double coverage, GroundingSource source) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("evaluator", "claim_grounding_deterministic");
        metadata.put("relationStatus", status);
        metadata.put("matchScore", percent(coverage));
        metadata.put("confidencePercent", percent(confidence(status, coverage)));
        metadata.put("hallucinationRiskPercent", percent(hallucinationRisk(status, coverage)));
        metadata.put("coverageReason", coverage >= 58.0
                ? "Достаточное лексическое покрытие утверждения цитатой."
                : "Покрытие утверждения цитатой ниже целевого порога.");
        metadata.put("supportReason", reason(status, coverage));
        metadata.put("conflictReason", "contradicted".equals(status)
                ? "В утверждении и источнике обнаружена разная отрицательная модальность."
                : "Явного противоречия по отрицанию не обнаружено.");
        if (source != null) {
            metadata.put("sourceRank", source.rank());
            metadata.put("sourceName", source.sourceName());
            metadata.put("chunkId", source.chunkId());
            metadata.put("similarityScore", source.similarityScore());
        }
        return metadata;
    }

    private int count(List<ClaimGroundingDecision> decisions, String status) {
        return (int) decisions.stream()
                .filter(decision -> status.equals(decision.relationStatus()))
                .count();
    }

    private BigDecimal percent(double value) {
        return BigDecimal.valueOf(Math.max(0.0, Math.min(100.0, value))).setScale(2, RoundingMode.HALF_UP);
    }

    private String trimSentence(String value) {
        String trimmed = value.trim();
        return trimmed.length() <= 500 ? trimmed : trimmed.substring(0, 500) + "...";
    }

    private String asText(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private Float number(Object value) {
        if (value instanceof Number number) {
            return number.floatValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Float.parseFloat(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private record Match(GroundingSource source, double score) {
    }

    public record GroundingSource(
            int rank,
            String sourceName,
            String snippet,
            String chunkId,
            Float similarityScore,
            Map<String, Object> metadata
    ) {
    }

    @lombok.Builder
    public record ClaimGroundingDecision(
            int claimIndex,
            String claimText,
            String relationStatus,
            BigDecimal coveragePercent,
            BigDecimal confidencePercent,
            BigDecimal hallucinationRiskPercent,
            String supportStrength,
            String conflictRisk,
            GroundingSource primarySource,
            String matchedSnippet,
            String unsupportedReason,
            Map<String, Object> metadata
    ) {
    }

    public record ClaimGroundingSummary(
            int claimCount,
            int supportedClaimCount,
            int partialClaimCount,
            int unsupportedClaimCount,
            int contradictedClaimCount,
            BigDecimal citationCoverage,
            BigDecimal groundingAccuracy,
            BigDecimal unsupportedClaimRate,
            BigDecimal crossSourceConsistency
    ) {
    }

    public record ClaimGroundingResult(
            List<ClaimGroundingDecision> decisions,
            ClaimGroundingSummary summary
    ) {
    }
}
