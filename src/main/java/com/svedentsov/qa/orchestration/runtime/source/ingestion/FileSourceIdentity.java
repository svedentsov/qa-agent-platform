package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/** Stable identity shared by live FileManager dual-write and legacy backfill. */
public final class FileSourceIdentity {

    private static final String FILE_METADATA_NAMESPACE =
            "qa-agent-platform:legacy:file-metadata:";

    private FileSourceIdentity() {
    }

    public static UUID forFileMetadata(UUID fileId) {
        Objects.requireNonNull(fileId, "fileId");
        return UUID.nameUUIDFromBytes(
                (FILE_METADATA_NAMESPACE + fileId).getBytes(StandardCharsets.UTF_8)
        );
    }
}
