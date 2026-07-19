package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CliJ2DockerSandboxBoundaryTest {
    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "b".repeat(64);
    private static final String HASH_C = "c".repeat(64);
    private final ObjectMapper mapper = new ObjectMapper();
    private final AtomicReference<CliJ2DockerSandbox.CommandResult> result = new AtomicReference<>();
    @TempDir Path temporary;
    private LocalCiDockerSandboxProperties properties;
    private CliJ2DockerSandbox sandbox;

    @BeforeEach
    void setUp() throws Exception {
        Path executable = temporary.resolve("docker.exe");
        Files.writeString(executable, "test executable");
        properties = properties(true, executable.toString());
        result.set(success(""));
        sandbox = new CliJ2DockerSandbox(properties, mapper,
            (args, timeout, onTimeout, allowFailure, limit) -> result.get());
    }

    @Test
    void constructorRejectsDisabledBoundaryBeforeResolvingExecutable() {
        assertThatThrownBy(() -> new CliJ2DockerSandbox(properties(false, "missing"), mapper,
            (args, timeout, onTimeout, allowFailure, limit) -> success("")))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("J2_DOCKER_SANDBOX_DISABLED");
    }

    @Test
    void requestValidationRejectsEveryMissingCoordinateAndAcceptsExactFiles() throws Exception {
        Path source = Files.createDirectory(temporary.resolve("source"));
        Path marker = temporary.resolve("owner.marker");
        Files.writeString(marker, "owner");
        J2DockerSandboxRequest valid = request(UUID.randomUUID(), HASH_A, List.of("test"), source, marker);
        assertThatNoException().isThrownBy(() -> requireRequest(valid));
        assertInvalidRequest(null);
        assertInvalidRequest(request(null, HASH_A, List.of("test"), source, marker));
        assertInvalidRequest(request(UUID.randomUUID(), "bad", List.of("test"), source, marker));
        assertInvalidRequest(request(UUID.randomUUID(), HASH_A, null, source, marker));
        assertInvalidRequest(request(UUID.randomUUID(), HASH_A, List.of(), source, marker));
        assertInvalidRequest(request(UUID.randomUUID(), HASH_A, List.of("test"), temporary.resolve("missing"), marker));
        assertInvalidRequest(request(UUID.randomUUID(), HASH_A, List.of("test"), source, temporary.resolve("missing")));
    }

    @Test
    void offlineCacheClassifierCoversEveryKnownPhraseAndNeutralOutput() {
        assertThat(offline("neutral")).isFalse();
        assertThat(offline("No cached version of dependency")).isTrue();
        assertThat(offline("AVAILABLE FOR OFFLINE MODE failed")).isTrue();
        assertThat(offline("Could not resolve all files for configuration")).isTrue();
    }

    @Test
    void cleanupPreservesPreviousFailureAndAddsSuppressedCleanupFailures() {
        Exception previous = new Exception("previous");
        assertThat(cleanup(false, null)).isNull();
        assertThat(cleanup(false, previous)).isSameAs(previous);
        Exception first = cleanup(true, null);
        assertThat(first).hasMessage("cleanup");
        Exception retained = cleanup(true, previous);
        assertThat(retained).isSameAs(previous);
        assertThat(retained.getSuppressed()).hasSize(1);
        assertThat(retained.getSuppressed()[0]).hasMessage("cleanup");
    }

    @Test
    void imageInspectionRejectsEveryTrustBoundaryAndAcceptsExactMetadata() {
        assertInspectRejected("{}", "J2_DOCKER_IMAGE_INSPECT_INVALID");
        assertInspectRejected("[]", "J2_DOCKER_IMAGE_INSPECT_INVALID");
        assertInspectRejected("[{}]", "J2_DOCKER_INSPECT_FIELD_MISSING_Id");
        assertInspectRejected(imageJson("wrong", properties.image(), "linux", "amd64", "v1",
            properties.expectedGradleVersion(), properties.expectedJavaVersion()), "J2_DOCKER_IMAGE_ID_MISMATCH");
        assertInspectRejected(imageJson(properties.expectedImageId(), "other@sha256:" + HASH_A,
            "linux", "amd64", "v1", properties.expectedGradleVersion(), properties.expectedJavaVersion()),
            "J2_DOCKER_IMAGE_DIGEST_MISMATCH");
        assertInspectRejected(imageJson(properties.expectedImageId(), properties.image(), "windows", "amd64", "v1",
            properties.expectedGradleVersion(), properties.expectedJavaVersion()), "J2_DOCKER_IMAGE_PLATFORM_MISMATCH");
        assertInspectRejected(imageJson(properties.expectedImageId(), properties.image(), "linux", "arm64", "v1",
            properties.expectedGradleVersion(), properties.expectedJavaVersion()), "J2_DOCKER_IMAGE_PLATFORM_MISMATCH");
        assertInspectRejected(imageJson(properties.expectedImageId(), properties.image(), "linux", "amd64", "bad",
            properties.expectedGradleVersion(), properties.expectedJavaVersion()), "J2_DOCKER_IMAGE_POLICY_LABEL_MISMATCH");
        assertInspectRejected(imageJson(properties.expectedImageId(), properties.image(), "linux", "amd64", "v1",
            "wrong", properties.expectedJavaVersion()), "J2_DOCKER_IMAGE_POLICY_LABEL_MISMATCH");
        assertInspectRejected(imageJson(properties.expectedImageId(), properties.image(), "linux", "amd64", "v1",
            properties.expectedGradleVersion(), "17"), "J2_DOCKER_IMAGE_POLICY_LABEL_MISMATCH");

        result.set(success(imageJson(properties.expectedImageId(), properties.image(), "linux", "amd64", "v1",
            properties.expectedGradleVersion(), properties.expectedJavaVersion())));
        assertThatNoException().isThrownBy(() -> invoke("inspectImage", new Class<?>[]{}));
    }

    @Test
    void toolchainCacheAndControlClassifyAllIncompleteFailureCombinations() {
        result.set(success(""));
        assertThatThrownBy(() -> invoke("verifyToolchain", new Class<?>[]{}))
            .isInstanceOf(SecurityException.class).hasMessage("J2_DOCKER_TOOLCHAIN_PREFLIGHT_MISMATCH");
        result.set(success("Gradle " + properties.expectedGradleVersion() + "\nLauncher JVM: missing"));
        assertThatThrownBy(() -> invoke("verifyToolchain", new Class<?>[]{}))
            .isInstanceOf(SecurityException.class).hasMessage("J2_DOCKER_TOOLCHAIN_PREFLIGHT_MISMATCH");
        result.set(success("Gradle " + properties.expectedGradleVersion() + "\nLauncher JVM: "
            + properties.expectedJavaVersion()));
        assertThatNoException().isThrownBy(() -> invoke("verifyToolchain", new Class<?>[]{}));

        result.set(success("wrong cache-manifest.sha256"));
        assertThatThrownBy(() -> invoke("verifyReadOnlyCache", new Class<?>[]{}))
            .isInstanceOf(SecurityException.class).hasMessage("J2_DOCKER_CACHE_MANIFEST_MISMATCH");
        result.set(success(properties.readOnlyCacheManifestSha256() + "  cache-manifest.sha256"));
        assertThatNoException().isThrownBy(() -> invoke("verifyReadOnlyCache", new Class<?>[]{}));

        for (CliJ2DockerSandbox.CommandResult failure : List.of(
            commandResult(0, true, true), commandResult(0, false, false), commandResult(7, false, true))) {
            result.set(failure);
            assertThatThrownBy(() -> control()).isInstanceOf(IllegalStateException.class);
        }
        result.set(success("ok"));
        assertThatNoException().isThrownBy(this::control);
    }

    @Test
    void jsonStringVersionHashAndPathHelpersCoverAllBoundaryShapes() throws Exception {
        JsonNode empty = mapper.readTree("[]");
        JsonNode values = mapper.readTree("[\"other\",\"ALL\",\"CAP_CHOWN\"]");
        assertThat(contains("containsText", empty, "ALL")).isFalse();
        assertThat(contains("containsText", values, "ALL")).isTrue();
        assertThat(contains("containsText", values, "missing")).isFalse();
        assertThat(contains("containsNoNewPrivileges", mapper.readTree("[\"no-new-privileges:true\"]"), null)).isTrue();
        assertThat(contains("containsNoNewPrivileges", mapper.readTree("[\"no-new-privileges\"]"), null)).isTrue();
        assertThat(contains("containsNoNewPrivileges", empty, null)).isFalse();
        assertThat(contains("containsCapability", values, "CHOWN")).isTrue();
        assertThat(contains("containsCapability", mapper.readTree("[\"CHOWN\"]"), "CHOWN")).isTrue();
        assertThat(contains("containsCapability", empty, "CHOWN")).isFalse();

        assertThat(javaMajor(null)).isEmpty();
        assertThat(javaMajor("jdk-21.0.1")).isEqualTo("21");
        assertThat(javaMajor("21+35")).isEqualTo("21");
        assertThat(javaMajor("21")).isEqualTo("21");
        assertThat(javaRuntime("jdk-21+35")).isEqualTo("21");
        assertThat(javaRuntime("21")).isEqualTo("21");
        assertThat(hash(null)).isFalse();
        assertThat(hash("bad")).isFalse();
        assertThat(hash(HASH_A)).isTrue();
        assertThat((byte[]) invoke("canonical", new Class<?>[]{Object[].class}, (Object) new Object[]{null, "text"}))
            .isNotEmpty();

        Path root = Files.createDirectory(temporary.resolve("paths"));
        Path child = root.resolve("child");
        assertThat(relative(root, child)).isEqualTo("child");
        assertThatThrownBy(() -> relative(root, temporary.resolve("outside")))
            .isInstanceOf(SecurityException.class).hasMessage("J2_DOCKER_HOST_PATH_ESCAPE");
        assertThatThrownBy(() -> required(mapper.readTree("{}"), "Id"))
            .isInstanceOf(SecurityException.class);
        assertThat(required(mapper.readTree("{\"Id\":\" value \"}"), "Id")).isEqualTo(" value ");
    }

    @Test
    void volumeMarkerOutputRequiresBothValuesAndExactPrefix() {
        assertThatThrownBy(() -> CliJ2DockerSandbox.requireVolumeMarkerOutput(null, HASH_A))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> CliJ2DockerSandbox.requireVolumeMarkerOutput(HASH_A + "  file", null))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> CliJ2DockerSandbox.requireVolumeMarkerOutput(HASH_B + "  file", HASH_A))
            .isInstanceOf(SecurityException.class);
        assertThatNoException().isThrownBy(() ->
            CliJ2DockerSandbox.requireVolumeMarkerOutput(HASH_A + "  file", HASH_A));
    }

    @Test
    void nativeCommandPathCapturesSuccessFailureAndTimeoutWithoutDocker() {
        Assumptions.assumeTrue(System.getProperty("os.name", "").toLowerCase().contains("win"));
        Path command = Path.of(System.getenv("SystemRoot"), "System32", "cmd.exe");
        CliJ2DockerSandbox nativeSandbox = new CliJ2DockerSandbox(
            properties(true, command.toString()), mapper, null);

        CliJ2DockerSandbox.CommandResult success = (CliJ2DockerSandbox.CommandResult) invokeOn(
            nativeSandbox, "command",
            new Class<?>[]{List.class, Duration.class, Runnable.class, boolean.class, int.class},
            List.of("/c", "echo", "hello"), Duration.ofSeconds(5), null, false, 1_000);
        assertThat(success.exitCode()).isZero();
        assertThat(success.timedOut()).isFalse();
        assertThat(success.outputText()).contains("hello");

        assertThatThrownBy(() -> invokeOn(nativeSandbox, "command",
            new Class<?>[]{List.class, Duration.class, Runnable.class, boolean.class, int.class},
            List.of("/c", "exit", "7"), Duration.ofSeconds(5), null, false, 1_000))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("EXIT_7");
        CliJ2DockerSandbox.CommandResult allowed = (CliJ2DockerSandbox.CommandResult) invokeOn(
            nativeSandbox, "command",
            new Class<?>[]{List.class, Duration.class, Runnable.class, boolean.class, int.class},
            List.of("/c", "exit", "7"), Duration.ofSeconds(5), null, true, 1_000);
        assertThat(allowed.exitCode()).isEqualTo(7);

        AtomicBoolean timeoutHook = new AtomicBoolean();
        CliJ2DockerSandbox.CommandResult timedOut = (CliJ2DockerSandbox.CommandResult) invokeOn(
            nativeSandbox, "command",
            new Class<?>[]{List.class, Duration.class, Runnable.class, boolean.class, int.class},
            List.of("/c", "ping", "127.0.0.1", "-n", "6", ">nul"), Duration.ofMillis(10),
            (Runnable) () -> timeoutHook.set(true), true, 1_000);
        assertThat(timedOut.timedOut()).isTrue();
        assertThat(timeoutHook.get()).isTrue();
    }

    @Test
    void runSeedAndOwnershipInspectionsRejectEveryIndependentPolicyViolation() throws Exception {
        Map<String, String> labels = Map.of("owner", "exact");
        String volume = "source-volume";
        assertInspectionAccepted("inspectContainer", "run", labels, volume);
        assertInspectionAccepted("inspectSeedContainer", "seed", labels, volume);
        assertInspectionAccepted("inspectOwnershipHelper", "owner", labels, volume);

        for (String method : List.of("inspectContainer", "inspectSeedContainer", "inspectOwnershipHelper")) {
            String role = role(method);
            String inspectCode = switch (role) {
                case "run" -> "J2_DOCKER_CONTAINER_INSPECT_INVALID";
                case "seed" -> "J2_DOCKER_SEED_CONTAINER_INSPECT_INVALID";
                default -> "J2_DOCKER_OWNERSHIP_HELPER_INSPECT_INVALID";
            };
            result.set(success("{}"));
            assertInspectionRejected(method, labels, volume, inspectCode);
            result.set(success("[]"));
            assertInspectionRejected(method, labels, volume, inspectCode);

            String labelCode = switch (role) {
                case "run" -> "J2_DOCKER_CONTAINER_LABEL_MISMATCH";
                case "seed" -> "J2_DOCKER_SEED_CONTAINER_LABEL_MISMATCH";
                default -> "J2_DOCKER_OWNERSHIP_HELPER_LABEL_MISMATCH";
            };
            assertInspectionMutation(method, role, labels, volume, labelCode,
                root -> object(object(root, "Config"), "Labels").put("owner", "foreign"));

            String policyCode = switch (role) {
                case "run" -> "J2_DOCKER_SECURITY_POLICY_MISMATCH";
                case "seed" -> "J2_DOCKER_SEED_CONTAINER_POLICY_MISMATCH";
                default -> "J2_DOCKER_OWNERSHIP_HELPER_POLICY_MISMATCH";
            };
            List<InspectionMutation> common = List.of(
                inspection("network", root -> object(root, "HostConfig").put("NetworkMode", "bridge")),
                inspection("rootfs", root -> object(root, "HostConfig").put("ReadonlyRootfs", false)),
                inspection("cap drop", root -> object(root, "HostConfig").set("CapDrop", mapper.createArrayNode())),
                inspection("privileges", root -> object(root, "HostConfig").set("SecurityOpt", mapper.createArrayNode())),
                inspection("pids", root -> object(root, "HostConfig").put("PidsLimit", properties.pidsLimit() + 1)),
                inspection("memory", root -> object(root, "HostConfig").put("Memory", properties.memoryBytes() + 1)),
                inspection("cpu", root -> object(root, "HostConfig").put("NanoCpus", 1L)),
                inspection("user", root -> object(root, "Config").put("User", "foreign"))
            );
            common.forEach(mutation -> assertInspectionMutation(
                method, role, labels, volume, policyCode, mutation.change()));

            if (role.equals("run")) {
                assertInspectionMutation(method, role, labels, volume, policyCode,
                    root -> object(root, "HostConfig").set("CapAdd", mapper.createArrayNode().add("CHOWN")));
                assertInspectionMutation(method, role, labels, volume, policyCode,
                    root -> object(root, "Config").set("Env", mapper.createArrayNode()));
                for (String missing : List.of("/tmp", "/run", "/home/gradle/.gradle")) {
                    assertInspectionMutation(method, role, labels, volume,
                        "J2_DOCKER_TMPFS_POLICY_MISMATCH",
                        root -> object(object(root, "HostConfig"), "Tmpfs").remove(missing));
                }
            } else if (role.equals("owner")) {
                assertInspectionMutation(method, role, labels, volume, policyCode,
                    root -> object(object(root, "HostConfig"), "Tmpfs")
                        .remove("/home/gradle/.gradle"));
                assertInspectionMutation(method, role, labels, volume, policyCode,
                    root -> object(root, "HostConfig").set("CapAdd", mapper.createArrayNode()));
                assertInspectionMutation(method, role, labels, volume, policyCode,
                    root -> object(root, "HostConfig").set("CapAdd", mapper.createArrayNode().add("NET_ADMIN")));
            } else {
                assertInspectionMutation(method, role, labels, volume, policyCode,
                    root -> object(object(root, "HostConfig"), "Tmpfs")
                        .remove("/home/gradle/.gradle"));
                assertInspectionMutation(method, role, labels, volume, policyCode,
                    root -> object(root, "HostConfig").set("CapAdd", mapper.createArrayNode().add("CHOWN")));
            }

            String hostMountCode = switch (role) {
                case "run" -> "J2_DOCKER_HOST_MOUNT_FORBIDDEN";
                case "seed" -> "J2_DOCKER_SEED_CONTAINER_HOST_MOUNT_FORBIDDEN";
                default -> "J2_DOCKER_OWNERSHIP_HELPER_HOST_MOUNT_FORBIDDEN";
            };
            assertInspectionMutation(method, role, labels, volume, hostMountCode,
                root -> mount(root).put("Type", "bind"));
            assertInspectionMutation(method, role, labels, volume, hostMountCode,
                root -> mount(root).put("Source", "/var/run/docker.sock"));

            String anonymousCode = switch (role) {
                case "run" -> "J2_DOCKER_ANONYMOUS_GRADLE_VOLUME_FORBIDDEN";
                case "seed" -> "J2_DOCKER_SEED_ANONYMOUS_GRADLE_VOLUME_FORBIDDEN";
                default -> "J2_DOCKER_OWNERSHIP_HELPER_ANONYMOUS_VOLUME_FORBIDDEN";
            };
            assertInspectionMutation(method, role, labels, volume, anonymousCode,
                root -> mount(root).put("Destination", "/home/gradle/.gradle"));

            String volumeCode = switch (role) {
                case "run" -> "J2_DOCKER_SOURCE_VOLUME_POLICY_MISMATCH";
                case "seed" -> "J2_DOCKER_SEED_CONTAINER_VOLUME_MISMATCH";
                default -> "J2_DOCKER_OWNERSHIP_HELPER_VOLUME_MISMATCH";
            };
            assertInspectionMutation(method, role, labels, volume, volumeCode,
                root -> mount(root).put("Type", "tmpfs"));
            assertInspectionMutation(method, role, labels, volume, volumeCode,
                root -> mount(root).put("Name", "other-volume"));
            assertInspectionMutation(method, role, labels, volume, volumeCode,
                root -> mount(root).put("RW", role.equals("run")));

            String missingCode = switch (role) {
                case "run" -> "J2_DOCKER_SOURCE_VOLUME_MISSING";
                case "seed" -> "J2_DOCKER_SEED_CONTAINER_VOLUME_MISSING";
                default -> "J2_DOCKER_OWNERSHIP_HELPER_VOLUME_MISSING";
            };
            assertInspectionMutation(method, role, labels, volume, missingCode,
                root -> root.set("Mounts", mapper.createArrayNode()));
        }
    }

    @Test
    void labelVolumeAndDiscoveryHelpersRejectForeignOrAmbiguousObjects() throws Exception {
        Map<String, String> labels = Map.of("owner", "exact", "role", "run");
        assertThatNoException().isThrownBy(() -> invoke("requireLabels",
            new Class<?>[]{JsonNode.class, Map.class, String.class},
            mapper.valueToTree(labels), labels, "LABEL_BAD"));
        assertThatThrownBy(() -> invoke("requireLabels",
            new Class<?>[]{JsonNode.class, Map.class, String.class},
            mapper.valueToTree(Map.of("owner", "foreign")), labels, "LABEL_BAD"))
            .isInstanceOf(SecurityException.class).hasMessage("LABEL_BAD");

        result.set(success("[]"));
        assertThatThrownBy(() -> invoke("inspectVolume",
            new Class<?>[]{String.class, Map.class}, "volume", labels))
            .isInstanceOf(SecurityException.class).hasMessage("J2_DOCKER_VOLUME_INSPECT_INVALID");
        result.set(success("[{\"Name\":\"other\",\"Labels\":{}}]"));
        assertThatThrownBy(() -> invoke("inspectVolume",
            new Class<?>[]{String.class, Map.class}, "volume", labels))
            .isInstanceOf(SecurityException.class).hasMessage("J2_DOCKER_VOLUME_INSPECT_INVALID");
        result.set(success("[{\"Name\":\"volume\",\"Labels\":{\"owner\":\"foreign\"}}]"));
        assertThatThrownBy(() -> invoke("inspectVolume",
            new Class<?>[]{String.class, Map.class}, "volume", labels))
            .isInstanceOf(SecurityException.class).hasMessage("J2_DOCKER_FOREIGN_VOLUME");
        result.set(success("[{\"Name\":\"volume\",\"Labels\":{\"owner\":\"exact\",\"role\":\"run\"}}]"));
        assertThat((String) invoke("inspectVolume",
            new Class<?>[]{String.class, Map.class}, "volume", labels)).isEqualTo(HASH_A);

        result.set(success(""));
        assertThatNoException().isThrownBy(() -> invoke("removeContainerIfPresent",
            new Class<?>[]{String.class, Map.class}, "container", labels));
        result.set(success("other\n"));
        assertThatThrownBy(() -> invoke("removeContainerIfPresent",
            new Class<?>[]{String.class, Map.class}, "container", labels))
            .isInstanceOf(SecurityException.class).hasMessage("J2_DOCKER_CONTAINER_DISCOVERY_AMBIGUOUS");

        result.set(success(""));
        assertThatNoException().isThrownBy(() -> invoke("removeVolumeIfPresent",
            new Class<?>[]{String.class, Map.class, Path.class}, "volume", labels,
            temporary.resolve("marker")));
        result.set(success("other\n"));
        assertThatThrownBy(() -> invoke("removeVolumeIfPresent",
            new Class<?>[]{String.class, Map.class, Path.class}, "volume", labels,
            temporary.resolve("marker")))
            .isInstanceOf(SecurityException.class).hasMessage("J2_DOCKER_VOLUME_DISCOVERY_AMBIGUOUS");
    }

    private LocalCiDockerSandboxProperties properties(boolean enabled, String executable) {
        return new LocalCiDockerSandboxProperties(
            enabled, executable, "registry/image@sha256:" + HASH_A, "sha256:" + HASH_B,
            "8.14.5", "21.0.1+12", "/opt/j2-read-only-cache", HASH_C, "1000:1000",
            64, 1024L * 1024 * 1024, 1.0, 256L * 1024 * 1024,
            Duration.ofSeconds(10), Duration.ofMinutes(1), Duration.ofSeconds(2));
    }

    private J2DockerSandboxRequest request(
        UUID id, String binding, List<String> tests, Path source, Path marker
    ) {
        return new J2DockerSandboxRequest(id, binding, tests, source, marker,
            temporary.resolve("transfer"), temporary.resolve("reports"));
    }

    private void requireRequest(J2DockerSandboxRequest request) {
        invoke("requireRequest", new Class<?>[]{J2DockerSandboxRequest.class}, request);
    }

    private void assertInvalidRequest(J2DockerSandboxRequest request) {
        assertThatThrownBy(() -> requireRequest(request))
            .isInstanceOfAny(NullPointerException.class, IllegalArgumentException.class);
    }

    private boolean offline(String value) {
        return (boolean) invoke("offlineMiss", new Class<?>[]{String.class}, value);
    }

    private Exception cleanup(boolean fail, Exception previous) {
        try {
            Class<?> actionType = Class.forName(CliJ2DockerSandbox.class.getName() + "$CheckedAction");
            Object action = Proxy.newProxyInstance(actionType.getClassLoader(), new Class<?>[]{actionType},
                (proxy, method, args) -> {
                    if (fail) throw new Exception("cleanup");
                    return null;
                });
            return (Exception) invoke("cleanup", new Class<?>[]{actionType, Exception.class}, action, previous);
        } catch (ClassNotFoundException error) {
            throw new AssertionError(error);
        }
    }

    private void assertInspectRejected(String json, String code) {
        result.set(success(json));
        assertThatThrownBy(() -> invoke("inspectImage", new Class<?>[]{}))
            .isInstanceOf(RuntimeException.class).hasMessage(code);
    }

    private String imageJson(
        String id, String digest, String os, String architecture,
        String policy, String gradle, String java
    ) {
        return "[{\"Id\":\"" + id + "\",\"RepoDigests\":[\"" + digest
            + "\"],\"Os\":\"" + os + "\",\"Architecture\":\"" + architecture
            + "\",\"Config\":{\"Labels\":{\"com.svedentsov.qa.j2.sandbox\":\"" + policy
            + "\",\"com.svedentsov.qa.j2.gradle\":\"" + gradle
            + "\",\"com.svedentsov.qa.j2.java\":\"" + java + "\"}}}]";
    }

    private CliJ2DockerSandbox.CommandResult success(String output) {
        return new CliJ2DockerSandbox.CommandResult(0, false, HASH_A,
            output.getBytes(java.nio.charset.StandardCharsets.UTF_8).length, false, true, output);
    }

    private CliJ2DockerSandbox.CommandResult commandResult(int exit, boolean timedOut, boolean complete) {
        return new CliJ2DockerSandbox.CommandResult(exit, timedOut, HASH_A, 0, false, complete, "");
    }

    private Object control() {
        return invoke("control", new Class<?>[]{List.class}, List.of("version"));
    }

    private boolean contains(String method, JsonNode node, String expected) {
        if (method.equals("containsNoNewPrivileges")) {
            return (boolean) invoke(method, new Class<?>[]{JsonNode.class}, node);
        }
        return (boolean) invoke(method, new Class<?>[]{JsonNode.class, String.class}, node, expected);
    }

    private String javaMajor(String value) {
        return (String) invoke("javaMajor", new Class<?>[]{String.class}, value);
    }

    private String javaRuntime(String value) {
        return (String) invoke("javaRuntimePrefix", new Class<?>[]{String.class}, value);
    }

    private boolean hash(String value) {
        return (boolean) invoke("isHash", new Class<?>[]{String.class}, value);
    }

    private String relative(Path root, Path value) {
        return (String) invoke("normalizedRelative", new Class<?>[]{Path.class, Path.class}, root, value);
    }

    private String required(JsonNode node, String field) {
        return (String) invoke("requiredText", new Class<?>[]{JsonNode.class, String.class}, node, field);
    }

    private InspectionMutation inspection(String label, Consumer<ObjectNode> change) {
        return new InspectionMutation(label, change);
    }

    private void assertInspectionAccepted(
        String method,
        String role,
        Map<String, String> labels,
        String volume
    ) throws Exception {
        result.set(success(inspectionJson(role, labels, volume, root -> { })));
        assertThatNoException().isThrownBy(() -> invokeInspection(method, labels, volume));
    }

    private void assertInspectionMutation(
        String method,
        String role,
        Map<String, String> labels,
        String volume,
        String code,
        Consumer<ObjectNode> mutation
    ) {
        try {
            result.set(success(inspectionJson(role, labels, volume, mutation)));
        } catch (Exception error) {
            throw new AssertionError(error);
        }
        assertInspectionRejected(method, labels, volume, code);
    }

    private void assertInspectionRejected(
        String method,
        Map<String, String> labels,
        String volume,
        String code
    ) {
        assertThatThrownBy(() -> invokeInspection(method, labels, volume))
            .isInstanceOf(SecurityException.class).hasMessage(code);
    }

    private Object invokeInspection(String method, Map<String, String> labels, String volume) {
        return invoke(method, new Class<?>[]{String.class, Map.class, String.class},
            "container", labels, volume);
    }

    private String role(String method) {
        return switch (method) {
            case "inspectContainer" -> "run";
            case "inspectSeedContainer" -> "seed";
            default -> "owner";
        };
    }

    private String inspectionJson(
        String role,
        Map<String, String> labels,
        String volume,
        Consumer<ObjectNode> mutation
    ) throws Exception {
        boolean owner = role.equals("owner");
        boolean run = role.equals("run");
        ObjectNode config = mapper.createObjectNode();
        config.set("Labels", mapper.valueToTree(labels));
        config.put("User", owner ? "0:0" : properties.user());
        config.set("Env", mapper.createArrayNode().add(
            "GRADLE_RO_DEP_CACHE=" + properties.readOnlyCachePath()));

        ObjectNode tmpfs = mapper.createObjectNode();
        tmpfs.put("/home/gradle/.gradle", "ro,noexec,nosuid,nodev");
        if (run) {
            tmpfs.put("/tmp", "rw,noexec,nosuid,nodev");
            tmpfs.put("/run", "rw,nosuid,nodev");
        }
        ObjectNode host = mapper.createObjectNode();
        host.put("NetworkMode", "none");
        host.put("ReadonlyRootfs", true);
        host.set("CapDrop", mapper.createArrayNode().add("ALL"));
        host.set("CapAdd", owner ? mapper.createArrayNode().add("CHOWN") : mapper.createArrayNode());
        host.set("SecurityOpt", mapper.createArrayNode().add("no-new-privileges:true"));
        host.put("PidsLimit", properties.pidsLimit());
        host.put("Memory", properties.memoryBytes());
        host.put("NanoCpus", Math.round(properties.cpus() * 1_000_000_000L));
        host.set("Tmpfs", tmpfs);

        ObjectNode mount = mapper.createObjectNode();
        mount.put("Type", "volume");
        mount.put("Source", volume);
        mount.put("Name", volume);
        mount.put("Destination", owner ? "/workspace" : "/input");
        mount.put("RW", !run);
        ObjectNode root = mapper.createObjectNode();
        root.put("Id", "sha256:" + HASH_A);
        root.set("Config", config);
        root.set("HostConfig", host);
        root.set("Mounts", mapper.createArrayNode().add(mount));
        mutation.accept(root);
        return mapper.writeValueAsString(mapper.createArrayNode().add(root));
    }

    private ObjectNode object(ObjectNode parent, String field) {
        return (ObjectNode) parent.path(field);
    }

    private ObjectNode mount(ObjectNode root) {
        return (ObjectNode) root.path("Mounts").get(0);
    }

    private Object invoke(String name, Class<?>[] types, Object... arguments) {
        return invokeOn(sandbox, name, types, arguments);
    }

    private Object invokeOn(
        CliJ2DockerSandbox target, String name, Class<?>[] types, Object... arguments
    ) {
        try {
            Method method = CliJ2DockerSandbox.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(target, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private record InspectionMutation(String label, Consumer<ObjectNode> change) { }
}
