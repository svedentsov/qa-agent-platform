package com.svedentsov.qa.knowledge.artifact.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public record ArtifactSourceInventory(
        UUID sourcePageId,
        UUID sourceFileId,
        String sourceContentHash,
        String title,
        List<SourceSlice> sections,
        List<SourceSlice> tables,
        List<SourceSlice> listItems,
        List<SourceSlice> links,
        List<SourceSlice> events,
        List<SourceSlice> apis,
        List<SourceSlice> configurations,
        List<SourceSlice> citationSnippets,
        List<String> warnings
) {

    private static final String TABLE_DESCRIPTION_PAGE = "TABLE_DESCRIPTION_PAGE";
    private static final String TABLE_OF_CONTENTS_PAGE = "TABLE_OF_CONTENTS_PAGE";
    private static final String SECTION_BOUNDARIES_PAGE = "SECTION_BOUNDARIES_PAGE";
    private static final String REQUIREMENTS_PAGE = "REQUIREMENTS_PAGE";
    private static final String PROCESSES_PAGE = "PROCESSES_PAGE";
    private static final String INTEGRATION_FLOWS_PAGE = "INTEGRATION_FLOWS_PAGE";
    private static final String EVENTS_PAGE = "EVENTS_PAGE";
    private static final String API_PAGE = "API_PAGE";
    private static final String CONFIGURATIONS_PAGE = "CONFIGURATIONS_PAGE";
    private static final String DATA_CONTRACTS_PAGE = "DATA_CONTRACTS_PAGE";
    private static final String TEST_DATA_PAGE = "TEST_DATA_PAGE";
    private static final String RULE_CLASSIFICATION_PAGE = "RULE_CLASSIFICATION_PAGE";
    private static final String DOMAIN_ENTITIES_PAGE = "DOMAIN_ENTITIES_PAGE";
    private static final String DEPENDENCIES_PAGE = "DEPENDENCIES_PAGE";
    private static final String CITATION_AUDIT_PAGE = "CITATION_AUDIT_PAGE";
    private static final String DEDUPLICATION_PAGE = "DEDUPLICATION_PAGE";
    private static final String OVERLAPS_PAGE = "OVERLAPS_PAGE";
    private static final String CONSISTENCY_AUDIT_PAGE = "CONSISTENCY_AUDIT_PAGE";
    private static final String OPEN_QUESTIONS_PAGE = "OPEN_QUESTIONS_PAGE";
    private static final String TESTABILITY_PAGE = "TESTABILITY_PAGE";
    private static final String RISK_PRIORITY_PAGE = "RISK_PRIORITY_PAGE";
    private static final String COVERAGE_PAGE = "COVERAGE_PAGE";
    private static final String GENERATION_CONTEXT_PAGE = "GENERATION_CONTEXT_PAGE";
    private static final String TITLES_PAGE = "TITLES_PAGE";
    private static final String LANGUAGE_DOMAIN_PAGE = "LANGUAGE_DOMAIN_PAGE";
    private static final String VERSION_DIFF_PAGE = "VERSION_DIFF_PAGE";
    private static final String REGRESSION_IMPACT_PAGE = "REGRESSION_IMPACT_PAGE";
    private static final String REVIEW_ASSISTANT_PAGE = "REVIEW_ASSISTANT_PAGE";

    public ArtifactSourceInventory {
        sections = safeList(sections);
        tables = safeList(tables);
        listItems = safeList(listItems);
        links = safeList(links);
        events = safeList(events);
        apis = safeList(apis);
        configurations = safeList(configurations);
        citationSnippets = safeList(citationSnippets);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    public static ArtifactSourceInventory empty() {
        return new ArtifactSourceInventory(null, null, null, "", List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of("SOURCE_PAGE_EMPTY"));
    }

    public String inventoryId() {
        String pageId = sourcePageId == null ? "unknown" : sourcePageId.toString();
        String hash = hasText(sourceContentHash) ? sourceContentHash : "no-hash";
        return "source-inventory:" + pageId + ":" + hash;
    }

    public Map<String, Object> toContextMap() {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("schemaVersion", 1);
        context.put("inventoryId", inventoryId());
        context.put("sourcePageId", sourcePageId == null ? "" : sourcePageId.toString());
        context.put("sourceFileId", sourceFileId == null ? "" : sourceFileId.toString());
        context.put("sourceContentHash", text(sourceContentHash));
        context.put("title", text(title));
        context.put("sections", contextSlices(sections));
        context.put("tables", contextSlices(tables));
        context.put("listItems", contextSlices(listItems));
        context.put("links", contextSlices(links));
        context.put("events", contextSlices(events));
        context.put("apis", contextSlices(apis));
        context.put("configurations", contextSlices(configurations));
        context.put("citationSnippets", contextSlices(citationSnippets));
        context.put("warnings", warnings);
        return context;
    }

    public static ArtifactSourceInventory fromContextMap(Object value) {
        if (!(value instanceof Map<?, ?> rawMap)) {
            return null;
        }
        Map<String, Object> context = objectMap(rawMap);
        return new ArtifactSourceInventory(
                uuidValue(context.get("sourcePageId")),
                uuidValue(context.get("sourceFileId")),
                textValue(context.get("sourceContentHash")),
                textValue(context.get("title")),
                sourceSlices(context.get("sections")),
                sourceSlices(context.get("tables")),
                sourceSlices(context.get("listItems")),
                sourceSlices(context.get("links")),
                sourceSlices(context.get("events")),
                sourceSlices(context.get("apis")),
                sourceSlices(context.get("configurations")),
                sourceSlices(context.get("citationSnippets")),
                stringList(context.get("warnings")));
    }

    public List<SourceSlice> allSlices() {
        return dedupe(sections, tables, listItems, links, events, apis, configurations, citationSnippets);
    }

    @SafeVarargs
    private static List<SourceSlice> dedupe(List<SourceSlice>... groups) {
        Map<String, SourceSlice> merged = new LinkedHashMap<>();
        if (groups == null) {
            return List.of();
        }
        for (List<SourceSlice> group : groups) {
            if (group == null) {
                continue;
            }
            for (SourceSlice slice : group) {
                if (slice != null && hasText(slice.sliceId())) {
                    merged.putIfAbsent(slice.sliceId(), slice);
                }
            }
        }
        return new ArrayList<>(merged.values());
    }

    public List<SourceSlice> slicesFor(String artifactType) {
        List<SourceSlice> typed = typedSlicesFor(artifactType);
        List<SourceSlice> relevantSections = relevantSectionsFor(artifactType);
        List<SourceSlice> evidence = citationSnippets.stream()
                .filter(slice -> matchesArtifactKeywords(slice, artifactType))
                .limit(12)
                .toList();
        List<SourceSlice> merged = dedupe(typed, relevantSections, evidence);
        if (merged.isEmpty()) {
            merged = dedupe(sections, tables, listItems, links, events, apis, configurations, citationSnippets);
        }
        if (merged.isEmpty()) {
            return List.of();
        }
        return merged;
    }

    public Map<String, Object> promptSummary(String artifactType) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("sourcePageId", sourcePageId == null ? "" : sourcePageId.toString());
        summary.put("sourceContentHash", text(sourceContentHash));
        summary.put("title", text(title));
        summary.put("artifactType", text(artifactType));
        summary.put("counts", counts());
        summary.put("warnings", warnings);
        summary.put("selectedSlices", slicesFor(artifactType).stream()
                .limit(40)
                .map(SourceSlice::toPromptMap)
                .toList());
        return summary;
    }

    public Map<String, Object> diagnostics(String artifactType) {
        Map<String, Object> diagnostics = new LinkedHashMap<>();
        diagnostics.put("sourcePageId", sourcePageId == null ? "" : sourcePageId.toString());
        diagnostics.put("sourceContentHash", text(sourceContentHash));
        diagnostics.put("artifactType", text(artifactType));
        diagnostics.put("counts", counts());
        diagnostics.put("selectedSliceIds", slicesFor(artifactType).stream()
                .map(SourceSlice::sliceId)
                .limit(80)
                .toList());
        diagnostics.put("warnings", warnings);
        return diagnostics;
    }

    private Map<String, Object> counts() {
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("sections", sections.size());
        counts.put("tables", tables.size());
        counts.put("listItems", listItems.size());
        counts.put("links", links.size());
        counts.put("events", events.size());
        counts.put("apis", apis.size());
        counts.put("configurations", configurations.size());
        counts.put("citationSnippets", citationSnippets.size());
        return counts;
    }

    private static List<Map<String, Object>> contextSlices(List<SourceSlice> slices) {
        return slices == null ? List.of() : slices.stream()
                .map(SourceSlice::toContextMap)
                .toList();
    }

    private static List<SourceSlice> sourceSlices(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<SourceSlice> slices = new ArrayList<>();
        for (Object item : list) {
            SourceSlice slice = sourceSlice(item);
            if (slice != null) {
                slices.add(slice);
            }
        }
        return slices;
    }

    private static SourceSlice sourceSlice(Object value) {
        if (!(value instanceof Map<?, ?> rawMap)) {
            return null;
        }
        Map<String, Object> map = objectMap(rawMap);
        String sliceId = textValue(map.get("sliceId"));
        if (!hasText(sliceId)) {
            return null;
        }
        return new SourceSlice(
                sliceId,
                textValue(map.get("kind")),
                textValue(map.get("title")),
                textValue(map.get("sourcePath")),
                textValue(map.get("content")),
                textValue(map.get("sourceSnippet")),
                doubleValue(map.get("confidence"), 0.0d),
                intValue(map.get("order"), 0),
                objectMap(map.get("metadata")));
    }

    private static Map<String, Object> objectMap(Object value) {
        if (!(value instanceof Map<?, ?> rawMap)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        rawMap.forEach((key, item) -> {
            if (key != null && item != null) {
                result.put(String.valueOf(key), item);
            }
        });
        return result;
    }

    private static List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (Object item : list) {
            String text = textValue(item);
            if (hasText(text)) {
                result.add(text);
            }
        }
        return result;
    }

    private static UUID uuidValue(Object value) {
        String text = textValue(value);
        if (!hasText(text)) {
            return null;
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static String textValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static int intValue(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        String text = textValue(value);
        if (!hasText(text)) {
            return fallback;
        }
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static double doubleValue(Object value, double fallback) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        String text = textValue(value);
        if (!hasText(text)) {
            return fallback;
        }
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private List<SourceSlice> typedSlicesFor(String artifactType) {
        return switch (text(artifactType)) {
            case TABLE_DESCRIPTION_PAGE -> tables;
            case TABLE_OF_CONTENTS_PAGE, SECTION_BOUNDARIES_PAGE -> sections;
            case REQUIREMENTS_PAGE, RULE_CLASSIFICATION_PAGE, TESTABILITY_PAGE, RISK_PRIORITY_PAGE, COVERAGE_PAGE ->
                    dedupe(listItems, sections);
            case PROCESSES_PAGE -> dedupe(listItems, events, sections);
            case INTEGRATION_FLOWS_PAGE -> dedupe(apis, events, configurations, links, sections);
            case EVENTS_PAGE -> dedupe(events, configurations, listItems);
            case API_PAGE -> dedupe(apis, links, listItems);
            case CONFIGURATIONS_PAGE -> dedupe(configurations, events, apis);
            case DATA_CONTRACTS_PAGE, DOMAIN_ENTITIES_PAGE -> dedupe(events, apis, tables, configurations, listItems);
            case DEPENDENCIES_PAGE -> dedupe(events, apis, configurations, links, sections);
            case CITATION_AUDIT_PAGE -> dedupe(citationSnippets, sections);
            case DEDUPLICATION_PAGE, OVERLAPS_PAGE, CONSISTENCY_AUDIT_PAGE, OPEN_QUESTIONS_PAGE,
                    GENERATION_CONTEXT_PAGE, TITLES_PAGE, LANGUAGE_DOMAIN_PAGE, VERSION_DIFF_PAGE,
                    REGRESSION_IMPACT_PAGE, REVIEW_ASSISTANT_PAGE -> dedupe(sections, listItems, citationSnippets);
            default -> dedupe(sections, listItems, tables, events, apis, configurations);
        };
    }

    private List<SourceSlice> relevantSectionsFor(String artifactType) {
        List<String> keywords = keywordsFor(artifactType);
        if (keywords.isEmpty()) {
            return sections;
        }
        List<SourceSlice> matched = sections.stream()
                .filter(section -> matchesAny(section.title() + "\n" + section.content(), keywords))
                .toList();
        if (!matched.isEmpty()) {
            return matched;
        }
        return sections.stream().limit(10).toList();
    }

    private static boolean matchesArtifactKeywords(SourceSlice slice, String artifactType) {
        List<String> keywords = keywordsFor(artifactType);
        return keywords.isEmpty() || matchesAny(slice.title() + "\n" + slice.content(), keywords);
    }

    private static boolean matchesAny(String value, List<String> keywords) {
        String haystack = text(value).toLowerCase(Locale.ROOT);
        for (String keyword : keywords) {
            if (hasText(keyword) && haystack.contains(keyword.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static List<String> keywordsFor(String artifactType) {
        return switch (text(artifactType)) {
            case TABLE_DESCRIPTION_PAGE -> List.of("table", "column", "field", "schema", "таблиц", "колон", "поле", "схема");
            case API_PAGE -> List.of("api", "rest", "endpoint", "swagger", "openapi", "/v", "get ", "post ", "put ", "patch ", "delete ");
            case CONFIGURATIONS_PAGE -> List.of("config", "configuration", "setting", "parameter", "topic-config", "service.", "yaml", "properties");
            case EVENTS_PAGE -> List.of("event", "topic", "payload", "businessevent", "has_rolled_back", "is_rolling_back", "publish", "consume");
            case INTEGRATION_FLOWS_PAGE -> List.of("integration", "kafka", "topic", "queue", "api", "rest", "businessevent", "producer", "consumer");
            case PROCESSES_PAGE -> List.of("process", "workflow", "scenario", "roll back", "rollback", "step", "has_rolled_back", "is_rolling_back");
            case DATA_CONTRACTS_PAGE -> List.of("payload", "schema", "json", "field", "service.", "activityid", "businessevent", "request", "response");
            case DEPENDENCIES_PAGE -> List.of("depends", "calls", "publishes", "consumes", "topic", "api", "config", "workflow", "service");
            case REQUIREMENTS_PAGE, RULE_CLASSIFICATION_PAGE, TESTABILITY_PAGE, RISK_PRIORITY_PAGE, COVERAGE_PAGE ->
                    List.of("must", "should", "shall", "required", "condition", "rule", "risk", "test", "scenario", "если", "долж");
            default -> List.of();
        };
    }

    private static <T> List<T> safeList(List<T> value) {
        return value == null ? List.of() : List.copyOf(value);
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record SourceSlice(
            String sliceId,
            String kind,
            String title,
            String sourcePath,
            String content,
            String sourceSnippet,
            double confidence,
            int order,
            Map<String, Object> metadata
    ) {

        public SourceSlice {
            metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        }

        public Map<String, Object> toPromptMap() {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("sliceId", text(sliceId));
            item.put("kind", text(kind));
            item.put("title", text(title));
            item.put("sourcePath", text(sourcePath));
            item.put("sourceSnippet", text(sourceSnippet));
            item.put("confidence", confidence);
            item.put("order", order);
            item.put("metadata", metadata);
            item.put("metadataText", metadataText(metadata));
            return item;
        }

        public Map<String, Object> toContextMap() {
            Map<String, Object> item = toPromptMap();
            item.put("content", content == null ? "" : content);
            return item;
        }

        private String metadataText(Map<String, Object> metadata) {
            if (metadata == null || metadata.isEmpty()) {
                return "{}";
            }
            return metadata.entrySet().stream()
                    .map(entry -> entry.getKey() + "=" + String.valueOf(entry.getValue()))
                    .collect(java.util.stream.Collectors.joining(", ", "{", "}"));
        }

        Set<String> signalSet() {
            Object raw = metadata.get("signals");
            if (!(raw instanceof List<?> list)) {
                return Set.of();
            }
            Set<String> result = new LinkedHashSet<>();
            for (Object item : list) {
                if (item != null && hasText(String.valueOf(item))) {
                    result.add(String.valueOf(item));
                }
            }
            return result;
        }
    }
}
