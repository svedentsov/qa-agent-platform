package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillDiagnostics;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillQueueStats;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacySourceBackfillOperabilityContractTest {

    @Test
    void startupAndManualExecutionAreDefaultOffWithStableOperationalBounds() {
        LegacySourceBackfillProperties properties = new LegacySourceBackfillProperties();

        assertThat(properties.isStartupEnabled()).isFalse();
        assertThat(properties.isManualEnabled()).isFalse();
        assertThat(properties.getRunKey())
                .isEqualTo(LegacySourceBackfillProperties.DEFAULT_RUN_KEY);
        assertThat(properties.getAdvisoryLockKey())
                .isEqualTo(LegacySourceBackfillProperties.DEFAULT_ADVISORY_LOCK_KEY);
        assertThat(properties.getBatchSize()).isEqualTo(100);
        assertThat(properties.getMaxBatchesPerInvocation()).isEqualTo(20);
        assertThat(properties.getTimeout()).isEqualTo(Duration.ofMinutes(10));

        String applicationYaml = resource("/application.yml");
        assertThat(applicationYaml)
                .contains("APP_AGENT_WORKFLOW_LEGACY_SOURCE_BACKFILL_STARTUP_ENABLED:false")
                .contains("APP_AGENT_WORKFLOW_LEGACY_SOURCE_BACKFILL_MANUAL_ENABLED:false")
                .contains("APP_AGENT_WORKFLOW_LEGACY_SOURCE_BACKFILL_RUN_KEY:legacy-file-source-registry-v1");
    }

    @Test
    void startupRunnerCannotBeCreatedWhenThePropertyIsMissing() {
        ConditionalOnProperty condition = LegacySourceBackfillStartupRunner.class
                .getAnnotation(ConditionalOnProperty.class);

        assertThat(condition).isNotNull();
        assertThat(condition.prefix())
                .isEqualTo("app.agent-workflow.legacy-source-backfill");
        assertThat(condition.name()).containsExactly("startup-enabled");
        assertThat(condition.havingValue()).isEqualTo("true");
        assertThat(condition.matchIfMissing()).isFalse();
    }

    @Test
    void diagnosticsSchemaCannotLeakRawLocationsCheckpointOrFailureMessage() {
        assertSanitized(LegacySourceBackfillDiagnostics.class);
        assertSanitized(LegacySourceBackfillDiagnostics.RunStatus.class);
        assertSanitized(LegacySourceBackfillQueueStats.class);
    }

    @Test
    void invalidOperationalBoundsFailFast() {
        LegacySourceBackfillProperties invalidRunKey = new LegacySourceBackfillProperties();
        invalidRunKey.setRunKey("unsafe\nlog-entry");
        assertThatThrownBy(invalidRunKey::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("runKey");

        LegacySourceBackfillProperties invalidBatch = new LegacySourceBackfillProperties();
        invalidBatch.setBatchSize(0);
        assertThatThrownBy(invalidBatch::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("batchSize");

        LegacySourceBackfillProperties invalidInvocation = new LegacySourceBackfillProperties();
        invalidInvocation.setMaxBatchesPerInvocation(0);
        assertThatThrownBy(invalidInvocation::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxBatchesPerInvocation");

        LegacySourceBackfillProperties invalidTimeout = new LegacySourceBackfillProperties();
        invalidTimeout.setTimeout(Duration.ZERO);
        assertThatThrownBy(invalidTimeout::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("timeout");
    }

    private void assertSanitized(Class<?> recordType) {
        assertThat(recordType.isRecord()).isTrue();
        assertThat(Arrays.stream(recordType.getRecordComponents())
                .map(component -> component.getName().toLowerCase(Locale.ROOT))
                .toList())
                .noneMatch(name -> name.contains("path")
                        || name.contains("uri")
                        || name.contains("location")
                        || name.contains("checkpoint")
                        || name.equals("errormessage"));
    }

    private String resource(String path) {
        try (InputStream stream = LegacySourceBackfillOperabilityContractTest.class
                .getResourceAsStream(path)) {
            assertThat(stream).as("resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + path, error);
        }
    }
}
