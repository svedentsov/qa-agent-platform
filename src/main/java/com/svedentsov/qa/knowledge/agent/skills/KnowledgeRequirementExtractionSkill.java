package com.svedentsov.qa.knowledge.agent.skills;

import com.svedentsov.qa.knowledge.agent.model.RequirementFragment;
import com.svedentsov.qa.knowledge.agent.catalog.KnowledgeAgentCatalog;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.LlmProvider;
import com.svedentsov.qa.shared.llm.LlmRequestOptions;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
public class KnowledgeRequirementExtractionSkill {

    public static final String NAME = "knowledge-requirement-extraction-skill";
    private static final String TEMPLATE_NAME = "knowledge-requirement-extraction-prompt";
    private static final int MAX_DOCUMENT_CHARS_PER_LLM_CALL = 12_000;
    private static final int CHUNK_OVERLAP_CHARS = 800;
    private static final int MAX_OUTPUT_TOKENS = 4096;
    private static final int FALLBACK_CONTENT_MAX_CHARS = 4_000;
    private static final int FALLBACK_SNIPPET_MAX_CHARS = 240;
    private static final Set<String> ALLOWED_FRAGMENT_TYPES = Set.of(
            "OVERVIEW",
            "FEATURE_GOAL",
            "BUSINESS_RULE",
            "WORKFLOW",
            "INTEGRATION_FLOW",
            "INTEGRATION_EVENT",
            "API_CONTRACT",
            "CONFIGURATION",
            "DATA_CONTRACT",
            "TEST_DATA",
            "DEPENDENCY",
            "NON_FUNCTIONAL_REQUIREMENT",
            "OPEN_QUESTION",
            "REFERENCE",
            "REQUIREMENT"
    );

    private final UnifiedLlmClient llmClient;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final KnowledgeAgentCatalog agentCatalog;

    public Mono<Result> execute(Context context) {
        ExtractionSettings settings = settings(context.config());
        List<DocumentChunk> chunks = splitDocumentContent(context.documentContent(), settings);
        return Flux.fromIterable(chunks)
                .concatMap(chunk -> extractChunk(context, chunk, settings))
                .collectList()
                .map(this::mergeChunkResults);
    }

    private Mono<ChunkResult> extractChunk(Context context, DocumentChunk chunk, ExtractionSettings settings) {
        long startedAt = System.currentTimeMillis();
        return callExtractionLlm(context, chunk, settings)
                .map(response -> {
                    try {
                        List<RequirementFragment> fragments = parseFragments(response.text(), chunk);
                        return new ChunkResult(
                                fragments,
                                null,
                                response.promptTokens(),
                                response.completionTokens(),
                                System.currentTimeMillis() - startedAt
                        );
                    } catch (Exception e) {
                        log.warn("Не удалось разобрать фрагменты требований для части {}/{}: {}",
                                chunk.index(), chunk.total(), e.getMessage());
                        return new ChunkResult(
                                List.of(),
                                "Фрагмент " + chunk.index() + ": " + e.getMessage(),
                                response.promptTokens(),
                                response.completionTokens(),
                                System.currentTimeMillis() - startedAt
                        );
                    }
                })
                .onErrorResume(error -> Mono.just(new ChunkResult(
                        List.of(),
                        "Фрагмент " + chunk.index() + ": " + error.getMessage(),
                        0,
                        0,
                        System.currentTimeMillis() - startedAt
                )));
    }

    private Mono<UnifiedLlmClient.TokenUsageResponse> callExtractionLlm(
            Context context,
            DocumentChunk chunk,
            ExtractionSettings settings) {

        Map<String, Object> params = buildTemplateParams(context, chunk);
        LlmRequestOptions options = llmOptions(context.config(), settings.maxOutputTokens());
        if (options.effectiveProvider() == LlmProvider.OLLAMA && !hasText(options.modelName())) {
            return llmClient.callWithTemplateForJsonWithTokenUsage(
                    TEMPLATE_NAME,
                    params,
                    ModelCapability.BALANCED,
                    settings.maxOutputTokens());
        }
        return llmClient.callWithTemplateForJsonWithTokenUsage(
                TEMPLATE_NAME,
                params,
                ModelCapability.BALANCED,
                options);
    }

    private Map<String, Object> buildTemplateParams(Context context, DocumentChunk chunk) {
        Map<String, Object> params = new HashMap<>();
        params.put("documentTitle", chunk.total() > 1
                ? context.documentTitle() + " (chunk " + chunk.index() + " of " + chunk.total() + ")"
                : context.documentTitle());
        params.put("documentContent", chunk.content());
        params.put("chunkIndex", chunk.index());
        params.put("chunkTotal", chunk.total());
        params.put("granularity", context.config().getOrDefault("granularity", "HYBRID"));
        params.put("fragmentTypes", context.config().getOrDefault("fragmentTypes", ALLOWED_FRAGMENT_TYPES));
        params.put("decompositionCategories", context.config().getOrDefault("decompositionCategories", List.of()));
        params.put("enabledAgents", agentCatalog.enabledAgentKeys(context.config()));
        params.put("agentInstructions", agentCatalog.enabledAgentInstructions(context.config()));
        return params;
    }

    private List<RequirementFragment> parseFragments(String response, DocumentChunk chunk) {
        String json = jsonExtractorUtil.extractJsonBlock(response);
        if (json.isBlank()) {
            return fallbackFragmentFromPlainText(response, chunk);
        }

        Map<String, Object> result = jsonExtractorUtil.parseToMap(json);
        List<Map<String, Object>> rawFragments = extractFragmentList(result, json);
        List<RequirementFragment> fragments = new ArrayList<>();
        for (Map<String, Object> raw : rawFragments) {
            RequirementFragment fragment = toFragment(raw, chunk);
            if (fragment != null) {
                fragments.add(fragment);
            }
        }
        return fragments;
    }

    private List<RequirementFragment> fallbackFragmentFromPlainText(String response, DocumentChunk chunk) {
        String content = normalizePlainTextResponse(response);
        if (!hasText(content)) {
            throw new IllegalArgumentException("Ответ LLM не содержит корректный JSON");
        }

        log.warn("Ответ LLM для части {}/{} не содержит JSON; результат сохранен как фрагмент для проверки",
                chunk.index(), chunk.total());
        String limitedContent = limit(content, FALLBACK_CONTENT_MAX_CHARS);
        return List.of(new RequirementFragment(
                null,
                null,
                "REQUIREMENT",
                "REQUIREMENT",
                "Неструктурированный результат декомпозиции, часть " + chunk.index(),
                limitedContent,
                "FUNCTIONAL",
                "MEDIUM",
                0.35,
                null,
                null,
                "LLM вернул неструктурированный ответ без JSON; фрагмент сохранен для ручного рассмотрения.",
                limit(firstNonEmptyLine(content), FALLBACK_SNIPPET_MAX_CHARS),
                "chunk-" + chunk.index(),
                0,
                List.of("llm-non-json-fallback"),
                null,
                Map.of(
                        "parseFallback", true,
                        "fallbackReason", "LLM_RESPONSE_WITHOUT_JSON",
                        "rawLlmResponse", limitedContent
                )
        ));
    }

    private String normalizePlainTextResponse(String response) {
        if (response == null) {
            return "";
        }
        return response
                .replaceAll("(?i)```\\s*[a-z0-9_-]*\\R?", "")
                .trim();
    }

    private List<Map<String, Object>> extractFragmentList(Map<String, Object> result, String json) {
        for (String key : List.of("fragments", "requirements", "data")) {
            Object value = result.get(key);
            if (value instanceof List<?> list) {
                return normalizeList(list);
            }
            String nested = jsonExtractorUtil.extractNestedJson(json, key);
            if (!nested.isBlank()) {
                List<Map<String, Object>> parsed = jsonExtractorUtil.parseToList(nested);
                if (!parsed.isEmpty()) {
                    return parsed;
                }
            }
        }
        if (isFragmentObject(result)) {
            return List.of(result);
        }
        return List.of();
    }

    private List<Map<String, Object>> normalizeList(List<?> rawItems) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Object raw : rawItems) {
            if (raw instanceof Map<?, ?> map) {
                Map<String, Object> item = new HashMap<>();
                map.forEach((key, value) -> item.put(String.valueOf(key), value));
                items.add(item);
            }
        }
        return items;
    }

    private boolean isFragmentObject(Map<String, Object> result) {
        return result.containsKey("title")
                && (result.containsKey("content")
                || result.containsKey("description")
                || result.containsKey("requirementText"));
    }

    private RequirementFragment toFragment(Map<String, Object> raw, DocumentChunk chunk) {
        String title = extractString(raw, "title", "name", "requirement");
        String content = extractString(raw, "content", "description", "requirementText", "text");
        if (!hasText(title) || !hasText(content)) {
            return null;
        }

        String fragmentType = normalizeFragmentType(extractString(raw, "fragmentType", "fragment_type", "analysisType", "semanticType"));
        String categoryKey = normalizeCategoryKey(extractString(raw, "categoryKey", "category_key", "artifactCategory"));
        return new RequirementFragment(
                null,
                extractString(raw, "categoryId", "category_id", "decompositionCategoryId"),
                categoryKey == null ? fragmentType : categoryKey,
                fragmentType,
                title.trim(),
                content.trim(),
                normalizeEnum(extractString(raw, "requirementType", "type", "category"), "FUNCTIONAL"),
                normalizeEnum(extractString(raw, "priority"), "MEDIUM"),
                parseConfidence(raw.get("confidence")),
                parseNullableScore(raw.get("testabilityScore")),
                parseNullableScore(raw.get("riskScore")),
                extractString(raw, "classificationReason", "classification_reason", "rationale", "reason"),
                extractString(raw, "sourceSnippet", "source_snippet", "snippet"),
                defaultString(extractString(raw, "sourcePath", "source_path", "path"), "chunk-" + chunk.index()),
                0,
                extractTags(raw.get("tags")),
                null,
                extractArtifactPayload(raw.get("artifactPayload"))
        );
    }

    private Result mergeChunkResults(List<ChunkResult> chunkResults) {
        List<RequirementFragment> fragments = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        long inputTokens = 0;
        long outputTokens = 0;
        long llmDurationMs = 0;

        for (ChunkResult result : chunkResults) {
            fragments.addAll(result.fragments());
            if (hasText(result.errorMessage())) {
                errors.add(result.errorMessage());
            }
            inputTokens += result.inputTokens();
            outputTokens += result.outputTokens();
            llmDurationMs += result.durationMs();
        }

        List<RequirementFragment> identified = new ArrayList<>();
        for (int i = 0; i < fragments.size(); i++) {
            int order = i + 1;
            RequirementFragment fragment = fragments.get(i);
            String hash = sha256(normalizeForHash(fragment.categoryKey()) + "\n" + normalizeForHash(fragment.content()));
            String fragmentId = buildFragmentId(fragment, order, hash);
            identified.add(fragment.withIdentity(order, fragmentId, hash));
        }

        return new Result(identified, errors, inputTokens, outputTokens, llmDurationMs);
    }

    private String normalizeForHash(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().replaceAll("\\s+", " ");
    }

    private String buildFragmentId(RequirementFragment fragment, int order, String hash) {
        String base = slug(hasText(fragment.sourcePath()) ? fragment.sourcePath() : fragment.title());
        if (!hasText(base)) {
            base = "requirement";
        }
        return "req-" + String.format(Locale.ROOT, "%04d", order) + "-" + base + "-" + hash.substring(0, 12);
    }

    private List<DocumentChunk> splitDocumentContent(String content, ExtractionSettings settings) {
        String safeContent = content == null ? "" : content;
        if (safeContent.length() <= settings.maxDocumentCharsPerLlmCall()) {
            return List.of(new DocumentChunk(safeContent, 1, 1));
        }

        List<String> rawChunks = new ArrayList<>();
        int start = 0;
        while (start < safeContent.length()) {
            int hardEnd = Math.min(start + settings.maxDocumentCharsPerLlmCall(), safeContent.length());
            int end = chooseChunkEnd(safeContent, start, hardEnd, settings);
            rawChunks.add(safeContent.substring(start, end).trim());
            if (end >= safeContent.length()) {
                break;
            }
            start = Math.max(end - settings.chunkOverlapChars(), start + 1);
        }

        List<DocumentChunk> chunks = new ArrayList<>();
        for (int i = 0; i < rawChunks.size(); i++) {
            chunks.add(new DocumentChunk(rawChunks.get(i), i + 1, rawChunks.size()));
        }
        return chunks;
    }

    private int chooseChunkEnd(String content, int start, int hardEnd, ExtractionSettings settings) {
        if (hardEnd >= content.length()) {
            return hardEnd;
        }
        int minEnd = start + (settings.maxDocumentCharsPerLlmCall() / 2);
        int paragraphEnd = content.lastIndexOf("\n\n", hardEnd);
        if (paragraphEnd > minEnd) {
            return paragraphEnd + 2;
        }
        int lineEnd = content.lastIndexOf('\n', hardEnd);
        if (lineEnd > minEnd) {
            return lineEnd + 1;
        }
        int sentenceEnd = content.lastIndexOf(". ", hardEnd);
        if (sentenceEnd > minEnd) {
            return sentenceEnd + 2;
        }
        return hardEnd;
    }

    private String extractString(Map<String, Object> data, String... keys) {
        for (String key : keys) {
            Object value = data.get(key);
            if (value instanceof String str && !str.isBlank()) {
                return str.trim();
            }
        }
        return null;
    }

    private String normalizeEnum(String value, String fallback) {
        if (!hasText(value)) {
            return fallback;
        }
        return value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
    }

    private String normalizeFragmentType(String value) {
        String normalized = normalizeEnum(value, "");
        return ALLOWED_FRAGMENT_TYPES.contains(normalized) ? normalized : null;
    }

    private String normalizeCategoryKey(String value) {
        String normalized = normalizeEnum(value, "");
        return hasText(normalized) ? normalized : null;
    }

    private Map<String, Object> extractArtifactPayload(Object rawPayload) {
        if (!(rawPayload instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> payload = new HashMap<>();
        map.forEach((key, value) -> payload.put(String.valueOf(key), value));
        return payload;
    }

    private double parseConfidence(Object confidence) {
        if (confidence instanceof Number number) {
            double value = number.doubleValue();
            return value > 1.0 ? value / 100.0 : value;
        }
        if (confidence instanceof String str && !str.isBlank()) {
            try {
                double value = Double.parseDouble(str.trim());
                return value > 1.0 ? value / 100.0 : value;
            } catch (NumberFormatException ignored) {
                return 0.7;
            }
        }
        return 0.7;
    }

    private Double parseNullableScore(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            double parsed = number.doubleValue();
            return Math.max(0.0, Math.min(1.0, parsed > 1.0 ? parsed / 100.0 : parsed));
        }
        if (value instanceof String str && !str.isBlank()) {
            try {
                double parsed = Double.parseDouble(str.trim());
                return Math.max(0.0, Math.min(1.0, parsed > 1.0 ? parsed / 100.0 : parsed));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private List<String> extractTags(Object rawTags) {
        if (!(rawTags instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(Objects::nonNull)
                .map(Object::toString)
                .map(String::trim)
                .filter(this::hasText)
                .distinct()
                .toList();
    }

    private String defaultString(String value, String fallback) {
        return hasText(value) ? value : fallback;
    }

    private String firstNonEmptyLine(String value) {
        if (value == null) {
            return "";
        }
        for (String line : value.split("\\R")) {
            String trimmed = line.trim();
            if (hasText(trimmed)) {
                return trimmed;
            }
        }
        return "";
    }

    private String limit(String value, int maxChars) {
        if (value == null || value.length() <= maxChars) {
            return value == null ? "" : value;
        }
        return value.substring(0, Math.max(0, maxChars)).trim();
    }

    private ExtractionSettings settings(Map<String, Object> config) {
        Map<String, Object> extraction = nestedMap(config, "extraction");
        Map<String, Object> structure = nestedMap(config, "structure");
        int maxDocumentChars = intValue(
                firstNonNull(
                        extraction.get("maxDocumentCharsPerLlmCall"),
                        extraction.get("maxChunkChars"),
                        structure.get("maxSectionChars")),
                MAX_DOCUMENT_CHARS_PER_LLM_CALL);
        int overlap = intValue(
                firstNonNull(
                        extraction.get("chunkOverlapChars"),
                        structure.get("chunkOverlapChars")),
                CHUNK_OVERLAP_CHARS);
        int maxOutputTokens = intValue(extraction.get("maxOutputTokens"), MAX_OUTPUT_TOKENS);
        return new ExtractionSettings(
                Math.max(2_000, maxDocumentChars),
                Math.max(0, Math.min(overlap, Math.max(0, maxDocumentChars / 2))),
                Math.max(512, maxOutputTokens)
        );
    }

    private LlmRequestOptions llmOptions(Map<String, Object> config, int fallbackMaxOutputTokens) {
        Map<String, Object> llm = nestedMap(config, "llm");
        LlmProvider provider = LlmProvider.from(stringValue(firstNonNull(
                llm.get("provider"),
                config == null ? null : config.get("llmProvider"),
                config == null ? null : config.get("provider"))));
        String modelName = stringValue(firstNonNull(
                llm.get("model"),
                llm.get("modelName"),
                config == null ? null : config.get("llmModel"),
                config == null ? null : config.get("model")));
        int maxOutputTokens = intValue(firstNonNull(
                        llm.get("maxOutputTokens"),
                        llm.get("max_output_tokens")),
                fallbackMaxOutputTokens);
        return new LlmRequestOptions(provider, modelName, true, false, Math.max(512, maxOutputTokens));
    }

    private Map<String, Object> nestedMap(Map<String, Object> config, String key) {
        Object value = config == null ? null : config.get(key);
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> result = new HashMap<>();
        map.forEach((itemKey, itemValue) -> result.put(String.valueOf(itemKey), itemValue));
        return result;
    }

    private Object firstNonNull(Object... values) {
        for (Object value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private int intValue(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String string && !string.isBlank()) {
            try {
                return Integer.parseInt(string.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isBlank() ? null : text;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String slug(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", "-")
                .replaceAll("(^-+|-+$)", "");
        return normalized.length() > 48 ? normalized.substring(0, 48).replaceAll("-+$", "") : normalized;
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Алгоритм SHA-256 недоступен", e);
        }
    }

    private record DocumentChunk(String content, int index, int total) {
    }

    private record ChunkResult(
            List<RequirementFragment> fragments,
            String errorMessage,
            long inputTokens,
            long outputTokens,
            long durationMs
    ) {
    }

    public record Context(
            String documentTitle,
            String documentContent,
            Map<String, Object> config
    ) {
        public Context(String documentTitle, String documentContent) {
            this(documentTitle, documentContent, Map.of());
        }
    }

    public record Result(
            List<RequirementFragment> fragments,
            List<String> errors,
            long inputTokens,
            long outputTokens,
            long llmDurationMs
    ) {
    }

    private record ExtractionSettings(
            int maxDocumentCharsPerLlmCall,
            int chunkOverlapChars,
            int maxOutputTokens
    ) {
    }
}
