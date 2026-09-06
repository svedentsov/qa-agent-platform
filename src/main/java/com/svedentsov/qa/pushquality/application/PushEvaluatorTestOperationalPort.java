package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Internal worker boundary: immutable metadata plus already-stored private input artifacts. */
public interface PushEvaluatorTestOperationalPort {
    Mono<PushEvaluatorTestRuntimeSnapshot> bootstrap(Bootstrap command);
    Mono<PushEvaluatorTestRuntimeSnapshot> find(UUID projectId, UUID runId);

    record Bootstrap(PushEvaluatorTestRuntimeSnapshot runtime, @JsonIgnore List<Input> inputs) {
        public Bootstrap {
            Objects.requireNonNull(runtime);
            inputs = List.copyOf(inputs);
            if (inputs.isEmpty() || inputs.size()>20 || inputs.stream().map(Input::executionItemId).distinct().count()!=inputs.size()) {
                throw new IllegalArgumentException("One to 20 exact diagnostic inputs are required");
            }
        }
        @Override public String toString() { return "DiagnosticBootstrap[runId="+runtime.runId()+", inputCount="+inputs.size()+"]"; }
    }

    record Input(UUID executionItemId, String contentHash, String recipientHmac, @JsonIgnore String artifactLocator) {
        public Input {
            Objects.requireNonNull(executionItemId);
            if (contentHash==null || !contentHash.matches("[0-9a-f]{64}") || recipientHmac!=null && !recipientHmac.matches("[0-9a-f]{64}")
                || artifactLocator==null || artifactLocator.isBlank() || artifactLocator.length()>4096
                || artifactLocator.matches("(?i)^(data|file|https?):.*")) {
                throw new IllegalArgumentException("Stored diagnostic input identity is invalid");
            }
        }
        @Override public String toString() { return "DiagnosticInput[executionItemId="+executionItemId+", artifact=[REDACTED]]"; }
    }
}
