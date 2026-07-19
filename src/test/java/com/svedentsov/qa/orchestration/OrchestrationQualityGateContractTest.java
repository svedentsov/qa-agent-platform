package com.svedentsov.qa.orchestration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.support.EffectiveGradlePolicy;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

class OrchestrationQualityGateContractTest {

    private static final Path POLICY = Path.of("config/quality/coverage-baseline.json");
    private static final Path EXCLUSIONS = Path.of("config/quality/coverage-exclusions.txt");

    @Test
    void coverageScopesUseDocumentedThresholdsAndCannotSilentlyBecomeEmpty() throws Exception {
        JsonNode policy = new ObjectMapper().readTree(POLICY.toFile());
        JsonNode scopes = policy.path("coverageScopes");

        assertThat(policy.path("schemaVersion").asInt()).isEqualTo(2);
        assertThat(iterableNames(scopes)).containsExactlyInAnyOrder(
                "assistantModule",
                "runtimeKernel",
                "criticalTransitions",
                "criticalAuthorizationApproval",
                "criticalPersistence",
                "criticalEvidenceQuality"
        );

        assertMinimum(scopes.path("assistantModule"), 0.80, 0.70, 1_350);
        assertMinimum(scopes.path("runtimeKernel"), 0.95, 0.90, 8);
        assertMinimum(scopes.path("criticalTransitions"), 0.90, 0.85, 11);
        assertMinimum(scopes.path("criticalAuthorizationApproval"), 0.90, 0.85, 35);
        assertMinimum(scopes.path("criticalPersistence"), 0.90, 0.85, 125);
        assertMinimum(scopes.path("criticalEvidenceQuality"), 0.90, 0.85, 125);

        assertThat(values(scopes.path("assistantModule").path("includes")))
                .contains(
                        "com/svedentsov/qa/orchestration/**/*.class",
                        "com/svedentsov/qa/assistant/contract/**/*.class"
                );

        assertThat(values(scopes.path("runtimeKernel").path("includes")))
                .contains("com/svedentsov/qa/orchestration/runtime/state/*.class");
        assertThat(values(scopes.path("criticalAuthorizationApproval").path("includes")))
                .anyMatch(pattern -> pattern.contains("/security/"))
                .anyMatch(pattern -> pattern.contains("/runtime/approval/"));
        assertThat(values(scopes.path("criticalPersistence").path("includes")))
                .anyMatch(pattern -> pattern.contains("/durability/"))
                .anyMatch(pattern -> pattern.contains("/runtime/taskboard/"))
                .anyMatch(pattern -> pattern.contains("/runtime/transcript/"));
        assertThat(values(scopes.path("criticalEvidenceQuality").path("includes")))
                .anyMatch(pattern -> pattern.contains("/runtime/evidence/"))
                .anyMatch(pattern -> pattern.contains("/runtime/postrun/"));

        Set<String> compiledOuterClasses = compiledOuterClasses();
        List<String> exclusions = reviewedExclusions();
        scopes.properties().forEach(entry -> {
            JsonNode scope = entry.getValue();
            long measuredClasses = compiledOuterClasses.stream()
                    .filter(className -> matchesAny(className, values(scope.path("includes"))))
                    .filter(className -> !matchesAny(className, exclusions))
                    .count();
            assertThat(measuredClasses)
                    .as("current compiled outer classes measured by scope %s", entry.getKey())
                    .isGreaterThanOrEqualTo(scope.path("minimumOuterClassCount").asLong());
        });
    }

    @Test
    void mutationPolicyCoversEveryRequiredBehaviorCategory() throws Exception {
        JsonNode mutation = new ObjectMapper().readTree(POLICY.toFile()).path("mutation");
        JsonNode categories = mutation.path("categories");
        Set<String> productionSources = javaSourceNames(Path.of("src/main/java"));
        Set<String> testSources = javaSourceNames(Path.of("src/test/java"));

        assertThat(mutation.path("minimum").path("scorePercent").asInt()).isGreaterThanOrEqualTo(70);
        assertThat(mutation.path("minimum").path("coveredCodePercent").asInt()).isGreaterThanOrEqualTo(75);
        assertThat(mutation.path("minimum").path("testStrengthPercent").asInt()).isGreaterThanOrEqualTo(70);
        assertThat(iterableNames(categories)).containsExactlyInAnyOrder(
                "stateTransitions",
                "authorizationApproval",
                "leaseFencingIdempotency",
                "retryDeadlineBudget",
                "evidenceQuality",
                "statusErrorMapping"
        );

        categories.properties().forEach(entry -> {
            JsonNode category = entry.getValue();
            assertThat(category.path("minimumProductionSourceCount").asInt())
                    .as("production lower bound for %s", entry.getKey()).isPositive();
            assertThat(category.path("minimumTestSourceCount").asInt())
                    .as("test lower bound for %s", entry.getKey()).isPositive();
            assertThat(values(category.path("targetClasses")))
                    .as("production targets for %s", entry.getKey()).isNotEmpty();
            assertThat(values(category.path("targetTests")))
                    .as("test targets for %s", entry.getKey()).isNotEmpty();
            long productionMatches = productionSources.stream()
                    .filter(source -> matchesAnyClassName(source, values(category.path("targetClasses"))))
                    .count();
            long testMatches = testSources.stream()
                    .filter(source -> matchesAnyClassName(source, values(category.path("targetTests"))))
                    .count();
            assertThat(productionMatches)
                    .as("current production sources for mutation category %s", entry.getKey())
                    .isGreaterThanOrEqualTo(category.path("minimumProductionSourceCount").asLong());
            assertThat(testMatches)
                    .as("current test sources for mutation category %s", entry.getKey())
                    .isGreaterThanOrEqualTo(category.path("minimumTestSourceCount").asLong());
        });

        assertThat(values(categories.path("stateTransitions").path("targetClasses")))
                .anyMatch(value -> value.contains("runtime.state"));
        assertThat(values(categories.path("authorizationApproval").path("targetClasses")))
                .anyMatch(value -> value.contains("security"))
                .anyMatch(value -> value.contains("approval"));
        assertThat(values(categories.path("leaseFencingIdempotency").path("targetClasses")))
                .anyMatch(value -> value.contains("durability"))
                .anyMatch(value -> value.contains("RuntimeLeaseFence"));
        assertThat(values(categories.path("retryDeadlineBudget").path("targetClasses")))
                .anyMatch(value -> value.contains("Deadline"))
                .anyMatch(value -> value.contains("Budget"))
                .anyMatch(value -> value.contains("Retry"));
        assertThat(values(categories.path("evidenceQuality").path("targetClasses")))
                .anyMatch(value -> value.contains("Evidence"))
                .anyMatch(value -> value.contains("QualityGate"));
        assertThat(values(categories.path("statusErrorMapping").path("targetClasses")))
                .anyMatch(value -> value.contains("ErrorFactory"))
                .anyMatch(value -> value.contains("TurnOutcome"));
    }

    @Test
    void exclusionsAreRestrictedToReviewedDtoAndGeneratedCode() throws Exception {
        List<String> patterns = Files.readAllLines(EXCLUSIONS).stream()
                .map(String::trim)
                .filter(line -> !line.isBlank() && !line.startsWith("#"))
                .toList();

        assertThat(patterns).isNotEmpty().allMatch(pattern ->
                pattern.contains("/dto/") || pattern.contains("Dto") || pattern.contains("/generated/"));
        assertThat(patterns).noneMatch(pattern -> pattern.matches(
                ".*(Properties|Entity|Record|Request|Response|Service|Policy|Repository|Executor).*"));
    }

    @Test
    void gradleGateMeasuresUnifiedRootSourcesAndWiresAllFailClosedChecksIntoCi() throws Exception {
        EffectiveGradlePolicy policy = EffectiveGradlePolicy.load();
        String build = policy.fragment("qa-platform-quality.gradle");
        String lifecycle = policy.fragment("qa-platform-lifecycle.gradle");

        assertThat(build).contains(
                "layout.buildDirectory.dir('classes/java/main')",
                "minimumOuterClassCount",
                "coverageVerificationTasks",
                "orchestrationMutationScopePreflight",
                "sourceSets.main.allJava.srcDirs",
                "mainSourceSets = [sourceSets.main]",
                "failWhenNoMutations = true",
                "mustRunAfter(tasks.named('npmInstall'))",
                "countersByClass",
                "external-general-entities', false",
                "load-external-dtd', false",
                "tasks.register('orchestrationCoverageGate')",
                "tasks.register('orchestrationMutationGate')",
                "tasks.register('orchestrationQualityGate')"
        );
        assertThat(lifecycle).contains(
                "tasks.named('orchestrationCiGate')",
                "tasks.named('orchestrationQualityGate')",
                "tasks.named('orchestrationContractGenerationGate')",
                "tasks.named('check')",
                "dependsOn(tasks.named('orchestrationCiGate'))"
        );
        assertThat(build).doesNotContain(
                "orchestrationPhysicalModulePaths",
                "project(modulePath)",
                "criticalClassLine",
                "criticalClassBranch",
                "coverageBaseline.minimum.instruction",
                "countersByPackage",
                "sourceSets.main.allSource.srcDirs",
                "targetClasses = [\n            'com.svedentsov.qa.orchestration.TurnTerminalStateCoordinator'"
        );
    }

    private static void assertMinimum(JsonNode scope, double line, double branch, int minimumOuterClasses) {
        assertThat(scope.path("includes").isArray()).isTrue();
        assertThat(scope.path("includes").isEmpty()).isFalse();
        assertThat(scope.path("minimumOuterClassCount").asInt()).isGreaterThanOrEqualTo(minimumOuterClasses);
        assertThat(scope.path("minimum").path("line").asDouble()).isGreaterThanOrEqualTo(line);
        assertThat(scope.path("minimum").path("branch").asDouble()).isGreaterThanOrEqualTo(branch);
    }

    private static Set<String> iterableNames(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return Set.copyOf(names);
    }

    private static List<String> values(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false)
                .map(JsonNode::asText)
                .toList();
    }

    private static List<String> reviewedExclusions() {
        try {
            return Files.readAllLines(EXCLUSIONS).stream()
                    .map(String::trim)
                    .filter(line -> !line.isBlank() && !line.startsWith("#"))
                    .toList();
        } catch (Exception error) {
            throw new IllegalStateException("Cannot read coverage exclusions", error);
        }
    }

    private static Set<String> compiledOuterClasses() throws Exception {
        List<Path> roots = new ArrayList<>();
        Path rootClasses = Path.of("build/classes/java/main");
        if (Files.isDirectory(rootClasses)) {
            roots.add(rootClasses);
        }
        Path modules = Path.of("modules");
        if (Files.isDirectory(modules)) {
            try (Stream<Path> modulePaths = Files.list(modules)) {
                modulePaths.map(path -> path.resolve("build/classes/java/main"))
                        .filter(Files::isDirectory)
                        .forEach(roots::add);
            }
        }
        assertThat(roots)
                .as("compiled production classes must exist before the quality contract test")
                .isNotEmpty();

        Set<String> classes = new HashSet<>();
        for (Path root : roots) {
            try (Stream<Path> paths = Files.walk(root)) {
                paths.filter(Files::isRegularFile)
                        .map(root::relativize)
                        .map(Path::toString)
                        .map(path -> path.replace('\\', '/'))
                        .filter(path -> path.endsWith(".class") && !path.contains("$"))
                        .forEach(classes::add);
            }
        }
        return Set.copyOf(classes);
    }

    private static Set<String> javaSourceNames(Path root) throws Exception {
        Set<String> names = new HashSet<>();
        try (Stream<Path> paths = Files.walk(root)) {
            paths.filter(Files::isRegularFile)
                    .map(root::relativize)
                    .map(Path::toString)
                    .map(path -> path.replace('\\', '/'))
                    .filter(path -> path.endsWith(".java"))
                    .map(path -> path.substring(0, path.length() - ".java".length()).replace('/', '.'))
                    .forEach(names::add);
        }
        return Set.copyOf(names);
    }

    private static boolean matchesAny(String value, List<String> antPatterns) {
        return antPatterns.stream().map(OrchestrationQualityGateContractTest::antPattern)
                .anyMatch(pattern -> pattern.matcher(value).matches());
    }

    private static Pattern antPattern(String pattern) {
        StringBuilder regex = new StringBuilder("^");
        for (int index = 0; index < pattern.length(); index++) {
            char current = pattern.charAt(index);
            if (current == '*' && index + 1 < pattern.length() && pattern.charAt(index + 1) == '*') {
                index++;
                if (index + 1 < pattern.length() && pattern.charAt(index + 1) == '/') {
                    index++;
                    regex.append("(?:.*/)?");
                } else {
                    regex.append(".*");
                }
            } else if (current == '*') {
                regex.append("[^/]*");
            } else {
                appendEscaped(regex, current);
            }
        }
        return Pattern.compile(regex.append('$').toString());
    }

    private static boolean matchesAnyClassName(String value, List<String> patterns) {
        return patterns.stream().map(OrchestrationQualityGateContractTest::classNamePattern)
                .anyMatch(pattern -> pattern.matcher(value).matches());
    }

    private static Pattern classNamePattern(String pattern) {
        StringBuilder regex = new StringBuilder("^");
        for (int index = 0; index < pattern.length(); index++) {
            char current = pattern.charAt(index);
            if (current == '*') {
                regex.append(".*");
            } else {
                appendEscaped(regex, current);
            }
        }
        return Pattern.compile(regex.append('$').toString());
    }

    private static void appendEscaped(StringBuilder regex, char value) {
        if ("\\.[]{}()+-^$|?".indexOf(value) >= 0) {
            regex.append('\\');
        }
        regex.append(value);
    }
}
