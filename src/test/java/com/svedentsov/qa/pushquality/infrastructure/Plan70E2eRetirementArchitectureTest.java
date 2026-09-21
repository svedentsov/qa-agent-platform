package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The isolated Plan70 operator is retired, rather than hidden behind a flag.
 * The check runs before a browser or external process can be started.
 */
@Tag("push-quality-architecture")
class Plan70E2eRetirementArchitectureTest {

    private static final Path FRONTEND = Path.of("src/main/resources/frontend");
    private static final List<Path> RETIRED_PATHS = List.of(
            Path.of("docker-compose.plan70-e2e.yml"),
            Path.of("scripts/push-quality-e2e/plan70-bootstrap.init.gradle"),
            Path.of("scripts/push-quality-e2e/plan70-forecast.init.gradle"),
            Path.of("scripts/push-quality-e2e/plan70-ingress.cfg"),
            Path.of("scripts/push-quality-e2e/prepare-plan70-golden-policy.mjs"),
            Path.of("scripts/push-quality-e2e/provision-local-e2e.ps1"),
            Path.of("scripts/push-quality-e2e/Start-Plan70Environment.ps1"),
            Path.of("src/main/resources/frontend/playwright.plan70.config.ts"),
            Path.of("src/main/resources/frontend/src/test/plan70AuthHelper.test.ts"),
            Path.of("src/test/java/com/svedentsov/qa/pushquality/infrastructure/"
                    + "Plan70ForecastInputFixture.java"),
            Path.of("src/test/java/com/svedentsov/qa/pushquality/infrastructure/"
                    + "Plan70IsolatedDatabaseBootstrap.java"),
            Path.of("src/test/java/com/svedentsov/qa/pushquality/infrastructure/"
                    + "Plan70IsolatedExchangeFixture.java")
    );
    private static final Pattern FORBIDDEN_FRONTEND_OPERATOR_API = Pattern.compile(
            "(?i)(node:child_process|child_process|execFileSync|spawnSync|['\\\"`]docker['\\\"`]|"
                    + "['\\\"`]psql['\\\"`]|gradlew(?:\\.bat)?|ProcessBuilder|qa-plan70|"
                    + "ragdb_plan70_e2e|127\\.0\\.0\\.1:18082|127\\.0\\.0\\.1:55434)"
    );

    @Test
    void retiredOperatorAndFixturePathsAreAbsent() {
        assertThat(RETIRED_PATHS.stream().filter(Files::exists).toList())
                .as("retired Plan70 paths must not be reintroduced")
                .isEmpty();
    }

    @Test
    void supportedFrontendE2eCannotDispatchProcessesOrReadPostgresDirectly() throws IOException {
        var violations = new ArrayList<String>();
        for (Path root : List.of(
                FRONTEND.resolve("e2e"),
                FRONTEND.resolve("e2e-real"),
                FRONTEND.resolve("e2e-plan70")
        )) {
            if (Files.notExists(root)) {
                continue;
            }
            try (var paths = Files.walk(root)) {
                paths.filter(Files::isRegularFile)
                        .filter(Plan70E2eRetirementArchitectureTest::isFrontendSource)
                        .forEach(path -> inspect(path, violations));
            }
        }
        assertThat(violations)
                .as("supported frontend E2E must use browser and API boundaries only")
                .isEmpty();
    }

    @Test
    void retiredFrontendSuiteCannotSurviveOutsideGit() throws IOException {
        Path retiredRoot = FRONTEND.resolve("e2e-plan70");
        if (Files.notExists(retiredRoot)) {
            return;
        }
        try (var paths = Files.walk(retiredRoot)) {
            assertThat(paths.filter(Files::isRegularFile).toList())
                    .as("the retired frontend suite must not survive outside Git")
                    .isEmpty();
        }
    }

    @Test
    void supportedPlaywrightAndViteConfigurationHaveOneE2eTopology() throws IOException {
        String realConfig = Files.readString(FRONTEND.resolve("playwright.real.config.ts"));
        assertThat(realConfig)
                .contains("testDir: './e2e-real'")
                .doesNotContain("globalSetup", "plan70", "18082", "55434");

        String viteConfig = Files.readString(FRONTEND.resolve("vite.config.ts"));
        assertThat(viteConfig).doesNotContain("e2e-plan70");
    }

    private static boolean isFrontendSource(Path path) {
        String name = path.getFileName().toString().toLowerCase();
        return name.endsWith(".ts") || name.endsWith(".tsx") || name.endsWith(".js")
                || name.endsWith(".jsx") || name.endsWith(".mjs") || name.endsWith(".cjs");
    }

    private static void inspect(Path path, List<String> violations) {
        try {
            var matcher = FORBIDDEN_FRONTEND_OPERATOR_API.matcher(Files.readString(path));
            while (matcher.find()) {
                violations.add(path + ":" + matcher.group());
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
