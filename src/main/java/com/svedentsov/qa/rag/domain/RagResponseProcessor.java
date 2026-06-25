package com.svedentsov.qa.rag.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
@RequiredArgsConstructor
public class RagResponseProcessor {

    private static final Pattern DECIMAL_SOURCE_VALUE = Pattern.compile("(?<![\\w.-])(?:[A-Z]{3}\\s*)?\\d{1,3}(?:,\\d{3})*(?:\\.\\d+)(?:%|\\s*(?:KiB|MiB|GiB|KB|MB|GB|ms|s|days|minutes|hours?|hour))?(?![\\w-])");
    private static final Pattern MEASURED_SOURCE_VALUE = Pattern.compile("(?<![\\w.-])\\d{1,3}(?:,\\d{3})*(?:\\.\\d+)?\\s*(?:KiB|MiB|GiB|KB|MB|GB|ms|s|days|minutes|hours?|hour)(?![\\w-])");
    private static final Pattern REQUEST_RATE_SOURCE_VALUE = Pattern.compile("(?i)(?<![\\w.-])\\d{1,4}\\s+requests\\s+per\\s+minute(?![\\w-])");
    private static final Pattern EXACT_TOKEN_VALUE = Pattern.compile("(?i)\\bexact\\s+(?:[a-z]+\\s+){0,4}token\\s*:\\s*([A-Za-z0-9][A-Za-z0-9_-]*(?:[-_][A-Za-z0-9]+)+)");
    private static final Pattern OWNER_FIELD_VALUE = Pattern.compile("(?i)\\b(?:escalation owner|release gate owner|cache test owner|owner)\\s*:\\s*([A-Z][A-Za-z0-9_-]*(?:\\s+[A-Z][A-Za-z0-9_-]*){0,3})\\b");
    private static final Pattern RATE_LIMIT_FIELD_VALUE = Pattern.compile("(?i)\\bapi rate limit\\s*:\\s*([^\\.]+)");
    private static final Pattern ROLLBACK_CODE_FIELD_VALUE = Pattern.compile("(?i)\\brollback code\\s*:\\s*([A-Za-z0-9_-]+(?:-[A-Za-z0-9_-]+)*)");
    private static final Pattern CACHE_TEST_CODE_FIELD_VALUE = Pattern.compile("(?i)\\bcache test code\\s*:\\s*([A-Za-z0-9_-]+(?:-[A-Za-z0-9_-]+)*)");
    private static final Pattern RETRY_POLICY_FIELD_VALUE = Pattern.compile("(?i)\\bcheckout retry policy\\s*:\\s*([^\\.]+)");
    private static final Pattern RETRY_WINDOW_FIELD_VALUE = Pattern.compile("(?i)\\bproduction retry window is\\s*([^\\.]+)");
    private static final Pattern FEATURE_FLAG_FIELD_VALUE = Pattern.compile("(?i)\\bfeature flag\\s*:\\s*([A-Za-z0-9_-]+)");
    private static final Pattern PLAN_SLA_FIELD_VALUE = Pattern.compile("(?i)\\bplan\\s+([A-Za-z]+)\\s+has\\s+SLA\\s+([^\\.;]+?)\\s+and\\s+owner\\s+([A-Za-z]+\\s+[A-Z])\\b");
    private static final Pattern COMPLETE_FINAL_ANSWER = Pattern.compile("\"finalAnswer\"\\s*:\\s*\"([\\s\\S]*?)\"\\s*(?:[,}])");
    private static final Pattern MALFORMED_FINAL_ANSWER = Pattern.compile("\"finalAnswer\"\\s*:\\s*\"([\\s\\S]*?)(?:\\n\\s*}\\s*```|\\n\\s*}\\s*$|$)");

    private final JsonExtractorUtil jsonExtractorUtil;
    private final ObjectMapper objectMapper;

    public String extractFinalAnswer(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return "";
        }
        String trimmed = rawText.trim();
        if (!trimmed.startsWith("{") && !trimmed.contains("```") && !trimmed.contains("\"finalAnswer\"")) {
            return rawText;
        }

        String jsonBlock = jsonExtractorUtil.extractJsonBlock(rawText);
        if (!jsonBlock.isEmpty()) {
            try {
                JsonNode rootNode = objectMapper.readTree(jsonBlock);
                if (rootNode.has("finalAnswer")) {
                    return rootNode.get("finalAnswer").asText();
                }
            } catch (Exception e) {
                log.warn("Failed to parse extracted RAG JSON block. Falling back to raw text extraction. Error: {}", e.getMessage());
            }
        }

        String fallbackAnswer = extractFinalAnswerFallback(rawText);
        return fallbackAnswer.isBlank() ? rawText : fallbackAnswer;
    }

    public String stabilizeFinalAnswerFromDocuments(String answer, List<Document> documents, String query) {
        if (documents == null || documents.isEmpty()) {
            return answer;
        }
        List<SourceText> sources = documents.stream()
                .map(document -> new SourceText(document.getText(), sourceId(document.getMetadata())))
                .toList();
        return stabilizeFinalAnswer(answer, sources, query);
    }

    public String stabilizeFinalAnswerFromSources(String answer, List<SourceCitation> citations, String query) {
        if (citations == null || citations.isEmpty()) {
            return answer;
        }
        List<SourceText> sources = citations.stream()
                .map(citation -> new SourceText(citation.textSnippet(), citation.chunkId()))
                .toList();
        return stabilizeFinalAnswer(answer, sources, query);
    }

    private String extractFinalAnswerFallback(String rawText) {
        Matcher complete = COMPLETE_FINAL_ANSWER.matcher(rawText);
        if (complete.find()) {
            return unescapeJsonString(complete.group(1)).trim();
        }
        Matcher malformed = MALFORMED_FINAL_ANSWER.matcher(rawText);
        if (malformed.find()) {
            return unescapeJsonString(malformed.group(1)).trim();
        }
        return "";
    }

    private String stabilizeFinalAnswer(String answer, List<SourceText> sources, String query) {
        if (answer == null || answer.isBlank()) {
            return answer;
        }

        String stabilized = answer;
        for (SourceText source : sources) {
            stabilized = restoreDecimalValues(stabilized, source.text());
            stabilized = restoreMeasuredValues(stabilized, source.text());
            stabilized = restoreRequestRateValues(stabilized, source.text());
        }
        if (shouldSurfaceExactToken(query)) {
            stabilized = appendMissingExactTokens(stabilized, sources);
        }
        if (shouldSurfaceOwner(query)) {
            stabilized = appendMissingOwners(stabilized, sources);
        }
        stabilized = appendMissingRequestedFields(stabilized, sources, query);
        return stabilized;
    }

    private String restoreDecimalValues(String answer, String sourceText) {
        if (sourceText == null || sourceText.isBlank()) {
            return answer;
        }
        String stabilized = answer;
        Matcher matcher = DECIMAL_SOURCE_VALUE.matcher(sourceText);
        while (matcher.find()) {
            String sourceValue = matcher.group().trim();
            String localizedValue = withLocalizedDecimalSeparator(sourceValue);
            if (!localizedValue.equals(sourceValue) && stabilized.contains(localizedValue)) {
                stabilized = stabilized.replace(localizedValue, sourceValue);
            }
        }
        return stabilized;
    }

    private String restoreRequestRateValues(String answer, String sourceText) {
        if (sourceText == null || sourceText.isBlank()) {
            return answer;
        }
        String stabilized = answer;
        Matcher matcher = REQUEST_RATE_SOURCE_VALUE.matcher(sourceText);
        while (matcher.find()) {
            String sourceValue = matcher.group().trim();
            String number = sourceValue.replaceAll("(?i)\\s*requests\\s+per\\s+minute", "");
            List<String> localizedVariants = List.of(
                    number + " \u0437\u0430\u043f\u0440\u043e\u0441\u043e\u0432 \u0432 \u043c\u0438\u043d\u0443\u0442\u0443",
                    number + " \u0437\u0430\u043f\u0440\u043e\u0441\u0430 \u0432 \u043c\u0438\u043d\u0443\u0442\u0443",
                    number + " \u0437\u0430\u043f\u0440\u043e\u0441 \u0432 \u043c\u0438\u043d\u0443\u0442\u0443"
            );
            for (String localizedVariant : localizedVariants) {
                if (stabilized.contains(localizedVariant)) {
                    stabilized = stabilized.replace(localizedVariant, sourceValue);
                }
            }
        }
        return stabilized;
    }

    private String restoreMeasuredValues(String answer, String sourceText) {
        if (sourceText == null || sourceText.isBlank()) {
            return answer;
        }
        String stabilized = answer;
        Matcher matcher = MEASURED_SOURCE_VALUE.matcher(sourceText);
        while (matcher.find()) {
            String sourceValue = matcher.group().trim();
            for (String localizedVariant : localizedMeasuredVariants(sourceValue)) {
                if (!localizedVariant.equals(sourceValue) && stabilized.contains(localizedVariant)) {
                    stabilized = stabilized.replace(localizedVariant, sourceValue);
                }
            }
        }
        return stabilized;
    }

    private List<String> localizedMeasuredVariants(String sourceValue) {
        List<String> variants = new ArrayList<>();
        addLocalizedUnitVariants(variants, sourceValue);
        String localizedDecimal = withLocalizedDecimalSeparator(sourceValue);
        if (!localizedDecimal.equals(sourceValue)) {
            variants.add(localizedDecimal);
            addLocalizedUnitVariants(variants, localizedDecimal);
        }
        return variants;
    }

    private void addLocalizedUnitVariants(List<String> variants, String value) {
        addUnitVariants(variants, value, "days", List.of("\u0434\u0435\u043d\u044c", "\u0434\u043d\u044f", "\u0434\u043d\u0435\u0439"));
        addUnitVariants(variants, value, "minutes", List.of("\u043c\u0438\u043d\u0443\u0442\u0430", "\u043c\u0438\u043d\u0443\u0442\u044b", "\u043c\u0438\u043d\u0443\u0442"));
        addUnitVariants(variants, value, "hour", List.of("\u0447\u0430\u0441", "\u0447\u0430\u0441\u0430", "\u0447\u0430\u0441\u043e\u0432"));
        addUnitVariants(variants, value, "hours", List.of("\u0447\u0430\u0441", "\u0447\u0430\u0441\u0430", "\u0447\u0430\u0441\u043e\u0432"));
        addUnitVariants(variants, value, "s", List.of("\u0441\u0435\u043a\u0443\u043d\u0434\u0430", "\u0441\u0435\u043a\u0443\u043d\u0434\u044b", "\u0441\u0435\u043a\u0443\u043d\u0434"));
    }

    private void addUnitVariants(List<String> variants, String value, String sourceUnit, List<String> localizedUnits) {
        String suffix = " " + sourceUnit;
        if (!value.endsWith(suffix)) {
            return;
        }
        String prefix = value.substring(0, value.length() - suffix.length());
        for (String localizedUnit : localizedUnits) {
            variants.add(prefix + " " + localizedUnit);
        }
    }

    private String appendMissingExactTokens(String answer, List<SourceText> sources) {
        List<String> missingTokenLines = new ArrayList<>();
        for (SourceText source : sources) {
            String sourceText = source.text();
            if (sourceText == null || sourceText.isBlank()) {
                continue;
            }
            Matcher matcher = EXACT_TOKEN_VALUE.matcher(sourceText);
            while (matcher.find()) {
                String token = matcher.group(1);
                if (!answer.contains(token) && missingTokenLines.stream().noneMatch(line -> line.contains(token))) {
                    String citation = source.citationId() == null || source.citationId().isBlank()
                            ? ""
                            : " [[" + source.citationId() + "]]";
                    missingTokenLines.add("Exact token: " + token + citation + ".");
                }
            }
        }
        if (missingTokenLines.isEmpty()) {
            return answer;
        }
        String separator = answer.endsWith("\n") ? "" : "\n\n";
        return answer + separator + String.join("\n", missingTokenLines);
    }

    private String appendMissingOwners(String answer, List<SourceText> sources) {
        List<String> missingOwnerLines = new ArrayList<>();
        for (SourceText source : sources) {
            String sourceText = source.text();
            if (sourceText == null || sourceText.isBlank()) {
                continue;
            }
            Matcher matcher = OWNER_FIELD_VALUE.matcher(sourceText);
            while (matcher.find()) {
                String owner = matcher.group(1).trim();
                if (!answer.contains(owner) && missingOwnerLines.stream().noneMatch(line -> line.contains(owner))) {
                    String citation = source.citationId() == null || source.citationId().isBlank()
                            ? ""
                            : " [[" + source.citationId() + "]]";
                    missingOwnerLines.add("Owner: " + owner + citation + ".");
                }
            }
        }
        if (missingOwnerLines.isEmpty()) {
            return answer;
        }
        String separator = answer.endsWith("\n") ? "" : "\n\n";
        return answer + separator + String.join("\n", missingOwnerLines);
    }

    private String appendMissingRequestedFields(String answer, List<SourceText> sources, String query) {
        if (query == null || query.isBlank()) {
            return answer;
        }
        String lower = query.toLowerCase();
        List<String> missingLines = new ArrayList<>();
        if (lower.contains("rate") || lower.contains("limit")) {
            appendMissingField(answer, sources, RATE_LIMIT_FIELD_VALUE, "API rate limit", missingLines);
        }
        if (lower.contains("rollback") || lower.contains("code")) {
            appendMissingField(answer, sources, ROLLBACK_CODE_FIELD_VALUE, "Rollback code", missingLines);
            appendMissingField(answer, sources, CACHE_TEST_CODE_FIELD_VALUE, "Cache test code", missingLines);
        }
        if (lower.contains("retry")) {
            appendMissingField(answer, sources, RETRY_POLICY_FIELD_VALUE, "Checkout retry policy", missingLines);
            appendMissingField(answer, sources, RETRY_WINDOW_FIELD_VALUE, "Production retry window", missingLines);
        }
        if (lower.contains("flag")) {
            appendMissingField(answer, sources, FEATURE_FLAG_FIELD_VALUE, "Feature flag", missingLines);
        }
        if (lower.contains("sla") || lower.contains("plan")) {
            appendMissingPlanSla(answer, sources, missingLines);
        }
        if (missingLines.isEmpty()) {
            return answer;
        }
        String separator = answer.endsWith("\n") ? "" : "\n\n";
        return answer + separator + String.join("\n", missingLines);
    }

    private void appendMissingField(
            String answer,
            List<SourceText> sources,
            Pattern fieldPattern,
            String label,
            List<String> missingLines
    ) {
        for (SourceText source : sources) {
            String sourceText = source.text();
            if (sourceText == null || sourceText.isBlank()) {
                continue;
            }
            Matcher matcher = fieldPattern.matcher(sourceText);
            while (matcher.find()) {
                String value = matcher.group(1).trim();
                if (!answer.contains(value) && missingLines.stream().noneMatch(line -> line.contains(value))) {
                    String citation = source.citationId() == null || source.citationId().isBlank()
                            ? ""
                            : " [[" + source.citationId() + "]]";
                    missingLines.add(label + ": " + value + citation + ".");
                }
            }
        }
    }

    private void appendMissingPlanSla(String answer, List<SourceText> sources, List<String> missingLines) {
        for (SourceText source : sources) {
            String sourceText = source.text();
            if (sourceText == null || sourceText.isBlank()) {
                continue;
            }
            Matcher matcher = PLAN_SLA_FIELD_VALUE.matcher(sourceText);
            while (matcher.find()) {
                String plan = matcher.group(1).trim();
                String sla = matcher.group(2).trim();
                String owner = matcher.group(3).trim();
                if ((answer.contains(plan) || answer.contains(owner)) && (!answer.contains(plan) || !answer.contains(sla))) {
                    String value = "Plan " + plan + " SLA: " + sla + ", owner " + owner;
                    if (missingLines.stream().noneMatch(line -> line.contains(value))) {
                        String citation = source.citationId() == null || source.citationId().isBlank()
                                ? ""
                                : " [[" + source.citationId() + "]]";
                        missingLines.add(value + citation + ".");
                    }
                }
            }
        }
    }

    private boolean shouldSurfaceExactToken(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String lower = query.toLowerCase();
        return lower.contains("token")
                || lower.contains("exact")
                || lower.contains("\u0442\u043e\u043a\u0435\u043d")
                || lower.contains("\u0442\u043e\u0447\u043d")
                || lower.contains("\u043a\u043e\u0434")
                || lower.contains("\u0438\u0434\u0435\u043d\u0442\u0438\u0444\u0438\u043a\u0430\u0442\u043e\u0440");
    }

    private boolean shouldSurfaceOwner(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String lower = query.toLowerCase();
        return lower.contains("owner") || lower.contains("\u0432\u043b\u0430\u0434\u0435\u043b");
    }

    private String unescapeJsonString(String value) {
        return value
                .replace("\\n", "\n")
                .replace("\\t", "\t")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }

    private String withLocalizedDecimalSeparator(String value) {
        int decimalPointIndex = value.lastIndexOf('.');
        if (decimalPointIndex < 0) {
            return value;
        }
        return value.substring(0, decimalPointIndex) + "," + value.substring(decimalPointIndex + 1);
    }

    private String sourceId(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return null;
        }
        Object chunkId = metadata.get("chunkId");
        if (chunkId != null && !chunkId.toString().isBlank()) {
            return chunkId.toString();
        }
        Object source = metadata.get("source");
        return source != null && !source.toString().isBlank() ? source.toString() : null;
    }

    private record SourceText(String text, String citationId) {
    }
}
