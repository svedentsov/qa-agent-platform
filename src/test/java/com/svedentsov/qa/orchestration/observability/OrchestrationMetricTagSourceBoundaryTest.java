package com.svedentsov.qa.orchestration.observability;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationMetricTagSourceBoundaryTest {

    @Test
    void metricRecordersDoNotUseIdentityCoordinatesOrGenericFreeFormSanitizersAsTags() throws Exception {
        Path root = Path.of("src/main/java/com/svedentsov/qa/orchestration");
        List<Path> metricSources;
        try (var paths = Files.walk(root)) {
            metricSources = paths.filter(path -> path.toString().endsWith("Metrics.java")
                            || path.endsWith("OrchestrationTelemetry.java"))
                    .toList();
        }

        for (Path sourcePath : metricSources) {
            String source = Files.readString(sourcePath);
            assertThat(source)
                    .as("bounded metric tags in %s", sourcePath)
                    .doesNotContain("\"tenantId\"", "\"projectId\"", "\"sessionId\"", "\"taskId\"",
                            "\"runId\"", "\"userId\"", "\"correlationId\"", "blankToNone(", "safeTag(");
        }
    }
}
