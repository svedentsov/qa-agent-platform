package com.svedentsov.qa.tms.agent.skills;

import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.tms.application.service.RequirementPersistenceService;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Component
public class RequirementExtractionSkill extends AbstractSkill<RequirementExtractionSkill.Context> {

    public static final String NAME = "requirement-extraction";
    private static final String TEMPLATE_NAME = "requirement-extraction-prompt";
    private static final int MAX_DOCUMENT_CHARS_PER_LLM_CALL = 12_000;
    private static final int CHUNK_OVERLAP_CHARS = 800;
    private static final int MAX_REQUIREMENT_EXTRACTION_OUTPUT_TOKENS = 4096;

    private final RequirementPersistenceService persistenceService;

    public RequirementExtractionSkill(
            UnifiedLlmClient llmClient,
            JsonExtractorUtil jsonExtractorUtil,
            RequirementPersistenceService persistenceService) {
        super(llmClient, null, jsonExtractorUtil);
        this.persistenceService = persistenceService;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Extracts structured requirements from document text";
    }

    @Override
    public Mono<AgentSkillResult> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        log.info("Starting requirement extraction");
        log.info("Document: '{}', projectId: {}, sourceType: {}",
                context.documentTitle(), context.projectId(), context.sourceType());
        log.info("Content size: {} chars", context.documentContent() != null ? context.documentContent().length() : 0);

        long startTime = System.currentTimeMillis();
        List<DocumentChunk> chunks = splitDocumentContent(context.documentContent());
        if (chunks.size() > 1) {
            log.info("Document '{}' split into {} fragments for requirement extraction",
                    context.documentTitle(), chunks.size());
        }

        return extractRequirementsFromChunks(chunks, context, new ArrayList<>(), 0)
                .flatMap(results -> saveExtractionResults(results, context, System.currentTimeMillis() - startTime))
                .onErrorResume(e -> {
                    log.error("Requirement extraction failed: {}", e.getMessage(), e);
                    return Mono.just(AgentSkillResult.failure(NAME, "Requirement extraction failed: " + e.getMessage()));
                });
    }

    private Mono<List<ChunkExtractionResult>> extractRequirementsFromChunks(
            List<DocumentChunk> chunks,
            Context context,
            List<ChunkExtractionResult> results,
            int chunkIndex) {

        if (chunkIndex >= chunks.size()) {
            return Mono.just(results);
        }
        if (hasReachedMaxRequirements(results, context)) {
            log.info("Reached requested maxRequirements={} after processing {} of {} fragments; skipping remaining fragments",
                    resolveMaxRequirements(context), chunkIndex, chunks.size());
            return Mono.just(results);
        }

        DocumentChunk chunk = chunks.get(chunkIndex);
        return extractRequirementsFromChunk(chunk, context)
                .flatMap(result -> {
                    List<ChunkExtractionResult> nextResults = new ArrayList<>(results);
                    nextResults.add(result);
                    return extractRequirementsFromChunks(chunks, context, nextResults, chunkIndex + 1);
                });
    }

    private Mono<ChunkExtractionResult> extractRequirementsFromChunk(DocumentChunk chunk, Context context) {
        long chunkStartTime = System.currentTimeMillis();
        return callLlmWithTemplateForJsonWithTokenUsageCircuitBreaker(
                TEMPLATE_NAME,
                buildTemplateParams(context, chunk),
                MAX_REQUIREMENT_EXTRACTION_OUTPUT_TOKENS)
                .map(response -> {
                    long durationMs = System.currentTimeMillis() - chunkStartTime;
                    log.info("LLM response received for fragment {}/{}: inputTokens={}, outputTokens={}, durationMs={}ms",
                            chunk.index(), chunk.total(), response.promptTokens(), response.completionTokens(), durationMs);

                    try {
                        ParsedRequirements parsed = parseRequirementsResponse(response.text(), chunk);
                        String parseError = parsed.parseError();
                        List<RequirementPersistenceService.RequirementItem> items = parsed.requirementsData().stream()
                                .map(this::createRequirementItem)
                                .filter(Objects::nonNull)
                                .toList();
                        if (parseError != null && !parseError.isBlank()) {
                            log.warn("Skipping fragment {}/{} after model-reported extraction error: {}",
                                    chunk.index(), chunk.total(), parseError);
                        }

                        return new ChunkExtractionResult(
                                items,
                                parsed.summary(),
                                response.promptTokens(),
                                response.completionTokens(),
                                durationMs,
                                parseError
                        );
                    } catch (Exception e) {
                        log.warn("Skipping fragment {}/{} after invalid LLM response: {}",
                                chunk.index(), chunk.total(), e.getMessage());
                        log.debug("Invalid LLM response for fragment {}/{}", chunk.index(), chunk.total(), e);
                        return new ChunkExtractionResult(
                                List.of(),
                                "",
                                response.promptTokens(),
                                response.completionTokens(),
                                durationMs,
                                e.getMessage()
                        );
                    }
                })
                .onErrorResume(e -> {
                    long durationMs = System.currentTimeMillis() - chunkStartTime;
                    log.warn("Skipping fragment {}/{} after LLM call failure: {}",
                            chunk.index(), chunk.total(), e.getMessage());
                    return Mono.just(new ChunkExtractionResult(
                            List.of(),
                            "",
                            0,
                            0,
                            durationMs,
                            e.getMessage()
                    ));
                });
    }

    private Map<String, Object> buildTemplateParams(Context context, DocumentChunk chunk) {
        Map<String, Object> templateParams = new HashMap<>();
        templateParams.put("documentTitle", chunk.total() > 1
                ? context.documentTitle() + " (fragment " + chunk.index() + " of " + chunk.total() + ")"
                : context.documentTitle());
        templateParams.put("documentContent", chunk.content());
        templateParams.put("extractionMode", context.extractionMode());
        templateParams.put("modeInstructions", buildModeInstructions(context.extractionMode()));
        templateParams.put("requestedTypes", context.types() == null ? List.of() : context.types());
        templateParams.put("requestedPriority", context.priority());
        templateParams.put("requestedMaxRequirements", context.maxRequirements());
        return templateParams;
    }

    private ParsedRequirements parseRequirementsResponse(String jsonResponse, DocumentChunk chunk) {
        log.info("Parsing LLM response for fragment {}/{}", chunk.index(), chunk.total());
        log.debug("JSON response first 1000 chars: {}",
                jsonResponse != null && jsonResponse.length() > 1000
                        ? jsonResponse.substring(0, 1000) + "..."
                        : jsonResponse);

        String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
        Map<String, Object> result = Map.of();
        if (!cleanedJson.isEmpty()) {
            log.debug("Cleaned JSON first 1000 chars: {}",
                    cleanedJson.length() > 1000 ? cleanedJson.substring(0, 1000) + "..." : cleanedJson);
            result = jsonExtractorUtil.parseToMap(cleanedJson);
            log.debug("Parsed result keys={}", result.keySet());

            if (result.containsKey("error")) {
                String errorMessage = String.valueOf(result.get("error"));
                log.warn("LLM returned error for fragment {}/{}: {}", chunk.index(), chunk.total(), errorMessage);
                return new ParsedRequirements(
                        List.of(),
                        "LLM returned extraction error: " + errorMessage,
                        "LLM could not extract requirements for fragment "
                                + chunk.index() + ": " + errorMessage
                );
            }
            if (result.containsKey("requirements") || result.containsKey("data")) {
                List<Map<String, Object>> requirementsData = extractRequirementsList(result);
                String summary = extractSummary(result);
                log.info("Found {} candidate requirements in fragment {}/{}",
                        requirementsData.size(), chunk.index(), chunk.total());
                return new ParsedRequirements(requirementsData, summary, null);
            }
            if (isRequirementObject(result)) {
                List<Map<String, Object>> requirementsData = extractRequirementObjectsFromPartialResponse(jsonResponse);
                if (!requirementsData.isEmpty()) {
                    log.warn("Recovered {} complete requirement objects from partial LLM response for fragment {}/{}",
                            requirementsData.size(), chunk.index(), chunk.total());
                    log.info("Found {} candidate requirements in fragment {}/{}",
                            requirementsData.size(), chunk.index(), chunk.total());
                    return new ParsedRequirements(
                            requirementsData,
                            "Extraction completed from a partially valid LLM response",
                            null
                    );
                }
                log.warn("LLM response for fragment {}/{} was reduced to a single requirement object; salvaging it",
                        chunk.index(), chunk.total());
                return new ParsedRequirements(
                        List.of(result),
                        "Extraction completed from a partial LLM response",
                        null
                );
            }
        }

        List<Map<String, Object>> requirementsData = extractRequirementObjectsFromPartialResponse(jsonResponse);
        String summary = requirementsData.isEmpty()
                ? ""
                : "Extraction completed from a partially valid LLM response";
        if (requirementsData.isEmpty()) {
            if (cleanedJson.isEmpty()) {
                throw new IllegalArgumentException("LLM response does not contain valid JSON for fragment " + chunk.index());
            }
            throw new IllegalArgumentException("Unsupported LLM JSON schema for fragment "
                    + chunk.index() + ". Expected 'requirements' array, got keys: " + result.keySet());
        }

        log.warn("Recovered {} complete requirement objects from partial LLM response for fragment {}/{}",
                requirementsData.size(), chunk.index(), chunk.total());
        log.info("Found {} candidate requirements in fragment {}/{}",
                requirementsData.size(), chunk.index(), chunk.total());
        return new ParsedRequirements(requirementsData, summary, null);
    }

    private List<Map<String, Object>> extractRequirementObjectsFromPartialResponse(String jsonResponse) {
        if (jsonResponse == null || jsonResponse.isBlank()) {
            return List.of();
        }

        for (String key : List.of("requirements", "data")) {
            int arrayStart = findArrayStartForKey(jsonResponse, key);
            if (arrayStart < 0) {
                continue;
            }

            String arrayJson = extractBalancedJsonArray(jsonResponse, arrayStart);
            if (!arrayJson.isEmpty()) {
                List<Map<String, Object>> parsed = jsonExtractorUtil.parseToList(arrayJson);
                if (!parsed.isEmpty()) {
                    return parsed;
                }
            }

            List<Map<String, Object>> salvaged = extractCompleteObjectsFromArray(jsonResponse, arrayStart);
            if (!salvaged.isEmpty()) {
                return salvaged;
            }
        }

        return List.of();
    }

    private int findArrayStartForKey(String text, String key) {
        Pattern pattern = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\\[");
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.end() - 1 : -1;
    }

    private String extractBalancedJsonArray(String text, int start) {
        return extractBalancedJson(text, start, '[', ']');
    }

    private String extractBalancedJsonObject(String text, int start) {
        return extractBalancedJson(text, start, '{', '}');
    }

    private String extractBalancedJson(String text, int start, char open, char close) {
        if (start < 0 || start >= text.length() || text.charAt(start) != open) {
            return "";
        }

        int balance = 0;
        boolean inString = false;
        boolean escaping = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaping) {
                    escaping = false;
                } else if (c == '\\') {
                    escaping = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }

            if (c == '"') {
                inString = true;
            } else if (c == open) {
                balance++;
            } else if (c == close) {
                balance--;
                if (balance == 0) {
                    return text.substring(start, i + 1).trim();
                }
            }
        }
        return "";
    }

    private List<Map<String, Object>> extractCompleteObjectsFromArray(String text, int arrayStart) {
        List<Map<String, Object>> objects = new ArrayList<>();
        boolean inString = false;
        boolean escaping = false;

        for (int i = arrayStart + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaping) {
                    escaping = false;
                } else if (c == '\\') {
                    escaping = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }

            if (c == '"') {
                inString = true;
                continue;
            }
            if (c == ']') {
                break;
            }
            if (c != '{') {
                continue;
            }

            String objectJson = extractBalancedJsonObject(text, i);
            if (objectJson.isEmpty()) {
                break;
            }
            Map<String, Object> item = jsonExtractorUtil.parseToMap(objectJson);
            if (isRequirementObject(item)) {
                objects.add(item);
            }
            i += objectJson.length() - 1;
        }

        return objects;
    }

    private boolean isRequirementObject(Map<String, Object> result) {
        return result != null
                && result.containsKey("title")
                && (result.containsKey("description")
                || result.containsKey("type")
                || result.containsKey("sourceSnippet")
                || result.containsKey("source_snippet"));
    }

    private Mono<AgentSkillResult> saveExtractionResults(
            List<ChunkExtractionResult> results,
            Context context,
            long totalDurationMs) {

        long inputTokens = results.stream().mapToLong(ChunkExtractionResult::inputTokens).sum();
        long outputTokens = results.stream().mapToLong(ChunkExtractionResult::outputTokens).sum();
        long llmDurationMs = results.stream().mapToLong(ChunkExtractionResult::durationMs).sum();
        String summary = buildSummary(results);
        List<String> fragmentErrors = results.stream()
                .map(ChunkExtractionResult::error)
                .filter(Objects::nonNull)
                .filter(error -> !error.isBlank())
                .toList();

        List<RequirementPersistenceService.RequirementItem> items = prepareRequirementItems(results, context);

        log.info("Prepared {} valid requirements for saving", items.size());
        if (items.isEmpty()) {
            if (!fragmentErrors.isEmpty()) {
                return Mono.just(AgentSkillResult.failure(NAME,
                        "Requirement extraction failed: no valid requirements extracted. First fragment error: "
                                + fragmentErrors.get(0)));
            }
            return Mono.just(AgentSkillResult.success(NAME, buildResultDetails(
                    0,
                    List.of(),
                    summary,
                    inputTokens,
                    outputTokens,
                    totalDurationMs,
                    llmDurationMs,
                    fragmentErrors
            )));
        }

        for (int i = 0; i < items.size(); i++) {
            RequirementPersistenceService.RequirementItem item = items.get(i);
            log.info("Requirement #{}: '{}' (type: {}, priority: {})",
                    i + 1, item.title(), item.type(), item.priority());
        }

        return persistenceService.saveRequirementsWithDeduplication(
                items,
                context.projectId(),
                context.sourceId(),
                context.sourceType(),
                context.sourceReference(),
                "requirement-extraction-skill",
                inputTokens,
                outputTokens,
                totalDurationMs,
                new HashSet<>()
        ).map(savedRequirements -> {
            List<String> savedIds = savedRequirements.stream()
                    .map(r -> r.getId().toString())
                    .toList();

            log.info("Requirement extraction completed. Saved {} requirements", savedRequirements.size());
            return AgentSkillResult.success(NAME, buildResultDetails(
                    savedRequirements.size(),
                    savedIds,
                    summary,
                    inputTokens,
                    outputTokens,
                    totalDurationMs,
                    llmDurationMs,
                    fragmentErrors
            ));
        });
    }

    private Map<String, Object> buildResultDetails(
            int extractedCount,
            List<String> requirementIds,
            String summary,
            long inputTokens,
            long outputTokens,
            long durationMs,
            long llmDurationMs,
            List<String> fragmentErrors) {

        Map<String, Object> details = new HashMap<>();
        details.put("extractedCount", extractedCount);
        details.put("requirementIds", requirementIds);
        details.put("summary", summary);
        details.put("inputTokens", inputTokens);
        details.put("outputTokens", outputTokens);
        details.put("durationMs", durationMs);
        details.put("llmDurationMs", llmDurationMs);
        if (fragmentErrors != null && !fragmentErrors.isEmpty()) {
            details.put("skippedFragments", fragmentErrors.size());
            details.put("fragmentErrors", fragmentErrors);
            details.put("fragmentErrorCounts", fragmentErrors.stream()
                    .collect(Collectors.groupingBy(error -> error, Collectors.counting())));
        }
        return details;
    }

    private List<RequirementPersistenceService.RequirementItem> prepareRequirementItems(
            List<ChunkExtractionResult> results,
            Context context) {

        Set<String> allowedTypes = normalizeTypes(context.types());
        String defaultType = allowedTypes.size() == 1 ? allowedTypes.iterator().next() : null;
        String forcedPriority = normalizePriority(context.priority());
        int maxRequirements = resolveMaxRequirements(context);

        return results.stream()
                .flatMap(result -> result.items().stream())
                .map(item -> applyDefaultType(item, defaultType))
                .filter(item -> allowedTypes.isEmpty() || allowedTypes.contains(normalizeType(item.type())))
                .map(item -> applyPriority(item, forcedPriority))
                .limit(maxRequirements)
                .toList();
    }

    private boolean hasReachedMaxRequirements(List<ChunkExtractionResult> results, Context context) {
        int maxRequirements = resolveMaxRequirements(context);
        return maxRequirements != Integer.MAX_VALUE
                && prepareRequirementItems(results, context).size() >= maxRequirements;
    }

    private int resolveMaxRequirements(Context context) {
        return context.maxRequirements() != null && context.maxRequirements() > 0
                ? context.maxRequirements()
                : Integer.MAX_VALUE;
    }

    private List<Map<String, Object>> extractRequirementsList(Map<String, Object> result) {
        Object requirements = result.containsKey("requirements") ? result.get("requirements") : result.get("data");
        if (requirements == null) {
            return List.of();
        }
        if (!(requirements instanceof List<?> list)) {
            throw new IllegalArgumentException("LLM field 'requirements' must be an array");
        }

        List<Map<String, Object>> mapped = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> rawMap) {
                Map<String, Object> requirement = new HashMap<>();
                rawMap.forEach((key, value) -> requirement.put(String.valueOf(key), value));
                mapped.add(requirement);
            } else {
                log.warn("Skipping non-object requirement item: {}", item);
            }
        }
        return mapped;
    }

    private String extractSummary(Map<String, Object> result) {
        Object summaryObj = result.get("summary");
        if (summaryObj instanceof String str) {
            return str;
        }
        if (summaryObj == null) {
            return "Extraction completed";
        }
        return String.valueOf(summaryObj);
    }

    private RequirementPersistenceService.RequirementItem createRequirementItem(Map<String, Object> data) {
        try {
            String title = extractField(data, "title", "name", "key", "id", "requirement", "requirementText");
            if (title == null || title.isBlank()) {
                log.warn("Requirement without title skipped: {}", data);
                return null;
            }

            String description = extractField(data, "description");
            if (description == null || description.isBlank()) {
                description = title;
            }

            String type = extractField(data, "type", "category");
            String priority = extractField(data, "priority");
            Object confidence = data.get("confidence");
            String sourceSnippet = extractField(data, "sourceSnippet", "source_snippet", "snippet");

            return RequirementPersistenceService.RequirementItem.full(
                    title, description, type, priority,
                    parseConfidence(confidence),
                    sourceSnippet
            );

        } catch (Exception e) {
            log.warn("Could not create requirement from data {}: {}", data, e.getMessage());
            return null;
        }
    }

    private String extractField(Map<String, Object> data, String... keys) {
        for (String key : keys) {
            Object value = data.get(key);
            if (value instanceof String str && !str.isBlank()) {
                return str.trim();
            }
        }
        return null;
    }

    private float parseConfidence(Object confidence) {
        if (confidence == null) {
            return 0.7f;
        }
        if (confidence instanceof Number num) {
            float value = num.floatValue();
            return value > 1.0f ? value / 100.0f : value;
        }
        if (confidence instanceof String str) {
            String normalized = str.trim().toLowerCase(Locale.ROOT);
            return switch (normalized) {
                case "high" -> 0.9f;
                case "medium" -> 0.7f;
                case "low" -> 0.5f;
                default -> {
                    try {
                        float value = Float.parseFloat(normalized);
                        yield value > 1.0f ? value / 100.0f : value;
                    } catch (NumberFormatException e) {
                        log.debug("Could not parse confidence '{}', using default", str);
                        yield 0.7f;
                    }
                }
            };
        }
        return 0.7f;
    }

    private String buildModeInstructions(String extractionMode) {
        String mode = extractionMode != null ? extractionMode.toUpperCase(Locale.ROOT) : "BALANCED";
        return switch (mode) {
            case "STRICT" ->
                    "STRICT mode: extract only explicitly stated, testable requirements. Do not infer implicit requirements. Merge equivalent statements. Prefer confidence 0.85-1.0.";
            case "MAX_COVERAGE" ->
                    "MAX_COVERAGE mode: extract explicit and well-supported implicit requirements. Keep coverage broad, avoid duplicates, and mark weaker evidence with confidence 0.55-0.8.";
            default ->
                    "BALANCED mode: balance completeness and precision. Extract explicit requirements and only key implicit requirements when well-supported. Avoid noisy or duplicate statements.";
        };
    }

    private Set<String> normalizeTypes(List<String> types) {
        if (types == null || types.isEmpty()) {
            return Set.of();
        }
        return types.stream()
                .filter(Objects::nonNull)
                .map(this::normalizeType)
                .filter(s -> !s.isBlank())
                .collect(Collectors.toSet());
    }

    private String normalizeType(String type) {
        return type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizePriority(String priority) {
        if (priority == null || priority.isBlank()) {
            return null;
        }
        String value = priority.trim().toUpperCase(Locale.ROOT);
        return "AUTO".equals(value) ? null : value;
    }

    private RequirementPersistenceService.RequirementItem applyDefaultType(
            RequirementPersistenceService.RequirementItem item,
            String defaultType) {
        if (defaultType == null || (item.type() != null && !item.type().isBlank())) {
            return item;
        }
        return RequirementPersistenceService.RequirementItem.full(
                item.title(),
                item.description(),
                defaultType,
                item.priority(),
                parseConfidence(item.confidence()),
                item.sourceSnippet()
        );
    }

    private RequirementPersistenceService.RequirementItem applyPriority(
            RequirementPersistenceService.RequirementItem item,
            String forcedPriority) {
        if (forcedPriority == null) {
            return item;
        }
        return RequirementPersistenceService.RequirementItem.full(
                item.title(),
                item.description(),
                item.type(),
                forcedPriority,
                parseConfidence(item.confidence()),
                item.sourceSnippet()
        );
    }

    private String buildSummary(List<ChunkExtractionResult> results) {
        if (results == null || results.isEmpty()) {
            return "Extraction completed";
        }
        String summaries = results.stream()
                .map(ChunkExtractionResult::summary)
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(summary -> !summary.isBlank())
                .distinct()
                .limit(5)
                .collect(Collectors.joining(" "));
        if (results.size() == 1) {
            return summaries.isBlank() ? "Extraction completed" : summaries;
        }
        int extracted = results.stream().mapToInt(result -> result.items().size()).sum();
        return "Extraction completed: processed " + results.size() + " fragments, found "
                + extracted + " candidate requirements. " + summaries;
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

    private record DocumentChunk(String content, int index, int total) {
    }

    private record ParsedRequirements(
            List<Map<String, Object>> requirementsData,
            String summary,
            String parseError
    ) {
    }

    private record ChunkExtractionResult(
            List<RequirementPersistenceService.RequirementItem> items,
            String summary,
            long inputTokens,
            long outputTokens,
            long durationMs,
            String error
    ) {
    }

    public record Context(
            UUID projectId,
            String documentTitle,
            String documentContent,
            Requirement.SourceType sourceType,
            UUID sourceId,
            String sourceReference,
            String extractionMode,
            List<String> types,
            String priority,
            Integer maxRequirements
    ) {
        @SuppressWarnings("unchecked")
        public static Context fromMap(Map<String, Object> map) {
            UUID projectId = map.containsKey("projectId")
                    ? UUID.fromString((String) map.get("projectId"))
                    : null;
            String documentTitle = (String) map.getOrDefault("documentTitle", "Untitled Document");
            String documentContent = (String) map.getOrDefault("documentContent", "");
            String sourceTypeStr = (String) map.getOrDefault("sourceType", "MANUAL");
            Requirement.SourceType sourceType = Requirement.SourceType.valueOf(sourceTypeStr.toUpperCase(Locale.ROOT));
            UUID sourceId = map.containsKey("sourceId")
                    ? UUID.fromString((String) map.get("sourceId"))
                    : null;
            String sourceReference = (String) map.get("sourceReference");
            String extractionMode = (String) map.getOrDefault("extractionMode", "BALANCED");

            List<String> types = List.of();
            Object typesRaw = map.get("types");
            if (typesRaw instanceof List<?> list) {
                types = list.stream()
                        .filter(Objects::nonNull)
                        .map(Object::toString)
                        .toList();
            }

            String priority = (String) map.get("priority");

            Integer maxRequirements = null;
            Object maxRaw = map.get("maxRequirements");
            if (maxRaw instanceof Number number) {
                maxRequirements = number.intValue();
            } else if (maxRaw instanceof String str && !str.isBlank()) {
                try {
                    maxRequirements = Integer.parseInt(str.trim());
                } catch (NumberFormatException ignored) {
                    maxRequirements = null;
                }
            }

            return new Context(
                    projectId,
                    documentTitle,
                    documentContent,
                    sourceType,
                    sourceId,
                    sourceReference,
                    extractionMode,
                    types,
                    priority,
                    maxRequirements
            );
        }
    }
}
