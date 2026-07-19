package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Opt-in real Docker proof. It is intentionally absent from ordinary local and CI test runs. */
@EnabledIfEnvironmentVariable(named = "QA_J2_DOCKER_SMOKE", matches = "(?i)true")
class J2DockerSandboxSmokeTest {

    private static final String IMAGE = "qa-agent-platform/j2-ci-sandbox@sha256:"
            + "c05a03dbd9dc0fe0f0b7e8a0d20355eb4dd343538e153e4cff8c189553046d8f";
    private static final String IMAGE_ID = "sha256:"
            + "c05a03dbd9dc0fe0f0b7e8a0d20355eb4dd343538e153e4cff8c189553046d8f";
    private static final String CACHE_MANIFEST =
            "3b75b3e907f028a58022b7056460aa73003775534bdcd017d4613fb00d080309";

    @TempDir Path temporary;

    @Test
    void executesExactTestInRealHardenedContainerAndCleansOwnedObjects() throws Exception {
        Path source = Files.createDirectory(temporary.resolve("source"));
        Path ownerMarker = temporary.resolve("owner.marker");
        Path transfer = Files.createDirectory(temporary.resolve("transfer"));
        Path reports = Files.createDirectory(temporary.resolve("reports"));
        Files.writeString(ownerMarker, "j2-real-docker-smoke-v1\n", StandardCharsets.UTF_8);
        writeFixture(source);

        String docker = System.getenv().getOrDefault(
                "QA_ORCHESTRATION_J2_DOCKER_EXECUTABLE", "docker");
        CliJ2DockerSandbox sandbox = new CliJ2DockerSandbox(
                new LocalCiDockerSandboxProperties(
                        true, docker, IMAGE, IMAGE_ID, "8.14.5", "21.0.11+10-LTS",
                        "/opt/j2-read-only-cache", CACHE_MANIFEST, "1000:1000", 256,
                        4_294_967_296L, 2.0d, 2_147_483_648L, Duration.ofMinutes(2),
                        Duration.ofMinutes(30), Duration.ofSeconds(10)),
                new ObjectMapper());
        UUID requestId = UUID.randomUUID();
        String bindingHash = "b".repeat(64);

        J2DockerSandboxRun run = sandbox.execute(new J2DockerSandboxRequest(
                requestId, bindingHash, List.of("example.SandboxSmokeTest"), source,
                ownerMarker, transfer, reports));

        assertThat(run.timedOut()).isFalse();
        assertThat(run.exitCode()).isZero();
        assertThat(run.outputComplete()).isTrue();
        assertThat(run.validation()).isEqualTo("SANDBOX_EXECUTED");
        assertThat(run.receipt().imageReference()).isEqualTo(IMAGE);
        assertThat(run.receipt().imageId()).isEqualTo(IMAGE_ID);
        assertThat(run.receipt().cacheManifestHash()).isEqualTo(CACHE_MANIFEST);
        assertThat(run.receipt().sourceTransferHash()).isEqualTo(treeHash(source));
        assertThat(run.receipt().ownerMarkerHash()).isEqualTo(sha256(ownerMarker));
        assertThat(run.receipt().securityPolicy()).contains(
                "network=none", "rootfs=read-only", "capDrop=ALL",
                "gradleRoDepCache=/opt/j2-read-only-cache");
        assertThat(reports.resolve("TEST-example.SandboxSmokeTest.xml"))
                .isRegularFile().content(StandardCharsets.UTF_8)
                .contains("classname=\"example.SandboxSmokeTest\"");

        assertDockerObjectsAbsent(docker, "container", requestId);
        assertDockerObjectsAbsent(docker, "volume", requestId);
    }

    private void writeFixture(Path root) throws Exception {
        Files.writeString(root.resolve("settings.gradle"),
                "rootProject.name = 'j2-real-docker-smoke'\n");
        Files.writeString(root.resolve("build.gradle"), """
                plugins { id 'java' }
                repositories { mavenCentral() }
                dependencies {
                    testImplementation('junit:junit:4.13.2') { transitive = false }
                    testImplementation('org.hamcrest:hamcrest:3.0') { transitive = false }
                }
                dependencyLocking { lockAllConfigurations() }
                """);
        Files.writeString(root.resolve("gradle.lockfile"),
                "junit:junit:4.13.2=testCompileClasspath,testRuntimeClasspath\n"
                        + "org.hamcrest:hamcrest:3.0=testCompileClasspath,testRuntimeClasspath\n"
                        + "empty=\n");
        Path gradle = Files.createDirectory(root.resolve("gradle"));
        Files.copy(Path.of("gradle/verification-metadata.xml"),
                gradle.resolve("verification-metadata.xml"));
        Path testSource = Files.createDirectories(root.resolve("src/test/java/example"));
        Files.writeString(testSource.resolve("SandboxSmokeTest.java"), """
                package example;

                import org.junit.Test;
                import java.nio.file.Files;
                import java.nio.file.Path;

                public final class SandboxSmokeTest {
                    @Test
                    public void usesReadOnlyVerifiedDependencyCache() throws Exception {
                        Path cache = Path.of(System.getenv("GRADLE_RO_DEP_CACHE"));
                        if (!cache.toString().equals("/opt/j2-read-only-cache")) {
                            throw new AssertionError("unexpected read-only cache: " + cache);
                        }
                        if (Files.isWritable(cache)) {
                            throw new AssertionError("verified dependency cache is writable");
                        }
                        try {
                            Files.writeString(cache.resolve("forbidden-smoke-write"), "forbidden");
                            throw new AssertionError("write to verified dependency cache succeeded");
                        } catch (java.nio.file.FileSystemException expected) {
                            // Expected: the final image and container root filesystem are read-only.
                        }
                    }
                }
                """);
    }

    private void assertDockerObjectsAbsent(String docker, String kind, UUID requestId)
            throws Exception {
        List<String> command = kind.equals("volume")
                ? List.of(docker, "volume", "ls", "--filter",
                        "label=com.svedentsov.qa.request=" + requestId,
                        "--format", "{{.Name}}")
                : List.of(docker, "container", "ls", "-a", "--filter",
                        "label=com.svedentsov.qa.request=" + requestId,
                        "--format", "{{.Names}}");
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        boolean completed = process.waitFor(30, TimeUnit.SECONDS);
        if (!completed) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(completed).as("Docker cleanup inspection completed").isTrue();
        assertThat(process.exitValue()).as(output).isZero();
        assertThat(output).as("owned Docker " + kind + " cleanup").isBlank();
    }

    private String treeHash(Path root) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        List<Path> files;
        try (Stream<Path> stream = Files.walk(root)) {
            files = stream.filter(Files::isRegularFile)
                    .sorted(Comparator.comparing(path -> relative(root, path))).toList();
        }
        for (Path file : files) {
            update(digest, relative(root, file));
            update(digest, Long.toString(Files.size(file)));
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[16 * 1024];
                for (int read; (read = input.read(buffer)) >= 0;) digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private String sha256(Path path) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(Files.readAllBytes(path)));
    }

    private String relative(Path root, Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }

    private void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }
}
