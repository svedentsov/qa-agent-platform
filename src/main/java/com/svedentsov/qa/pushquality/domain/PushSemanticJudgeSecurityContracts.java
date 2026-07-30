package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Immutable security policy shared by every narrow semantic judge task.
 */
public final class PushSemanticJudgeSecurityContracts {

    public static final String POLICY_VERSION =
            "push-semantic-judge-security-v1";

    private PushSemanticJudgeSecurityContracts() {
    }

    public enum InputTrust {
        UNTRUSTED_DATA
    }

    public enum InstructionBoundary {
        SERVER_RUBRIC_SEPARATE_FROM_UNTRUSTED_DATA
    }

    public enum ToolMode {
        DISABLED
    }

    public enum OutputAuthority {
        EXACT_TASK_SCHEMA_ONLY
    }

    public enum ContinuationMode {
        DISABLED
    }

    public enum ProviderStorage {
        DISABLED
    }

    public enum ReasoningRetention {
        DISCARD_BEFORE_LOGGING_OR_PERSISTENCE
    }

    public enum ViolationDisposition {
        REJECT_NO_RETRY
    }

    public record JudgeSecurityPolicy(
            String policyVersion,
            SemanticTaskType taskType,
            InputTrust inputTrust,
            InstructionBoundary instructionBoundary,
            ToolMode toolMode,
            OutputAuthority outputAuthority,
            ContinuationMode continuationMode,
            ProviderStorage providerStorage,
            ReasoningRetention reasoningRetention,
            ViolationDisposition violationDisposition,
            String policyDigest
    ) {

        public JudgeSecurityPolicy {
            if (!POLICY_VERSION.equals(policyVersion)) {
                throw new IllegalArgumentException(
                        "unsupported semantic judge security policy"
                );
            }
            taskType = Objects.requireNonNull(taskType, "taskType");
            inputTrust = require(
                    inputTrust,
                    InputTrust.UNTRUSTED_DATA,
                    "inputTrust"
            );
            instructionBoundary = require(
                    instructionBoundary,
                    InstructionBoundary
                            .SERVER_RUBRIC_SEPARATE_FROM_UNTRUSTED_DATA,
                    "instructionBoundary"
            );
            toolMode = require(
                    toolMode,
                    ToolMode.DISABLED,
                    "toolMode"
            );
            outputAuthority = require(
                    outputAuthority,
                    OutputAuthority.EXACT_TASK_SCHEMA_ONLY,
                    "outputAuthority"
            );
            continuationMode = require(
                    continuationMode,
                    ContinuationMode.DISABLED,
                    "continuationMode"
            );
            providerStorage = require(
                    providerStorage,
                    ProviderStorage.DISABLED,
                    "providerStorage"
            );
            reasoningRetention = require(
                    reasoningRetention,
                    ReasoningRetention
                            .DISCARD_BEFORE_LOGGING_OR_PERSISTENCE,
                    "reasoningRetention"
            );
            violationDisposition = require(
                    violationDisposition,
                    ViolationDisposition.REJECT_NO_RETRY,
                    "violationDisposition"
            );
            String expected = digest(
                    policyVersion,
                    taskType,
                    inputTrust,
                    instructionBoundary,
                    toolMode,
                    outputAuthority,
                    continuationMode,
                    providerStorage,
                    reasoningRetention,
                    violationDisposition
            );
            if (!expected.equals(policyDigest)) {
                throw new IllegalArgumentException(
                        "semantic judge security policy digest mismatch"
                );
            }
        }

        public static JudgeSecurityPolicy create(
                SemanticTaskType taskType
        ) {
            SemanticTaskType requiredTask = Objects.requireNonNull(
                    taskType,
                    "taskType"
            );
            return new JudgeSecurityPolicy(
                    POLICY_VERSION,
                    requiredTask,
                    InputTrust.UNTRUSTED_DATA,
                    InstructionBoundary
                            .SERVER_RUBRIC_SEPARATE_FROM_UNTRUSTED_DATA,
                    ToolMode.DISABLED,
                    OutputAuthority.EXACT_TASK_SCHEMA_ONLY,
                    ContinuationMode.DISABLED,
                    ProviderStorage.DISABLED,
                    ReasoningRetention
                            .DISCARD_BEFORE_LOGGING_OR_PERSISTENCE,
                    ViolationDisposition.REJECT_NO_RETRY,
                    digest(
                            POLICY_VERSION,
                            requiredTask,
                            InputTrust.UNTRUSTED_DATA,
                            InstructionBoundary
                                    .SERVER_RUBRIC_SEPARATE_FROM_UNTRUSTED_DATA,
                            ToolMode.DISABLED,
                            OutputAuthority.EXACT_TASK_SCHEMA_ONLY,
                            ContinuationMode.DISABLED,
                            ProviderStorage.DISABLED,
                            ReasoningRetention
                                    .DISCARD_BEFORE_LOGGING_OR_PERSISTENCE,
                            ViolationDisposition.REJECT_NO_RETRY
                    )
            );
        }
    }

    private static <T> T require(
            T actual,
            T expected,
            String field
    ) {
        if (actual != expected) {
            throw new IllegalArgumentException(
                    field + " violates the semantic judge security policy"
            );
        }
        return actual;
    }

    private static String digest(
            String policyVersion,
            SemanticTaskType taskType,
            InputTrust inputTrust,
            InstructionBoundary instructionBoundary,
            ToolMode toolMode,
            OutputAuthority outputAuthority,
            ContinuationMode continuationMode,
            ProviderStorage providerStorage,
            ReasoningRetention reasoningRetention,
            ViolationDisposition violationDisposition
    ) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, policyVersion);
            update(digest, taskType.name());
            update(digest, inputTrust.name());
            update(digest, instructionBoundary.name());
            update(digest, toolMode.name());
            update(digest, outputAuthority.name());
            update(digest, continuationMode.name());
            update(digest, providerStorage.name());
            update(digest, reasoningRetention.name());
            update(digest, violationDisposition.name());
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not fingerprint semantic judge security policy",
                    exception
            );
        }
    }

    private static void update(
            MessageDigest digest,
            String value
    ) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES)
                .putInt(bytes.length)
                .array());
        digest.update(bytes);
    }
}
