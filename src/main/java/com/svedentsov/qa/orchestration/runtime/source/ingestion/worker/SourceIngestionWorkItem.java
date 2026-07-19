package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import com.svedentsov.qa.orchestration.runtime.source.SourceAccessScope;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

public record SourceIngestionWorkItem(
        UUID sourceId,
        UUID versionId,
        UUID fileId,
        UUID knowledgePageId,
        String displayName,
        String ownerId,
        String tenantId,
        UUID projectId,
        UUID spaceId,
        SourceAccessScope accessScope,
        String contentHash,
        String storageUri,
        String mimeType,
        long contentSizeBytes
) {

    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-f]{64}$");

    public SourceIngestionWorkItem {
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        versionId = Objects.requireNonNull(versionId, "versionId");
        fileId = Objects.requireNonNull(fileId, "fileId");
        displayName = requireText(displayName, "displayName");
        ownerId = requireText(ownerId, "ownerId");
        tenantId = normalize(tenantId);
        accessScope = Objects.requireNonNull(accessScope, "accessScope");
        contentHash = requireText(contentHash, "contentHash");
        storageUri = requireText(storageUri, "storageUri");
        mimeType = requireText(mimeType, "mimeType");
        if (!SHA_256.matcher(contentHash).matches()) {
            throw new IllegalArgumentException("contentHash must be a lowercase SHA-256 hash");
        }
        if (contentSizeBytes < 0) {
            throw new IllegalArgumentException("contentSizeBytes must not be negative");
        }
    }

    public String documentId() {
        return knowledgePageId == null ? "file::" + fileId : "kb::" + knowledgePageId;
    }

    public Map<String, Object> indexingMetadata() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("doc_type", "user_file");
        metadata.put("source", displayName);
        metadata.put("source_id", sourceId.toString());
        metadata.put("version_id", versionId.toString());
        metadata.put("content_hash", contentHash);
        metadata.put("source_file_id", fileId.toString());
        metadata.put("file_id", fileId.toString());
        if (knowledgePageId != null) {
            metadata.put("page_id", knowledgePageId.toString());
        }
        metadata.put("source_owner_id", ownerId);
        metadata.put("source_access_scope", accessScope.name());
        metadata.put("mime_type", mimeType);
        metadata.put("content_size_bytes", contentSizeBytes);
        if (tenantId != null) {
            metadata.put("tenant_id", tenantId);
        }
        if (projectId != null) {
            metadata.put("project_id", projectId.toString());
        }
        if (spaceId != null) {
            metadata.put("space_id", spaceId.toString());
        }
        return Map.copyOf(metadata);
    }

    private static String requireText(String value, String name) {
        String normalized = normalize(value);
        if (normalized == null) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
