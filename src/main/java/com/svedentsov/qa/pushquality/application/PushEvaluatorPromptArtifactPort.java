package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .MAX_PROMPT_BYTES;

/** Encrypted storage boundary for evaluator-owned raw prompt bundles. */
public interface PushEvaluatorPromptArtifactPort {

    Mono<StoredEvaluatorPromptArtifact> store(
            EvaluatorPromptArtifactCoordinate coordinate,
            byte[] plaintext
    );

    Mono<byte[]> read(
            EvaluatorPromptArtifactCoordinate coordinate,
            StoredEvaluatorPromptArtifact stored
    );

    Mono<Void> delete(
            EvaluatorPromptArtifactCoordinate coordinate,
            StoredEvaluatorPromptArtifact stored
    );

    record EvaluatorPromptArtifactCoordinate(
            UUID projectId,
            String evaluatorCode,
            UUID artifactId
    ) {

        public EvaluatorPromptArtifactCoordinate {
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorPromptContracts.evaluatorCode(
                            evaluatorCode
                    );
            Objects.requireNonNull(artifactId, "artifactId");
        }

        public String locator() {
            return "pushquality://projects/" + projectId
                    + "/evaluator-prompts/" + evaluatorCode
                    + "/" + artifactId;
        }
    }

    record StoredEvaluatorPromptArtifact(
            String locator,
            String plaintextSha256,
            int plaintextBytes
    ) {

        public StoredEvaluatorPromptArtifact {
            if (locator == null || !locator.matches(
                    "pushquality://projects/[0-9a-f-]{36}/"
                            + "evaluator-prompts/"
                            + "[A-Z][A-Z0-9_]{0,119}/[0-9a-f-]{36}"
            )) {
                throw new IllegalArgumentException(
                        "Evaluator prompt artifact locator is invalid"
                );
            }
            if (plaintextSha256 == null
                    || !plaintextSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "Evaluator prompt artifact digest is invalid"
                );
            }
            if (plaintextBytes < 1 || plaintextBytes > MAX_PROMPT_BYTES) {
                throw new IllegalArgumentException(
                        "Evaluator prompt artifact size is invalid"
                );
            }
        }
    }
}
