package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentArtifactStoreProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.CiOutcome;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.CiRunBinding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.CiRunHandle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class LocalGradleRegressionStoredRunBoundaryTest {
    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "b".repeat(64);
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private LocalGradleRegressionCiGateway gateway;
    private Class<?> storedType;
    private Object reservedState;
    private Object completedState;
    private CiRunHandle handle;
    private CiRunBinding binding;

    @BeforeEach
    void setUp() throws Exception {
        Path artifacts = Path.of("build", "boundary-artifacts", UUID.randomUUID().toString())
            .toAbsolutePath().normalize();
        gateway = new LocalGradleRegressionCiGateway(
            mock(AgentTaskWorkspaceRepository.class), mock(RegressionWorkspacePathPort.class),
            mock(OrchestrationTimeSource.class), mock(OrchestrationIdSource.class),
            new ObjectMapper().findAndRegisterModules(),
            new AgentArtifactStoreProperties(artifacts.toString(), 30, "0 23 4 * * *"),
            mock(J2DockerSandbox.class));
        storedType = Class.forName(LocalGradleRegressionCiGateway.class.getName() + "$StoredRun");
        @SuppressWarnings("unchecked")
        Class<? extends Enum> stateType = (Class<? extends Enum>) Class.forName(
            LocalGradleRegressionCiGateway.class.getName() + "$RunState");
        reservedState = Enum.valueOf(stateType, "RESERVED");
        completedState = Enum.valueOf(stateType, "COMPLETED");
        handle = new CiRunHandle("provider", "project", "pipeline", UUID.randomUUID().toString(),
            1, HASH_A, NOW);
        binding = new CiRunBinding(UUID.randomUUID(), HASH_A, "a".repeat(40), "b".repeat(40),
            HASH_A, HASH_A, HASH_A, HASH_A, HASH_A, HASH_A, HASH_A);
    }

    @Test
    void reservedRecordRejectsEveryUnexpectedCompletionFieldAndMissingCoreField() {
        Object[] base = reserved();
        assertThatNoException().isThrownBy(() -> requireShape(stored(base)));

        for (int index : new int[]{1, 2, 3, 4, 5, 17}) {
            Object[] invalid = base.clone();
            invalid[index] = null;
            assertShapeRejected(stored(invalid));
        }

        Object[][] mutations = {
            {5, List.of("executed")}, {6, CiOutcome.SUCCEEDED}, {7, 0}, {8, NOW}, {9, NOW},
            {10, HASH_A}, {11, HASH_A}, {14, HASH_A}, {15, "VALID"}, {16, HASH_A},
            {17, List.of(configurationDigest())}, {18, validReceipt()}
        };
        for (Object[] mutation : mutations) {
            Object[] invalid = base.clone();
            invalid[(int) mutation[0]] = mutation[1];
            assertShapeRejected(stored(invalid));
        }
    }

    @Test
    void completedRecordRejectsEveryMissingMalformedOrContradictoryCompletionField() {
        Object[] base = completed();
        assertThatNoException().isThrownBy(() -> requireShape(stored(base)));

        Object[] legitimatelyTruncated = base.clone();
        legitimatelyTruncated[12] = true;
        legitimatelyTruncated[13] = 8L * 1024 * 1024 + 1;
        assertThatNoException().isThrownBy(() -> requireShape(stored(legitimatelyTruncated)));

        Object[] wrongManifestBinding = base.clone();
        wrongManifestBinding[16] = HASH_B;
        assertShapeRejected(stored(wrongManifestBinding));

        Object[][] mutations = {
            {6, null}, {7, null}, {8, null}, {9, null}, {10, "bad"}, {11, "bad"},
            {14, "bad"}, {15, null}, {15, " "}, {13, -1L}, {12, true}, {16, "bad"},
            {17, List.of()}, {18, null}, {18, invalidReceipt()}
        };
        for (Object[] mutation : mutations) {
            Object[] invalid = base.clone();
            invalid[(int) mutation[0]] = mutation[1];
            assertShapeRejected(stored(invalid));
        }
    }

    @Test
    void recordHashCanonicalizationHandlesAbsentAndPresentNestedComponents() {
        Object[] absent = new Object[20];
        absent[0] = "key";
        absent[12] = false;
        absent[13] = 0L;
        absent[19] = HASH_A;
        assertThat(recordHash(stored(absent))).hasSize(64);
        assertThat(recordHash(stored(reserved()))).hasSize(64);
        assertThat(recordHash(stored(completed()))).hasSize(64);
    }

    @Test
    void wrapperAndDependencyPoliciesExerciseEveryIndependentFailClosedBoundary(@TempDir Path root)
        throws Exception {
        Path wrapper = root.resolve("gradle-wrapper.properties");
        writeWrapper(wrapper,
            "https://services.gradle.org/distributions/gradle-8.14.5-bin.zip",
            "true", "6f74b601422d6d6fc4e1f9a1ab6522f642c2fdcbc15ae33ebd30ba3d7198e854");
        assertThatNoException().isThrownBy(() -> invoke(
            "validateWrapperPolicy", new Class<?>[]{Path.class}, wrapper));

        writeWrapper(wrapper, "http://example.invalid/gradle.zip", "true", HASH_A);
        assertPolicyFailure("validateWrapperPolicy", new Class<?>[]{Path.class},
            "J2_CI_GRADLE_DISTRIBUTION_NOT_PINNED", wrapper);
        writeWrapper(wrapper,
            "https://services.gradle.org/distributions/gradle-8.14.5-bin.zip",
            "false", HASH_A);
        assertPolicyFailure("validateWrapperPolicy", new Class<?>[]{Path.class},
            "J2_CI_GRADLE_DISTRIBUTION_NOT_PINNED", wrapper);
        writeWrapper(wrapper,
            "https://services.gradle.org/distributions/gradle-9.0-bin.zip",
            "true", HASH_A);
        assertPolicyFailure("validateWrapperPolicy", new Class<?>[]{Path.class},
            "J2_CI_GRADLE_DISTRIBUTION_UNSUPPORTED", wrapper);
        writeWrapper(wrapper,
            "https://services.gradle.org/distributions/gradle-8.14.5-bin.zip",
            "true", "");
        assertPolicyFailure("validateWrapperPolicy", new Class<?>[]{Path.class},
            "J2_CI_GRADLE_DISTRIBUTION_CHECKSUM_MISSING", wrapper);
        writeWrapper(wrapper,
            "https://services.gradle.org/distributions/gradle-8.14.5-bin.zip",
            "true", "bad");
        assertPolicyFailure("validateWrapperPolicy", new Class<?>[]{Path.class},
            "J2_CI_GRADLE_DISTRIBUTION_CHECKSUM_MISMATCH", wrapper);
        writeWrapper(wrapper,
            "https://services.gradle.org/distributions/gradle-8.14.5-bin.zip",
            "true", HASH_A);
        assertPolicyFailure("validateWrapperPolicy", new Class<?>[]{Path.class},
            "J2_CI_GRADLE_DISTRIBUTION_CHECKSUM_MISMATCH", wrapper);

        Path project = root.resolve("project");
        Files.createDirectories(project.resolve("gradle"));
        Files.writeString(project.resolve("gradle.lockfile"),
            "org.example:library:1.0=runtimeClasspath\n", StandardCharsets.UTF_8);
        Files.writeString(project.resolve("gradle/verification-metadata.xml"),
            "<verification-metadata><sha256 value=\"" + HASH_A + "\"/></verification-metadata>",
            StandardCharsets.UTF_8);
        Files.writeString(project.resolve("build.gradle"),
            "dependencyLocking { lockAllConfigurations() }\n"
                + "dependencies { implementation(\"org.example:library:1.0\") }\n",
            StandardCharsets.UTF_8);
        List<Object> manifest = List.of(
            configurationDigest("gradle.lockfile"),
            configurationDigest("gradle/verification-metadata.xml"),
            configurationDigest("build.gradle"),
            configurationDigest("src/ignored.txt"));
        assertThatNoException().isThrownBy(() -> validateDependencyPolicy(project, manifest));

        Files.writeString(project.resolve("gradle.lockfile"), "# only a comment\nempty=\n");
        assertDependencyFailure(project, manifest, "J2_CI_DEPENDENCY_LOCKS_EMPTY");
        Files.writeString(project.resolve("gradle.lockfile"), "org.example:library:1.0=runtimeClasspath\n");

        Files.writeString(project.resolve("gradle/verification-metadata.xml"),
            "<verification-metadata><sha256 value=\"bad\"/></verification-metadata>");
        assertDependencyFailure(project, manifest, "J2_CI_DEPENDENCY_VERIFICATION_EMPTY");
        Files.writeString(project.resolve("gradle/verification-metadata.xml"),
            "<verification-metadata><sha256 value=\"" + HASH_A + "\"/></verification-metadata>");

        Files.writeString(project.resolve("build.gradle"),
            "dependencyLocking { lockAllConfigurations() }\n"
                + "dependencies { implementation(\"org.example:library:1.0\") { changing = true } }\n");
        assertDependencyFailure(project, manifest, "J2_CI_CHANGING_DEPENDENCY_REJECTED");

        Files.writeString(project.resolve("build.gradle"),
            "dependencyLocking { lockAllConfigurations() }\n"
                + "dependencies { implementation(\"org.example:library:+\") }\n");
        assertDependencyFailure(project, manifest, "J2_CI_DYNAMIC_DEPENDENCY_REJECTED");

        Files.writeString(project.resolve("build.gradle"),
            "dependencies { implementation(\"org.example:library:1.0\") }\n");
        assertDependencyFailure(project, manifest, "J2_CI_DEPENDENCY_LOCKING_NOT_ENABLED");
        Files.writeString(project.resolve("build.gradle"),
            "dependencyLocking { }\ndependencies { implementation(\"org.example:library:1.0\") }\n");
        assertDependencyFailure(project, manifest, "J2_CI_DEPENDENCY_LOCKING_NOT_ENABLED");

        Files.writeString(project.resolve("build.gradle"),
            "dependencyLocking { lockAllConfigurations() }\n");
        Path catalog = project.resolve("gradle/libs.versions.toml");
        Files.writeString(catalog, "library = { module = \"org.example:library\", version = \"latest.release\" }\n");
        List<Object> catalogManifest = List.of(
            configurationDigest("gradle.lockfile"),
            configurationDigest("gradle/verification-metadata.xml"),
            configurationDigest("build.gradle"),
            configurationDigest("gradle/libs.versions.toml"));
        assertDependencyFailure(project, catalogManifest, "J2_CI_DYNAMIC_DEPENDENCY_REJECTED");

        Files.createDirectories(project.resolve("gradle/dependency-locks"));
        Files.writeString(project.resolve("gradle/dependency-locks/runtime.lockfile"),
            "org.example:library:1.0=runtimeClasspath\n");
        Files.writeString(project.resolve("build.gradle"),
            "dependencyLocking { lockAllConfigurations() }\n");
        assertThatNoException().isThrownBy(() -> validateDependencyPolicy(project, List.of(
            configurationDigest("gradle/dependency-locks/runtime.lockfile"),
            configurationDigest("gradle/verification-metadata.xml"),
            configurationDigest("build.gradle"))));
    }

    @Test
    void reportReaderDistinguishesMissingMalformedSkippedFailedAndVerifiedEvidence(@TempDir Path root)
        throws Exception {
        Path missing = root.resolve("missing");
        assertReport(missing, List.of("example.OrderServiceTest"), "REPORT_READ_FAILED", false);

        Path reports = root.resolve("reports");
        Files.createDirectories(reports);
        assertReport(reports, List.of("example.OrderServiceTest"), "REPORTS_MISSING", false);

        Path report = reports.resolve("TEST-result.xml");
        Files.write(report, new byte[0]);
        assertReport(reports, List.of("example.OrderServiceTest"), "REPORT_SIZE_INVALID", false);

        Files.writeString(report, "not-xml");
        assertReportPrefix(reports, List.of("example.OrderServiceTest"), "REPORT_XML_INVALID_", false);

        Files.writeString(report, junit("bad/path", ""));
        assertReport(reports, List.of("example.OrderServiceTest"), "REPORT_TEST_ID_INVALID", false);

        Files.writeString(report, junit("example.OrderServiceTest", ""));
        assertReport(reports, List.of("example.OtherTest"), "REPORT_TEST_SET_MISMATCH", false);

        Files.writeString(report, junit("example.OrderServiceTest", "<skipped/>"));
        assertReport(reports, List.of("example.OrderServiceTest"), "REPORT_TESTS_NOT_EXECUTED", false);

        Files.writeString(report, junit("example.OrderServiceTest", "<failure message=\"failed\"/>"));
        assertReport(reports, List.of("example.OrderServiceTest"), "REPORT_FAILURES_PRESENT", false);

        Files.writeString(report, junit("example.OrderServiceTest", "<error message=\"error\"/>"));
        assertReport(reports, List.of("example.OrderServiceTest"), "REPORT_FAILURES_PRESENT", false);

        Files.writeString(report, junit("example.OrderServiceTest", ""));
        Object verified = readReports(reports, List.of("example.OrderServiceTest"));
        assertThat(accessor(verified, "validation")).isEqualTo("VERIFIED");
        assertThat(accessor(verified, "verified")).isEqualTo(true);
        assertThat(accessor(verified, "executedTestIds"))
            .isEqualTo(List.of("example.OrderServiceTest"));

        Files.writeString(reports.resolve("ignored.txt"), "ignored");
        Object stillVerified = readReports(reports, List.of("example.OrderServiceTest"));
        assertThat(accessor(stillVerified, "verified")).isEqualTo(true);
    }

    @Test
    void wrapperPathSourceHashAndRelativePathHelpersExerciseFileShapes(@TempDir Path root)
        throws Exception {
        Path worktree = root.resolve("worktree");
        Files.createDirectories(worktree);
        Path wrapper = worktree.resolve(System.getProperty("os.name").toLowerCase().contains("win")
            ? "gradlew.bat" : "gradlew");
        assertThatThrownBy(() -> invoke("requireGradleWrapper", new Class<?>[]{Path.class}, worktree))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("J2_GRADLE_WRAPPER_MISSING");
        Files.createDirectory(wrapper);
        assertThatThrownBy(() -> invoke("requireGradleWrapper", new Class<?>[]{Path.class}, worktree))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("J2_GRADLE_WRAPPER_MISSING");
        Files.delete(wrapper);
        Files.writeString(wrapper, "wrapper");
        assertThat(invoke("requireGradleWrapper", new Class<?>[]{Path.class}, worktree))
            .isEqualTo(wrapper.toAbsolutePath().normalize());

        Files.createDirectories(worktree.resolve("src/nested"));
        Files.writeString(worktree.resolve("src/nested/A.java"), "class A {}", StandardCharsets.UTF_8);
        String first = (String) invoke("sourceTreeHash", new Class<?>[]{Path.class}, worktree);
        String second = (String) invoke("sourceTreeHash", new Class<?>[]{Path.class}, worktree);
        assertThat(first).hasSize(64).isEqualTo(second);
        assertThat(invoke("normalizedRelative", new Class<?>[]{Path.class, Path.class},
            worktree, worktree.resolve("src/nested/A.java"))).isEqualTo("src/nested/A.java");
    }

    private Object[] reserved() {
        return new Object[]{
            "key", reservedState, handle, binding, List.of("requested"), List.of(),
            null, null, null, null, null, null, false, 0L, null, null, null,
            List.of(), null, HASH_A
        };
    }

    private Object[] completed() {
        List<Object> manifest = List.of(configurationDigest());
        String canonical = (String) invoke("canonicalManifest", new Class<?>[]{List.class}, manifest);
        byte[] material = (byte[]) invoke("canonical", new Class<?>[]{Object[].class},
            (Object) new Object[]{"j2-gradle-input-manifest-v1", binding.headCommit(), canonical});
        String manifestHash = (String) invoke("sha256", new Class<?>[]{byte[].class}, material);
        return new Object[]{
            "key", completedState, handle, binding, List.of("requested"), List.of("executed"),
            CiOutcome.SUCCEEDED, 0, NOW, NOW.plusSeconds(1), HASH_A, HASH_A,
            false, 0L, HASH_A, "VALID", manifestHash, manifest, validReceipt(), HASH_A
        };
    }

    private Object configurationDigest() {
        return configurationDigest("build.gradle");
    }

    private Object configurationDigest(String path) {
        try {
            Class<?> type = Class.forName(
                LocalGradleRegressionCiGateway.class.getName() + "$ConfigurationFileDigest");
            Constructor<?> constructor = type.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            return constructor.newInstance(path, 1L, HASH_A);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private DockerSandboxReceipt validReceipt() {
        return new DockerSandboxReceipt(
            "registry/image@sha256:" + HASH_A, "sha256:" + HASH_A,
            HASH_A, HASH_A, HASH_A, HASH_A, HASH_A, HASH_A,
            HASH_A, "owner", HASH_A, HASH_A, "container", "volume",
            HASH_A, HASH_A, HASH_A, HASH_A, List.of("policy"));
    }

    private DockerSandboxReceipt invalidReceipt() {
        return new DockerSandboxReceipt(
            "bad", "bad", HASH_A, HASH_A, HASH_A, HASH_A, HASH_A, HASH_A,
            HASH_A, "owner", HASH_A, HASH_A, "container", "volume",
            HASH_A, HASH_A, HASH_A, HASH_A, List.of("policy"));
    }

    private Object stored(Object[] values) {
        try {
            Constructor<?> constructor = storedType.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            return constructor.newInstance(values);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private void assertShapeRejected(Object stored) {
        assertThatThrownBy(() -> requireShape(stored))
            .isInstanceOf(SecurityException.class);
    }

    private void requireShape(Object stored) {
        invoke("requireStoredShape", new Class<?>[]{storedType}, stored);
    }

    private String recordHash(Object stored) {
        return (String) invoke("recordHash", new Class<?>[]{storedType}, stored);
    }

    private void writeWrapper(Path path, String url, String validate, String checksum) throws Exception {
        Files.writeString(path,
            "distributionUrl=" + url + "\n"
                + "validateDistributionUrl=" + validate + "\n"
                + "distributionSha256Sum=" + checksum + "\n",
            StandardCharsets.ISO_8859_1);
    }

    private void validateDependencyPolicy(Path root, List<Object> manifest) {
        invoke("validateDependencyPolicy", new Class<?>[]{Path.class, List.class}, root, manifest);
    }

    private void assertDependencyFailure(Path root, List<Object> manifest, String message) {
        assertThatThrownBy(() -> validateDependencyPolicy(root, manifest))
            .isInstanceOfAny(SecurityException.class, IllegalStateException.class)
            .hasMessage(message);
    }

    private void assertPolicyFailure(
        String method,
        Class<?>[] types,
        String message,
        Object... arguments
    ) {
        assertThatThrownBy(() -> invoke(method, types, arguments))
            .isInstanceOf(SecurityException.class)
            .hasMessage(message);
    }

    private String junit(String className, String body) {
        return "<testsuite><testcase classname=\"" + className
            + "\" name=\"case\">" + body + "</testcase></testsuite>";
    }

    private Object readReports(Path root, List<String> requested) {
        return invoke("readReports", new Class<?>[]{Path.class, List.class}, root, requested);
    }

    private void assertReport(
        Path root,
        List<String> requested,
        String validation,
        boolean verified
    ) throws Exception {
        Object evidence = readReports(root, requested);
        assertThat(accessor(evidence, "validation")).isEqualTo(validation);
        assertThat(accessor(evidence, "verified")).isEqualTo(verified);
    }

    private void assertReportPrefix(
        Path root,
        List<String> requested,
        String validationPrefix,
        boolean verified
    ) throws Exception {
        Object evidence = readReports(root, requested);
        assertThat((String) accessor(evidence, "validation")).startsWith(validationPrefix);
        assertThat(accessor(evidence, "verified")).isEqualTo(verified);
    }

    private Object accessor(Object target, String method) throws Exception {
        Method accessor = target.getClass().getDeclaredMethod(method);
        accessor.setAccessible(true);
        return accessor.invoke(target);
    }

    private Object invoke(String name, Class<?>[] types, Object... arguments) {
        try {
            Method method = LocalGradleRegressionCiGateway.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(gateway, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
