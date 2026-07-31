package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Set;

/**
 * Read-only, prompt-free inspection boundary for the pinned local model.
 */
public interface PushSemanticRuntimeCapabilityPort {

    Mono<RuntimeFacts> inspect(String modelName);

    record RuntimeFacts(
            String runtimeVersion,
            String modelName,
            String manifestDigest,
            String modelFamily,
            String parameterSize,
            String quantization,
            int nativeContextTokens,
            Set<String> capabilities
    ) {

        public RuntimeFacts {
            runtimeVersion = required(runtimeVersion, "runtimeVersion");
            modelName = required(modelName, "modelName");
            manifestDigest = required(manifestDigest, "manifestDigest");
            modelFamily = required(modelFamily, "modelFamily");
            parameterSize = required(parameterSize, "parameterSize");
            quantization = required(quantization, "quantization");
            if (nativeContextTokens <= 0) {
                throw new IllegalArgumentException(
                        "nativeContextTokens must be positive"
                );
            }
            capabilities = Set.copyOf(
                    Objects.requireNonNull(capabilities, "capabilities")
            );
        }

        private static String required(String value, String field) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(
                        field + " must not be blank"
                );
            }
            return value.trim();
        }
    }
}
