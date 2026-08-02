package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.MAX_PRIVATE_PAYLOAD_BYTES;

/** Dedicated encrypted boundary for one short-lived private preview input. */
public interface PushProfilePreviewArtifactPort {

    Mono<StoredPreviewArtifact> store(
            PreviewArtifactCoordinate coordinate,
            byte[] plaintext
    );

    Mono<byte[]> read(
            PreviewArtifactCoordinate coordinate,
            StoredPreviewArtifact stored
    );

    Mono<Void> delete(
            PreviewArtifactCoordinate coordinate,
            StoredPreviewArtifact stored
    );

    record PreviewArtifactCoordinate(
            UUID projectId,
            UUID draftId,
            UUID previewId,
            UUID artifactId
    ) {

        public PreviewArtifactCoordinate {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(draftId, "draftId");
            Objects.requireNonNull(previewId, "previewId");
            Objects.requireNonNull(artifactId, "artifactId");
        }

        public String locator() {
            return "pushquality://projects/" + projectId
                    + "/profile-previews/" + previewId
                    + "/" + artifactId;
        }
    }

    record StoredPreviewArtifact(
            String locator,
            String plaintextSha256,
            int plaintextBytes
    ) {

        public StoredPreviewArtifact {
            if (locator == null || !locator.matches(
                    "pushquality://projects/[0-9a-f-]{36}/"
                            + "profile-previews/[0-9a-f-]{36}/"
                            + "[0-9a-f-]{36}"
            )) {
                throw new IllegalArgumentException(
                        "Preview artifact locator is invalid"
                );
            }
            if (plaintextSha256 == null
                    || !plaintextSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "Preview artifact digest is invalid"
                );
            }
            if (plaintextBytes < 1
                    || plaintextBytes > MAX_PRIVATE_PAYLOAD_BYTES) {
                throw new IllegalArgumentException(
                        "Preview artifact size is invalid"
                );
            }
        }
    }
}
