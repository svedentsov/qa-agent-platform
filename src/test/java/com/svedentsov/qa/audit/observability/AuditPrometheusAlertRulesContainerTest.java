package com.svedentsov.qa.audit.observability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.command.InspectImageResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "audit.prometheus.alert.rules.enabled", matches = "true")
class AuditPrometheusAlertRulesContainerTest {

    private static final String PROMETHEUS_VERSION = "3.13.1";
    private static final String IMAGE_TAG = "prom/prometheus:v" + PROMETHEUS_VERSION;
    private static final String REGISTRY_INDEX_DIGEST =
            "sha256:3c42b892cf723fa54d2f262c37a0e1f80aa8c8ddb1da7b9b0df9455a35a7f893";
    private static final String LINUX_AMD64_MANIFEST_DIGEST =
            "sha256:bd2dcadfb0d1096e2a4c21817ac7af918e2f19ff628e4bf25fd67a924c13dd80";
    private static final String PLATFORM = "linux/amd64";
    private static final String PINNED_PLATFORM_IMAGE =
            "prom/prometheus@" + LINUX_AMD64_MANIFEST_DIGEST;
    private static final String RULES_RESOURCE = "observability/audit-operations-alerts.yml";
    private static final String TESTS_RESOURCE = "observability/audit-operations-alerts.test.yml";
    private static final String CONTAINER_DIRECTORY = "/tmp/audit-promtool";
    private static final String CONTAINER_RULES = CONTAINER_DIRECTORY + "/audit-operations-alerts.yml";
    private static final String CONTAINER_TESTS = CONTAINER_DIRECTORY + "/audit-operations-alerts.test.yml";
    private static final String CONTAINER_JUNIT = "/tmp/audit-promtool-junit.xml";
    private static final int EXPECTED_RULES = 18;
    private static final Pattern VERSION_PATTERN = Pattern.compile("(?m)^promtool, version ([^\\s]+)");
    private static final Pattern PLATFORM_PATTERN = Pattern.compile("(?m)^\\s*platform:\\s*([^\\s]+)");
    private static final Pattern SAFE_BUILD_ID = Pattern.compile("[A-Za-z0-9._-]{1,128}");
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    @Test
    @Timeout(value = 5, unit = java.util.concurrent.TimeUnit.MINUTES)
    void pinnedOfficialPromtoolValidatesAllFiringAndRecoveryContracts() throws Exception {
        Instant startedAt = Instant.now();
        byte[] rules = resourceBytes(RULES_RESOURCE);
        byte[] semanticTests = resourceBytes(TESTS_RESOURCE);
        FixtureCounts counts = fixtureCounts(rules, semanticTests);
        assertThat(counts.ruleCount()).isEqualTo(EXPECTED_RULES);
        assertThat(counts.alertNames()).hasSize(EXPECTED_RULES);
        assertThat(counts.firingRules()).containsExactlyInAnyOrderElementsOf(counts.alertNames());
        assertThat(counts.recoveryRules()).containsExactlyInAnyOrderElementsOf(counts.alertNames());

        String buildId = System.getProperty("audit.prometheus.alert.rules.buildId", "local-unassigned");
        assertThat(buildId).matches(SAFE_BUILD_ID);
        Path reportDirectory = Path.of(System.getProperty(
                "audit.prometheus.alert.rules.reportDir",
                "build/reports/audit-prometheus-alert-rules"
        )).toAbsolutePath().normalize();
        Files.createDirectories(reportDirectory);
        Path junitReport = reportDirectory.resolve("promtool-junit.xml");
        Files.deleteIfExists(junitReport);

        GenericContainer<?> prometheus = new GenericContainer<>(DockerImageName.parse(PINNED_PLATFORM_IMAGE))
                .withCreateContainerCmdModifier(command -> command
                        .withPlatform(PLATFORM)
                        .withEntrypoint("/bin/sh")
                        .withCmd("-c", "while true; do sleep 3600; done"))
                .withCopyFileToContainer(
                        MountableFile.forClasspathResource(RULES_RESOURCE, 0444),
                        CONTAINER_RULES
                )
                .withCopyFileToContainer(
                        MountableFile.forClasspathResource(TESTS_RESOURCE, 0444),
                        CONTAINER_TESTS
                )
                .waitingFor(Wait.forSuccessfulCommand("/bin/promtool --version"))
                .withStartupTimeout(Duration.ofMinutes(2));

        Container.ExecResult versionResult;
        Container.ExecResult lintResult;
        Container.ExecResult semanticResult;
        InspectContainerResponse containerInspection;
        InspectImageResponse imageInspection;
        String runtimeArchitecture;
        String verifiedPlatformManifestDigest;
        try {
            prometheus.start();
            versionResult = prometheus.execInContainer("/bin/promtool", "--version");
            assertSuccessful("promtool --version", versionResult);
            String versionOutput = versionResult.getStdout() + '\n' + versionResult.getStderr();
            assertThat(capture(VERSION_PATTERN, versionOutput, "promtool version"))
                    .isEqualTo(PROMETHEUS_VERSION);
            assertThat(capture(PLATFORM_PATTERN, versionOutput, "promtool platform"))
                    .isEqualTo(PLATFORM);

            lintResult = prometheus.execInContainer(
                    "/bin/promtool", "check", "rules", "--lint=all", "--lint-fatal", CONTAINER_RULES
            );
            assertSuccessful("promtool check rules", lintResult);

            semanticResult = prometheus.execInContainer(
                    "/bin/sh", "-c",
                    "cd " + CONTAINER_DIRECTORY
                            + " && /bin/promtool test --junit=" + CONTAINER_JUNIT
                            + " rules audit-operations-alerts.test.yml"
            );
            assertSuccessful("promtool test rules", semanticResult);
            prometheus.copyFileFromContainer(CONTAINER_JUNIT, junitReport.toString());
            assertThat(junitReport).isRegularFile().isNotEmptyFile();

            containerInspection = prometheus.getDockerClient()
                    .inspectContainerCmd(prometheus.getContainerId())
                    .exec();
            imageInspection = prometheus.getDockerClient()
                    .inspectImageCmd(containerInspection.getImageId())
                    .exec();
            Container.ExecResult architectureResult = prometheus.execInContainer("/bin/uname", "-m");
            assertSuccessful("uname -m", architectureResult);
            runtimeArchitecture = architectureResult.getStdout().trim();
            assertThat(containerInspection.getPlatform()).isEqualTo("linux");
            assertThat(imageInspection.getOs()).isEqualTo("linux");
            assertThat(imageInspection.getArch()).isEqualTo("amd64");
            assertThat(runtimeArchitecture).isEqualTo("x86_64");
            verifiedPlatformManifestDigest = verifiedPlatformManifestDigest(imageInspection);
        } finally {
            prometheus.stop();
        }

        Path evidence = writeEvidence(
                reportDirectory,
                buildId,
                startedAt,
                rules,
                semanticTests,
                counts,
                containerInspection,
                imageInspection,
                runtimeArchitecture,
                verifiedPlatformManifestDigest,
                lintResult,
                semanticResult
        );
        assertEvidenceIsAggregateOnly(evidence, junitReport);
    }

    private static Path writeEvidence(
            Path reportDirectory,
            String buildId,
            Instant startedAt,
            byte[] rules,
            byte[] semanticTests,
            FixtureCounts counts,
            InspectContainerResponse containerInspection,
            InspectImageResponse imageInspection,
            String runtimeArchitecture,
            String verifiedPlatformManifestDigest,
            Container.ExecResult lintResult,
            Container.ExecResult semanticResult
    ) throws Exception {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("evidenceType", "LOCAL_AUDIT_PROMETHEUS_ALERT_RULE_SEMANTICS");
        evidence.put("testId", "OPS-002");
        evidence.put("buildId", buildId);
        evidence.put("startedAt", startedAt.toString());
        evidence.put("finishedAt", Instant.now().toString());
        evidence.put("environment", "LOCAL_TESTCONTAINERS");
        evidence.put("synthetic", true);
        evidence.put("productionMeasurement", false);
        evidence.put("stageDrill", false);
        evidence.put("limitation",
                "Local promtool syntax and firing/recovery semantics only; not stage topology, "
                        + "Alertmanager routing, operator drill, owner sign-off or production observation.");
        evidence.put("rules", Map.of(
                "count", counts.ruleCount(),
                "sha256", sha256(rules)
        ));
        evidence.put("semanticTests", Map.of(
                "groups", counts.testGroupCount(),
                "firingAssertions", counts.firingAssertionCount(),
                "recoveryAssertions", counts.recoveryAssertionCount(),
                "coveredRules", counts.alertNames().size(),
                "sha256", sha256(semanticTests)
        ));

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("name", "promtool");
        tool.put("version", PROMETHEUS_VERSION);
        tool.put("imageTag", IMAGE_TAG);
        tool.put("registryIndexDigest", REGISTRY_INDEX_DIGEST);
        tool.put("requestedPlatform", PLATFORM);
        tool.put("resolvedPlatformManifestDigest", verifiedPlatformManifestDigest);
        tool.put("containerImageConfigDigest", containerInspection.getImageId());
        tool.put("runtimePlatform", imageInspection.getOs() + "/" + imageInspection.getArch());
        tool.put("runtimeArchitecture", runtimeArchitecture);
        tool.put("repoDigests", imageInspection.getRepoDigests() == null
                ? List.of()
                : List.copyOf(imageInspection.getRepoDigests()));
        evidence.put("tool", tool);
        evidence.put("results", Map.of(
                "lintExitCode", lintResult.getExitCode(),
                "semanticExitCode", semanticResult.getExitCode(),
                "junit", "promtool-junit.xml",
                "passed", true
        ));

        Path summary = reportDirectory.resolve("summary.json");
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(summary.toFile(), evidence);
        return summary;
    }

    private static void assertEvidenceIsAggregateOnly(Path summary, Path junit) throws Exception {
        String output = (Files.readString(summary) + Files.readString(junit)).toLowerCase(Locale.ROOT);
        assertThat(output).doesNotContain(
                "actor_id", "user_id", "username", "email", "event_id", "target_id",
                "request_id", "correlation_id", "trace_id", "remote_address", "ip_address",
                "session_id", "run_id", "task_id", "password", "credential", "bearer ",
                "authorization:", "access_token", "refresh_token"
        );
    }

    private static void assertSuccessful(String command, Container.ExecResult result) {
        assertThat(result.getExitCode())
                .as("%s failed; stdout=%s; stderr=%s", command,
                        bounded(result.getStdout()), bounded(result.getStderr()))
                .isZero();
    }

    private static String bounded(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.replaceAll("[\\r\\n]+", " ").trim();
        return normalized.length() <= 2_000 ? normalized : normalized.substring(0, 2_000);
    }

    private static String capture(Pattern pattern, String value, String description) {
        Matcher matcher = pattern.matcher(value);
        assertThat(matcher.find()).as(description).isTrue();
        return matcher.group(1);
    }

    private static String verifiedPlatformManifestDigest(InspectImageResponse imageInspection) {
        List<String> repoDigests = imageInspection.getRepoDigests();
        assertThat(repoDigests).as("runtime image repo digests").isNotNull();
        String suffix = "@" + LINUX_AMD64_MANIFEST_DIGEST;
        String resolved = repoDigests.stream()
                .filter(value -> value.endsWith(suffix))
                .map(value -> value.substring(value.indexOf('@') + 1))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "Runtime image is not bound to the approved linux/amd64 manifest digest"
                ));
        assertThat(resolved).isEqualTo(LINUX_AMD64_MANIFEST_DIGEST);
        return resolved;
    }

    private static byte[] resourceBytes(String resource) throws Exception {
        try (InputStream input = AuditPrometheusAlertRulesContainerTest.class
                .getClassLoader()
                .getResourceAsStream(resource)) {
            assertThat(input).as(resource).isNotNull();
            return input.readAllBytes();
        }
    }

    @SuppressWarnings("unchecked")
    private static FixtureCounts fixtureCounts(byte[] rules, byte[] tests) {
        Yaml yaml = new Yaml(new SafeConstructor(new LoaderOptions()));
        Map<String, Object> rulesRoot = yaml.load(new ByteArrayInputStream(rules));
        Set<String> alertNames = new java.util.LinkedHashSet<>();
        for (Map<String, Object> group : (List<Map<String, Object>>) rulesRoot.get("groups")) {
            for (Map<String, Object> rule : (List<Map<String, Object>>) group.get("rules")) {
                alertNames.add((String) rule.get("alert"));
            }
        }

        Map<String, Object> testsRoot = yaml.load(new ByteArrayInputStream(tests));
        List<Map<String, Object>> groups = (List<Map<String, Object>>) testsRoot.get("tests");
        Set<String> firingRules = new java.util.LinkedHashSet<>();
        Set<String> recoveryRules = new java.util.LinkedHashSet<>();
        int firingAssertions = 0;
        int recoveryAssertions = 0;
        for (Map<String, Object> group : groups) {
            List<Map<String, Object>> assertions =
                    (List<Map<String, Object>>) group.get("alert_rule_test");
            for (Map<String, Object> assertion : assertions) {
                String alertName = (String) assertion.get("alertname");
                List<?> expected = (List<?>) assertion.get("exp_alerts");
                if (expected.isEmpty()) {
                    recoveryRules.add(alertName);
                    recoveryAssertions++;
                } else {
                    firingRules.add(alertName);
                    firingAssertions++;
                }
            }
        }
        return new FixtureCounts(
                alertNames.size(), groups.size(), firingAssertions, recoveryAssertions,
                Set.copyOf(alertNames), Set.copyOf(firingRules), Set.copyOf(recoveryRules)
        );
    }

    private static String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
    }

    private record FixtureCounts(
            int ruleCount,
            int testGroupCount,
            int firingAssertionCount,
            int recoveryAssertionCount,
            Set<String> alertNames,
            Set<String> firingRules,
            Set<String> recoveryRules
    ) {
    }
}
