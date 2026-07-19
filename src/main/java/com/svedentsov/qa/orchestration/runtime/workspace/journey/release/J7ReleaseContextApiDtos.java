package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.JourneySource;

/** Strict boundary: revision, timestamps, statuses and evidence ids are never accepted. */
final class J7ReleaseContextApiDtos {

    private static final Set<String> CREATE_FIELDS = Set.of(
            "releaseId", "releaseVersion", "candidateId", "environment",
            "sourceRuns", "idempotencyKey");
    private static final Set<String> SOURCE_FIELDS = Set.of(
            "J1_REQUIREMENTS", "J2_REGRESSION", "J3_DEFECT_RETEST",
            "J4_EXPLORATORY_UI", "J5_SECURITY", "J6_TEST_DATA");

    private J7ReleaseContextApiDtos() {
    }

    static CreateRequest create(JsonNode request) {
        if (request == null || !request.isObject() || !fields(request).equals(CREATE_FIELDS)) {
            throw new IllegalArgumentException("J7_RELEASE_CONTEXT_REQUEST_SHAPE_INVALID");
        }
        JsonNode sourceRuns = request.get("sourceRuns");
        if (sourceRuns == null || !sourceRuns.isObject() || !fields(sourceRuns).equals(SOURCE_FIELDS)) {
            throw new IllegalArgumentException("J7_RELEASE_CONTEXT_SOURCE_RUNS_INVALID");
        }
        EnumMap<JourneySource, UUID> selected = new EnumMap<>(JourneySource.class);
        for (JourneySource source : JourneySource.values()) {
            JsonNode raw = sourceRuns.get(source.name());
            if (raw == null || !raw.isTextual()) {
                throw new IllegalArgumentException("J7_RELEASE_CONTEXT_SOURCE_RUNS_INVALID");
            }
            try {
                selected.put(source, UUID.fromString(raw.textValue()));
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("J7_RELEASE_CONTEXT_SOURCE_RUNS_INVALID", error);
            }
        }
        if (selected.values().stream().distinct().count() != JourneySource.values().length) {
            throw new IllegalArgumentException("J7_RELEASE_CONTEXT_SOURCE_RUNS_DUPLICATED");
        }
        return new CreateRequest(
                token(request, "releaseId", 160, true),
                token(request, "releaseVersion", 120, true),
                token(request, "candidateId", 160, true),
                token(request, "environment", 80, true),
                Map.copyOf(selected),
                token(request, "idempotencyKey", 160, false));
    }

    record CreateRequest(
            String releaseId,
            String releaseVersion,
            String candidateId,
            String environment,
            Map<JourneySource, UUID> sourceRuns,
            String idempotencyKey
    ) {
    }

    private static String token(
            JsonNode request,
            String field,
            int maximum,
            boolean slashAllowed
    ) {
        JsonNode raw = request.get(field);
        if (raw == null || !raw.isTextual()) {
            throw new IllegalArgumentException("J7_RELEASE_CONTEXT_" + field + "_INVALID");
        }
        String value = raw.textValue().strip();
        String expression = slashAllowed
                ? "[A-Za-z0-9][A-Za-z0-9._:/-]{0," + (maximum - 1) + "}"
                : "[A-Za-z0-9][A-Za-z0-9._:-]{0," + (maximum - 1) + "}";
        if (!value.matches(expression)) {
            throw new IllegalArgumentException("J7_RELEASE_CONTEXT_" + field + "_INVALID");
        }
        return value;
    }

    private static Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }
}
