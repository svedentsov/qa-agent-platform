package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .MAX_PROMPT_BYTES;

/** Dedicated encrypted storage boundary for versioned raw task prompts. */
public interface PushProfilePromptArtifactPort {

    Mono<StoredPromptArtifact> store(
            PromptArtifactCoordinate coordinate,
            byte[] plaintext
    );

    Mono<byte[]> read(
            PromptArtifactCoordinate coordinate,
            StoredPromptArtifact stored
    );

    Mono<Void> delete(
            PromptArtifactCoordinate coordinate,
            StoredPromptArtifact stored
    );

    record PromptArtifactCoordinate(
            UUID projectId,
            UUID profileFamilyId,
            UUID taskProfileFamilyId,
            SemanticTaskType taskType,
            UUID artifactId
    ) {

        public PromptArtifactCoordinate {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            Objects.requireNonNull(
                    taskProfileFamilyId,
                    "taskProfileFamilyId"
            );
            Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(artifactId, "artifactId");
        }

        public String locator() {
            return "pushquality://projects/" + projectId
                    + "/profile-prompts/" + artifactId;
        }
    }

    record StoredPromptArtifact(
            String locator,
            String plaintextSha256,
            int plaintextBytes
    ) {

        public StoredPromptArtifact {
            if (locator == null || !locator.matches(
                    "pushquality://projects/[0-9a-f-]{36}/"
                            + "profile-prompts/[0-9a-f-]{36}"
            )) {
                throw new IllegalArgumentException(
                        "Prompt artifact locator is invalid"
                );
            }
            if (plaintextSha256 == null
                    || !plaintextSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "Prompt artifact digest is invalid"
                );
            }
            if (plaintextBytes < 1 || plaintextBytes > MAX_PROMPT_BYTES) {
                throw new IllegalArgumentException(
                        "Prompt artifact size is invalid"
                );
            }
        }
    }
}
