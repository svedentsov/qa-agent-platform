package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class LocalRagAppDeploymentContractTest {

    @Test
    void readOnlyEvaluatorQualityDeployUsesAndVerifiesTheDedicatedOverlay()
            throws IOException {
        String deployScript = read("scripts/Deploy-LocalRagApp.ps1");
        String overlay = read(
                "docker-compose.evaluator-quality-readonly.yml"
        );

        assertThat(deployScript).contains(
                "[switch]$EvaluatorQualityReadOnly",
                "'docker-compose.evaluator-quality-readonly.yml'",
                "$composeFileArguments += @('-f', "
                        + "$evaluatorQualityReadOnlyComposeFile)",
                "function Assert-EvaluatorQualityReadOnlyRuntime",
                "Invoke-Compose -ComposeArguments @('config', '--quiet')",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_EARLY_UI_ENABLED = 'true'",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_FIXTURE_MODE_ALLOWED = 'true'",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_READ_MODEL_ENABLED = 'true'",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_COMMANDS_ENABLED = 'false'",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_CANONICAL_ROUTES_ENABLED = 'false'"
        );
        assertThat(count(deployScript, "Assert-EvaluatorQualityReadOnlyRuntime"))
                .as("definition plus post-deploy and rollback assertions")
                .isEqualTo(3);

        assertThat(overlay).contains(
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_EARLY_UI_ENABLED: \"true\"",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_FIXTURE_MODE_ALLOWED: \"true\"",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_READ_MODEL_ENABLED: \"true\"",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_COMMANDS_ENABLED: \"false\"",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_CANONICAL_ROUTES_ENABLED: \"false\"",
                "APP_PUSHQUALITY_SHARED_CONFIGURABLE_EVALUATOR_CALLS_ENABLED: \"false\""
        );
    }

    @Test
    void baseComposeRemainsFailClosedWithoutTheExplicitReadOnlySwitch()
            throws IOException {
        String compose = read("docker-compose.yml");

        assertThat(compose).contains(
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_EARLY_UI_ENABLED="
                        + "${APP_PUSHQUALITY_EVALUATOR_QUALITY_EARLY_UI_ENABLED:-false}",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_FIXTURE_MODE_ALLOWED="
                        + "${APP_PUSHQUALITY_EVALUATOR_QUALITY_FIXTURE_MODE_ALLOWED:-false}",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_READ_MODEL_ENABLED="
                        + "${APP_PUSHQUALITY_EVALUATOR_QUALITY_READ_MODEL_ENABLED:-false}",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_COMMANDS_ENABLED="
                        + "${APP_PUSHQUALITY_EVALUATOR_QUALITY_COMMANDS_ENABLED:-false}",
                "APP_PUSHQUALITY_EVALUATOR_QUALITY_CANONICAL_ROUTES_ENABLED="
                        + "${APP_PUSHQUALITY_EVALUATOR_QUALITY_CANONICAL_ROUTES_ENABLED:-false}"
        );
    }

    private static int count(String text, String fragment) {
        int matches = 0;
        int offset = 0;
        while ((offset = text.indexOf(fragment, offset)) >= 0) {
            matches++;
            offset += fragment.length();
        }
        return matches;
    }

    private static String read(String path) throws IOException {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8);
    }
}
