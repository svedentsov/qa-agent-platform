package com.svedentsov.qa.orchestration.architecture;

import com.svedentsov.qa.orchestration.support.EffectiveGradlePolicy;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CapabilityResilienceArchitectureBoundaryTest {

    @Test
    void capabilityExecutionHasOneOrderedNonBlockingResilienceBoundary() throws Exception {
        Path resilience = Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/resilience/AgentRuntimeCapabilityResilienceMiddleware.java"
        );
        Path chain = Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/execution/AgentRuntimeCapabilityMiddlewareChain.java"
        );
        String resilienceSource = Files.readString(resilience);
        String chainSource = Files.readString(chain);

        assertThat(resilienceSource)
                .contains("implements AgentRuntimeMiddleware, Ordered")
                .contains(".timeout(policy.timeout(), timer)")
                .contains("CapabilityResiliencePolicyRegistry")
                .doesNotContain(".block(", ".subscribe(", "Thread.sleep(", "Future.get(");
        assertThat(chainSource)
                .contains("AnnotationAwareOrderComparator.sort(ordered)");

        Path executionPackage = Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/execution"
        );
        List<Path> duplicatePolicies;
        try (var files = Files.walk(executionPackage)) {
            duplicatePolicies = files
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> {
                        try {
                            String source = Files.readString(path);
                            return source.contains(".timeout(")
                                    || source.contains(".retryWhen(")
                                    || source.contains("Retry.backoff(")
                                    || source.contains("BulkheadOperator");
                        } catch (java.io.IOException error) {
                            throw new IllegalStateException(error);
                        }
                    })
                    .toList();
        }
        assertThat(duplicatePolicies)
                .as("capability execution must not bypass or duplicate the central policy")
                .isEmpty();
    }

    @Test
    void startupRegistrationMetricsAndBuildGateRemainFailClosed() throws Exception {
        String properties = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/resilience/CapabilityResilienceProperties.java"
        ));
        String registry = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/resilience/CapabilityResiliencePolicyRegistry.java"
        ));
        String capabilityRegistry = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/capability/spi/AgentRuntimeCapabilityRegistry.java"
        ));
        String middleware = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/resilience/AgentRuntimeCapabilityResilienceMiddleware.java"
        ));
        String build = EffectiveGradlePolicy.load().source();

        assertThat(properties)
                .contains("@ConfigurationProperties(prefix = \"app.agent-runtime.resilience\")")
                .contains("@Component")
                .contains("final class CapabilityResilienceProperties")
                .doesNotContain("public class CapabilityResilienceProperties");
        assertThat(registry)
                .contains("Unknown capability resilience bindings")
                .contains("Missing capability resilience bindings")
                .contains("capabilityRegistry.extensionDefinitions()")
                .contains("acceptedTypes.contains(decision.type())")
                .contains("Write retries require an idempotency key or receipt policy");
        assertThat(capabilityRegistry)
                .contains("extensionDefinitions()")
                .contains("!binding.decisionTypeFallback()");
        assertThat(middleware)
                .contains("\"policy\", policy.id()")
                .contains("\"outcome\", outcome")
                .doesNotContain("\"tenantId\"", "\"projectId\"", "\"sessionId\"", "\"taskId\"",
                        "\"runId\"", "\"userId\"", "decision.target()");
        assertThat(build)
                .contains("com.svedentsov.qa.orchestration.runtime.resilience.*");
    }
}
