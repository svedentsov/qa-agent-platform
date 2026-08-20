package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Versioned, bounded campaign context accepted by configurable evaluators.
 *
 * <p>The contract is deliberately generic: evaluator versions declare JSON
 * pointers they require instead of teaching the runtime evaluator codes.</p>
 */
public final class PushCampaignContextContracts {

    public static final String CURRENT_VERSION =
        "push-campaign-context-v2";

    private static final int MAX_SOURCE_REF_LENGTH = 240;
    private static final int MAX_TEXT_LENGTH = 500;
    private static final int MAX_COLLECTION_SIZE = 100;
    private static final Set<String> ROOT_FIELDS = Set.of(
        "schemaVersion",
        "audience",
        "delivery",
        "positioning",
        "location",
        "facts"
    );
    private static final Set<String> AUDIENCE_FIELDS = Set.of(
        "segments",
        "sourceRef"
    );
    private static final Set<String> DELIVERY_FIELDS = Set.of(
        "minimumMinutes",
        "sourceRef"
    );
    private static final Set<String> POSITIONING_FIELDS = Set.of(
        "storefrontCount",
        "sourceRef"
    );
    private static final Set<String> LOCATION_FIELDS = Set.of(
        "type",
        "sourceRef"
    );
    private static final Set<String> FACT_FIELDS = Set.of(
        "factId",
        "statement",
        "status",
        "sourceRef"
    );
    private static final Set<String> LOCATION_TYPES = Set.of(
        "DARKSTORE",
        "STORE",
        "WAREHOUSE",
        "UNKNOWN"
    );
    private static final Set<String> FACT_STATUSES = Set.of(
        "CONFIRMED",
        "REJECTED",
        "UNKNOWN"
    );
    private static final ObjectMapper MAPPER = new ObjectMapper()
        .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);

    private PushCampaignContextContracts() {
    }

    public static boolean valid(
        String expectedSchemaVersion,
        List<String> requiredJsonPointers,
        String raw
    ) {
        try {
            canonicalize(expectedSchemaVersion, requiredJsonPointers, raw);
            return true;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    public static String canonicalize(
        String expectedSchemaVersion,
        List<String> requiredJsonPointers,
        String raw
    ) {
        if (!CURRENT_VERSION.equals(expectedSchemaVersion)) {
            throw new IllegalArgumentException(
                "Campaign context schema version is unsupported"
            );
        }
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(
                "Campaign context is required"
            );
        }
        try {
            JsonNode root = MAPPER.readTree(raw);
            validateRoot(root);
            for (String pointer : normalizePointers(requiredJsonPointers)) {
                JsonNode value = root.at(pointer);
                if (value.isMissingNode() || value.isNull()
                    || value.isTextual() && value.textValue().isBlank()
                    || value.isContainerNode() && value.isEmpty()) {
                    throw new IllegalArgumentException(
                        "Required campaign context value is missing: "
                            + pointer
                    );
                }
            }
            return MAPPER.writeValueAsString(
                MAPPER.convertValue(root, Object.class)
            );
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalArgumentException(
                "Campaign context must be valid JSON",
                error
            );
        }
    }

    public static List<String> normalizePointers(List<String> values) {
        List<String> pointers = values == null ? List.of() : List.copyOf(values);
        if (pointers.size() > 16
            || pointers.stream().anyMatch(pointer -> pointer == null
                || !pointer.matches("/(?:[a-z][A-Za-z0-9]*)(?:/[a-z][A-Za-z0-9]*)*")
                || pointer.length() > 160)
            || pointers.size() != new HashSet<>(pointers).size()) {
            throw new IllegalArgumentException(
                "Campaign context JSON pointers are invalid"
            );
        }
        return pointers.stream().sorted().toList();
    }

    private static void validateRoot(JsonNode root) {
        requireObject(root, "campaign context");
        requireKnownFields(root, ROOT_FIELDS, "campaign context");
        requireText(root, "schemaVersion", 80);
        if (!CURRENT_VERSION.equals(root.path("schemaVersion").textValue())) {
            throw new IllegalArgumentException(
                "Campaign context schema version does not match"
            );
        }
        validateAudience(root.get("audience"));
        validateDelivery(root.get("delivery"));
        validatePositioning(root.get("positioning"));
        validateLocation(root.get("location"));
        validateFacts(root.get("facts"));
    }

    private static void validateAudience(JsonNode value) {
        if (value == null) {
            return;
        }
        requireObject(value, "audience");
        requireKnownFields(value, AUDIENCE_FIELDS, "audience");
        JsonNode segments = value.get("segments");
        if (segments == null || !segments.isArray()
            || segments.isEmpty()
            || segments.size() > MAX_COLLECTION_SIZE) {
            throw new IllegalArgumentException(
                "Audience segments are invalid"
            );
        }
        Set<String> unique = new HashSet<>();
        for (JsonNode segment : segments) {
            String normalized = boundedText(
                segment,
                "audience segment",
                MAX_TEXT_LENGTH
            );
            if (!unique.add(normalized)) {
                throw new IllegalArgumentException(
                    "Audience segments must be unique"
                );
            }
        }
        requireText(value, "sourceRef", MAX_SOURCE_REF_LENGTH);
    }

    private static void validateDelivery(JsonNode value) {
        if (value == null) {
            return;
        }
        requireObject(value, "delivery");
        requireKnownFields(value, DELIVERY_FIELDS, "delivery");
        JsonNode minimum = value.get("minimumMinutes");
        if (minimum == null || !minimum.isIntegralNumber()
            || minimum.intValue() < 0 || minimum.intValue() > 1_440) {
            throw new IllegalArgumentException(
                "Delivery minimumMinutes is invalid"
            );
        }
        requireText(value, "sourceRef", MAX_SOURCE_REF_LENGTH);
    }

    private static void validatePositioning(JsonNode value) {
        if (value == null) {
            return;
        }
        requireObject(value, "positioning");
        requireKnownFields(value, POSITIONING_FIELDS, "positioning");
        JsonNode storefronts = value.get("storefrontCount");
        if (storefronts == null || !storefronts.isIntegralNumber()
            || storefronts.intValue() < 0
            || storefronts.intValue() > 100_000) {
            throw new IllegalArgumentException(
                "Positioning storefrontCount is invalid"
            );
        }
        requireText(value, "sourceRef", MAX_SOURCE_REF_LENGTH);
    }

    private static void validateLocation(JsonNode value) {
        if (value == null) {
            return;
        }
        requireObject(value, "location");
        requireKnownFields(value, LOCATION_FIELDS, "location");
        String type = requireText(value, "type", 40);
        if (!LOCATION_TYPES.contains(type)) {
            throw new IllegalArgumentException(
                "Location type is unsupported"
            );
        }
        requireText(value, "sourceRef", MAX_SOURCE_REF_LENGTH);
    }

    private static void validateFacts(JsonNode value) {
        if (value == null) {
            return;
        }
        if (!value.isArray() || value.isEmpty()
            || value.size() > MAX_COLLECTION_SIZE) {
            throw new IllegalArgumentException(
                "Situational facts are invalid"
            );
        }
        Set<String> ids = new HashSet<>();
        for (JsonNode fact : value) {
            requireObject(fact, "situational fact");
            requireKnownFields(fact, FACT_FIELDS, "situational fact");
            String factId = requireText(fact, "factId", 120);
            if (!factId.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,119}")
                || !ids.add(factId)) {
                throw new IllegalArgumentException(
                    "Situational fact id is invalid or duplicated"
                );
            }
            requireText(fact, "statement", MAX_TEXT_LENGTH);
            String status = requireText(fact, "status", 40);
            if (!FACT_STATUSES.contains(status)) {
                throw new IllegalArgumentException(
                    "Situational fact status is unsupported"
                );
            }
            requireText(fact, "sourceRef", MAX_SOURCE_REF_LENGTH);
        }
    }

    private static void requireObject(JsonNode value, String field) {
        if (value == null || !value.isObject()) {
            throw new IllegalArgumentException(field + " must be an object");
        }
    }

    private static void requireKnownFields(
        JsonNode value,
        Set<String> allowed,
        String field
    ) {
        Iterator<String> names = value.fieldNames();
        while (names.hasNext()) {
            if (!allowed.contains(names.next())) {
                throw new IllegalArgumentException(
                    field + " contains an unknown field"
                );
            }
        }
    }

    private static String requireText(
        JsonNode object,
        String field,
        int maximum
    ) {
        JsonNode value = object.get(field);
        return boundedText(value, field, maximum);
    }

    private static String boundedText(
        JsonNode value,
        String field,
        int maximum
    ) {
        if (value == null || !value.isTextual()
            || value.textValue().isBlank()
            || value.textValue().length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value.textValue();
    }
}
