package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.svedentsov.qa.orchestration.config.AgentArtifactStoreProperties;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspace;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceCanonicalPathPolicy;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LocalGradleRegressionCiGatewayTest {

    private static final Instant NOW = Instant.parse("2026-07-13T06:00:00Z");

    @TempDir Path tempDir;

    @Test
    void exportsOnlyExactCommitAndStoresDockerReceipt() throws Exception {
        Fixture fixture = fixture("exact-commit");
        String committedBuild = Files.readString(fixture.worktree().resolve("build.gradle"));
        Files.writeString(fixture.worktree().resolve("build.gradle"), committedBuild
                + "\ndependencies { implementation 'example:dirty-source:1.+' }\n");
        FakeDockerSandbox sandbox = new FakeDockerSandbox(Mode.SUCCESS);
        LocalGradleRegressionCiGateway gateway = gateway(fixture, sandbox);
        CiRunRequest request = request(fixture, gateway, "exact-commit");

        CiRunHandle handle = gateway.start(request).block();
        AuthoritativeCiRun run = gateway.fetchAuthoritative(handle).block();

        assertThat(run).isNotNull();
        assertThat(run.outcome()).isEqualTo(CiOutcome.SUCCEEDED);
        assertThat(run.executedTestIds()).containsExactly("example.OrderServiceTest");
        assertThat(sandbox.calls()).isOne();
        assertThat(sandbox.observedExactCommit()).isTrue();
        assertThat(Files.readString(fixture.worktree().resolve("build.gradle")))
                .contains("dirty-source:1.+");

        var record = mapper().readTree(fixture.record(request).toFile());
        assertThat(record.path("sandboxReceipt").path("imageReference").asText())
                .contains("@sha256:");
        assertThat(record.path("sandboxReceipt").path("sourceTransferHash").asText())
                .matches("[0-9a-f]{64}");
        assertThat(record.path("sandboxReceipt").path("ownershipHelperContainerName").asText())
                .startsWith("qa-j2-owner-");
        assertThat(record.has("environmentHash")).isFalse();
        assertThat(record.path("configurationManifest").toString())
                .contains("build.gradle", "gradle.lockfile", "verification-metadata.xml");

        assertThat(gateway.start(request).block()).isEqualTo(handle);
        assertThat(sandbox.calls()).isOne();
    }

    @Test
    void mapsOrdinarySandboxFailureToAuthoritativeFailedRun() throws Exception {
        Fixture fixture = fixture("failed");
        FakeDockerSandbox sandbox = new FakeDockerSandbox(Mode.FAILED);
        LocalGradleRegressionCiGateway gateway = gateway(fixture, sandbox);
        CiRunHandle handle = gateway.start(request(fixture, gateway, "failed")).block();

        AuthoritativeCiRun run = gateway.fetchAuthoritative(handle).block();

        assertThat(run.outcome()).isEqualTo(CiOutcome.FAILED);
        assertThat(run.exitCode()).isEqualTo(7);
        assertThat(sandbox.calls()).isOne();
    }

    @Test
    void mapsSandboxTimeoutToAuthoritativeTimedOutRun() throws Exception {
        Fixture fixture = fixture("timeout");
        FakeDockerSandbox sandbox = new FakeDockerSandbox(Mode.TIMED_OUT);
        LocalGradleRegressionCiGateway gateway = gateway(fixture, sandbox);
        CiRunHandle handle = gateway.start(request(fixture, gateway, "timeout")).block();

        AuthoritativeCiRun run = gateway.fetchAuthoritative(handle).block();

        assertThat(run.outcome()).isEqualTo(CiOutcome.TIMED_OUT);
        assertThat(run.exitCode()).isEqualTo(-1);
        assertThat(sandbox.calls()).isOne();
    }

    @Test
    void failsClosedWhenSuccessfulProcessHasNoReports() throws Exception {
        Fixture fixture = fixture("missing-reports");
        FakeDockerSandbox sandbox = new FakeDockerSandbox(Mode.MISSING_REPORTS);
        LocalGradleRegressionCiGateway gateway = gateway(fixture, sandbox);
        CiRunHandle handle = gateway.start(request(fixture, gateway, "missing-reports")).block();

        AuthoritativeCiRun run = gateway.fetchAuthoritative(handle).block();

        assertThat(run.outcome()).isEqualTo(CiOutcome.FAILED);
        assertThat(run.exitCode()).isEqualTo(-2);
        assertThat(run.executedTestIds()).isEmpty();
    }

    @Test
    void recoversExactReservationAfterSandboxCrash() throws Exception {
        Fixture fixture = fixture("reservation-recovery");
        FakeDockerSandbox sandbox = new FakeDockerSandbox(Mode.THROW_ONCE);
        LocalGradleRegressionCiGateway gateway = gateway(fixture, sandbox);
        CiRunRequest request = request(fixture, gateway, "reservation-recovery");

        StepVerifier.create(gateway.start(request))
                .expectErrorMatches(error -> error.getMessage().contains("SIMULATED_DOCKER_CRASH"))
                .verify();
        CiRunHandle recovered = gateway.start(request).block();

        assertThat(gateway.fetchAuthoritative(recovered).block().outcome())
                .isEqualTo(CiOutcome.SUCCEEDED);
        assertThat(sandbox.calls()).isEqualTo(2);
    }

    @Test
    void refusesReservationRecoveryWhenHostOwnerMarkerIsForeign() throws Exception {
        Fixture fixture = fixture("foreign-marker");
        FakeDockerSandbox sandbox = new FakeDockerSandbox(Mode.THROW_ONCE);
        LocalGradleRegressionCiGateway gateway = gateway(fixture, sandbox);
        CiRunRequest request = request(fixture, gateway, "foreign-marker");
        StepVerifier.create(gateway.start(request)).expectError().verify();
        Path runRoot = fixture.artifactRoot().resolve("j2-local-ci/isolated-runs")
                .resolve("r-" + request.requestId().toString().replace("-", "") + "-"
                        + request.binding().bindingHash().substring(0, 8));
        Files.createDirectories(runRoot);
        Files.writeString(runRoot.resolve("owner.marker"), "foreign");

        StepVerifier.create(gateway.start(request))
                .expectErrorMatches(error -> error instanceof SecurityException
                        && error.getMessage().contains("J2_CI_ISOLATED_OWNERSHIP_INVALID"))
                .verify();
        assertThat(runRoot).exists();
        assertThat(sandbox.calls()).isOne();
    }

    @Test
    void recordsBoundedOutputTruncationWithFullHash() throws Exception {
        Fixture fixture = fixture("output-truncation");
        FakeDockerSandbox sandbox = new FakeDockerSandbox(Mode.TRUNCATED);
        LocalGradleRegressionCiGateway gateway = gateway(fixture, sandbox);
        CiRunRequest request = request(fixture, gateway, "output-truncation");
        gateway.start(request).block();

        var record = mapper().readTree(fixture.record(request).toFile());
        assertThat(record.path("outputTruncated").asBoolean()).isTrue();
        assertThat(record.path("outputBytes").asLong()).isEqualTo(8_388_609L);
        assertThat(record.path("outputHash").asText()).isEqualTo("8".repeat(64));
    }

    @Test
    void rejectsMissingLocksBeforeCallingDocker() throws Exception {
        Fixture fixture = fixture("missing-locks");
        Files.delete(fixture.worktree().resolve("gradle.lockfile"));
        commitAll(fixture.worktree(), "remove locks");
        FakeDockerSandbox sandbox = new FakeDockerSandbox(Mode.SUCCESS);
        LocalGradleRegressionCiGateway gateway = gateway(fixture, sandbox);

        StepVerifier.create(gateway.start(request(fixture, gateway, "missing-locks")))
                .expectErrorMatches(error -> error.getMessage()
                        .contains("J2_CI_DEPENDENCY_LOCKS_MISSING"))
                .verify();
        assertThat(sandbox.calls()).isZero();
    }

    @Test
    void rejectsDynamicDependencyBeforeCallingDocker() throws Exception {
        Fixture fixture = fixture("dynamic-dependency");
        Files.writeString(fixture.worktree().resolve("build.gradle"),
                Files.readString(fixture.worktree().resolve("build.gradle"))
                        + "\ndependencies { implementation 'example:dynamic:1.+' }\n");
        commitAll(fixture.worktree(), "dynamic dependency");
        FakeDockerSandbox sandbox = new FakeDockerSandbox(Mode.SUCCESS);
        LocalGradleRegressionCiGateway gateway = gateway(fixture, sandbox);

        StepVerifier.create(gateway.start(request(fixture, gateway, "dynamic-dependency")))
                .expectErrorMatches(error -> error instanceof SecurityException
                        && error.getMessage().contains("J2_CI_DYNAMIC_DEPENDENCY_REJECTED"))
                .verify();
        assertThat(sandbox.calls()).isZero();
    }

    @Test
    void rejectsConfigurationHashFromAnotherSandbox() throws Exception {
        Fixture fixture = fixture("configuration-binding");
        LocalGradleRegressionCiGateway first = gateway(
                fixture, new FakeDockerSandbox(Mode.SUCCESS, "1".repeat(64)));
        LocalGradleRegressionCiGateway second = gateway(
                fixture, new FakeDockerSandbox(Mode.SUCCESS, "2".repeat(64)));
        assertThat(first.configurationHash()).isNotEqualTo(second.configurationHash());
        CiRunRequest request = request(fixture, first, "configuration-binding");

        StepVerifier.create(second.start(request))
                .expectErrorMatches(error -> error instanceof SecurityException
                        && error.getMessage().contains("J2_CI_CONFIGURATION_MISMATCH"))
                .verify();
    }

    @Test
    void rejectsUnsupportedTestIdentifierBeforeCallingDocker() throws Exception {
        Fixture fixture = fixture("unsupported-test");
        FakeDockerSandbox sandbox = new FakeDockerSandbox(Mode.SUCCESS);
        LocalGradleRegressionCiGateway gateway = gateway(fixture, sandbox);
        CiRunBinding binding = binding(
                fixture.workspaceId(), head(fixture.worktree()), gateway.configurationHash());
        CiRunRequest request = new CiRunRequest(UUID.randomUUID(), "unsupported-test", binding,
                List.of("path:not-supported"), NOW);

        StepVerifier.create(gateway.start(request))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("J2_LOCAL_CI_UNSUPPORTED_TEST_ID"))
                .verify();
        assertThat(sandbox.calls()).isZero();
    }

    @Test
    void configurationManifestIdentifierPathAndScalarHelpersCoverEveryAcceptedInputAndFailureShape() throws Exception {
        Fixture fixture = fixture("boundary-scalars");
        LocalGradleRegressionCiGateway gateway = gateway(fixture, new FakeDockerSandbox(Mode.SUCCESS));
        for (String path : List.of(
                "gradlew", "gradlew.bat", "gradle/wrapper/gradle-wrapper.jar",
                "gradle/wrapper/gradle-wrapper.properties", "settings.gradle", "build.gradle.kts",
                "gradle.properties", "gradle.lockfile", "gradle/dependency-locks/runtime.lockfile",
                "gradle/verification-metadata.xml", "gradle/libs.versions.toml", ".gitmodules")) {
            assertThat(bool(gateway, "isConfigurationInput", new Class<?>[]{Path.class}, Path.of(path))).isTrue();
        }
        assertThat(bool(gateway, "isConfigurationInput", new Class<?>[]{Path.class}, Path.of("src/App.java")))
                .isFalse();

        String activeWrapper = System.getProperty("os.name", "").toLowerCase().contains("win")
                ? "gradlew.bat" : "gradlew";
        Set<String> required = Set.of(activeWrapper, "gradle/wrapper/gradle-wrapper.jar",
                "gradle/wrapper/gradle-wrapper.properties", "settings.gradle", "build.gradle",
                "gradle.lockfile", "gradle/verification-metadata.xml");
        invoke(gateway, "requireManifestInputs", new Class<?>[]{Set.class}, required);
        for (String missing : required) {
            Set<String> incomplete = new java.util.LinkedHashSet<>(required);
            incomplete.remove(missing);
            assertThatThrownBy(() -> invoke(gateway, "requireManifestInputs", new Class<?>[]{Set.class}, incomplete))
                    .isInstanceOf(IllegalStateException.class);
        }
        invoke(gateway, "requireManifestInputs", new Class<?>[]{Set.class}, Set.of(
                activeWrapper, "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties",
                "settings.gradle.kts", "build.gradle.kts", "gradle.lockfile",
                "gradle/verification-metadata.xml"));
        Set<String> withSubmodule = new java.util.LinkedHashSet<>(required);
        withSubmodule.add(".gitmodules");
        assertThatThrownBy(() -> invoke(gateway, "requireManifestInputs", new Class<?>[]{Set.class}, withSubmodule))
                .isInstanceOf(SecurityException.class);

        invoke(gateway, "validateTestIds", new Class<?>[]{List.class}, List.of("example.OrderServiceTest"));
        assertThatThrownBy(() -> invoke(gateway, "validateTestIds", new Class<?>[]{List.class}, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> invoke(gateway, "validateTestIds", new Class<?>[]{List.class}, List.of("bad/path")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> invoke(gateway, "recordPath", new Class<?>[]{String.class}, "bad"))
                .isInstanceOf(SecurityException.class);
        UUID external = UUID.randomUUID();
        assertThat((Path) invoke(gateway, "recordPath", new Class<?>[]{String.class}, external.toString()))
                .hasFileName(external + ".json");
        assertThat((Path) invoke(gateway, "lockPath", new Class<?>[]{String.class}, external.toString()))
                .hasFileName(external + ".lock");
        assertThat((Path) invoke(gateway, "workspaceLockPath", new Class<?>[]{UUID.class}, external))
                .hasFileName("workspace-" + external + ".lock");
        assertThatThrownBy(() -> invoke(gateway, "workspaceLockPath", new Class<?>[]{UUID.class}, (Object) null))
                .isInstanceOf(NullPointerException.class);

        Path root = Files.createDirectory(tempDir.resolve("normalized-root"));
        Path child = Files.writeString(root.resolve("child.txt"), "x");
        assertThat((String) invoke(gateway, "normalizedRelative", new Class<?>[]{Path.class, Path.class}, root, child))
                .isEqualTo("child.txt");
        assertThatThrownBy(() -> invoke(gateway, "normalizedRelative",
                new Class<?>[]{Path.class, Path.class}, root, tempDir.resolve("outside.txt")))
                .isInstanceOf(SecurityException.class);

        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        assertThat((String) invoke(gateway, "safeProject", new Class<?>[]{AgentTaskWorkspace.class}, workspace))
                .isEqualTo("workspace");
        workspace.setTaskTitle(" !!! ");
        assertThat((String) invoke(gateway, "safeProject", new Class<?>[]{AgentTaskWorkspace.class}, workspace))
                .isEqualTo("-");
        workspace.setTaskTitle("x".repeat(300));
        assertThat((String) invoke(gateway, "safeProject", new Class<?>[]{AgentTaskWorkspace.class}, workspace))
                .hasSize(256);
        assertThat((Instant) invoke(gateway, "notBefore", new Class<?>[]{Instant.class, Instant.class},
                NOW.minusSeconds(1), NOW)).isEqualTo(NOW);
        assertThat((Instant) invoke(gateway, "notBefore", new Class<?>[]{Instant.class, Instant.class},
                NOW.plusSeconds(1), NOW)).isEqualTo(NOW.plusSeconds(1));
        assertThat((Boolean) invoke(gateway, "isHash", new Class<?>[]{String.class}, (Object) null)).isFalse();
        assertThat((Boolean) invoke(gateway, "isHash", new Class<?>[]{String.class}, "a".repeat(64))).isTrue();
        assertThat(this.<List<String>>invoke(gateway, "sorted", new Class<?>[]{Set.class}, Set.of("b", "a")))
                .containsExactly("a", "b");
        assertThat((ReentrantLock[]) invokeStatic("createJvmLocks", new Class<?>[]{int.class}, 3)).hasSize(3);
    }

    @Test
    void sandboxReceiptValidationWalksEveryMandatoryFieldAndCanonicalizationBranch() throws Exception {
        Fixture fixture = fixture("boundary-receipt");
        LocalGradleRegressionCiGateway gateway = gateway(fixture, new FakeDockerSandbox(Mode.SUCCESS));
        DockerSandboxReceipt valid = receipt();
        assertThat(bool(gateway, "validSandboxReceipt", new Class<?>[]{DockerSandboxReceipt.class}, valid)).isTrue();
        assertThat(bool(gateway, "validSandboxReceipt", new Class<?>[]{DockerSandboxReceipt.class}, (Object) null))
                .isFalse();
        assertThat(bool(gateway, "validSandboxReceipt", new Class<?>[]{DockerSandboxReceipt.class},
                invalidReceipt(valid, "policy-null"))).isFalse();
        assertThat(bool(gateway, "validSandboxReceipt", new Class<?>[]{DockerSandboxReceipt.class},
                invalidReceipt(valid, "policy-empty"))).isFalse();
        for (String field : List.of(
                "imageReference", "imageId", "imageInspectionHash", "securityPolicyHash", "cacheManifestHash",
                "cacheVerificationHash", "preflightOutputHash", "sourceTransferHash", "ownershipHelperContainerId",
                "ownershipHelperContainerName", "ownershipInspectionHash", "containerId", "containerName",
                "sourceVolumeName", "volumeInspectionHash", "ownerMarkerHash", "ownershipLabelsHash",
                "securityInspectionHash", "policy-item")) {
            assertThat(bool(gateway, "validSandboxReceipt", new Class<?>[]{DockerSandboxReceipt.class},
                    invalidReceipt(valid, field))).as(field).isFalse();
        }
        assertThat((String) invoke(gateway, "canonicalSandboxReceipt",
                new Class<?>[]{DockerSandboxReceipt.class}, (Object) null)).isEqualTo("<null>");
        assertThat((String) invoke(gateway, "canonicalSandboxReceipt",
                new Class<?>[]{DockerSandboxReceipt.class}, valid)).contains(valid.imageReference());
        assertThat((String) invoke(gateway, "canonicalText", new Class<?>[]{Object[].class},
                (Object) new Object[]{"a", null, 1})).isNotBlank();
        assertThat((String) invoke(gateway, "sha256", new Class<?>[]{byte[].class}, "value".getBytes(StandardCharsets.UTF_8)))
                .hasSize(64);
    }

    @Test
    void outputCaptureCoversRetainedTruncatedIncompleteAndReadFailureBranches() throws Exception {
        Fixture fixture = fixture("boundary-output");
        LocalGradleRegressionCiGateway gateway = gateway(fixture, new FakeDockerSandbox(Mode.SUCCESS));
        Object capture = outputCapture(gateway, 4);
        invokeInner(capture, "read", new Class<?>[]{InputStream.class},
                new ByteArrayInputStream("123456".getBytes(StandardCharsets.UTF_8)));
        Object evidence = invokeInner(capture, "finish", new Class<?>[]{});
        assertThat(accessor(evidence, "totalBytes")).isEqualTo(6L);
        assertThat(accessor(evidence, "truncated")).isEqualTo(true);
        assertThat(accessor(evidence, "complete")).isEqualTo(true);

        Object broken = outputCapture(gateway, 10);
        invokeInner(broken, "read", new Class<?>[]{InputStream.class}, new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("broken");
            }
        });
        evidence = invokeInner(broken, "finish", new Class<?>[]{});
        assertThat(accessor(evidence, "complete")).isEqualTo(false);
        invokeInner(broken, "markIncomplete", new Class<?>[]{});
    }

    private Fixture fixture(String name) throws Exception {
        Path root = Files.createDirectory(tempDir.resolve(name));
        Path repositoryRoot = Files.createDirectory(root.resolve("repository-root"));
        Path worktreesRoot = Files.createDirectory(root.resolve("worktrees"));
        Path worktree = Files.createDirectory(worktreesRoot.resolve("j2-ci-worktree"));
        Files.writeString(worktree.resolve(".gitignore"),
                "build/\nignored-poison.txt\n", StandardCharsets.UTF_8);
        writeGradleConfiguration(worktree);
        Files.writeString(worktree.resolve("tracked.txt"), "exact commit\n");
        try (Git git = Git.init().setDirectory(worktree.toFile()).call()) {
            git.getRepository().getConfig().setString("user", null, "name", "J2 CI Test");
            git.getRepository().getConfig().setString("user", null, "email", "j2@example.test");
            git.getRepository().getConfig().save();
            git.add().addFilepattern(".").call();
            git.commit().setMessage("exact head").call();
        }
        Files.writeString(worktree.resolve("ignored-poison.txt"), "ignored\n");
        Files.writeString(worktree.resolve("untracked-poison.txt"), "untracked\n");

        UUID workspaceId = UUID.randomUUID();
        AgentTaskWorkspace workspace = new AgentTaskWorkspace();
        workspace.setId(workspaceId);
        workspace.setTaskTitle("J2 " + name);
        workspace.setRepoRoot(repositoryRoot.toString());
        workspace.setWorktreePath(worktree.toString());
        AgentTaskWorkspaceRepository workspaces = mock(AgentTaskWorkspaceRepository.class);
        when(workspaces.findById(workspaceId)).thenReturn(Mono.just(workspace));
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setTaskWorkspacesAllowedRepositoryRoots(repositoryRoot.toString());
        properties.setTaskWorkspacesRoot(worktreesRoot.toString());
        return new Fixture(workspaceId, worktree, workspaces,
                new LocalRegressionWorkspacePathAdapter(new WorkspaceCanonicalPathPolicy(properties)),
                testArtifactPath(name));
    }

    private DockerSandboxReceipt receipt() {
        return new DockerSandboxReceipt(
                "qa/test@sha256:" + "a".repeat(64), "sha256:" + "b".repeat(64),
                "1".repeat(64), "2".repeat(64), "3".repeat(64), "4".repeat(64), "5".repeat(64),
                "6".repeat(64), "7".repeat(64), "owner-helper", "8".repeat(64), "9".repeat(64),
                "container", "volume", "a".repeat(64), "b".repeat(64), "c".repeat(64), "d".repeat(64),
                List.of("network=none"));
    }

    private DockerSandboxReceipt invalidReceipt(DockerSandboxReceipt value, String field) {
        return new DockerSandboxReceipt(
                field.equals("imageReference") ? "bad" : value.imageReference(),
                field.equals("imageId") ? "bad" : value.imageId(),
                field.equals("imageInspectionHash") ? "bad" : value.imageInspectionHash(),
                field.equals("securityPolicyHash") ? "bad" : value.securityPolicyHash(),
                field.equals("cacheManifestHash") ? "bad" : value.cacheManifestHash(),
                field.equals("cacheVerificationHash") ? "bad" : value.cacheVerificationHash(),
                field.equals("preflightOutputHash") ? "bad" : value.preflightOutputHash(),
                field.equals("sourceTransferHash") ? "bad" : value.sourceTransferHash(),
                field.equals("ownershipHelperContainerId") ? "bad" : value.ownershipHelperContainerId(),
                field.equals("ownershipHelperContainerName") ? " " : value.ownershipHelperContainerName(),
                field.equals("ownershipInspectionHash") ? "bad" : value.ownershipInspectionHash(),
                field.equals("containerId") ? "bad" : value.containerId(),
                field.equals("containerName") ? " " : value.containerName(),
                field.equals("sourceVolumeName") ? " " : value.sourceVolumeName(),
                field.equals("volumeInspectionHash") ? "bad" : value.volumeInspectionHash(),
                field.equals("ownerMarkerHash") ? "bad" : value.ownerMarkerHash(),
                field.equals("ownershipLabelsHash") ? "bad" : value.ownershipLabelsHash(),
                field.equals("securityInspectionHash") ? "bad" : value.securityInspectionHash(),
                field.equals("policy-null") ? null
                        : field.equals("policy-empty") ? List.of()
                        : field.equals("policy-item") ? List.of(" ") : value.securityPolicy());
    }

    private Object outputCapture(LocalGradleRegressionCiGateway gateway, int limit) throws Exception {
        Class<?> type = Class.forName(LocalGradleRegressionCiGateway.class.getName() + "$OutputCapture");
        Constructor<?> constructor = type.getDeclaredConstructor(LocalGradleRegressionCiGateway.class, int.class);
        constructor.setAccessible(true);
        return constructor.newInstance(gateway, limit);
    }

    private Object accessor(Object target, String name) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private Object invokeInner(Object target, String methodName, Class<?>[] types, Object... arguments) throws Exception {
        Method method = target.getClass().getDeclaredMethod(methodName, types);
        method.setAccessible(true);
        return method.invoke(target, arguments);
    }

    private boolean bool(LocalGradleRegressionCiGateway target, String name, Class<?>[] types, Object... arguments) {
        return invoke(target, name, types, arguments);
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(LocalGradleRegressionCiGateway target, String name, Class<?>[] types, Object... arguments) {
        return (T) invokeReflectively(target, name, types, arguments);
    }

    @SuppressWarnings("unchecked")
    private <T> T invokeStatic(String name, Class<?>[] types, Object... arguments) {
        return (T) invokeReflectively(null, name, types, arguments);
    }

    private Object invokeReflectively(Object target, String name, Class<?>[] types, Object... arguments) {
        try {
            Method method = LocalGradleRegressionCiGateway.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(target, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtimeException) throw runtimeException;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private LocalGradleRegressionCiGateway gateway(Fixture fixture, J2DockerSandbox sandbox) {
        return new LocalGradleRegressionCiGateway(
                fixture.workspaces(), fixture.paths(), () -> NOW, namespace -> UUID.randomUUID(),
                mapper(), new AgentArtifactStoreProperties(
                        fixture.artifactRoot().toString(), 30, "0 0 4 * * *"), sandbox);
    }

    private CiRunRequest request(
            Fixture fixture,
            LocalGradleRegressionCiGateway gateway,
            String key
    ) throws Exception {
        return new CiRunRequest(UUID.randomUUID(), key,
                binding(fixture.workspaceId(), head(fixture.worktree()), gateway.configurationHash()),
                List.of("example.OrderServiceTest"), NOW.minusSeconds(1));
    }

    private void writeGradleConfiguration(Path worktree) throws Exception {
        Files.writeString(worktree.resolve("settings.gradle"),
                "rootProject.name = 'isolated-ci-fixture'\n");
        Files.writeString(worktree.resolve("build.gradle"), """
                plugins { id 'java' }
                version = '0.0.1-SNAPSHOT'
                repositories { mavenCentral() }
                dependencies { testImplementation 'org.junit.jupiter:junit-jupiter:5.11.4' }
                dependencyLocking { lockAllConfigurations() }
                """);
        Files.writeString(worktree.resolve("gradle.lockfile"),
                "org.junit.jupiter:junit-jupiter:5.11.4=testCompileClasspath\nempty=\n");
        Path wrapperDirectory = Files.createDirectories(worktree.resolve("gradle/wrapper"));
        Files.copy(Path.of("gradle/wrapper/gradle-wrapper.jar").toAbsolutePath().normalize(),
                wrapperDirectory.resolve("gradle-wrapper.jar"));
        Files.writeString(wrapperDirectory.resolve("gradle-wrapper.properties"), """
                distributionBase=GRADLE_USER_HOME
                distributionPath=wrapper/dists
                distributionUrl=https\\://services.gradle.org/distributions/gradle-8.14.5-bin.zip
                distributionSha256Sum=6f74b601422d6d6fc4e1f9a1ab6522f642c2fdcbc15ae33ebd30ba3d7198e854
                validateDistributionUrl=true
                zipStoreBase=GRADLE_USER_HOME
                zipStorePath=wrapper/dists
                """, StandardCharsets.ISO_8859_1);
        Files.writeString(worktree.resolve("gradle/verification-metadata.xml"), """
                <verification-metadata>
                  <components>
                    <component group="org.junit.jupiter" name="junit-jupiter" version="5.11.4">
                      <artifact name="junit-jupiter-5.11.4.pom">
                        <sha256 value="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"/>
                      </artifact>
                    </component>
                  </components>
                </verification-metadata>
                """);
        Path unixWrapper = worktree.resolve("gradlew");
        Files.writeString(unixWrapper, "#!/bin/sh\nexit 97\n");
        unixWrapper.toFile().setExecutable(true);
        Files.writeString(worktree.resolve("gradlew.bat"), "@echo off\r\nexit /b 97\r\n");
    }

    private void commitAll(Path worktree, String message) throws Exception {
        try (Git git = Git.open(worktree.toFile())) {
            git.add().setUpdate(true).addFilepattern(".").call();
            git.commit().setMessage(message).call();
        }
    }

    private String head(Path worktree) throws Exception {
        try (Git git = Git.open(worktree.toFile())) {
            return git.getRepository().resolve("HEAD^{commit}").name();
        }
    }

    private ObjectMapper mapper() {
        return new ObjectMapper().registerModule(new JavaTimeModule());
    }

    private Path testArtifactPath(String name) {
        return Path.of("build", "test-artifacts", "j2-local-ci",
                        name + "-" + UUID.randomUUID())
                .toAbsolutePath().normalize();
    }

    private CiRunBinding binding(UUID workspaceId, String headCommit, String configurationHash) {
        CiRunBinding unhashed = new CiRunBinding(
                workspaceId, "1".repeat(64), "a".repeat(40), headCommit,
                "5".repeat(64), "2".repeat(64), "3".repeat(64),
                "6".repeat(64), "7".repeat(64), configurationHash, "0".repeat(64));
        return new CiRunBinding(
                unhashed.workspaceId(), unhashed.diffSnapshotHash(), unhashed.baseCommit(),
                unhashed.headCommit(), unhashed.assessmentHash(), unhashed.regressionPlanHash(),
                unhashed.selectedTestSetHash(), unhashed.approvalTargetHash(), unhashed.approvalHash(),
                unhashed.ciConfigurationHash(), RegressionHashing.ciBindingHash(unhashed));
    }

    private static String junitXml(String className) {
        return "<testsuite name=\"" + className
                + "\" tests=\"1\" failures=\"0\" errors=\"0\">"
                + "<testcase classname=\"" + className + "\" name=\"passes\"/>"
                + "</testsuite>";
    }

    private static String treeHash(Path root) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        List<Path> files;
        try (Stream<Path> stream = Files.walk(root)) {
            files = stream.filter(Files::isRegularFile)
                    .sorted(Comparator.comparing(path -> root.relativize(path).toString()
                            .replace('\\', '/'))).toList();
        }
        for (Path file : files) {
            update(digest, root.relativize(file).toString().replace('\\', '/'));
            update(digest, Long.toString(Files.size(file)));
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[16 * 1024];
                for (int read; (read = input.read(buffer)) >= 0;) digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    private enum Mode { SUCCESS, FAILED, TIMED_OUT, MISSING_REPORTS, THROW_ONCE, TRUNCATED }

    private static final class FakeDockerSandbox implements J2DockerSandbox {
        private final Mode mode;
        private final String configurationHash;
        private final AtomicInteger calls = new AtomicInteger();
        private volatile boolean observedExactCommit;

        private FakeDockerSandbox(Mode mode) {
            this(mode, "f".repeat(64));
        }

        private FakeDockerSandbox(Mode mode, String configurationHash) {
            this.mode = mode;
            this.configurationHash = configurationHash;
        }

        @Override
        public String configurationHash() {
            return configurationHash;
        }

        @Override
        public J2DockerSandboxRun execute(J2DockerSandboxRequest request) throws Exception {
            int call = calls.incrementAndGet();
            assertThat(request.sourceRoot()).isDirectory();
            assertThat(request.sourceRoot().resolve(".git")).doesNotExist();
            assertThat(request.sourceRoot().resolve("ignored-poison.txt")).doesNotExist();
            assertThat(request.sourceRoot().resolve("untracked-poison.txt")).doesNotExist();
            assertThat(Files.readString(request.sourceRoot().resolve("build.gradle")))
                    .doesNotContain("dirty-source:1.+");
            observedExactCommit = true;
            if (mode == Mode.THROW_ONCE && call == 1) {
                throw new IllegalStateException("SIMULATED_DOCKER_CRASH");
            }
            boolean reports = mode == Mode.SUCCESS || mode == Mode.TRUNCATED
                    || (mode == Mode.THROW_ONCE && call > 1);
            if (reports) {
                Files.createDirectories(request.reportsRoot());
                for (String testId : request.orderedTestIds()) {
                    Files.writeString(request.reportsRoot().resolve("TEST-" + testId + ".xml"),
                            junitXml(testId));
                }
            }
            String sourceHash = treeHash(request.sourceRoot());
            String markerHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(Files.readAllBytes(request.ownerMarker())));
            DockerSandboxReceipt receipt = new DockerSandboxReceipt(
                    "qa-agent-platform/j2-ci-sandbox@sha256:" + "a".repeat(64),
                    "sha256:" + "a".repeat(64), "1".repeat(64), "2".repeat(64),
                    "3".repeat(64), "4".repeat(64), "5".repeat(64), sourceHash,
                    "b".repeat(64), "qa-j2-owner-test", "6".repeat(64),
                    "c".repeat(64), "qa-j2-run-test", "qa-j2-src-test",
                    "d".repeat(64), markerHash, "7".repeat(64), "8".repeat(64),
                    List.of("network=none", "rootfs=read-only", "capDrop=ALL"));
            return switch (mode) {
                case FAILED -> run(7, false, 7, false, "SANDBOX_PROCESS_FAILED", receipt);
                case TIMED_OUT -> run(-1, true, 7, false, "SANDBOX_TIMED_OUT", receipt);
                case TRUNCATED -> run(0, false, 8_388_609L, true,
                        "SANDBOX_EXECUTED", receipt);
                default -> run(0, false, 2, false, "SANDBOX_EXECUTED", receipt);
            };
        }

        private J2DockerSandboxRun run(
                int exitCode,
                boolean timedOut,
                long bytes,
                boolean truncated,
                String validation,
                DockerSandboxReceipt receipt
        ) {
            String hash = truncated ? "8".repeat(64) : "9".repeat(64);
            return new J2DockerSandboxRun(
                    exitCode, timedOut, hash, bytes, truncated, true, validation, receipt);
        }

        int calls() {
            return calls.get();
        }

        boolean observedExactCommit() {
            return observedExactCommit;
        }
    }

    private record Fixture(
            UUID workspaceId,
            Path worktree,
            AgentTaskWorkspaceRepository workspaces,
            RegressionWorkspacePathPort paths,
            Path artifactRoot
    ) {
        Path record(CiRunRequest request) {
            return artifactRoot.resolve("j2-local-ci").resolve(request.requestId() + ".json");
        }
    }
}
