package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class J2DockerSandboxDeterministicTest {

    private static final String IMAGE = "qa-agent-platform/j2-ci-sandbox@sha256:" + "a".repeat(64);
    private static final String IMAGE_ID = "sha256:" + "a".repeat(64);
    private static final String CACHE_HASH = "b".repeat(64);

    @TempDir
    Path temporary;

    @Test
    void executesCompleteHardenedLifecycleAndCleansEveryOwnedObject() throws Exception {
        Path source = Files.createDirectories(temporary.resolve("source"));
        Files.writeString(source.resolve("build.gradle"), "plugins { id 'java' }\n");
        Files.createDirectories(source.resolve("src/test/java/example"));
        Files.writeString(source.resolve("src/test/java/example/CheckoutTest.java"), "class CheckoutTest {}\n");
        Path marker = temporary.resolve("owner.marker");
        Files.writeString(marker, "owner-marker\n");
        Path transfer = temporary.resolve("transfer");
        Path reports = temporary.resolve("reports");
        FakeDocker runner = new FakeDocker();
        CliJ2DockerSandbox sandbox = new CliJ2DockerSandbox(properties(), new ObjectMapper(), runner);

        J2DockerSandboxRun run = sandbox.execute(new J2DockerSandboxRequest(
            UUID.fromString("10000000-0000-0000-0000-000000000001"),
            "c".repeat(64),
            List.of("example.CheckoutTest", "example.RefundTest"),
            source,
            marker,
            transfer,
            reports
        ));

        assertThat(run.exitCode()).isZero();
        assertThat(run.timedOut()).isFalse();
        assertThat(run.outputComplete()).isTrue();
        assertThat(run.validation()).isEqualTo("SANDBOX_EXECUTED");
        assertThat(run.receipt().imageReference()).isEqualTo(IMAGE);
        assertThat(run.receipt().imageId()).isEqualTo(IMAGE_ID);
        assertThat(run.receipt().securityPolicy()).contains(
            "network=none", "rootfs=read-only", "capDrop=ALL", "hostBind=false",
            "dockerSocket=false", "gradleOffline=true"
        );
        assertThat(run.receipt().sourceTransferHash()).matches("[0-9a-f]{64}");
        assertThat(run.receipt().ownershipHelperContainerId()).startsWith("sha256:");
        assertThat(run.receipt().containerId()).startsWith("sha256:");
        assertThat(Files.readString(transfer.resolve("build.gradle"))).contains("plugins");
        assertThat(runner.containers).isEmpty();
        assertThat(runner.volumes).isEmpty();
        assertThat(runner.commands).anySatisfy(command -> assertThat(command)
            .containsSubsequence("container", "exec", "--user", "1000:1000")
            .contains("--tests", "example.CheckoutTest", "example.RefundTest"));
        assertThat(sandbox.configurationHash()).matches("[0-9a-f]{64}");
    }

    @Test
    void exportsBoundedJUnitReportsFromTheRunContainer() throws Exception {
        Path source = Files.createDirectories(temporary.resolve("report-source"));
        Files.writeString(source.resolve("settings.gradle"), "rootProject.name = 'report-test'\n");
        Path marker = temporary.resolve("report-owner.marker");
        Files.writeString(marker, "report-owner-marker\n");
        Path reports = temporary.resolve("exported-reports");
        byte[] report = "<testsuite name=\"checkout\" tests=\"1\"/>\n"
            .getBytes(StandardCharsets.UTF_8);
        FakeDocker runner = new FakeDocker();
        runner.reports.put("TEST-example.CheckoutTest.xml", report);
        CliJ2DockerSandbox sandbox = new CliJ2DockerSandbox(properties(), new ObjectMapper(), runner);

        J2DockerSandboxRun run = sandbox.execute(new J2DockerSandboxRequest(
            UUID.fromString("20000000-0000-0000-0000-000000000002"),
            "d".repeat(64),
            List.of("example.CheckoutTest"),
            source,
            marker,
            temporary.resolve("report-transfer"),
            reports
        ));

        assertThat(run.validation()).isEqualTo("SANDBOX_EXECUTED");
        assertThat(Files.readAllBytes(reports.resolve("TEST-example.CheckoutTest.xml")))
            .isEqualTo(report);
        assertThat(runner.commands).anySatisfy(command -> assertThat(command)
            .contains("/usr/bin/base64",
                "/run/workspace/project/build/test-results/test/TEST-example.CheckoutTest.xml"));
    }

    private LocalCiDockerSandboxProperties properties() {
        Path executable = Path.of(System.getProperty("java.home"), "bin",
            isWindows() ? "java.exe" : "java").toAbsolutePath();
        return new LocalCiDockerSandboxProperties(
            true,
            executable.toString(),
            IMAGE,
            IMAGE_ID,
            "8.14.5",
            "21.0.11+10-LTS",
            "/opt/j2-read-only-cache",
            CACHE_HASH,
            "1000:1000",
            256,
            4_294_967_296L,
            2.0d,
            2_147_483_648L,
            Duration.ofSeconds(30),
            Duration.ofMinutes(5),
            Duration.ofSeconds(5)
        );
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private static final class FakeDocker implements CliJ2DockerSandbox.DockerCommandRunner {
        private final ObjectMapper mapper = new ObjectMapper();
        private final Map<String, DockerObject> containers = new LinkedHashMap<>();
        private final Map<String, DockerObject> volumes = new LinkedHashMap<>();
        private final Map<String, byte[]> reports = new LinkedHashMap<>();
        private final List<List<String>> commands = new ArrayList<>();
        private Path copiedSource;

        @Override
        public CliJ2DockerSandbox.CommandResult run(
            List<String> args,
            Duration timeout,
            Runnable onTimeout,
            boolean allowFailure,
            int retainedOutputLimit
        ) throws Exception {
            commands.add(args);
            Result result = dispatch(args);
            String output = result.output();
            byte[] bytes = output.getBytes(StandardCharsets.UTF_8);
            boolean truncated = bytes.length > retainedOutputLimit;
            String retained = truncated
                ? new String(bytes, 0, retainedOutputLimit, StandardCharsets.UTF_8)
                : output;
            return new CliJ2DockerSandbox.CommandResult(
                result.exitCode(), false, sha256(bytes), bytes.length, truncated, true, retained
            );
        }

        private Result dispatch(List<String> args) throws Exception {
            if (starts(args, "image", "inspect")) {
                return ok(mapper.writeValueAsString(List.of(map(
                    "Id", IMAGE_ID,
                    "RepoDigests", List.of(IMAGE),
                    "Os", "linux",
                    "Architecture", "amd64",
                    "Config", map("Labels", map(
                        "com.svedentsov.qa.j2.sandbox", "v1",
                        "com.svedentsov.qa.j2.gradle", "8.14.5",
                        "com.svedentsov.qa.j2.java", "jdk-21"
                    ))
                ))));
            }
            if (args.getFirst().equals("run") && args.stream().anyMatch(value -> value.contains("gradle --version"))) {
                return ok("Gradle 8.14.5\nLauncher JVM: 21.0.11+10-LTS\n");
            }
            if (args.getFirst().equals("run") && args.stream().anyMatch(value -> value.contains("cache-manifest.sha256"))) {
                return ok(CACHE_HASH + "  cache-manifest.sha256\n");
            }
            if (starts(args, "container", "ls")) {
                String name = filterName(args, "name=^/");
                return ok(containers.containsKey(name) ? name + "\n" : "");
            }
            if (starts(args, "volume", "ls")) {
                String name = filterName(args, "name=^");
                return ok(volumes.containsKey(name) ? name + "\n" : "");
            }
            if (starts(args, "volume", "create")) {
                String name = args.getLast();
                volumes.put(name, new DockerObject(name, labels(args), "source-volume", null));
                return ok(name + "\n");
            }
            if (starts(args, "volume", "inspect")) {
                DockerObject volume = volumes.get(args.getLast());
                return ok(mapper.writeValueAsString(List.of(map(
                    "Name", volume.name(), "Labels", volume.labels()
                ))));
            }
            if (starts(args, "container", "create")) {
                String name = valueAfter(args, "--name");
                Map<String, String> labels = labels(args);
                String role = labels.get("com.svedentsov.qa.role");
                String volume = mountedVolume(args);
                containers.put(name, new DockerObject(name, labels, role, volume));
                return ok("sha256:" + sha256(name.getBytes(StandardCharsets.UTF_8)) + "\n");
            }
            if (starts(args, "container", "inspect")) {
                DockerObject container = containers.get(args.getLast());
                return ok(containerInspection(container));
            }
            if (starts(args, "container", "cp")) {
                String source = args.get(2);
                String destination = args.get(3);
                if (destination.endsWith(":/input/project")) {
                    copiedSource = Path.of(source).toAbsolutePath().normalize();
                } else if (source.endsWith(":/input/project/.")) {
                    copyTree(copiedSource, Path.of(destination));
                }
                return ok("");
            }
            if (starts(args, "container", "start")) {
                return ok(args.contains("--attach") ? "" : args.getLast() + "\n");
            }
            if (starts(args, "container", "exec")) {
                if (args.contains("/usr/bin/test")) {
                    return new Result(reports.isEmpty() ? 1 : 0, "");
                }
                if (args.contains("/usr/bin/find")) {
                    return ok(String.join("\n", reports.keySet()) + "\n");
                }
                if (args.contains("/usr/bin/stat")) {
                    return ok(Integer.toString(report(args.getLast()).length) + "\n");
                }
                if (args.contains("/usr/bin/base64")) {
                    return ok(Base64.getEncoder().encodeToString(report(args.getLast())));
                }
                return ok("BUILD SUCCESSFUL\n2 tests completed\n");
            }
            if (starts(args, "container", "rm")) {
                containers.remove(args.getLast());
                return ok("");
            }
            if (starts(args, "volume", "rm")) {
                volumes.remove(args.getLast());
                return ok("");
            }
            if (args.getFirst().equals("run") && args.contains("/usr/bin/sha256sum")) {
                String volumeName = mountedVolume(args);
                String marker = volumes.get(volumeName).labels().get("com.svedentsov.qa.marker");
                return ok(marker + "  /input/.j2-owner-marker\n");
            }
            if (starts(args, "container", "kill")) {
                return ok(args.getLast() + "\n");
            }
            throw new AssertionError("Unexpected Docker command: " + args);
        }

        private byte[] report(String containerPath) {
            String name = containerPath.substring(containerPath.lastIndexOf('/') + 1);
            return reports.get(name);
        }

        private String containerInspection(DockerObject value) throws Exception {
            boolean ownership = "ownership-helper".equals(value.role());
            boolean seed = "seed-container".equals(value.role());
            String destination = ownership ? "/workspace" : "/input";
            boolean writable = ownership || seed;
            Map<String, Object> tmpfs = new LinkedHashMap<>();
            tmpfs.put("/home/gradle/.gradle", "ro,noexec,nosuid,nodev");
            if (!ownership && !seed) {
                tmpfs.put("/tmp", "rw,noexec,nosuid,nodev");
                tmpfs.put("/run", "rw,nosuid,nodev");
            }
            Map<String, Object> host = map(
                "NetworkMode", "none",
                "ReadonlyRootfs", true,
                "CapDrop", List.of("ALL"),
                "CapAdd", ownership ? List.of("CHOWN") : List.of(),
                "SecurityOpt", List.of("no-new-privileges:true"),
                "PidsLimit", 256,
                "Memory", 4_294_967_296L,
                "NanoCpus", 2_000_000_000L,
                "Tmpfs", tmpfs
            );
            Map<String, Object> config = map(
                "Labels", value.labels(),
                "User", ownership ? "0:0" : "1000:1000",
                "Env", List.of("GRADLE_RO_DEP_CACHE=/opt/j2-read-only-cache")
            );
            Map<String, Object> mount = map(
                "Type", "volume", "Source", value.volume(), "Name", value.volume(),
                "Destination", destination, "RW", writable
            );
            return mapper.writeValueAsString(List.of(map(
                "Id", "sha256:" + sha256(value.name().getBytes(StandardCharsets.UTF_8)),
                "Config", config,
                "HostConfig", host,
                "Mounts", List.of(mount)
            )));
        }

        private void copyTree(Path source, Path destination) throws Exception {
            Files.createDirectories(destination);
            try (var stream = Files.walk(source)) {
                for (Path path : stream.toList()) {
                    Path relative = source.relativize(path);
                    Path target = destination.resolve(relative.toString());
                    if (Files.isDirectory(path)) Files.createDirectories(target);
                    else Files.copy(path, target);
                }
            }
        }

        private Map<String, String> labels(List<String> args) {
            Map<String, String> result = new LinkedHashMap<>();
            for (int index = 0; index < args.size() - 1; index++) {
                if ("--label".equals(args.get(index))) {
                    String[] pair = args.get(index + 1).split("=", 2);
                    result.put(pair[0], pair[1]);
                }
            }
            return result;
        }

        private String mountedVolume(List<String> args) {
            for (int index = 0; index < args.size() - 1; index++) {
                if ("--mount".equals(args.get(index))) {
                    for (String part : args.get(index + 1).split(",")) {
                        if (part.startsWith("source=")) return part.substring("source=".length());
                    }
                }
            }
            return "";
        }

        private String filterName(List<String> args, String prefix) {
            String filter = valueAfter(args, "--filter");
            int start = filter.indexOf(prefix) + prefix.length();
            int end = filter.lastIndexOf('$');
            return filter.substring(start, end);
        }

        private String valueAfter(List<String> args, String key) {
            return args.get(args.indexOf(key) + 1);
        }

        private boolean starts(List<String> args, String... values) {
            if (args.size() < values.length) return false;
            for (int index = 0; index < values.length; index++) {
                if (!values[index].equals(args.get(index))) return false;
            }
            return true;
        }

        private Result ok(String output) {
            return new Result(0, output);
        }

        private Map<String, Object> map(Object... entries) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (int index = 0; index < entries.length; index += 2) {
                result.put(String.valueOf(entries[index]), entries[index + 1]);
            }
            return result;
        }

        private String sha256(byte[] value) throws Exception {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        }

        private record DockerObject(
            String name,
            Map<String, String> labels,
            String role,
            String volume
        ) { }

        private record Result(int exitCode, String output) { }
    }
}
