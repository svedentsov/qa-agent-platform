package com.svedentsov.qa.orchestration.architecture;

import com.svedentsov.qa.orchestration.support.EffectiveGradlePolicy;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationCiDatabaseClassificationContractTest {

    private static final Pattern CLASS_DECLARATION = Pattern.compile(
            "(?m)^\\s*(?:public\\s+)?(?:final\\s+)?class\\s+([A-Za-z0-9_]+)"
    );
    private static final Pattern CONTAINER_USAGE = Pattern.compile(
            "(?m)^\\s*@Testcontainers\\b|^\\s*(?:(?:public|protected|private)\\s+)?"
                    + "(?:static\\s+)?(?:final\\s+)?PostgreSQLContainer(?:<[^>]+>)?\\s+[A-Za-z0-9_]+"
    );

    @Test
    void everyContainerBackedTestBelongsOnlyToTheMandatoryDockerGate() throws Exception {
        EffectiveGradlePolicy policy = EffectiveGradlePolicy.load();
        String build = policy.source();
        assertThat(build).contains(
                "excludeTestsMatching '*Postgres*'",
                "excludeTestsMatching '*IntegrationTest'",
                "excludeTestsMatching '*DbSmokeTest'",
                "'com.svedentsov.qa.**.*Postgres*'",
                "'com.svedentsov.qa.**.*IntegrationTest'",
                "'com.svedentsov.qa.**.*DbSmokeTest'",
                "dependsOn(tasks.named('dockerAvailabilityGate'), tasks.named('agentRuntimeMigrationGate'))"
        );

        List<String> unclassified = new ArrayList<>();
        try (var paths = Files.walk(Path.of("src/test/java"))) {
            paths.filter(path -> path.toString().endsWith(".java"))
                    .forEach(path -> classifyContainerTest(path, unclassified));
        }

        assertThat(unclassified)
                .as("container-backed tests must match a Docker-only Gradle filter")
                .isEmpty();
    }

    @Test
    void backendCompilationAndUnitTestsDoNotDependOnFrontendPackageTasks() throws Exception {
        String build = EffectiveGradlePolicy.load().fragment("qa-platform-base.gradle");

        assertThat(taskBody(build, "tasks.named('test', Test)")).doesNotContain("npm");
        assertThat(taskBody(build, "tasks.named('processResources')"))
                .contains("setDependsOn([])", "exclude 'frontend/**'")
                .doesNotContain("dependsOn(tasks.named('npm");
        assertThat(build).doesNotContain(
                "processResources.dependsOn(tasks.named('npm_run_build'))",
                "compileJava.dependsOn(tasks.named('npm",
                "classes.dependsOn(tasks.named('npm",
                "test.dependsOn(tasks.named('npm"
        );
    }

    private static void classifyContainerTest(Path path, List<String> unclassified) {
        try {
            String source = Files.readString(path);
            if (!CONTAINER_USAGE.matcher(source).find()) {
                return;
            }
            Matcher declaration = CLASS_DECLARATION.matcher(source);
            if (!declaration.find()) {
                unclassified.add(path + " (class declaration not found)");
                return;
            }
            String className = declaration.group(1);
            boolean classified = className.contains("Postgres")
                    || className.endsWith("IntegrationTest")
                    || className.endsWith("DbSmokeTest")
                    || className.equals("AgentRuntimeMigrationGateTest");
            if (!classified) {
                unclassified.add(path + " (" + className + ")");
            }
        } catch (Exception error) {
            throw new IllegalStateException("Cannot inspect " + path, error);
        }
    }

    private static String taskBody(String build, String declaration) {
        int start = build.indexOf(declaration);
        assertThat(start).as("Gradle task declaration %s", declaration).isNotNegative();
        int nextTask = build.indexOf("\ntasks.", start + declaration.length());
        return nextTask < 0 ? build.substring(start) : build.substring(start, nextTask);
    }
}
