package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.util.Objects;
import java.util.UUID;

/** Strict source-free persisted admission facts; never proof of actual execution or approval. */
public record PushEvaluatorControlAdmissionSnapshot(State state, PushEvaluatorTestDependencies dependencies) {
    public enum State { ABSENT, INVALID, AVAILABLE }
    public static final String VERSION = "push-control-admission-dependencies-v1";
    private static final JsonMapper MAPPER = JsonMapper.builder()
        .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
        .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
        .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
        .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .build();

    public PushEvaluatorControlAdmissionSnapshot {
        Objects.requireNonNull(state);
        if ((state == State.AVAILABLE) != (dependencies != null)) {
            throw new IllegalArgumentException("Admission snapshot state mismatch");
        }
    }

    public static PushEvaluatorControlAdmissionSnapshot read(String version, String json,
        UUID projectId, UUID evaluatorVersionId) {
        Objects.requireNonNull(projectId);
        Objects.requireNonNull(evaluatorVersionId);
        if (version == null && json == null) return new PushEvaluatorControlAdmissionSnapshot(State.ABSENT, null);
        if (!VERSION.equals(version) || json == null || json.length() > 1_000_000) return invalid();
        try {
            var tree = MAPPER.readTree(json);
            // Constructors may generate hashes for new snapshots. Historical reads must never do so.
            if (!tree.isObject() || !tree.path("fingerprint").isTextual()
                || !tree.path("fingerprint").asText().matches("[a-f0-9]{64}")) return invalid();
            if (!tree.path("inference").isNull()
                && (!tree.path("inference").path("manifestDigest").isTextual()
                    || !tree.path("inference").path("manifestDigest").asText().matches("[a-f0-9]{64}"))) return invalid();
            var parsed = MAPPER.treeToValue(tree, PushEvaluatorTestDependencies.class);
            if (!projectId.equals(parsed.projectId()) || !evaluatorVersionId.equals(parsed.evaluatorVersionId())) return invalid();
            return new PushEvaluatorControlAdmissionSnapshot(State.AVAILABLE, parsed);
        } catch (Exception malformed) {
            // Do not expose malformed stored content through exception messages or logs.
            return invalid();
        }
    }

    private static PushEvaluatorControlAdmissionSnapshot invalid() {
        return new PushEvaluatorControlAdmissionSnapshot(State.INVALID, null);
    }
}
