package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.tool.SourceToolDefinitions;
import com.svedentsov.qa.orchestration.runtime.source.tool.SourceToolFailureCode;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeNativeEventType;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptFailureCode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeV2ContractManifestTest {

    private static final String CONTRACT_RESOURCE = "/contracts/agent-runtime-v2-contract.json";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void canonicalRunStatusesMatchRuntimeEnumAndLegacyNamesAreMappedExplicitly() {
        JsonNode contract = contract();
        JsonNode runContract = contract.path("statusContracts").path("run");
        Map<String, JsonNode> manifestStatuses = indexBy(runContract.path("values"), "name");

        assertThat(contract.path("contractId").asText()).isEqualTo("agent-runtime-v2");
        assertThat(contract.path("contractVersion").asText()).isEqualTo("2.2.0");
        assertThat(manifestStatuses.keySet())
                .containsExactlyInAnyOrderElementsOf(enumNames());

        for (AgentRuntimeStatus status : AgentRuntimeStatus.values()) {
            JsonNode declared = manifestStatuses.get(status.name());
            assertThat(declared)
                    .as("manifest entry for %s", status)
                    .isNotNull();
            assertThat(declared.path("successful").asBoolean())
                    .as("successful flag for %s", status)
                    .isEqualTo(status.successful());
            assertThat(declared.path("terminal").asBoolean())
                    .as("terminal flag for %s", status)
                    .isEqualTo(status.terminal());
        }

        assertThat(manifestStatuses.entrySet().stream()
                .filter(entry -> entry.getValue().path("successful").asBoolean())
                .map(Map.Entry::getKey))
                .containsExactly(AgentRuntimeStatus.COMPLETED.name());

        Map<String, String> legacyMappings = new LinkedHashMap<>();
        runContract.path("legacyMappings").forEach(mapping -> legacyMappings.put(
                mapping.path("namespace").asText() + ":" + mapping.path("legacyName").asText(),
                mapping.path("canonicalName").asText()
        ));
        assertThat(legacyMappings).containsExactlyInAnyOrderEntriesOf(Map.of(
                "trajectory:FALLBACK", AgentRuntimeStatus.CONTROLLED_STOP.name(),
                "trajectory:RECOVERABLE_FAILURE", AgentRuntimeStatus.INCOMPLETE.name(),
                "observation:SUCCESS", AgentRuntimeStatus.COMPLETED.name(),
                "observation:FAILURE", AgentRuntimeStatus.FAILED.name(),
                "observation:UNSUPPORTED", AgentRuntimeStatus.INCOMPLETE.name()
        ));
        assertThat(legacyMappings.values()).allMatch(enumNames()::contains);
    }

    @Test
    void sourceLifecycleFailuresCorrelationAndFutureSchemasStayMachineCheckable() {
        JsonNode contract = contract();

        assertThat(textSet(contract.path("statusContracts").path("source").path("values")))
                .containsExactlyInAnyOrder(
                        "UPLOADED",
                        "EXTRACTING",
                        "INDEXING",
                        "READY",
                        "FAILED",
                        "QUARANTINED",
                        "DELETED"
                );

        Map<String, JsonNode> failureCodes = indexBy(contract.path("failureCodes").path("source"), "code");
        assertThat(failureCodes.keySet()).containsExactlyInAnyOrder(
                "SOURCE_NOT_BOUND",
                "SOURCE_NOT_READY",
                "SOURCE_NOT_FOUND",
                "SOURCE_FORBIDDEN",
                "SOURCE_AMBIGUOUS",
                "SOURCE_GONE",
                "EXTRACTION_FAILED",
                "INDEXING_FAILED",
                "NO_RELEVANT_CHUNK",
                "STALE_SOURCE_VERSION",
                "PAYLOAD_TOO_LARGE"
        );
        assertThat(failureCodes.values())
                .allSatisfy(failure -> assertThat(failure.path("publicCode").asText()).isNotBlank());
        assertThat(failureCodes.get("SOURCE_FORBIDDEN").path("publicCode").asText())
                .isEqualTo("SOURCE_NOT_FOUND");
        assertThat(failureCodes.get("SOURCE_FORBIDDEN").path("auditOnly").asBoolean()).isTrue();
        assertThat(textSet(contract.path("failureCodes").path("contextPacket")))
                .containsExactlyInAnyOrder(
                        java.util.Arrays.stream(AgentContextPacketFailureCode.values())
                                .map(Enum::name)
                                .toArray(String[]::new)
                );

        JsonNode correlation = contract.path("correlation");
        Set<String> requiredTurnTraceFields = textSet(correlation.path("requiredTurnTraceFields"));
        Set<String> requiredToolEventFields = textSet(correlation.path("requiredToolEventFields"));
        Set<String> optionalExecutionFields = textSet(correlation.path("optionalExecutionFields"));
        Set<String> lineageFields = textSet(correlation.path("lineageFields"));
        assertThat(requiredTurnTraceFields).containsExactlyInAnyOrder(
                "sessionId",
                "branchId",
                "turnId",
                "taskId",
                "runId"
        );
        assertThat(requiredToolEventFields).containsExactly("toolCallId");
        assertThat(optionalExecutionFields).containsExactlyInAnyOrder(
                "executionId",
                "workspaceId"
        );
        assertThat(lineageFields).containsExactlyInAnyOrder(
                "sourceId",
                "versionId"
        );
        assertThat(requiredTurnTraceFields)
                .doesNotContainAnyElementsOf(requiredToolEventFields)
                .doesNotContainAnyElementsOf(optionalExecutionFields)
                .doesNotContainAnyElementsOf(lineageFields);

        JsonNode schemas = contract.path("schemas");
        assertThat(fieldNames(schemas)).containsExactlyInAnyOrder(
                "RunEnvelope",
                "SourceHandle",
                "InternalSourceRecord",
                "SessionArtifactBinding",
                "EvidenceRecord",
                "Citation",
                "ContextPacket"
        );
        schemas.properties().forEach(schema -> assertRequiredFieldsAreDeclared(schema.getKey(), schema.getValue()));

        assertThat(fieldNames(schemas.path("SourceHandle").path("fields"))).contains(
                "sourceId",
                "versionId",
                "contentHash",
                "status",
                "failureCode"
        );
        assertThat(fieldNames(schemas.path("SourceHandle").path("fields")))
                .doesNotContain("ownerId", "tenantId", "projectId", "spaceId", "storageUri", "filePath");
        assertThat(fieldNames(schemas.path("InternalSourceRecord").path("fields"))).contains(
                "ownerId",
                "tenantId",
                "projectId",
                "spaceId",
                "storageUri"
        );
        assertThat(schemas.path("SourceHandle").path("fields").path("status").path("ref").asText())
                .isEqualTo("statusContracts.source");
        assertThat(schemas.path("SourceHandle").path("fields").path("failureCode").path("ref").asText())
                .isEqualTo("failureCodes.source");

        assertThat(textSet(schemas.path("Citation").path("required")))
                .containsExactlyInAnyOrder(
                        "citationId",
                        "assistantMessageId",
                        "ordinal",
                        "evidenceId",
                        "sourceId",
                        "versionId",
                        "chunkId",
                        "contentHash"
                );
        assertThat(textSet(schemas.path("EvidenceRecord").path("required"))).contains(
                "evidenceId",
                "runId",
                "toolCallId",
                "sourceId",
                "versionId",
                "excerptHash",
                "recordedAt"
        );
        assertThat(textSet(schemas.path("RunEnvelope").path("required")))
                .doesNotContain("executionId", "workspaceId");
        assertThat(schemas.path("RunEnvelope").path("fields").path("status").path("ref").asText())
                .isEqualTo("statusContracts.run");

        JsonNode contextFields = schemas.path("ContextPacket").path("fields");
        assertThat(fieldNames(contextFields)).contains(
                "parentRunId",
                "parentToolCallId",
                "allowedSources",
                "evidence",
                "aclScope",
                "capabilityScope",
                "remainingBudget",
                "expiresAt",
                "decisionDigest",
                "requestModelName",
                "keyId",
                "integritySignature"
        );
        assertThat(contextFields.path("allowScopeExpansion").path("const").asBoolean()).isFalse();
    }

    @Test
    void coreSourceToolsStayAlwaysVisibleStrictBoundedAndEvidenceFirst() {
        JsonNode sourceTools = contract().path("coreSourceTools");
        assertThat(sourceTools.path("alwaysVisible").asBoolean()).isTrue();
        assertThat(sourceTools.path("deferrable").asBoolean()).isFalse();
        assertThat(sourceTools.path("requiresApproval").asBoolean()).isFalse();
        assertThat(sourceTools.path("readOnly").asBoolean()).isTrue();
        assertThat(sourceTools.path("successfulSourceCountMinimum").asInt()).isEqualTo(1);
        assertThat(sourceTools.path("trustBoundary").asText()).isEqualTo("UNTRUSTED_SOURCE_CONTENT");

        Map<String, JsonNode> tools = indexBy(sourceTools.path("tools"), "providerName");
        assertThat(tools.keySet()).containsExactlyElementsOf(
                SourceToolDefinitions.all().stream()
                        .map(SourceToolDefinitions.Definition::providerName)
                        .toList()
        );
        SourceToolDefinitions.all().forEach(definition -> {
            JsonNode declared = tools.get(definition.providerName());
            assertThat(declared.path("runtimeDecisionType").asText())
                    .isEqualTo(definition.runtimeDecisionType());
            assertThat(declared.path("additionalProperties").asBoolean()).isFalse();
            assertThat(textSet(declared.path("required")))
                    .containsExactlyInAnyOrderElementsOf(textSet(
                            new ObjectMapper().valueToTree(definition.inputSchema().get("required"))
                    ));
        });
        assertThat(tools.get("source_read").path("commitsEvidenceBeforeContinuation").asBoolean()).isTrue();
        assertThat(tools.get("source_search").path("commitsEvidenceBeforeContinuation").asBoolean()).isTrue();
        assertThat(indexBy(contract().path("failureCodes").path("sourceTool"), "code").keySet())
                .containsExactlyInAnyOrder(
                        java.util.Arrays.stream(SourceToolFailureCode.values())
                                .map(Enum::name)
                                .toArray(String[]::new)
                );
    }

    @Test
    void nativeTranscriptIsFailClosedBoundedAppendOnlyAndDisabledByDefault() {
        JsonNode contract = contract();
        JsonNode transcript = contract.path("nativeTranscript");

        assertThat(transcript.path("enabledByDefault").asBoolean()).isFalse();
        assertThat(transcript.path("startupRecoveryEnabledByDefault").asBoolean()).isFalse();
        assertThat(transcript.path("appendOnlyEvents").asBoolean()).isTrue();
        assertThat(transcript.path("decisionPendingBeforeExecution").asBoolean()).isTrue();
        assertThat(transcript.path("observationAndCheckpointAtomic").asBoolean()).isTrue();
        assertThat(transcript.path("orderedToolPairs").asBoolean()).isTrue();
        assertThat(transcript.path("ambiguousSideEffectStatus").asText())
                .isEqualTo("RECOVERY_ACTION_REQUIRED");
        assertThat(transcript.path("payloadBytesMaximum").asInt()).isEqualTo(65_536);
        assertThat(transcript.path("seedBytesMaximum").asInt()).isEqualTo(131_072);
        assertThat(transcript.path("providerUsageBytesMaximum").asInt()).isEqualTo(8_192);
        assertThat(textSet(transcript.path("eventTypes"))).containsExactlyInAnyOrder(
                java.util.Arrays.stream(AgentRuntimeNativeEventType.values())
                        .map(Enum::name)
                        .toArray(String[]::new)
        );
        assertThat(textSet(contract.path("failureCodes").path("nativeTranscript")))
                .containsExactlyInAnyOrder(
                        java.util.Arrays.stream(AgentRuntimeTranscriptFailureCode.values())
                                .map(Enum::name)
                                .toArray(String[]::new)
                );
        assertThat(textSet(transcript.path("forbiddenPersistedKeys")))
                .contains("storageUri", "filePath", "ownerId", "internalAcl", "secret", "token");
    }

    private void assertRequiredFieldsAreDeclared(String schemaName, JsonNode schema) {
        assertThat(schema.path("required").isArray())
                .as("%s.required is an array", schemaName)
                .isTrue();
        assertThat(schema.path("fields").isObject())
                .as("%s.fields is an object", schemaName)
                .isTrue();
        assertThat(textSet(schema.path("required")))
                .as("required fields declared by %s", schemaName)
                .isSubsetOf(fieldNames(schema.path("fields")));
    }

    private Set<String> enumNames() {
        Set<String> values = new LinkedHashSet<>();
        for (AgentRuntimeStatus status : AgentRuntimeStatus.values()) {
            values.add(status.name());
        }
        return values;
    }

    private Map<String, JsonNode> indexBy(JsonNode array, String field) {
        assertThat(array.isArray()).as("array containing %s", field).isTrue();
        Map<String, JsonNode> indexed = new LinkedHashMap<>();
        array.forEach(entry -> {
            String key = entry.path(field).asText();
            assertThat(key).isNotBlank();
            assertThat(indexed.put(key, entry))
                    .as("duplicate %s value %s", field, key)
                    .isNull();
        });
        return indexed;
    }

    private Set<String> textSet(JsonNode array) {
        assertThat(array.isArray()).isTrue();
        Set<String> values = new LinkedHashSet<>();
        array.forEach(value -> {
            String text = value.asText();
            assertThat(text).isNotBlank();
            assertThat(values.add(text)).as("duplicate value %s", text).isTrue();
        });
        return values;
    }

    private Set<String> fieldNames(JsonNode object) {
        assertThat(object.isObject()).isTrue();
        Set<String> names = new LinkedHashSet<>();
        object.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private JsonNode contract() {
        try (InputStream stream = getClass().getResourceAsStream(CONTRACT_RESOURCE)) {
            assertThat(stream)
                    .as("contract resource %s", CONTRACT_RESOURCE)
                    .isNotNull();
            return objectMapper.readTree(stream);
        } catch (IOException error) {
            throw new IllegalStateException("Не удалось прочитать contract manifest " + CONTRACT_RESOURCE, error);
        }
    }
}
