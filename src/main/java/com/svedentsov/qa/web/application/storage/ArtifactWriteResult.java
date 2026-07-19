package com.svedentsov.qa.web.application.storage;

import java.util.Objects;
import java.net.URI;
import java.util.regex.Pattern;

public record ArtifactWriteResult(
        String storageLocation,
        String storageUri,
        long byteSize,
        String sha256
) {

    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-f]{64}$");

    public ArtifactWriteResult {
        storageLocation = Objects.requireNonNull(storageLocation, "storageLocation");
        storageUri = Objects.requireNonNull(storageUri, "storageUri");
        URI uri = URI.create(storageUri);
        if (uri.getScheme() == null || uri.getScheme().isBlank()) {
            throw new IllegalArgumentException("storageUri must contain a URI scheme");
        }
        if (byteSize < 0) {
            throw new IllegalArgumentException("byteSize must not be negative");
        }
        if (sha256 == null || !SHA_256.matcher(sha256).matches()) {
            throw new IllegalArgumentException("sha256 must be a lowercase SHA-256 hash");
        }
    }
}
