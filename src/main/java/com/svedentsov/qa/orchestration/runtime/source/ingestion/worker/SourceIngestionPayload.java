package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionOutboxEvent;

import java.util.Objects;
import java.util.UUID;

record SourceIngestionPayload(
        int schemaVersion,
        UUID sourceId,
        UUID versionId,
        String contentHash,
        UUID fileId,
        UUID knowledgePageId,
        String mimeType,
        long contentSizeBytes,
        String storageUri
) {

    static SourceIngestionPayload parse(
            ObjectMapper objectMapper,
            SourceIngestionOutboxEvent event
    ) {
        Objects.requireNonNull(objectMapper, "objectMapper");
        Objects.requireNonNull(event, "event");
        try {
            JsonNode root = objectMapper.readTree(event.payloadJson());
            if (root == null || !root.isObject()) {
                throw new SourceIngestionPermanentException("Ingestion payload must be a JSON object");
            }
            return new SourceIngestionPayload(
                    requiredInt(root, "schemaVersion"),
                    requiredUuid(root, "sourceId"),
                    requiredUuid(root, "versionId"),
                    requiredText(root, "contentHash"),
                    requiredUuid(root, "fileId"),
                    optionalUuid(root, "knowledgePageId"),
                    requiredText(root, "mimeType"),
                    requiredLong(root, "contentSizeBytes"),
                    requiredText(root, "storageUri")
            );
        } catch (SourceIngestionPermanentException error) {
            throw error;
        } catch (Exception error) {
            throw new SourceIngestionPermanentException("Ingestion payload is malformed", error);
        }
    }

    void requireExactLineage(SourceIngestionOutboxEvent event, SourceIngestionWorkItem item) {
        if (schemaVersion != 1
                || !sourceId.equals(event.sourceId())
                || !versionId.equals(event.versionId())
                || !sourceId.equals(item.sourceId())
                || !versionId.equals(item.versionId())
                || !contentHash.equals(item.contentHash())
                || !fileId.equals(item.fileId())
                || !Objects.equals(knowledgePageId, item.knowledgePageId())
                || !mimeType.equals(item.mimeType())
                || contentSizeBytes != item.contentSizeBytes()
                || !storageUri.equals(item.storageUri())) {
            throw new SourceIngestionPermanentException(
                    "Ingestion payload does not match the canonical immutable source lineage"
            );
        }
    }

    private static String requiredText(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new SourceIngestionPermanentException("Missing ingestion payload field: " + field);
        }
        return value.textValue().trim();
    }

    private static UUID requiredUuid(JsonNode root, String field) {
        try {
            return UUID.fromString(requiredText(root, field));
        } catch (IllegalArgumentException error) {
            throw new SourceIngestionPermanentException("Invalid UUID ingestion payload field: " + field, error);
        }
    }

    private static UUID optionalUuid(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        return requiredUuid(root, field);
    }

    private static int requiredInt(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new SourceIngestionPermanentException("Invalid integer ingestion payload field: " + field);
        }
        return value.intValue();
    }

    private static long requiredLong(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw new SourceIngestionPermanentException("Invalid long ingestion payload field: " + field);
        }
        long result = value.longValue();
        if (result < 0) {
            throw new SourceIngestionPermanentException("Negative ingestion payload field: " + field);
        }
        return result;
    }
}
