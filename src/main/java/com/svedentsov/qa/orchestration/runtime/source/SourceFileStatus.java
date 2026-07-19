package com.svedentsov.qa.orchestration.runtime.source;

import java.util.Objects;

/** Public, storage-safe status of the immutable source version behind an uploaded file. */
public record SourceFileStatus(
        SourceHandle handle,
        long versionNumber
) {

    public SourceFileStatus {
        handle = Objects.requireNonNull(handle, "handle");
        if (versionNumber <= 0) {
            throw new IllegalArgumentException("versionNumber must be greater than zero");
        }
    }
}
