package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.FieldType;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.TestDataStrategy;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Контракты серверного захвата трёх проверенных контекстов J6. */
public final class J6TestDataContextContracts {

    public static final String DATA_SCHEMA_ARTIFACT_TYPE = "qa.context.data-schema";
    public static final String PRIVACY_POLICY_ARTIFACT_TYPE = "qa.context.privacy-policy";
    public static final String ENVIRONMENT_ARTIFACT_TYPE = "qa.context.allowed-environment";
    public static final String POLICY_VERSION = "j6-local-synthetic-policy-v1";

    private J6TestDataContextContracts() {
    }

    public record StrategyView(
            TestDataStrategy strategy,
            String label,
            boolean available,
            String unavailableReason
    ) {
        public StrategyView {
            strategy = Objects.requireNonNull(strategy, "strategy");
            label = text(label, "label", 160);
            unavailableReason = optionalText(unavailableReason, 240);
            if (available && !unavailableReason.isEmpty()) {
                throw new IllegalArgumentException("J6_AVAILABLE_STRATEGY_HAS_FAILURE_REASON");
            }
        }
    }

    public record PolicyView(
            UUID workspaceId,
            boolean available,
            String environmentId,
            String environmentLabel,
            String environmentClass,
            int maximumRows,
            long maximumRetentionSeconds,
            List<FieldType> fieldTypes,
            List<StrategyView> strategies,
            String storageDescription,
            String unavailableReason
    ) {
        public PolicyView {
            workspaceId = requiredId(workspaceId, "workspaceId");
            environmentId = optionalText(environmentId, 160);
            environmentLabel = text(environmentLabel, "environmentLabel", 200);
            environmentClass = optionalText(environmentClass, 80);
            if (maximumRows < 1 || maximumRows > 10_000
                    || maximumRetentionSeconds < 3_600L
                    || maximumRetentionSeconds > 2_592_000L) {
                throw new IllegalArgumentException("J6_CONTEXT_POLICY_LIMIT_INVALID");
            }
            fieldTypes = List.copyOf(fieldTypes == null ? List.of() : fieldTypes);
            strategies = List.copyOf(strategies == null ? List.of() : strategies);
            storageDescription = text(storageDescription, "storageDescription", 240);
            unavailableReason = optionalText(unavailableReason, 240);
            if (fieldTypes.isEmpty() || strategies.size() != TestDataStrategy.values().length
                    || strategies.stream().map(StrategyView::strategy).collect(
                    java.util.stream.Collectors.toSet()).size() != strategies.size()) {
                throw new IllegalArgumentException("J6_CONTEXT_POLICY_SHAPE_INVALID");
            }
        }
    }

    public record FieldDefinition(
            String name,
            FieldType type,
            boolean required,
            boolean sensitive
    ) {
        public FieldDefinition {
            name = field(name);
            type = Objects.requireNonNull(type, "type");
        }
    }

    public record CreateCommand(
            UUID captureId,
            UUID runId,
            UUID schemaStepId,
            UUID schemaTaskId,
            UUID schemaArtifactId,
            UUID schemaReceiptId,
            UUID schemaEvidenceId,
            UUID policyStepId,
            UUID policyTaskId,
            UUID policyArtifactId,
            UUID policyReceiptId,
            UUID policyEvidenceId,
            UUID environmentStepId,
            UUID environmentTaskId,
            UUID environmentArtifactId,
            UUID environmentReceiptId,
            UUID environmentEvidenceId,
            AssistantScope scope,
            String purpose,
            TestDataStrategy strategy,
            int requestedRows,
            long retentionSeconds,
            List<FieldDefinition> fields,
            String testId,
            String environmentId,
            String environmentLabel,
            int maximumRows,
            long maximumRetentionSeconds,
            long policyValiditySeconds,
            String requestedBy,
            String idempotencyKey
    ) {
        public CreateCommand {
            captureId = requiredId(captureId, "captureId");
            runId = requiredId(runId, "runId");
            schemaStepId = requiredId(schemaStepId, "schemaStepId");
            schemaTaskId = requiredId(schemaTaskId, "schemaTaskId");
            schemaArtifactId = requiredId(schemaArtifactId, "schemaArtifactId");
            schemaReceiptId = requiredId(schemaReceiptId, "schemaReceiptId");
            schemaEvidenceId = requiredId(schemaEvidenceId, "schemaEvidenceId");
            policyStepId = requiredId(policyStepId, "policyStepId");
            policyTaskId = requiredId(policyTaskId, "policyTaskId");
            policyArtifactId = requiredId(policyArtifactId, "policyArtifactId");
            policyReceiptId = requiredId(policyReceiptId, "policyReceiptId");
            policyEvidenceId = requiredId(policyEvidenceId, "policyEvidenceId");
            environmentStepId = requiredId(environmentStepId, "environmentStepId");
            environmentTaskId = requiredId(environmentTaskId, "environmentTaskId");
            environmentArtifactId = requiredId(environmentArtifactId, "environmentArtifactId");
            environmentReceiptId = requiredId(environmentReceiptId, "environmentReceiptId");
            environmentEvidenceId = requiredId(environmentEvidenceId, "environmentEvidenceId");
            List<UUID> generatedIds = List.of(
                    captureId, runId,
                    schemaStepId, schemaTaskId, schemaArtifactId,
                    schemaReceiptId, schemaEvidenceId,
                    policyStepId, policyTaskId, policyArtifactId,
                    policyReceiptId, policyEvidenceId,
                    environmentStepId, environmentTaskId, environmentArtifactId,
                    environmentReceiptId, environmentEvidenceId);
            if (generatedIds.stream().distinct().count() != generatedIds.size()) {
                throw new IllegalArgumentException("J6_CONTEXT_IDS_MUST_BE_UNIQUE");
            }
            scope = Objects.requireNonNull(scope, "scope");
            purpose = safePurpose(purpose);
            strategy = Objects.requireNonNull(strategy, "strategy");
            if (strategy != TestDataStrategy.SYNTHETIC) {
                throw new IllegalArgumentException("J6_REAL_DATA_STRATEGY_UNAVAILABLE");
            }
            if (requestedRows < 1 || requestedRows > maximumRows) {
                throw new IllegalArgumentException("J6_REQUESTED_ROWS_OUTSIDE_POLICY");
            }
            if (retentionSeconds < 3_600L || retentionSeconds > maximumRetentionSeconds) {
                throw new IllegalArgumentException("J6_RETENTION_OUTSIDE_POLICY");
            }
            fields = List.copyOf(fields == null ? List.of() : fields);
            if (fields.isEmpty() || fields.size() > 64 || fields.stream().anyMatch(Objects::isNull)
                    || fields.stream().map(FieldDefinition::name).distinct().count() != fields.size()) {
                throw new IllegalArgumentException("J6_FIELDS_INVALID");
            }
            testId = token(testId, "testId", 200);
            environmentId = token(environmentId, "environmentId", 160);
            environmentLabel = text(environmentLabel, "environmentLabel", 200);
            if (maximumRows < 1 || maximumRows > 10_000
                    || maximumRetentionSeconds < 3_600L
                    || policyValiditySeconds < 300L || policyValiditySeconds > 86_400L) {
                throw new IllegalArgumentException("J6_POLICY_LIMIT_INVALID");
            }
            requestedBy = text(requestedBy, "requestedBy", 160);
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record CaptureView(
            UUID captureId,
            UUID workspaceId,
            String status,
            String purpose,
            TestDataStrategy strategy,
            int requestedRows,
            long retentionSeconds,
            String testId,
            String environmentLabel,
            String requestedBy,
            List<ContextClaim> contextClaims,
            Instant createdAt,
            Instant completedAt
    ) {
        public CaptureView {
            captureId = requiredId(captureId, "captureId");
            workspaceId = requiredId(workspaceId, "workspaceId");
            if (!"SUCCEEDED".equals(status)) {
                throw new IllegalArgumentException("J6_CONTEXT_CAPTURE_STATUS_INVALID");
            }
            purpose = safePurpose(purpose);
            strategy = Objects.requireNonNull(strategy, "strategy");
            if (strategy != TestDataStrategy.SYNTHETIC
                    || requestedRows < 1 || requestedRows > 10_000
                    || retentionSeconds < 3_600L || retentionSeconds > 2_592_000L) {
                throw new IllegalArgumentException("J6_CONTEXT_CAPTURE_LIMIT_INVALID");
            }
            testId = token(testId, "testId", 200);
            environmentLabel = text(environmentLabel, "environmentLabel", 200);
            requestedBy = text(requestedBy, "requestedBy", 160);
            contextClaims = List.copyOf(contextClaims == null ? List.of() : contextClaims);
            Set<ContextKind> expected = EnumSet.of(
                    ContextKind.DATA_SCHEMA,
                    ContextKind.PRIVACY_POLICY,
                    ContextKind.ALLOWED_ENVIRONMENT);
            if (contextClaims.size() != 3
                    || !contextClaims.stream().map(ContextClaim::kind)
                    .collect(java.util.stream.Collectors.toSet()).equals(expected)) {
                throw new IllegalArgumentException("J6_CONTEXT_CLAIMS_INCOMPLETE");
            }
            List<UUID> contextReferences = contextClaims.stream()
                    .flatMap(claim -> java.util.stream.Stream.of(
                            exactContextReference(claim.artifactRef()),
                            exactContextReference(claim.evidenceReceiptRef())))
                    .toList();
            if (contextClaims.stream().anyMatch(claim -> claim.schemaVersion() != 1)
                    || contextReferences.stream().distinct().count() != contextReferences.size()) {
                throw new IllegalArgumentException("J6_CONTEXT_CLAIM_REFERENCE_INVALID");
            }
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            completedAt = Objects.requireNonNull(completedAt, "completedAt");
            if (completedAt.isBefore(createdAt)) {
                throw new IllegalArgumentException("J6_CONTEXT_CAPTURE_TIME_INVALID");
            }
        }
    }

    static String safePurpose(String value) {
        String result = text(value, "purpose", 2_000);
        String lower = result.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("jdbc:") || lower.contains("http://") || lower.contains("https://")
                || lower.contains("password=") || lower.contains("secret=")
                || lower.contains("select ") || lower.contains("insert ")
                || lower.contains("update ") || lower.contains("delete ")
                || lower.matches("(?s).*\\b(select|insert|update|delete)\\s+.*")
                || lower.matches("(?s).*\\b(password|secret|token|api[_-]?key)\\s*[:=].*")) {
            throw new IllegalArgumentException("J6_SECRET_QUERY_OR_ADDRESS_FORBIDDEN");
        }
        return result;
    }

    private static String field(String value) {
        String result = text(value, "field", 128);
        if (!result.matches("[A-Za-z_][A-Za-z0-9_]{0,127}")) {
            throw new IllegalArgumentException("J6_FIELD_NAME_INVALID");
        }
        return result;
    }

    private static String token(String value, String field, int maximumLength) {
        String result = text(value, field, maximumLength);
        if (!result.matches("[A-Za-z0-9][A-Za-z0-9._:/-]{0,199}")) {
            throw new IllegalArgumentException("J6_CONTEXT_TOKEN_INVALID:" + field);
        }
        return result;
    }

    private static String text(String value, String field, int maximumLength) {
        String result = Objects.requireNonNull(value, field).strip();
        if (result.isEmpty() || result.length() > maximumLength || result.indexOf('\0') >= 0
                || result.chars().anyMatch(character -> Character.isISOControl(character)
                && character != '\n' && character != '\r' && character != '\t')) {
            throw new IllegalArgumentException("J6_CONTEXT_TEXT_INVALID:" + field);
        }
        return result;
    }

    private static String optionalText(String value, int maximumLength) {
        return value == null || value.isBlank() ? "" : text(value, "optional", maximumLength);
    }

    private static UUID requiredId(UUID value, String field) {
        if (value == null || value.equals(new UUID(0, 0))) {
            throw new IllegalArgumentException("J6_CONTEXT_ID_INVALID:" + field);
        }
        return value;
    }

    private static UUID exactContextReference(String value) {
        try {
            UUID parsed = requiredId(UUID.fromString(value), "contextReference");
            if (!parsed.toString().equalsIgnoreCase(value)) {
                throw new IllegalArgumentException("J6_CONTEXT_CLAIM_REFERENCE_INVALID");
            }
            return parsed;
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("J6_CONTEXT_CLAIM_REFERENCE_INVALID", error);
        }
    }
}
