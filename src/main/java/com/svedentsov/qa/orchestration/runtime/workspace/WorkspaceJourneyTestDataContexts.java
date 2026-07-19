package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.BindingSpec;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.DataSensitivity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.DataSourceClass;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.MutationMode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.PrivacyPolicyClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.StorageClass;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.TestDataStrategy;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Strict, non-row-bearing J6 context accepted from the verified J8 artifact ledger. */
public final class WorkspaceJourneyTestDataContexts {
    public static final String DATA_SCHEMA_VERSION = "qa-context-data-schema-v1";
    public static final String PRIVACY_POLICY_VERSION = "qa-context-privacy-policy-v1";
    public static final String ALLOWED_ENVIRONMENT_VERSION = "qa-context-allowed-environment-v1";

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}");
    private static final Pattern FIELD = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,127}");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    private WorkspaceJourneyTestDataContexts() {
    }

    public enum FieldType {
        STRING,
        INTEGER,
        DECIMAL,
        BOOLEAN,
        DATE,
        TIMESTAMP,
        UUID
    }

    public record DataField(
            String name,
            FieldType type,
            boolean required,
            boolean sensitive,
            int maxLength
    ) {
        public DataField {
            name = field(name, "name");
            type = Objects.requireNonNull(type, "type");
            if (type == FieldType.STRING && (maxLength < 1 || maxLength > 16_384)
                    || type != FieldType.STRING && maxLength != 0) {
                throw new IllegalArgumentException("J6_DATA_FIELD_LENGTH_INVALID");
            }
        }
    }

    /**
     * The schema contains only metadata required to create and validate a safe data set.
     * It must never contain rows, SQL, credentials, connection strings or access URLs.
     */
    public record DataSchemaContext(
            String schemaVersion,
            String schemaId,
            int schemaRevision,
            String schemaHash,
            String constraintsHash,
            String sourceSnapshotHash,
            List<DataField> fields,
            String purpose,
            TestDataStrategy strategy,
            DataSourceClass sourceClass,
            DataSensitivity sensitivity,
            long requestedRows,
            String deterministicSeed,
            StorageClass storageClass,
            MutationMode mutationMode,
            long retentionSeconds,
            List<BindingSpec> bindings,
            Instant capturedAt
    ) {
        public DataSchemaContext {
            exactVersion(schemaVersion, DATA_SCHEMA_VERSION, "J6_DATA_SCHEMA_VERSION_INVALID");
            schemaId = token(schemaId, "schemaId");
            if (schemaRevision < 1) {
                throw new IllegalArgumentException("J6_DATA_SCHEMA_REVISION_INVALID");
            }
            String normalizedSchemaHash = hash(schemaHash, "schemaHash");
            schemaHash = normalizedSchemaHash;
            constraintsHash = hash(constraintsHash, "constraintsHash");
            sourceSnapshotHash = hash(sourceSnapshotHash, "sourceSnapshotHash");
            fields = List.copyOf(fields == null ? List.of() : fields);
            if (fields.isEmpty() || fields.size() > 256 || fields.stream().anyMatch(Objects::isNull)
                    || new HashSet<>(fields.stream().map(DataField::name).toList()).size() != fields.size()) {
                throw new IllegalArgumentException("J6_DATA_SCHEMA_FIELDS_INVALID");
            }
            purpose = text(purpose, "purpose", 2_000);
            strategy = Objects.requireNonNull(strategy, "strategy");
            sourceClass = Objects.requireNonNull(sourceClass, "sourceClass");
            sensitivity = Objects.requireNonNull(sensitivity, "sensitivity");
            storageClass = Objects.requireNonNull(storageClass, "storageClass");
            mutationMode = Objects.requireNonNull(mutationMode, "mutationMode");
            if (sourceClass == DataSourceClass.UNKNOWN
                    || sensitivity == DataSensitivity.UNKNOWN
                    || storageClass == StorageClass.UNKNOWN
                    || mutationMode == MutationMode.UNKNOWN) {
                throw new IllegalArgumentException("J6_DATA_SCHEMA_CLASSIFICATION_UNKNOWN");
            }
            boolean hasSensitiveField = fields.stream().anyMatch(DataField::sensitive);
            if (hasSensitiveField != sensitivity.sensitive()) {
                throw new IllegalArgumentException("J6_DATA_SCHEMA_SENSITIVITY_MISMATCH");
            }
            if (strategy == TestDataStrategy.SYNTHETIC
                    && (sourceClass != DataSourceClass.NONE
                    && sourceClass != DataSourceClass.GENERATED
                    || mutationMode.dangerous())) {
                throw new IllegalArgumentException("J6_SYNTHETIC_SOURCE_INVALID");
            }
            if (strategy != TestDataStrategy.SYNTHETIC && !sourceClass.realData()) {
                throw new IllegalArgumentException("J6_REAL_DATA_SOURCE_REQUIRED");
            }
            if (strategy == TestDataStrategy.SUBSET && sensitivity.sensitive()) {
                throw new IllegalArgumentException("J6_SENSITIVE_SUBSET_FORBIDDEN");
            }
            if (requestedRows < 1 || requestedRows > 1_000_000) {
                throw new IllegalArgumentException("J6_DATA_SCHEMA_ROW_COUNT_INVALID");
            }
            deterministicSeed = token(deterministicSeed, "deterministicSeed");
            if (retentionSeconds < 1 || retentionSeconds > 31_536_000L) {
                throw new IllegalArgumentException("J6_DATA_SCHEMA_RETENTION_INVALID");
            }
            bindings = List.copyOf(bindings == null ? List.of() : bindings);
            if (bindings.isEmpty() || bindings.size() > 1_000
                    || bindings.stream().anyMatch(Objects::isNull)
                    || new HashSet<>(bindings.stream().map(BindingSpec::stableKey).toList()).size()
                    != bindings.size()
                    || bindings.stream().anyMatch(binding ->
                            !normalizedSchemaHash.equals(binding.requiredSchemaHash()))) {
                throw new IllegalArgumentException("J6_DATA_SCHEMA_BINDINGS_INVALID");
            }
            capturedAt = Objects.requireNonNull(capturedAt, "capturedAt");
        }
    }

    public record PrivacyPolicyContext(
            String schemaVersion,
            PrivacyPolicyClaim policy,
            Instant capturedAt
    ) {
        public PrivacyPolicyContext {
            exactVersion(schemaVersion, PRIVACY_POLICY_VERSION, "J6_PRIVACY_POLICY_VERSION_INVALID");
            policy = Objects.requireNonNull(policy, "policy");
            capturedAt = Objects.requireNonNull(capturedAt, "capturedAt");
            if (capturedAt.isBefore(policy.validFrom()) || !capturedAt.isBefore(policy.expiresAt())) {
                throw new IllegalArgumentException("J6_PRIVACY_POLICY_NOT_CURRENT");
            }
        }
    }

    /** Common allowed-environment receipt used by J4-J6; no secret endpoint is carried here. */
    public record AllowedEnvironmentContext(
            String schemaVersion,
            String environmentId,
            String environmentClass,
            UUID projectId,
            Set<String> allowedDataClasses,
            String accessPolicyHash,
            Instant validFrom,
            Instant expiresAt,
            String receiptDigest
    ) {
        public AllowedEnvironmentContext {
            exactVersion(schemaVersion, ALLOWED_ENVIRONMENT_VERSION,
                    "J6_ALLOWED_ENVIRONMENT_VERSION_INVALID");
            environmentId = token(environmentId, "environmentId");
            environmentClass = token(environmentClass, "environmentClass");
            projectId = Objects.requireNonNull(projectId, "projectId");
            allowedDataClasses = Set.copyOf(allowedDataClasses == null ? Set.of() : allowedDataClasses);
            if (allowedDataClasses.isEmpty() || allowedDataClasses.size() > 32
                    || allowedDataClasses.stream().anyMatch(value -> !TOKEN.matcher(value).matches())) {
                throw new IllegalArgumentException("J6_ALLOWED_DATA_CLASSES_INVALID");
            }
            accessPolicyHash = hash(accessPolicyHash, "accessPolicyHash");
            validFrom = Objects.requireNonNull(validFrom, "validFrom");
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(validFrom)) {
                throw new IllegalArgumentException("J6_ALLOWED_ENVIRONMENT_PERIOD_INVALID");
            }
            receiptDigest = hash(receiptDigest, "receiptDigest");
        }

        public boolean allows(DataSchemaContext schema, UUID expectedProject, Instant at) {
            return projectId.equals(expectedProject)
                    && !at.isBefore(validFrom) && at.isBefore(expiresAt)
                    && allowedDataClasses.contains(schema.sensitivity().name())
                    && schema.bindings().stream()
                    .allMatch(binding -> environmentId.equals(binding.environmentId()));
        }
    }

    private static void exactVersion(String actual, String expected, String code) {
        if (!expected.equals(actual)) {
            throw new IllegalArgumentException(code);
        }
    }

    private static String field(String value, String name) {
        String result = text(value, name, 128);
        if (!FIELD.matcher(result).matches()) {
            throw new IllegalArgumentException("J6_DATA_FIELD_NAME_INVALID");
        }
        return result;
    }

    private static String token(String value, String name) {
        String result = text(value, name, 160);
        if (!TOKEN.matcher(result).matches()) {
            throw new IllegalArgumentException("J6_CONTEXT_TOKEN_INVALID:" + name);
        }
        return result;
    }

    private static String hash(String value, String name) {
        String result = text(value, name, 64).toLowerCase(Locale.ROOT);
        if (!SHA256.matcher(result).matches()) {
            throw new IllegalArgumentException("J6_CONTEXT_HASH_INVALID:" + name);
        }
        return result;
    }

    private static String text(String value, String name, int limit) {
        String result = Objects.requireNonNull(value, name).trim();
        if (result.isEmpty() || result.length() > limit) {
            throw new IllegalArgumentException("J6_CONTEXT_TEXT_INVALID:" + name);
        }
        String lower = result.toLowerCase(Locale.ROOT);
        if (lower.contains("jdbc:") || lower.contains("password=") || lower.contains("secret=")
                || lower.contains("select ") || lower.contains("insert ") || lower.contains("update ")
                || lower.contains("delete ") || lower.contains("http://") || lower.contains("https://")) {
            throw new IllegalArgumentException("J6_CONTEXT_SECRET_OR_QUERY_FORBIDDEN:" + name);
        }
        return result;
    }
}
