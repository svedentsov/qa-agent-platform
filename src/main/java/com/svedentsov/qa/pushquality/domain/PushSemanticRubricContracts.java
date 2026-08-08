package com.svedentsov.qa.pushquality.domain;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

public final class PushSemanticRubricContracts {

    public static final String REGISTRY_VERSION =
            "push-semantic-rubrics-v1";

    private PushSemanticRubricContracts() {
    }

    public enum SemanticTaskType {
        CLAIM_EXTRACT,
        LANGUAGE_RELATION_EVALUATE,
        TONE_SAFETY_CLASSIFY,
        CONFIGURABLE_EVALUATOR_EXECUTE,
        FINDING_VERIFY,
        REMEDIATION_PLAN
    }

    public enum ForbiddenCapability {
        SCORE,
        SEVERITY,
        HARD_GATE,
        ROW_VERDICT,
        BATCH_VERDICT,
        FREE_TEXT_REMEDIATION,
        REWRITTEN_CONTENT,
        TOOL_CALL,
        CHAIN_OF_THOUGHT,
        SELF_REPORTED_CONFIDENCE,
        POLICY_LOOKUP,
        INVENTED_FACT
    }

    public record RubricDefinition(
            SemanticTaskType taskType,
            String promptVersion,
            String rubricVersion,
            String outputContractVersion,
            String systemInstruction,
            List<String> allowedOutputConcepts,
            List<ForbiddenCapability> forbiddenCapabilities,
            String rubricDigest
    ) {

        public RubricDefinition {
            taskType = Objects.requireNonNull(taskType, "taskType");
            promptVersion = version(promptVersion, "promptVersion");
            rubricVersion = version(rubricVersion, "rubricVersion");
            outputContractVersion = version(
                    outputContractVersion,
                    "outputContractVersion"
            );
            systemInstruction = boundedInstruction(systemInstruction);
            allowedOutputConcepts = machineCodes(
                    allowedOutputConcepts,
                    "allowedOutputConcepts"
            );
            forbiddenCapabilities = List.copyOf(forbiddenCapabilities);
            if (forbiddenCapabilities.isEmpty()
                    || forbiddenCapabilities.stream()
                    .distinct()
                    .count() != forbiddenCapabilities.size()) {
                throw new IllegalArgumentException(
                        "forbiddenCapabilities must be non-empty and unique"
                );
            }
            String expectedDigest = digest(
                    taskType,
                    promptVersion,
                    rubricVersion,
                    outputContractVersion,
                    systemInstruction,
                    allowedOutputConcepts,
                    forbiddenCapabilities
            );
            if (!expectedDigest.equals(rubricDigest)) {
                throw new IllegalArgumentException(
                        "rubric digest does not match its immutable content"
                );
            }
        }

        public static RubricDefinition create(
                SemanticTaskType taskType,
                String promptVersion,
                String rubricVersion,
                String outputContractVersion,
                String systemInstruction,
                List<String> allowedOutputConcepts,
                List<ForbiddenCapability> forbiddenCapabilities
        ) {
            String normalizedInstruction = boundedInstruction(
                    systemInstruction
            );
            List<String> normalizedConcepts = machineCodes(
                    allowedOutputConcepts,
                    "allowedOutputConcepts"
            );
            List<ForbiddenCapability> normalizedForbidden =
                    List.copyOf(forbiddenCapabilities);
            return new RubricDefinition(
                    taskType,
                    promptVersion,
                    rubricVersion,
                    outputContractVersion,
                    normalizedInstruction,
                    normalizedConcepts,
                    normalizedForbidden,
                    digest(
                            taskType,
                            promptVersion,
                            rubricVersion,
                            outputContractVersion,
                            normalizedInstruction,
                            normalizedConcepts,
                            normalizedForbidden
                    )
            );
        }
    }

    public record RubricRegistrySnapshot(
            String registryVersion,
            String registryDigest,
            List<RubricDefinition> definitions
    ) {

        public RubricRegistrySnapshot {
            if (!REGISTRY_VERSION.equals(registryVersion)) {
                throw new IllegalArgumentException(
                        "unsupported semantic rubric registry"
                );
            }
            definitions = List.copyOf(definitions);
            if (definitions.size() != SemanticTaskType.values().length
                    || definitions.stream()
                    .map(RubricDefinition::taskType)
                    .distinct()
                    .count() != SemanticTaskType.values().length) {
                throw new IllegalArgumentException(
                        "semantic rubric registry coverage is incomplete"
                );
            }
            String expected =
                    PushSemanticRubricContracts.registryDigest(definitions);
            if (!expected.equals(registryDigest)) {
                throw new IllegalArgumentException(
                        "semantic rubric registry digest mismatch"
                );
            }
        }

        public static RubricRegistrySnapshot create(
                List<RubricDefinition> definitions
        ) {
            return new RubricRegistrySnapshot(
                    REGISTRY_VERSION,
                    PushSemanticRubricContracts.registryDigest(definitions),
                    definitions
            );
        }
    }

    private static String registryDigest(
            List<RubricDefinition> definitions
    ) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, REGISTRY_VERSION);
            definitions.stream()
                    .sorted(java.util.Comparator.comparing(
                            definition -> definition.taskType().name()
                    ))
                    .forEach(definition -> {
                        update(digest, definition.taskType().name());
                        update(digest, definition.rubricDigest());
                    });
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not fingerprint semantic rubric registry",
                    exception
            );
        }
    }

    private static String digest(
            SemanticTaskType taskType,
            String promptVersion,
            String rubricVersion,
            String outputContractVersion,
            String systemInstruction,
            List<String> allowedOutputConcepts,
            List<ForbiddenCapability> forbiddenCapabilities
    ) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, REGISTRY_VERSION);
            update(digest, Objects.requireNonNull(taskType).name());
            update(digest, promptVersion);
            update(digest, rubricVersion);
            update(digest, outputContractVersion);
            update(digest, systemInstruction);
            for (String concept : allowedOutputConcepts) {
                update(digest, concept);
            }
            for (ForbiddenCapability capability : forbiddenCapabilities) {
                update(digest, capability.name());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not fingerprint semantic rubric",
                    exception
            );
        }
    }

    private static List<String> machineCodes(
            List<String> values,
            String field
    ) {
        List<String> copy = List.copyOf(values);
        if (copy.isEmpty()
                || copy.stream().distinct().count() != copy.size()
                || copy.stream().anyMatch(value ->
                value == null
                        || !value.matches("[A-Z][A-Z0-9_]{0,79}"))) {
            throw new IllegalArgumentException(
                    field + " must contain unique bounded machine codes"
            );
        }
        return copy;
    }

    private static String boundedInstruction(String value) {
        if (value == null
                || value.isBlank()
                || value.length() > 4_000
                || value.chars().anyMatch(character ->
                character == 0 || character == 0x7F)) {
            throw new IllegalArgumentException(
                    "systemInstruction must be bounded safe text"
            );
        }
        return value.strip();
    }

    private static String version(String value, String field) {
        if (value == null
                || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(
                    field + " must be a bounded version identifier"
            );
        }
        return value;
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES)
                .putInt(bytes.length)
                .array());
        digest.update(bytes);
    }
}
