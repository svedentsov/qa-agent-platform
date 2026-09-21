package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A Playwright failure can persist a DOM/error-context file before output cleanup.
 * Live Push Quality dataset acceptance therefore uses the in-app browser only.
 */
@Tag("push-quality-architecture")
class PushQualityRealE2eArtifactSafetyArchitectureTest {

    private static final Path FRONTEND = Path.of("src/main/resources/frontend");
    private static final Path REAL_CONFIG = FRONTEND.resolve("playwright.real.config.ts");
    private static final Path RETIRED_GOLDEN_SPEC = FRONTEND.resolve(
            "e2e-real/push-quality/unified-golden-datasets.real.spec.ts");

    @Test
    void genericRealRunnerCannotCapturePushQualityDatasetArtifacts() throws IOException {
        String config = Files.readString(REAL_CONFIG);

        assertThat(config)
                .contains("testIgnore: ['push-quality/**']")
                .contains("preserveOutput: 'never'")
                .contains("trace: 'off'")
                .contains("screenshot: 'off'")
                .contains("video: 'off'")
                .doesNotContain("playwright-report-real", "['html'", "['json'");
        assertThat(RETIRED_GOLDEN_SPEC)
                .as("Golden dataset acceptance must not retain a Playwright runner spec")
                .doesNotExist();
    }
}
