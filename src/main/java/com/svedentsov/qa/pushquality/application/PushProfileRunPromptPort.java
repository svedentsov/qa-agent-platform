package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Finds the exact raw-text-free prompt binding frozen for a started run. */
public interface PushProfileRunPromptPort {

    Mono<RunPromptSelection> find(
            UUID projectId,
            UUID runId,
            SemanticTaskType taskType,
            String runConfigFingerprint
    );

    record RunPromptSelection(
            boolean managedProfile,
            PromptBinding prompt
    ) {

        public RunPromptSelection {
            if (managedProfile != (prompt != null)) {
                throw new IllegalArgumentException(
                        "Managed run prompt selection is invalid"
                );
            }
        }

        public static RunPromptSelection legacy() {
            return new RunPromptSelection(false, null);
        }

        public static RunPromptSelection managed(PromptBinding prompt) {
            return new RunPromptSelection(
                    true,
                    Objects.requireNonNull(prompt, "prompt")
            );
        }
    }
}
