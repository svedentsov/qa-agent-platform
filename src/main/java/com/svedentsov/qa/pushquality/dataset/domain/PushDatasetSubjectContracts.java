package com.svedentsov.qa.pushquality.dataset.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Versioned, typed declarations for a dataset subject.  They describe the
 * public editor and run contracts without accepting an arbitrary JSON payload.
 */
public final class PushDatasetSubjectContracts {

    private static final Pattern SUBJECT_TYPE = Pattern.compile("[A-Z][A-Z0-9_]{2,95}");
    private static final Pattern SCHEMA_ID = Pattern.compile("[a-z][a-z0-9-]{2,119}");
    private static final Pattern FIELD_KEY = Pattern.compile("[a-z][A-Za-z0-9]{0,119}");

    private PushDatasetSubjectContracts() {
    }

    public enum FieldKind { TEXT, TEXTAREA }

    public record SchemaReference(
        String schemaId,
        int version,
        String fingerprint
    ) {
        public SchemaReference {
            requireSchemaId(schemaId);
            if (version < 1) {
                throw new IllegalArgumentException("PUSH_DATASET_SUBJECT_SCHEMA_VERSION_INVALID");
            }
            if (fingerprint == null || !fingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("PUSH_DATASET_SUBJECT_SCHEMA_FINGERPRINT_INVALID");
            }
        }
    }

    public record InputField(
        String key,
        FieldKind kind,
        boolean required,
        int maxLength
    ) {
        public InputField {
            requireFieldKey(key);
            Objects.requireNonNull(kind, "kind");
            if (maxLength < 1 || maxLength > 32_768) {
                throw new IllegalArgumentException("PUSH_DATASET_SUBJECT_FIELD_LENGTH_INVALID");
            }
        }
    }

    public record VersionedSubjectSchema(
        String subjectType,
        int adapterVersion,
        SchemaReference inputSchema,
        SchemaReference expectedOutputSchema,
        SchemaReference oracleSchema,
        SchemaReference metricSet,
        List<InputField> inputFields
    ) {
        public VersionedSubjectSchema {
            if (subjectType == null || !SUBJECT_TYPE.matcher(subjectType).matches()) {
                throw new IllegalArgumentException("PUSH_DATASET_SUBJECT_TYPE_INVALID");
            }
            if (adapterVersion < 1) {
                throw new IllegalArgumentException("PUSH_DATASET_SUBJECT_ADAPTER_VERSION_INVALID");
            }
            Objects.requireNonNull(inputSchema, "inputSchema");
            Objects.requireNonNull(expectedOutputSchema, "expectedOutputSchema");
            Objects.requireNonNull(oracleSchema, "oracleSchema");
            Objects.requireNonNull(metricSet, "metricSet");
            inputFields = List.copyOf(Objects.requireNonNull(inputFields, "inputFields"));
            Set<String> keys = new LinkedHashSet<>();
            for (InputField field : inputFields) {
                if (!keys.add(field.key())) {
                    throw new IllegalArgumentException("PUSH_DATASET_SUBJECT_FIELD_DUPLICATE");
                }
            }
            if (inputFields.isEmpty()) {
                throw new IllegalArgumentException("PUSH_DATASET_SUBJECT_FIELDS_REQUIRED");
            }
        }
    }

    public static SchemaReference reference(String schemaId, int version) {
        requireSchemaId(schemaId);
        if (version < 1) {
            throw new IllegalArgumentException("PUSH_DATASET_SUBJECT_SCHEMA_VERSION_INVALID");
        }
        return new SchemaReference(
            schemaId,
            version,
            sha256(schemaId + "@" + version)
        );
    }

    private static void requireSchemaId(String value) {
        if (value == null || !SCHEMA_ID.matcher(value).matches()) {
            throw new IllegalArgumentException("PUSH_DATASET_SUBJECT_SCHEMA_ID_INVALID");
        }
    }

    private static void requireFieldKey(String value) {
        if (value == null || !FIELD_KEY.matcher(value).matches()) {
            throw new IllegalArgumentException("PUSH_DATASET_SUBJECT_FIELD_KEY_INVALID");
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("PUSH_DATASET_SUBJECT_FINGERPRINT_UNAVAILABLE", error);
        }
    }
}
