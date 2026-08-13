package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
    .StoredEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .StoredEvaluatorPromptDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
    .StoredEvaluatorPromptVersion;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Single authority for the immutable digest pinned by profiles. */
final class PushEvaluatorBindingDigest {

    private PushEvaluatorBindingDigest() {
    }

    static String calculate(
        StoredEvaluatorDefinition definition,
        StoredEvaluatorPromptDefinition promptDefinition,
        StoredEvaluatorPromptVersion version,
        Map<String, String> variableMapping
    ) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(promptDefinition, "promptDefinition");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(variableMapping, "variableMapping");
        try {
            String value = "push-evaluator-profile-stored-binding-v1\n"
                + definition.evaluatorCode() + '\n'
                + definition.familyCode() + '\n'
                + promptDefinition.taskType().name() + '\n'
                + definition.definitionRevision() + '\n'
                + version.evaluatorVersionId() + '\n'
                + version.version() + '\n'
                + version.promptDigest() + '\n'
                + new TreeMap<>(variableMapping);
            return HexFormat.of().formatHex(MessageDigest
                .getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not digest evaluator binding",
                error
            );
        }
    }
}
