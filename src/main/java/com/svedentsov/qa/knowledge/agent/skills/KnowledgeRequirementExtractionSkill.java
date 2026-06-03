package com.svedentsov.qa.knowledge.agent.skills;

import com.svedentsov.qa.knowledge.agent.model.RequirementFragment;
import com.svedentsov.qa.shared.llm.ModelCapability;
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

@Slf4j
@Component
@RequiredArgsConstructor
public class KnowledgeRequirementExtractionSkill {

    public static final String NAME = "knowledge-requirement-extraction-skill";
    private static final String TEMPLATE_NAME = "knowledge-requirement-extraction-prompt";
    private static final int MAX_DOCUMENT_CHARS_PER_LLM_CALL = 12_000;
    private static final int CHUNK_OVERLAP_CHARS = 800;
    private static final int MAX_OUTPUT_TOKENS = 4096;

    private final UnifiedLlmClient llmClient;
    private final JsonExtractorUtil jsonExtractorUtil;

    public Mono<Result> execute(Context context) {
        List<DocumentChunk> chunks = splitDocumentContent(context.documentContent());
        return Flux.fromIterable(chunks)
                .concatMap(chunk -> extractChunk(context, chunk))
                .collectList()
                .map(this::mergeChunkResults);
    }

    private Mono<ChunkResult> extractChunk(Context context, DocumentChunk chunk) {
        long startedAt = System.currentTimeMillis();
        return llmClient.callWithTemplateForJsonWithTokenUsage(
                        TEMPLATE_NAME,
                        buildTemplateParams(context, chunk),
                        ModelCapability.BALANCED,
                        MAX_OUTPUT_TOKENS)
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
                        log.warn("Could not parse requirement fragments for chunk {}/{}: {}",
                                chunk.index(), chunk.total(), e.getMessage());
                        return new ChunkResult(
                                List.of(),
                                "Chunk " + chunk.index() + ": " + e.getMessage(),
                                response.promptTokens(),
                                response.completionTokens(),
                                System.currentTimeMillis() - startedAt
                        );
                    }
                })
                .onErrorResume(error -> Mono.just(new ChunkResult(
                        List.of(),
                        "Chunk " + chunk.index() + ": " + error.getMessage(),
                        0,
                        0,
                        System.currentTimeMillis() - startedAt
                )));
    }

    private Map<String, Object> buildTemplateParams(Context context, DocumentChunk chunk) {
        Map<String, Object> params = new HashMap<>();
        params.put("documentTitle", chunk.total() > 1
                ? context.documentTitle() + " (chunk " + chunk.index() + " of " + chunk.total() + ")"
                : context.documentTitle());
        params.put("documentContent", chunk.content());
        params.put("chunkIndex", chunk.index());
        params.put("chunkTotal", chunk.total());
        return params;
    }

    private List<RequirementFragment> parseFragments(String response, DocumentChunk chunk) {
        String json = jsonExtractorUtil.extractJsonBlock(response);
        if (json.isBlank()) {
            throw new IllegalArgumentException("LLM response does not contain valid JSON");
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

        return new RequirementFragment(
                null,
                title.trim(),
                content.trim(),
                normalizeEnum(extractString(raw, "requirementType", "type", "category"), "FUNCTIONAL"),
                normalizeEnum(extractString(raw, "priority"), "MEDIUM"),
                parseConfidence(raw.get("confidence")),
                extractString(raw, "classificationReason", "classification_reason", "rationale", "reason"),
                extractString(raw, "sourceSnippet", "source_snippet", "snippet"),
                defaultString(extractString(raw, "sourcePath", "source_path", "path"), "chunk-" + chunk.index()),
                0,
                extractTags(raw.get("tags")),
                null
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
            String hash = sha256(normalizeForHash(fragment.content()));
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

    private List<DocumentChunk> splitDocumentContent(String content) {
        String safeContent = content == null ? "" : content;
        if (safeContent.length() <= MAX_DOCUMENT_CHARS_PER_LLM_CALL) {
            return List.of(new DocumentChunk(safeContent, 1, 1));
        }

        List<String> rawChunks = new ArrayList<>();
        int start = 0;
        while (start < safeContent.length()) {
            int hardEnd = Math.min(start + MAX_DOCUMENT_CHARS_PER_LLM_CALL, safeContent.length());
            int end = chooseChunkEnd(safeContent, start, hardEnd);
            rawChunks.add(safeContent.substring(start, end).trim());
            if (end >= safeContent.length()) {
                break;
            }
            start = Math.max(end - CHUNK_OVERLAP_CHARS, start + 1);
        }

        List<DocumentChunk> chunks = new ArrayList<>();
        for (int i = 0; i < rawChunks.size(); i++) {
            chunks.add(new DocumentChunk(rawChunks.get(i), i + 1, rawChunks.size()));
        }
        return chunks;
    }

    private int chooseChunkEnd(String content, int start, int hardEnd) {
        if (hardEnd >= content.length()) {
            return hardEnd;
        }
        int minEnd = start + (MAX_DOCUMENT_CHARS_PER_LLM_CALL / 2);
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
            throw new IllegalStateException("SHA-256 algorithm is not available", e);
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
            String documentContent
    ) {
    }

    public record Result(
            List<RequirementFragment> fragments,
            List<String> errors,
            long inputTokens,
            long outputTokens,
            long llmDurationMs
    ) {
    }
}
