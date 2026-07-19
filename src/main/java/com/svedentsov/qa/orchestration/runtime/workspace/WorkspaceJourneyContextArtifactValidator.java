package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore.StoredArtifact;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Requirement;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.JourneySource;

/** Binds a J8 context kind to one immutable artifact type and payload schema. */
@Component
final class WorkspaceJourneyContextArtifactValidator {

    private static final Map<ContextKind, Schema> SCHEMAS = schemas();
    private static final Set<String> REQUIREMENT_FIELDS = Set.of("schemaVersion", "requirement");
    private static final Set<String> CHANGE_SET_FIELDS = Set.of(
            "schemaVersion", "repositoryId", "baseRef", "baseCommit",
            "headRef", "headCommit", "observedAt", "evidenceHash");
    private static final Set<String> J5_OPENAPI_FIELDS = Set.of(
            "schemaVersion", "specificationId", "specificationVersion", "documentHash",
            "endpoints", "observedAt");
    private static final Set<String> J5_OPENAPI_ENDPOINT_FIELDS = Set.of(
            "operationId", "pathTemplate", "method", "sensitivity", "requestSchemaHash",
            "responseSchemaHash", "pathParameters", "resourceIdentifierParameters");
    private static final Set<String> J5_CODE_FIELDS = Set.of(
            "schemaVersion", "repositoryId", "commitHash", "treeHash", "files", "observedAt");
    private static final Set<String> J5_CODE_FILE_FIELDS = Set.of("path", "contentHash");
    private static final Set<String> J5_ACCESS_POLICY_FIELDS = Set.of(
            "schemaVersion", "openApiDocumentHash", "codeTreeHash", "rules",
            "unknownOperationIds", "observedAt");
    private static final Set<String> J5_ACCESS_RULE_FIELDS = Set.of(
            "ruleId", "operationId", "effect", "principal", "resourceBoundary",
            "certainty", "criticality", "evidenceKind", "evidenceContentHash");
    private static final Set<String> J7_RELEASE_CANDIDATE_FIELDS = Set.of(
            "schemaVersion", "releaseId", "releaseVersion", "candidateId",
            "environment", "sourceRevision", "asOf");
    private static final Set<String> J7_QUALITY_EVIDENCE_FIELDS = Set.of(
            "schemaVersion", "sourceRuns");
    private static final Set<String> J7_SOURCE_RUN_FIELDS = Set.of("source", "runId");
    private static final Set<String> DATA_SCHEMA_FIELDS = Set.of(
            "schemaVersion", "schemaId", "schemaRevision", "schemaHash", "constraintsHash",
            "sourceSnapshotHash", "fields", "purpose", "strategy", "sourceClass",
            "sensitivity", "requestedRows", "deterministicSeed", "storageClass",
            "mutationMode", "retentionSeconds", "bindings", "capturedAt");
    private static final Set<String> PRIVACY_POLICY_FIELDS = Set.of(
            "schemaVersion", "policy", "capturedAt");
    private static final Set<String> ALLOWED_ENVIRONMENT_FIELDS = Set.of(
            "schemaVersion", "environmentId", "environmentClass", "projectId",
            "allowedDataClasses", "accessPolicyHash", "validFrom", "expiresAt", "receiptDigest");
    private static final Pattern J7_TOKEN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:/-]*$");
    private static final Pattern J7_REVISION = Pattern.compile("^(?:[0-9a-f]{40}|[0-9a-f]{64})$");

    private final ObjectMapper objectMapper;

    WorkspaceJourneyContextArtifactValidator(ObjectMapper objectMapper) {
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules()
                : objectMapper;
        this.objectMapper = source.copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature());
    }

    ValidatedArtifact validate(ContextKind kind, int schemaVersion, StoredArtifact artifact) {
        ContextKind exactKind = Objects.requireNonNull(kind, "kind");
        StoredArtifact stored = Objects.requireNonNull(artifact, "artifact");
        Schema schema = Objects.requireNonNull(SCHEMAS.get(exactKind), "context schema");
        if (schemaVersion != schema.version()
                || !schema.artifactType().equals(stored.artifactType())) {
            throw rejected("QA_ASSISTANT_CONTEXT_SCHEMA_BINDING_INVALID");
        }
        try {
            JsonNode payload = objectMapper.readTree(stored.payloadJson());
            if (payload == null || !payload.isObject()
                    || !schema.schemaId().equals(text(payload, "schemaVersion"))) {
                throw rejected("QA_ASSISTANT_CONTEXT_PAYLOAD_SCHEMA_INVALID");
            }
            Requirement requirement = null;
            WorkspaceJourneyChangeSetContext changeSet = null;
            DataSchemaContext dataSchema = null;
            PrivacyPolicyContext privacyPolicy = null;
            AllowedEnvironmentContext allowedEnvironment = null;
            ReleaseCandidateContext releaseCandidate = null;
            QualityEvidenceContext qualityEvidence = null;
            if (exactKind == ContextKind.REQUIREMENT_SNAPSHOT) {
                if (!fields(payload).equals(REQUIREMENT_FIELDS)
                        || !payload.path("requirement").isObject()) {
                    throw rejected("J1_REQUIREMENT_CONTEXT_SHAPE_INVALID");
                }
                requirement = objectMapper.treeToValue(payload.path("requirement"), Requirement.class);
            } else if (exactKind == ContextKind.CHANGE_SET) {
                if (!fields(payload).equals(CHANGE_SET_FIELDS)) {
                    throw rejected("J2_CHANGE_SET_CONTEXT_SHAPE_INVALID");
                }
                changeSet = new WorkspaceJourneyChangeSetContext(
                        text(payload, "repositoryId"),
                        text(payload, "baseRef"),
                        text(payload, "baseCommit"),
                        text(payload, "headRef"),
                        text(payload, "headCommit"),
                        objectMapper.treeToValue(payload.path("observedAt"), java.time.Instant.class),
                        text(payload, "evidenceHash"));
            } else if (exactKind == ContextKind.OPENAPI_SNAPSHOT) {
                requireFields(payload, J5_OPENAPI_FIELDS,
                        "J5_OPENAPI_CONTEXT_SHAPE_INVALID");
                requireObjectArrayShape(payload, "endpoints", J5_OPENAPI_ENDPOINT_FIELDS,
                        20_000, "J5_OPENAPI_CONTEXT_ENDPOINTS_INVALID");
                requireTextArray(payload, "endpoints", "pathParameters",
                        128, "J5_OPENAPI_CONTEXT_PATH_PARAMETERS_INVALID");
                requireTextArray(payload, "endpoints", "resourceIdentifierParameters",
                        128, "J5_OPENAPI_CONTEXT_RESOURCE_PARAMETERS_INVALID");
            } else if (exactKind == ContextKind.CODE_SNAPSHOT) {
                requireFields(payload, J5_CODE_FIELDS, "J5_CODE_CONTEXT_SHAPE_INVALID");
                requireObjectArrayShape(payload, "files", J5_CODE_FILE_FIELDS,
                        50_000, "J5_CODE_CONTEXT_FILES_INVALID");
            } else if (exactKind == ContextKind.ACCESS_POLICY) {
                requireFields(payload, J5_ACCESS_POLICY_FIELDS,
                        "J5_ACCESS_POLICY_CONTEXT_SHAPE_INVALID");
                requireObjectArrayShape(payload, "rules", J5_ACCESS_RULE_FIELDS,
                        50_000, true, "J5_ACCESS_POLICY_CONTEXT_RULES_INVALID");
                requireTopLevelTextArray(payload, "unknownOperationIds", 20_000,
                        "J5_ACCESS_POLICY_CONTEXT_UNKNOWN_OPERATIONS_INVALID");
            } else if (exactKind == ContextKind.RELEASE_CANDIDATE) {
                requireFields(payload, J7_RELEASE_CANDIDATE_FIELDS,
                        "J7_RELEASE_CANDIDATE_CONTEXT_SHAPE_INVALID");
                releaseCandidate = releaseCandidate(payload);
            } else if (exactKind == ContextKind.QUALITY_EVIDENCE) {
                requireFields(payload, J7_QUALITY_EVIDENCE_FIELDS,
                        "J7_QUALITY_EVIDENCE_CONTEXT_SHAPE_INVALID");
                qualityEvidence = qualityEvidence(payload);
            } else if (exactKind == ContextKind.DATA_SCHEMA) {
                requireFields(payload, DATA_SCHEMA_FIELDS, "J6_DATA_SCHEMA_CONTEXT_SHAPE_INVALID");
                dataSchema = objectMapper.treeToValue(payload, DataSchemaContext.class);
            } else if (exactKind == ContextKind.PRIVACY_POLICY) {
                requireFields(payload, PRIVACY_POLICY_FIELDS, "J6_PRIVACY_POLICY_CONTEXT_SHAPE_INVALID");
                privacyPolicy = objectMapper.treeToValue(payload, PrivacyPolicyContext.class);
            } else if (exactKind == ContextKind.ALLOWED_ENVIRONMENT) {
                requireFields(payload, ALLOWED_ENVIRONMENT_FIELDS,
                        "J6_ALLOWED_ENVIRONMENT_CONTEXT_SHAPE_INVALID");
                allowedEnvironment = objectMapper.treeToValue(payload, AllowedEnvironmentContext.class);
            }
            return new ValidatedArtifact(schema, stored, payload, requirement, changeSet,
                    dataSchema, privacyPolicy, allowedEnvironment,
                    releaseCandidate, qualityEvidence);
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            SecurityException rejected = rejected("QA_ASSISTANT_CONTEXT_PAYLOAD_SCHEMA_INVALID");
            rejected.initCause(error);
            throw rejected;
        }
    }

    Schema schema(ContextKind kind) {
        return Objects.requireNonNull(SCHEMAS.get(Objects.requireNonNull(kind, "kind")), "context schema");
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isTextual() ? value.textValue() : "";
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private void requireFields(JsonNode payload, Set<String> expected, String code) {
        if (!fields(payload).equals(expected)) {
            throw rejected(code);
        }
    }

    private void requireObjectArrayShape(
            JsonNode payload,
            String field,
            Set<String> expectedFields,
            int maximum,
            String code
    ) {
        requireObjectArrayShape(payload, field, expectedFields, maximum, false, code);
    }

    private void requireObjectArrayShape(
            JsonNode payload,
            String field,
            Set<String> expectedFields,
            int maximum,
            boolean allowEmpty,
            String code
    ) {
        JsonNode values = payload.path(field);
        if (!values.isArray() || (!allowEmpty && values.isEmpty()) || values.size() > maximum) {
            throw rejected(code);
        }
        for (JsonNode value : values) {
            if (!value.isObject() || !fields(value).equals(expectedFields)) {
                throw rejected(code);
            }
        }
    }

    private void requireTextArray(
            JsonNode payload,
            String objectArrayField,
            String textArrayField,
            int maximum,
            String code
    ) {
        for (JsonNode object : payload.path(objectArrayField)) {
            requireTextArrayValue(object.path(textArrayField), maximum, code);
        }
    }

    private void requireTopLevelTextArray(
            JsonNode payload,
            String field,
            int maximum,
            String code
    ) {
        requireTextArrayValue(payload.path(field), maximum, code);
    }

    private void requireTextArrayValue(JsonNode values, int maximum, String code) {
        if (!values.isArray() || values.size() > maximum) {
            throw rejected(code);
        }
        Set<String> unique = new LinkedHashSet<>();
        for (JsonNode value : values) {
            if (!value.isTextual() || value.textValue().isBlank()
                    || !unique.add(value.textValue())) {
                throw rejected(code);
            }
        }
    }

    private ReleaseCandidateContext releaseCandidate(JsonNode payload) {
        try {
            String releaseId = j7Token(payload, "releaseId", 160);
            String releaseVersion = j7Token(payload, "releaseVersion", 120);
            String candidateId = j7Token(payload, "candidateId", 160);
            String environment = j7Token(payload, "environment", 80);
            String sourceRevision = text(payload, "sourceRevision");
            if (!J7_REVISION.matcher(sourceRevision).matches()) {
                throw rejected("J7_RELEASE_CANDIDATE_CONTEXT_INVALID");
            }
            return new ReleaseCandidateContext(
                    releaseId, releaseVersion, candidateId, environment, sourceRevision,
                    objectMapper.treeToValue(payload.path("asOf"), java.time.Instant.class));
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            SecurityException rejected = rejected("J7_RELEASE_CANDIDATE_CONTEXT_INVALID");
            rejected.initCause(error);
            throw rejected;
        }
    }

    private QualityEvidenceContext qualityEvidence(JsonNode payload) {
        JsonNode sourceRuns = payload.path("sourceRuns");
        if (!sourceRuns.isArray() || sourceRuns.size() != JourneySource.values().length) {
            throw rejected("J7_QUALITY_EVIDENCE_CONTEXT_SHAPE_INVALID");
        }
        EnumMap<JourneySource, UUID> selected = new EnumMap<>(JourneySource.class);
        try {
            for (JsonNode sourceRun : sourceRuns) {
                if (!sourceRun.isObject() || !fields(sourceRun).equals(J7_SOURCE_RUN_FIELDS)) {
                    throw rejected("J7_QUALITY_EVIDENCE_SOURCE_RUN_INVALID");
                }
                JourneySource source = JourneySource.valueOf(text(sourceRun, "source"));
                UUID runId = UUID.fromString(text(sourceRun, "runId"));
                if (selected.put(source, runId) != null) {
                    throw rejected("J7_QUALITY_EVIDENCE_SOURCE_DUPLICATED");
                }
            }
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            SecurityException rejected = rejected("J7_QUALITY_EVIDENCE_SOURCE_RUN_INVALID");
            rejected.initCause(error);
            throw rejected;
        }
        if (!selected.keySet().equals(Set.of(JourneySource.values()))
                || new HashSet<>(selected.values()).size() != JourneySource.values().length) {
            throw rejected("J7_QUALITY_EVIDENCE_RUN_SET_INVALID");
        }
        return new QualityEvidenceContext(Map.copyOf(selected));
    }

    private String j7Token(JsonNode payload, String field, int maximum) {
        String value = text(payload, field);
        if (value.isBlank() || value.length() > maximum || !J7_TOKEN.matcher(value).matches()) {
            throw rejected("J7_RELEASE_CANDIDATE_CONTEXT_INVALID");
        }
        return value;
    }

    private SecurityException rejected(String code) {
        return new SecurityException(code);
    }

    private static Map<ContextKind, Schema> schemas() {
        Map<ContextKind, Schema> result = new EnumMap<>(ContextKind.class);
        for (ContextKind kind : ContextKind.values()) {
            String token = kind.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
            int version = kind == ContextKind.EXPLORATION_CHARTER ? 2 : 1;
            result.put(kind, new Schema(
                    kind, "qa.context." + token, version,
                    "qa-context-" + token + "-v" + version));
        }
        return Map.copyOf(result);
    }

    record Schema(ContextKind kind, String artifactType, int version, String schemaId) {
    }

    record ValidatedArtifact(
            Schema schema,
            StoredArtifact stored,
            JsonNode payload,
            Requirement requirement,
            WorkspaceJourneyChangeSetContext changeSet,
            DataSchemaContext dataSchema,
            PrivacyPolicyContext privacyPolicy,
            AllowedEnvironmentContext allowedEnvironment,
            ReleaseCandidateContext releaseCandidate,
            QualityEvidenceContext qualityEvidence
    ) {
    }

    record ReleaseCandidateContext(
            String releaseId,
            String releaseVersion,
            String candidateId,
            String environment,
            String sourceRevision,
            java.time.Instant asOf
    ) {
        ReleaseCandidateContext {
            Objects.requireNonNull(releaseId, "releaseId");
            Objects.requireNonNull(releaseVersion, "releaseVersion");
            Objects.requireNonNull(candidateId, "candidateId");
            Objects.requireNonNull(environment, "environment");
            Objects.requireNonNull(sourceRevision, "sourceRevision");
            Objects.requireNonNull(asOf, "asOf");
        }
    }

    record QualityEvidenceContext(Map<JourneySource, UUID> sourceRuns) {
        QualityEvidenceContext {
            sourceRuns = Map.copyOf(Objects.requireNonNull(sourceRuns, "sourceRuns"));
        }
    }
}
