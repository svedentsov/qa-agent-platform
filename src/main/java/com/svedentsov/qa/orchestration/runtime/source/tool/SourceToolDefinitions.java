package com.svedentsov.qa.orchestration.runtime.source.tool;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Canonical provider-native/JSON-fallback contracts for the four core source tools. */
public final class SourceToolDefinitions {

    private SourceToolDefinitions() {
    }

    public static List<Definition> all() {
        return List.of(
                definition(
                        SourceToolName.SOURCE_LIST,
                        "List currently bound, authorized sources without exposing owners or storage locations.",
                        listParameters(),
                        List.of("core", "source", "discovery", "always-visible")
                ),
                definition(
                        SourceToolName.SOURCE_RESOLVE,
                        "Resolve one immutable source version using IDs, an exact name/alias, branch, then unique session fallback.",
                        resolveParameters(),
                        List.of("core", "source", "resolution", "always-visible")
                ),
                definition(
                        SourceToolName.SOURCE_READ,
                        "Read a bounded immutable source slice and commit citation-ready evidence before continuing.",
                        readParameters(),
                        List.of("core", "source", "read", "evidence", "always-visible")
                ),
                definition(
                        SourceToolName.SOURCE_SEARCH,
                        "Search one immutable source version with FTS, vector, or raw fallback and commit evidence atomically.",
                        searchParameters(),
                        List.of("core", "source", "search", "evidence", "always-visible")
                )
        );
    }

    public static Definition forName(SourceToolName name) {
        return all().stream()
                .filter(definition -> definition.name() == name)
                .findFirst()
                .orElseThrow();
    }

    private static Definition definition(
            SourceToolName name,
            String description,
            Map<String, Object> parameters,
            List<String> tags
    ) {
        return new Definition(
                name,
                name.providerName(),
                name.runtimeDecisionType(),
                description,
                parameters,
                tags
        );
    }

    private static Map<String, Object> listParameters() {
        return objectSchema(
                Map.of(
                        "limit", integer(1, 50, "Maximum number of authorized source versions to return."),
                        "cursor", string(1, 256, "Opaque cursor returned by a previous source_list call.")
                ),
                List.of("limit")
        );
    }

    private static Map<String, Object> resolveParameters() {
        return objectSchema(selectorProperties(), List.of());
    }

    private static Map<String, Object> readParameters() {
        Map<String, Object> properties = new LinkedHashMap<>(selectorProperties());
        properties.put("offset", integer(0, 50_000_000, "Zero-based Unicode character offset."));
        properties.put("maxBytes", integer(1, 16_000, "Maximum UTF-8 bytes returned."));
        properties.put("maxTokens", integer(1, 1_000, "Conservative token budget for the returned excerpt."));
        return objectSchema(properties, List.of("maxBytes", "maxTokens"));
    }

    private static Map<String, Object> searchParameters() {
        Map<String, Object> properties = new LinkedHashMap<>(selectorProperties());
        properties.put("query", string(1, 1_000, "Text to find in the selected immutable source version."));
        properties.put("method", enumString(List.of("AUTO", "FTS", "VECTOR", "RAW"),
                "AUTO tries indexed retrieval and falls back to the immutable raw extraction."));
        properties.put("limit", integer(1, 10, "Maximum number of normalized evidence chunks."));
        properties.put("maxBytes", integer(1, 16_000, "Maximum aggregate UTF-8 bytes returned."));
        properties.put("maxTokens", integer(1, 1_000, "Conservative aggregate token budget."));
        return objectSchema(properties, List.of("query", "limit", "maxBytes", "maxTokens"));
    }

    private static Map<String, Object> selectorProperties() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("sourceId", uuid("Immutable logical source ID."));
        properties.put("versionId", uuid("Immutable source version ID."));
        properties.put("exactNameOrAlias", string(1, 1_024, "Exact normalized display name or bound alias."));
        properties.put("expectedContentHash", string(64, 64, "Expected lowercase SHA-256 content hash."));
        return properties;
    }

    private static Map<String, Object> objectSchema(
            Map<String, Object> properties,
            List<String> required
    ) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", new LinkedHashMap<>(properties));
        schema.put("required", List.copyOf(required));
        schema.put("additionalProperties", false);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(schema);
    }

    private static Map<String, Object> string(int minLength, int maxLength, String description) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "string");
        schema.put("minLength", minLength);
        schema.put("maxLength", maxLength);
        schema.put("description", description);
        return schema;
    }

    private static Map<String, Object> uuid(String description) {
        Map<String, Object> schema = new LinkedHashMap<>(string(36, 36, description));
        schema.put("format", "uuid");
        return schema;
    }

    private static Map<String, Object> integer(int minimum, int maximum, String description) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "integer");
        schema.put("minimum", minimum);
        schema.put("maximum", maximum);
        schema.put("description", description);
        return schema;
    }

    private static Map<String, Object> enumString(List<String> values, String description) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "string");
        schema.put("enum", List.copyOf(values));
        schema.put("description", description);
        return schema;
    }

    public record Definition(
            SourceToolName name,
            String providerName,
            String runtimeDecisionType,
            String description,
            Map<String, Object> inputSchema,
            List<String> tags
    ) {
        public Definition {
            if (name == null || providerName == null || providerName.isBlank()
                    || runtimeDecisionType == null || runtimeDecisionType.isBlank()) {
                throw new IllegalArgumentException("Source tool definition identity is required");
            }
            description = description == null ? "" : description.trim();
            inputSchema = AgentRuntimeImmutableMaps.copyNestedNullableValues(inputSchema);
            tags = List.copyOf(tags == null ? List.of() : tags);
        }
    }
}
