package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.orchestration.support.EffectiveGradlePolicy;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationCiGateContractTest {

    @Test
    void backendTestsAreFrontendIndependentAndCheckUsesExplicitFailClosedGates() throws Exception {
        EffectiveGradlePolicy policy = EffectiveGradlePolicy.load();
        String base = policy.fragment("qa-platform-base.gradle");
        String verification = policy.fragment("qa-platform-verification.gradle");
        String lifecycle = policy.fragment("qa-platform-lifecycle.gradle");
        String playwright = Files.readString(
                Path.of("src/main/resources/frontend/playwright.config.ts"));

        assertThat(base)
                .contains("tasks.named('processResources')", "setDependsOn([])",
                        "exclude 'frontend/**'", "tasks.named('bootJar')")
                .doesNotContain("processResources.dependsOn(tasks.named('npm_run_build'))");
        assertThat(verification).contains(
                "tasks.register('orchestrationFastGate')",
                "failOnNoMatchingTests = true",
                "'orchestrationArchitectureGate'",
                "'orchestrationPersistenceGate'",
                "'orchestrationSecurityGate'",
                "'orchestrationResilienceGate'",
                "'orchestrationDurabilityGate'",
                "'orchestrationReplayGate'",
                "args = ['run', 'test']",
                "tasks.register('orchestrationFrontendBrowserGate'",
                "args = ['run', 'e2e:ui-contract-mocked']",
                "tasks.register('orchestrationFrontendGate')",
                "tasks.register('orchestrationCiGate')"
        );
        assertThat(verification).contains(
                "tasks.register('dockerAvailabilityGate', Exec)",
                "commandLine 'docker', 'info'",
                "dependsOn(tasks.named('dockerAvailabilityGate'), tasks.named('agentRuntimeMigrationGate'))"
        );
        assertThat(verification).doesNotContain(
                "j5SecurityRunnerUnitTestGate",
                "inputs.dir('j5-security-runner')",
                "'src/hooks/useStreamManager.test.tsx'",
                "'src/features/chat/components/ChatInput.test.tsx'"
        );
        assertThat(lifecycle).contains(
                "tasks.named('orchestrationCiGate')",
                "tasks.named('orchestrationQualityGate')",
                "tasks.named('orchestrationContractGenerationGate')",
                "tasks.named('check')",
                "dependsOn(tasks.named('orchestrationCiGate'))"
        );
        assertThat(playwright).contains(
                "const requestedWorkers = Number(process.env.PLAYWRIGHT_WORKERS ?? 2)",
                "Math.min(requestedWorkers, 2)",
                "fullyParallel: true",
                "workers,"
        );
    }
}
