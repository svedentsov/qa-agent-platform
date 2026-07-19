package com.svedentsov.qa.orchestration.runtime.source;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Public list projection. Binding ACL snapshots and persistence locations are not represented. */
public record SourceToolRegistryItem(
        UUID sourceId,
        UUID versionId,
        String displayName,
        List<String> aliases,
        String contentHash,
        String mimeType,
        long size,
        SourceLifecycleStatus status,
        Instant createdAt,
        Instant readyAt,
        boolean activeBranch
) {

    public SourceToolRegistryItem {
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        versionId = Objects.requireNonNull(versionId, "versionId");
        displayName = Objects.requireNonNull(displayName, "displayName");
        aliases = List.copyOf(aliases == null ? List.of() : aliases);
        contentHash = Objects.requireNonNull(contentHash, "contentHash");
        mimeType = Objects.requireNonNull(mimeType, "mimeType");
        status = Objects.requireNonNull(status, "status");
        createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    static SourceToolRegistryItem from(SourceHandle handle, boolean activeBranch) {
        SourceHandle source = Objects.requireNonNull(handle, "handle");
        return new SourceToolRegistryItem(
                source.sourceId(),
                source.versionId(),
                source.displayName(),
                source.aliases(),
                source.contentHash(),
                source.mimeType(),
                source.size(),
                source.status(),
                source.createdAt(),
                source.readyAt(),
                activeBranch
        );
    }
}
