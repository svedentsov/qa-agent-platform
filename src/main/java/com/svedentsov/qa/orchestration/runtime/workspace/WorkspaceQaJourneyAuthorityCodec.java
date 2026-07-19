package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.StartRunRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.VerifiedContext;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Canonical J8 verified-context binding and durable authority envelope codec. */
@Component
final class WorkspaceQaJourneyAuthorityCodec {

    private static final TypeReference<List<VerifiedContext>> VERIFIED_CONTEXT_LIST =
            new TypeReference<>() { };

    private final ObjectMapper objectMapper;

    WorkspaceQaJourneyAuthorityCodec(ObjectMapper objectMapper) {
        ObjectMapper source = Objects.requireNonNull(objectMapper, "objectMapper");
        this.objectMapper = source.copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature());
    }

    Authority authority(StartRunRequest request) {
        StartRunRequest value = Objects.requireNonNull(request, "request");
        List<ContextReference> references = value.verifiedContext().stream()
                .map(context -> new ContextReference(
                        context.kind().name(), context.artifactRef(),
                        artifactId(context.artifactRef()), context.artifactType(),
                        context.schemaVersion(), context.artifactHash(),
                        context.evidence().evidenceId(), context.evidence().source(),
                        context.evidence().observedAt()))
                .toList();
        return new Authority(
                value.scope().scopeHash(), value.binding().planHash(),
                value.binding().bindingHash(), references);
    }

    String writeContext(List<VerifiedContext> context) {
        try {
            return objectMapper.writeValueAsString(
                    List.copyOf(context == null ? List.of() : context));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException(
                    "QA_ASSISTANT_CONTEXT_REFERENCES_CANNOT_BE_ENCODED", error);
        }
    }

    List<VerifiedContext> readContext(String json) {
        try {
            List<VerifiedContext> context = objectMapper.readValue(json, VERIFIED_CONTEXT_LIST);
            List<VerifiedContext> result = List.copyOf(context == null ? List.of() : context);
            if (result.size() > 128
                    || result.stream().map(VerifiedContext::kind).distinct().count()
                    != result.size()) {
                throw new IllegalStateException("QA_ASSISTANT_STORED_CONTEXT_REFERENCES_INVALID");
            }
            return result;
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw new IllegalStateException("QA_ASSISTANT_STORED_CONTEXT_REFERENCES_INVALID", error);
        }
    }

    boolean matchesPlan(StartRunRequest request, String planJson) {
        try {
            JsonNode steps = objectMapper.readTree(planJson).path("steps");
            JsonNode expected = objectMapper.valueToTree(authorityMap(authority(request)));
            if (!steps.isArray() || steps.isEmpty()) {
                return false;
            }
            for (JsonNode step : steps) {
                JsonNode input = objectMapper.readTree(step.path("inputJson").asText(""));
                if (input == null || !input.path("workspaceJourneyAuthority").equals(expected)) {
                    return false;
                }
            }
            return true;
        } catch (Exception error) {
            return false;
        }
    }

    Map<String, Object> authorityMap(Authority authority) {
        List<Map<String, Object>> contexts = authority.contextReferences().stream()
                .map(reference -> Map.<String, Object>of(
                        "kind", reference.kind(),
                        "artifactRef", reference.artifactRef(),
                        "artifactId", reference.artifactId().toString(),
                        "artifactType", reference.artifactType(),
                        "schemaVersion", reference.schemaVersion(),
                        "contentHash", reference.contentHash(),
                        "evidenceId", reference.evidenceId().toString(),
                        "evidenceSource", reference.evidenceSource(),
                        "verifiedAt", reference.verifiedAt().toString()))
                .toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", "workspace-journey-authority-v1");
        result.put("scopeHash", authority.scopeHash());
        result.put("planHash", authority.planHash());
        result.put("bindingHash", authority.bindingHash());
        result.put("contextReferences", contexts);
        return Map.copyOf(result);
    }

    private UUID artifactId(String artifactRef) {
        try {
            return UUID.fromString(artifactRef);
        } catch (IllegalArgumentException error) {
            throw new SecurityException("QA_ASSISTANT_CONTEXT_ARTIFACT_ID_INVALID", error);
        }
    }
}
