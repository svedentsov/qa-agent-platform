package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetScmResolver.ResolvedChangeSet;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

@Component
final class WorkspaceChangeSetCaptureArtifactCodec {

    private static final Set<String> FIELDS = Set.of(
            "schemaVersion", "repositoryId", "baseRef", "baseCommit",
            "headRef", "headCommit", "observedAt", "evidenceHash");
    private static final Pattern COMMIT = Pattern.compile("([0-9a-f]{40}|[0-9a-f]{64})");

    private final ObjectMapper mapper;

    WorkspaceChangeSetCaptureArtifactCodec(ObjectMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper").copy().findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    String success(ResolvedChangeSet value) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("schemaVersion", "qa-context-change-set-v1");
        payload.put("repositoryId", value.repositoryId());
        payload.put("baseRef", value.baseRef());
        payload.put("baseCommit", value.baseCommit());
        payload.put("headRef", value.headRef());
        payload.put("headCommit", value.headCommit());
        payload.put("observedAt", value.observedAt());
        payload.put("evidenceHash", value.evidenceHash());
        return json(payload);
    }

    VerifiedArtifact verifySuccess(
            WorkspaceChangeSetCaptureTaskEnvelope envelope,
            String payloadJson
    ) {
        try {
            JsonNode root = mapper.readTree(payloadJson);
            if (root == null || !root.isObject() || !fields(root).equals(FIELDS)
                    || !"qa-context-change-set-v1".equals(text(root, "schemaVersion"))
                    || !envelope.repositoryId().equals(text(root, "repositoryId"))
                    || !envelope.baseRef().equals(text(root, "baseRef"))
                    || !envelope.headRef().equals(text(root, "headRef"))) {
                throw invalid(null);
            }
            String baseCommit = text(root, "baseCommit");
            String headCommit = text(root, "headCommit");
            Instant observedAt = Instant.parse(text(root, "observedAt"));
            String evidenceHash = text(root, "evidenceHash");
            if (!COMMIT.matcher(baseCommit).matches() || !COMMIT.matcher(headCommit).matches()
                    || baseCommit.equals(headCommit)
                    || !WorkspaceChangeSetCaptureHashing.evidenceHash(
                    envelope.inputHash(), baseCommit, headCommit, observedAt).equals(evidenceHash)) {
                throw invalid(null);
            }
            return new VerifiedArtifact(payloadJson, observedAt, evidenceHash);
        } catch (WorkspaceChangeSetCaptureException error) {
            throw error;
        } catch (Exception error) {
            throw invalid(error);
        }
    }

    String failure(String failureCode) {
        return json(Map.of(
                "schemaVersion", "qa-context-capture-failure-v1",
                "failureCode", safeFailureCode(failureCode)));
    }

    String safeFailureCode(String value) {
        return value != null && value.matches("[A-Z0-9][A-Z0-9._:-]{0,159}")
                ? value : "CONTEXT_CAPTURE_FAILED";
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new WorkspaceChangeSetCaptureException(
                    "CONTEXT_CAPTURE_ARTIFACT_ENCODING_FAILED", error);
        }
    }

    private WorkspaceChangeSetCaptureException invalid(Throwable cause) {
        return new WorkspaceChangeSetCaptureException(
                "CONTEXT_CAPTURE_ARTIFACT_INVALID", cause);
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw invalid(null);
        }
        return value.textValue();
    }

    record VerifiedArtifact(String payloadJson, Instant observedAt, String evidenceHash) {
    }
}
