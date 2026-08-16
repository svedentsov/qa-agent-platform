package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
    .StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;

/** Single authority for the immutable digest pinned by profiles. */
public final class PushEvaluatorBindingDigest {

    private PushEvaluatorBindingDigest() {
    }

    public static String calculate(
        StoredGlobalEvaluatorVersion version,
        RuntimeConfiguration runtimeConfiguration
    ) {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(runtimeConfiguration, "runtimeConfiguration");
        try {
            String value = "push-global-evaluator-profile-binding-v1\n"
                + version.definition().evaluatorCode() + '\n'
                + version.definition().familyCode() + '\n'
                + SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE.name()
                + '\n'
                + version.definition().definitionRevision() + '\n'
                + version.versionId() + '\n'
                + version.version() + '\n'
                + version.promptDigest() + '\n'
                + runtimeConfiguration;
            return HexFormat.of().formatHex(MessageDigest
                .getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not digest global evaluator binding",
                error
            );
        }
    }
}
