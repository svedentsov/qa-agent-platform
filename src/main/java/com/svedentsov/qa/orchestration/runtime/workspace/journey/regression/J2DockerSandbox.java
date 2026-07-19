package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Docker boundary used by local J2 CI. No implementation may fall back to host execution. */
interface J2DockerSandbox {

    String configurationHash();

    J2DockerSandboxRun execute(J2DockerSandboxRequest request) throws Exception;
}

record J2DockerSandboxRequest(
        UUID requestId,
        String bindingHash,
        List<String> orderedTestIds,
        Path sourceRoot,
        Path ownerMarker,
        Path transferValidationRoot,
        Path reportsRoot
) { }

record J2DockerSandboxRun(
        int exitCode,
        boolean timedOut,
        String outputHash,
        long outputBytes,
        boolean outputTruncated,
        boolean outputComplete,
        String validation,
        DockerSandboxReceipt receipt
) { }

record DockerSandboxReceipt(
        String imageReference,
        String imageId,
        String imageInspectionHash,
        String securityPolicyHash,
        String cacheManifestHash,
        String cacheVerificationHash,
        String preflightOutputHash,
        String sourceTransferHash,
        String ownershipHelperContainerId,
        String ownershipHelperContainerName,
        String ownershipInspectionHash,
        String containerId,
        String containerName,
        String sourceVolumeName,
        String volumeInspectionHash,
        String ownerMarkerHash,
        String ownershipLabelsHash,
        String securityInspectionHash,
        List<String> securityPolicy
) { }

/** Production Docker CLI implementation. Every executed build is isolated in a hardened container. */
final class CliJ2DockerSandbox implements J2DockerSandbox {

    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");
    private static final String POLICY_VERSION = "j2-docker-sandbox-v2";
    private static final int MAX_OUTPUT_BYTES = 8 * 1024 * 1024;
    private static final int MAX_INSPECT_BYTES = 16 * 1024 * 1024;
    private static final int MAX_REPORT_FILES = 20_000;
    private static final long MAX_REPORT_FILE_BYTES = 16L * 1024 * 1024;
    private static final long MAX_REPORT_TOTAL_BYTES = 512L * 1024 * 1024;
    private static final Pattern SAFE_REPORT_FILE = Pattern.compile(
            "TEST-[A-Za-z_$][A-Za-z0-9_$.-]{0,510}\\.xml");
    private static final String CONTAINER_REPORT_ROOT =
            "/run/workspace/project/build/test-results/test";
    private static final int MAX_SOURCE_FILES = 100_000;
    private static final long MAX_SOURCE_FILE_BYTES = 128L * 1024 * 1024;
    private static final long MAX_SOURCE_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;
    private static final String LABEL_OWNER = "com.svedentsov.qa.owner";
    private static final String LABEL_KIND = "com.svedentsov.qa.kind";
    private static final String LABEL_ROLE = "com.svedentsov.qa.role";
    private static final String LABEL_REQUEST = "com.svedentsov.qa.request";
    private static final String LABEL_BINDING = "com.svedentsov.qa.binding";
    private static final String LABEL_POLICY = "com.svedentsov.qa.policy";
    private static final String LABEL_MARKER = "com.svedentsov.qa.marker";
    private static final String LABEL_IMAGE = "com.svedentsov.qa.image";
    private static final String IMAGE_POLICY_LABEL = "com.svedentsov.qa.j2.sandbox";
    private static final String IMAGE_GRADLE_LABEL = "com.svedentsov.qa.j2.gradle";
    private static final String IMAGE_JAVA_LABEL = "com.svedentsov.qa.j2.java";
    private static final String IMAGE_GRADLE_HOME = "/home/gradle/.gradle";
    private static final String IMAGE_GRADLE_HOME_TMPFS = IMAGE_GRADLE_HOME
            + ":ro,noexec,nosuid,nodev,size=16777216,mode=0555";
    private static final List<String> GRADLE_POLICY = List.of(
            "gradle", "--offline", "--dependency-verification", "strict", "--no-daemon",
            "--no-build-cache", "--rerun-tasks", "--no-configuration-cache", "--no-watch-fs",
            "GRADLE_RO_DEP_CACHE=/opt/j2-read-only-cache",
            "--gradle-user-home=/run/gradle-home", "--project-cache-dir=/run/project-cache",
            "-Duser.home=/run/home", "test", "--tests=<EXACT_TEST_ID>", "--console=plain");

    private static final String EXECUTION_SCRIPT = """
            umask 077
            mkdir -p /run/home /run/gradle-home /run/project-cache /run/tmp /run/workspace
            cp -a /input/project /run/workspace/project
            cd /run/workspace/project
            exec gradle --offline --dependency-verification strict --no-daemon --no-build-cache \
              --rerun-tasks --no-configuration-cache --no-watch-fs \
              --gradle-user-home /run/gradle-home --project-cache-dir /run/project-cache \
              -Duser.home=/run/home test "$@" --console=plain
            """;

    private final LocalCiDockerSandboxProperties properties;
    private final ObjectMapper mapper;
    private final Path dockerExecutable;
    private final String dockerExecutableHash;
    private final Map<String, String> dockerEnvironment;
    private final DockerCommandRunner commandRunner;
    private final String securityPolicyHash;
    private final String configurationHash;

    CliJ2DockerSandbox(LocalCiDockerSandboxProperties properties, ObjectMapper mapper) {
        this(properties, mapper, null);
    }

    CliJ2DockerSandbox(
            LocalCiDockerSandboxProperties properties,
            ObjectMapper mapper,
            DockerCommandRunner commandRunner
    ) {
        this.properties = Objects.requireNonNull(properties, "properties");
        if (!properties.enabled()) {
            throw new IllegalArgumentException("J2_DOCKER_SANDBOX_DISABLED");
        }
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.dockerExecutable = resolveExecutable(properties.dockerExecutable());
        this.dockerExecutableHash = sha256File(dockerExecutable);
        this.dockerEnvironment = dockerEnvironment(dockerExecutable);
        this.commandRunner = commandRunner;
        this.securityPolicyHash = sha256(canonical(
                POLICY_VERSION, properties.image(), properties.expectedImageId(),
                properties.expectedGradleVersion(), properties.expectedJavaVersion(),
                properties.readOnlyCachePath(), properties.readOnlyCacheManifestSha256(),
                properties.user(), properties.pidsLimit(), properties.memoryBytes(),
                properties.cpus(), properties.tmpfsBytes(),
                properties.controlTimeout(), properties.executionTimeout(),
                properties.outputDrainTimeout(), String.join("\n", GRADLE_POLICY),
                "network=none", "rootfs=read-only", "cap-drop=ALL",
                "no-new-privileges=true", "mounts=owned-volume-only",
                "ownership-helper=root-with-CHOWN-only",
                "execution-container=non-root-with-no-capabilities",
                "host-bind=false", "docker-socket=false"));
        this.configurationHash = sha256(canonical(
                POLICY_VERSION, securityPolicyHash, dockerExecutable,
                dockerExecutableHash, canonicalMap(dockerEnvironment)));
    }

    @Override
    public String configurationHash() {
        return configurationHash;
    }

    @Override
    public J2DockerSandboxRun execute(J2DockerSandboxRequest request) throws Exception {
        requireRequest(request);
        ImageInspection image = inspectImage();
        CommandResult preflight = verifyToolchain();
        CommandResult cacheVerification = verifyReadOnlyCache();
        String sourceTransferHash = treeManifestHash(request.sourceRoot());
        String markerHash = sha256File(request.ownerMarker());
        SandboxNames names = names(request);
        Map<String, String> baseLabels = ownershipLabels(request, markerHash);
        recoverOwnedObjects(names, baseLabels, request.ownerMarker());

        Files.createDirectories(request.transferValidationRoot());
        Files.createDirectories(request.reportsRoot());
        String containerId = "<not-created>";
        String securityInspectionHash = "0".repeat(64);
        CommandResult execution = null;
        String validation = "SANDBOX_NOT_STARTED";
        boolean volumeCreated = false;
        boolean seedCreated = false;
        boolean ownershipHelperCreated = false;
        boolean runCreated = false;
        String ownershipHelperContainerId = "<not-created>";
        String ownershipInspectionHash = "0".repeat(64);
        String volumeInspectionHash = "0".repeat(64);
        Exception failure = null;
        try {
            volumeInspectionHash = createVolume(
                    names.sourceVolume(), labels(baseLabels, "source-volume"));
            volumeCreated = true;
            createSeedContainer(names, labels(baseLabels, "seed-container"));
            seedCreated = true;
            inspectSeedContainer(names.seedContainer(),
                    labels(baseLabels, "seed-container"), names.sourceVolume());
            dockerCp(request.ownerMarker(), names.seedContainer() + ":/input/.j2-owner-marker");
            dockerCp(request.sourceRoot().resolve("."), names.seedContainer() + ":/input/project");
            dockerCp(names.seedContainer() + ":/input/project/.", request.transferValidationRoot());
            String copiedHash = treeManifestHash(request.transferValidationRoot());
            if (!sourceTransferHash.equals(copiedHash)) {
                throw new SecurityException("J2_DOCKER_SOURCE_TRANSFER_MISMATCH");
            }
            removeContainer(names.seedContainer(), labels(baseLabels, "seed-container"));
            seedCreated = false;

            createOwnershipHelper(names, labels(baseLabels, "ownership-helper"));
            ownershipHelperCreated = true;
            ContainerInspection ownershipInspection = inspectOwnershipHelper(
                    names.ownershipHelperContainer(),
                    labels(baseLabels, "ownership-helper"), names.sourceVolume());
            ownershipHelperContainerId = ownershipInspection.containerId();
            ownershipInspectionHash = ownershipInspection.inspectionHash();
            startAttachedContainer(names.ownershipHelperContainer());
            removeContainer(names.ownershipHelperContainer(),
                    labels(baseLabels, "ownership-helper"));
            ownershipHelperCreated = false;

            createRunContainer(names, labels(baseLabels, "run-container"));
            runCreated = true;
            startContainer(names.runContainer());
            ContainerInspection container = inspectContainer(
                    names.runContainer(), labels(baseLabels, "run-container"), names.sourceVolume());
            containerId = container.containerId();
            securityInspectionHash = container.inspectionHash();
            execution = executeGradle(names.runContainer(), request.orderedTestIds());
            if (!execution.timedOut()) {
                copyReportsIfPresent(names.runContainer(), request.reportsRoot());
            }
            validation = execution.timedOut() ? "SANDBOX_TIMED_OUT"
                    : execution.exitCode() == 0 ? "SANDBOX_EXECUTED"
                    : offlineMiss(execution.outputText())
                    ? "OFFLINE_DEPENDENCY_CACHE_MISS" : "SANDBOX_PROCESS_FAILED";
        } catch (Exception error) {
            failure = error;
        } finally {
            Exception cleanupFailure = null;
            if (runCreated) {
                cleanupFailure = cleanup(() -> removeContainer(
                        names.runContainer(), labels(baseLabels, "run-container")), cleanupFailure);
            }
            if (seedCreated) {
                cleanupFailure = cleanup(() -> removeContainer(
                        names.seedContainer(), labels(baseLabels, "seed-container")), cleanupFailure);
            }
            if (ownershipHelperCreated) {
                cleanupFailure = cleanup(() -> removeContainer(
                        names.ownershipHelperContainer(),
                        labels(baseLabels, "ownership-helper")), cleanupFailure);
            }
            if (volumeCreated) {
                cleanupFailure = cleanup(() -> removeVolume(
                        names.sourceVolume(), labels(baseLabels, "source-volume"),
                        request.ownerMarker()), cleanupFailure);
            }
            if (failure != null && cleanupFailure != null) failure.addSuppressed(cleanupFailure);
            else if (failure == null) failure = cleanupFailure;
        }
        if (failure != null) throw failure;
        if (execution == null) throw new IllegalStateException("J2_DOCKER_EXECUTION_MISSING");

        DockerSandboxReceipt receipt = new DockerSandboxReceipt(
                properties.image(), image.imageId(), image.inspectionHash(), securityPolicyHash,
                properties.readOnlyCacheManifestSha256(), cacheVerification.outputHash(),
                preflight.outputHash(), sourceTransferHash,
                ownershipHelperContainerId, names.ownershipHelperContainer(),
                ownershipInspectionHash, containerId, names.runContainer(),
                names.sourceVolume(), volumeInspectionHash, markerHash,
                ownedObjectsLabelsHash(baseLabels), securityInspectionHash,
                securityPolicy());
        return new J2DockerSandboxRun(
                execution.exitCode(), execution.timedOut(), execution.outputHash(),
                execution.outputBytes(), execution.outputTruncated(), execution.outputComplete(),
                validation, receipt);
    }

    private ImageInspection inspectImage() throws Exception {
        CommandResult result = control(List.of("image", "inspect", properties.image()));
        JsonNode array = mapper.readTree(result.outputText());
        if (!array.isArray() || array.size() != 1) {
            throw new SecurityException("J2_DOCKER_IMAGE_INSPECT_INVALID");
        }
        JsonNode image = array.get(0);
        String imageId = requiredText(image, "Id");
        if (!properties.expectedImageId().equals(imageId)) {
            throw new SecurityException("J2_DOCKER_IMAGE_ID_MISMATCH");
        }
        boolean digestFound = false;
        for (JsonNode digest : image.path("RepoDigests")) {
            if (properties.image().equals(digest.asText())) digestFound = true;
        }
        if (!digestFound) throw new SecurityException("J2_DOCKER_IMAGE_DIGEST_MISMATCH");
        if (!"linux".equals(image.path("Os").asText())
                || !"amd64".equals(image.path("Architecture").asText())) {
            throw new SecurityException("J2_DOCKER_IMAGE_PLATFORM_MISMATCH");
        }
        JsonNode labels = image.path("Config").path("Labels");
        if (!"v1".equals(labels.path(IMAGE_POLICY_LABEL).asText())
                || !properties.expectedGradleVersion().equals(
                        labels.path(IMAGE_GRADLE_LABEL).asText())
                || !javaMajor(properties.expectedJavaVersion()).equals(
                        javaMajor(labels.path(IMAGE_JAVA_LABEL).asText()))) {
            throw new SecurityException("J2_DOCKER_IMAGE_POLICY_LABEL_MISMATCH");
        }
        return new ImageInspection(imageId, result.outputHash());
    }

    private CommandResult verifyToolchain() throws Exception {
        List<String> command = hardenedRunPrefix(true);
        command.add("--entrypoint");
        command.add("/bin/sh");
        command.add(properties.image());
        command.add("-eu");
        command.add("-c");
        command.add("for tool in /usr/bin/base64 /usr/bin/find /usr/bin/stat; do "
                + "test -x \"$tool\"; done; "
                + "mkdir -p /run/home /run/gradle-home /run/tmp; exec gradle --version");
        CommandResult result = control(command);
        String output = result.outputText();
        if (!output.contains("Gradle " + properties.expectedGradleVersion())
                || !hasExpectedLauncherJvm(output)) {
            throw new SecurityException("J2_DOCKER_TOOLCHAIN_PREFLIGHT_MISMATCH");
        }
        return result;
    }

    private CommandResult verifyReadOnlyCache() throws Exception {
        String script = "cd '" + properties.readOnlyCachePath() + "'"
                + " && sha256sum -c cache-manifest.digest"
                + " && sha256sum -c cache-manifest.sha256"
                + " && sha256sum cache-manifest.sha256";
        List<String> command = hardenedRunPrefix(true);
        command.add("--entrypoint");
        command.add("/bin/sh");
        command.add(properties.image());
        command.add("-eu");
        command.add("-c");
        command.add(script);
        CommandResult result = control(command);
        String lastLine = result.outputText().lines()
                .filter(line -> line.endsWith("cache-manifest.sha256"))
                .reduce((first, second) -> second).orElse("");
        if (!lastLine.startsWith(properties.readOnlyCacheManifestSha256() + " ")) {
            throw new SecurityException("J2_DOCKER_CACHE_MANIFEST_MISMATCH");
        }
        return result;
    }

    private String createVolume(String name, Map<String, String> labels) throws Exception {
        List<String> args = new ArrayList<>(List.of("volume", "create"));
        appendLabels(args, labels);
        args.add(name);
        CommandResult result = control(args);
        if (!name.equals(result.outputText().trim())) {
            throw new SecurityException("J2_DOCKER_VOLUME_CREATE_MISMATCH");
        }
        return inspectVolume(name, labels);
    }

    private void createSeedContainer(SandboxNames names, Map<String, String> labels)
            throws Exception {
        List<String> args = hardenedCreatePrefix(names.seedContainer(), labels);
        args.add("--mount");
        args.add("type=volume,source=" + names.sourceVolume() + ",target=/input");
        args.add("--entrypoint");
        args.add("/bin/true");
        args.add(properties.image());
        control(args);
    }

    private void createRunContainer(SandboxNames names, Map<String, String> labels)
            throws Exception {
        control(runContainerCreateArguments(
                names.runContainer(), names.sourceVolume(), labels));
    }

    private void createOwnershipHelper(SandboxNames names, Map<String, String> labels)
            throws Exception {
        control(ownershipHelperCreateArguments(
                names.ownershipHelperContainer(), names.sourceVolume(), labels));
    }

    List<String> ownershipHelperCreateArguments(
            String containerName,
            String volumeName,
            Map<String, String> labels
    ) {
        List<String> args = new ArrayList<>(List.of(
                "container", "create", "--name", containerName));
        appendLabels(args, labels);
        Collections.addAll(args,
                "--network", "none",
                "--read-only",
                "--cap-drop", "ALL",
                "--cap-add", "CHOWN",
                "--security-opt", "no-new-privileges:true",
                "--user", "0:0",
                "--pids-limit", Integer.toString(properties.pidsLimit()),
                "--memory", Long.toString(properties.memoryBytes()),
                "--cpus", Double.toString(properties.cpus()),
                "--tmpfs", IMAGE_GRADLE_HOME_TMPFS,
                "--workdir", "/workspace",
                "--mount", "type=volume,source=" + volumeName + ",target=/workspace",
                "--entrypoint", "/usr/bin/chown",
                properties.image(), "-R", properties.user(), "/workspace");
        return List.copyOf(args);
    }

    List<String> runContainerCreateArguments(
            String containerName,
            String volumeName,
            Map<String, String> labels
    ) {
        List<String> args = hardenedCreatePrefix(containerName, labels);
        args.add("--mount");
        args.add("type=volume,source=" + volumeName + ",target=/input,readonly");
        args.add("--entrypoint");
        args.add("/bin/sleep");
        args.add(properties.image());
        args.add("infinity");
        return List.copyOf(args);
    }

    private List<String> hardenedCreatePrefix(String name, Map<String, String> labels) {
        List<String> args = new ArrayList<>(List.of("container", "create", "--name", name));
        appendLabels(args, labels);
        appendHardening(args, false);
        return args;
    }

    private List<String> hardenedRunPrefix(boolean remove) {
        List<String> args = new ArrayList<>(List.of("run"));
        if (remove) args.add("--rm");
        appendHardening(args, true);
        return args;
    }

    private void appendHardening(List<String> args, boolean preflight) {
        String[] sandboxUser = properties.user().split(":", 2);
        String ownedTmpfs = ",uid=" + sandboxUser[0] + ",gid=" + sandboxUser[1]
                + ",mode=0700";
        Collections.addAll(args,
                "--network", "none",
                "--read-only",
                "--cap-drop", "ALL",
                "--security-opt", "no-new-privileges:true",
                "--user", properties.user(),
                "--pids-limit", Integer.toString(properties.pidsLimit()),
                "--memory", Long.toString(properties.memoryBytes()),
                "--cpus", Double.toString(properties.cpus()),
                "--tmpfs", IMAGE_GRADLE_HOME_TMPFS,
                "--tmpfs", "/tmp:rw,noexec,nosuid,nodev,size=" + Math.min(
                        properties.tmpfsBytes(), 128L * 1024 * 1024) + ownedTmpfs,
                "--tmpfs", "/run:rw,nosuid,nodev,size=" + properties.tmpfsBytes()
                        + ownedTmpfs,
                "--env", "HOME=/run/home",
                "--env", "GRADLE_USER_HOME=/run/gradle-home",
                "--env", "GRADLE_RO_DEP_CACHE=" + properties.readOnlyCachePath(),
                "--env", "JAVA_OPTS=-Djava.io.tmpdir=/run/tmp",
                "--env", "CI=true");
        if (!preflight) {
            Collections.addAll(args, "--workdir", "/run");
        }
    }

    private void startContainer(String name) throws Exception {
        CommandResult result = control(List.of("container", "start", name));
        if (!name.equals(result.outputText().trim())) {
            throw new SecurityException("J2_DOCKER_CONTAINER_START_MISMATCH");
        }
    }

    private void startAttachedContainer(String name) throws Exception {
        control(List.of("container", "start", "--attach", name));
    }

    private CommandResult executeGradle(String container, List<String> testIds) throws Exception {
        List<String> args = gradleExecArguments(container, testIds);
        CommandResult result = command(args, properties.executionTimeout(),
                () -> killContainerBestEffort(container), true, MAX_OUTPUT_BYTES);
        if (!result.outputComplete()) {
            throw new SecurityException("J2_DOCKER_EXECUTION_OUTPUT_INCOMPLETE");
        }
        return result;
    }

    List<String> gradleExecArguments(String container, List<String> testIds) {
        List<String> args = new ArrayList<>(List.of(
                "container", "exec", "--user", properties.user(),
                "--env", "HOME=/run/home", "--env", "GRADLE_USER_HOME=/run/gradle-home",
                "--env", "GRADLE_RO_DEP_CACHE=" + properties.readOnlyCachePath(),
                "--env", "CI=true", container,
                "/bin/sh", "-eu", "-c", EXECUTION_SCRIPT, "j2-ci"));
        for (String testId : testIds) {
            args.add("--tests");
            args.add(testId);
        }
        return List.copyOf(args);
    }

    private void copyReportsIfPresent(String container, Path reportsRoot) throws Exception {
        CommandResult exists = command(List.of(
                "container", "exec", "--user", properties.user(), container,
                "/usr/bin/test", "-d", CONTAINER_REPORT_ROOT),
                properties.controlTimeout(), null, true);
        if (exists.timedOut() || !exists.outputComplete()) {
            throw new SecurityException("J2_DOCKER_REPORT_DISCOVERY_INCOMPLETE");
        }
        if (exists.exitCode() != 0) return;

        CommandResult listing = control(List.of(
                "container", "exec", "--user", properties.user(), container,
                "/usr/bin/find", CONTAINER_REPORT_ROOT, "-maxdepth", "1", "-type", "f",
                "-name", "TEST-*.xml", "-printf", "%f\\n"));
        List<String> names = listing.outputText().lines()
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .distinct()
                .sorted()
                .toList();
        if (names.size() > MAX_REPORT_FILES
                || names.stream().anyMatch(name -> !SAFE_REPORT_FILE.matcher(name).matches())) {
            throw new SecurityException("J2_DOCKER_REPORT_NAME_POLICY_VIOLATION");
        }
        Path canonicalReportsRoot = reportsRoot.toRealPath(LinkOption.NOFOLLOW_LINKS);
        long totalBytes = 0;
        for (String name : names) {
            String source = CONTAINER_REPORT_ROOT + "/" + name;
            CommandResult sizeResult = control(List.of(
                    "container", "exec", "--user", properties.user(), container,
                    "/usr/bin/stat", "-c", "%s", source));
            long size;
            try {
                size = Long.parseLong(sizeResult.outputText().trim());
            } catch (NumberFormatException error) {
                throw new SecurityException("J2_DOCKER_REPORT_SIZE_INVALID", error);
            }
            totalBytes = Math.addExact(totalBytes, size);
            if (size <= 0 || size > MAX_REPORT_FILE_BYTES
                    || totalBytes > MAX_REPORT_TOTAL_BYTES) {
                throw new SecurityException("J2_DOCKER_REPORT_SIZE_POLICY_VIOLATION");
            }
            int encodedLimit = Math.toIntExact(((size + 2L) / 3L) * 4L + 1L);
            CommandResult encoded = command(List.of(
                            "container", "exec", "--user", properties.user(), container,
                            "/usr/bin/base64", "-w0", source),
                    properties.controlTimeout(), null, false, encodedLimit);
            if (encoded.outputTruncated() || encoded.outputBytes() > encodedLimit) {
                throw new SecurityException("J2_DOCKER_REPORT_EXPORT_TRUNCATED");
            }
            byte[] content;
            try {
                content = Base64.getDecoder().decode(encoded.outputText());
            } catch (IllegalArgumentException error) {
                throw new SecurityException("J2_DOCKER_REPORT_EXPORT_INVALID", error);
            }
            if (content.length != size) {
                throw new SecurityException("J2_DOCKER_REPORT_EXPORT_SIZE_MISMATCH");
            }
            Path target = canonicalReportsRoot.resolve(name).normalize();
            if (!canonicalReportsRoot.equals(target.getParent())
                    || Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new SecurityException("J2_DOCKER_REPORT_TARGET_INVALID");
            }
            Files.write(target, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        }
    }

    private ContainerInspection inspectContainer(
            String name,
            Map<String, String> expectedLabels,
            String expectedVolume
    ) throws Exception {
        CommandResult result = control(List.of("container", "inspect", name));
        JsonNode array = mapper.readTree(result.outputText());
        if (!array.isArray() || array.size() != 1) {
            throw new SecurityException("J2_DOCKER_CONTAINER_INSPECT_INVALID");
        }
        JsonNode root = array.get(0);
        requireLabels(root.path("Config").path("Labels"), expectedLabels,
                "J2_DOCKER_CONTAINER_LABEL_MISMATCH");
        JsonNode host = root.path("HostConfig");
        if (!"none".equals(host.path("NetworkMode").asText())
                || !host.path("ReadonlyRootfs").asBoolean()
                || !containsText(host.path("CapDrop"), "ALL")
                || host.path("CapAdd").size() != 0
                || !containsNoNewPrivileges(host.path("SecurityOpt"))
                || host.path("PidsLimit").asInt() != properties.pidsLimit()
                || host.path("Memory").asLong() != properties.memoryBytes()
                || host.path("NanoCpus").asLong() != Math.round(properties.cpus() * 1_000_000_000L)
                || !properties.user().equals(root.path("Config").path("User").asText())
                || !containsText(root.path("Config").path("Env"),
                        "GRADLE_RO_DEP_CACHE=" + properties.readOnlyCachePath())) {
            throw new SecurityException("J2_DOCKER_SECURITY_POLICY_MISMATCH");
        }
        JsonNode tmpfs = host.path("Tmpfs");
        if (!tmpfs.has("/tmp") || !tmpfs.has("/run") || !tmpfs.has(IMAGE_GRADLE_HOME)) {
            throw new SecurityException("J2_DOCKER_TMPFS_POLICY_MISMATCH");
        }
        int expectedMounts = 0;
        for (JsonNode mount : root.path("Mounts")) {
            if ("bind".equals(mount.path("Type").asText())
                    || mount.path("Source").asText().contains("docker.sock")) {
                throw new SecurityException("J2_DOCKER_HOST_MOUNT_FORBIDDEN");
            }
            if (IMAGE_GRADLE_HOME.equals(mount.path("Destination").asText())) {
                throw new SecurityException("J2_DOCKER_ANONYMOUS_GRADLE_VOLUME_FORBIDDEN");
            }
            if ("/input".equals(mount.path("Destination").asText())) {
                expectedMounts++;
                if (!"volume".equals(mount.path("Type").asText())
                        || !expectedVolume.equals(mount.path("Name").asText())
                        || mount.path("RW").asBoolean()) {
                    throw new SecurityException("J2_DOCKER_SOURCE_VOLUME_POLICY_MISMATCH");
                }
            }
        }
        if (expectedMounts != 1) {
            throw new SecurityException("J2_DOCKER_SOURCE_VOLUME_MISSING");
        }
        return new ContainerInspection(requiredText(root, "Id"), result.outputHash());
    }

    private void inspectSeedContainer(
            String name,
            Map<String, String> expectedLabels,
            String expectedVolume
    ) throws Exception {
        CommandResult result = control(List.of("container", "inspect", name));
        JsonNode array = mapper.readTree(result.outputText());
        if (!array.isArray() || array.size() != 1) {
            throw new SecurityException("J2_DOCKER_SEED_CONTAINER_INSPECT_INVALID");
        }
        JsonNode root = array.get(0);
        requireLabels(root.path("Config").path("Labels"), expectedLabels,
                "J2_DOCKER_SEED_CONTAINER_LABEL_MISMATCH");
        JsonNode host = root.path("HostConfig");
        JsonNode tmpfs = host.path("Tmpfs");
        if (!"none".equals(host.path("NetworkMode").asText())
                || !host.path("ReadonlyRootfs").asBoolean()
                || !containsText(host.path("CapDrop"), "ALL")
                || host.path("CapAdd").size() != 0
                || !containsNoNewPrivileges(host.path("SecurityOpt"))
                || host.path("PidsLimit").asInt() != properties.pidsLimit()
                || host.path("Memory").asLong() != properties.memoryBytes()
                || host.path("NanoCpus").asLong()
                        != Math.round(properties.cpus() * 1_000_000_000L)
                || !properties.user().equals(root.path("Config").path("User").asText())
                || !tmpfs.has(IMAGE_GRADLE_HOME)) {
            throw new SecurityException("J2_DOCKER_SEED_CONTAINER_POLICY_MISMATCH");
        }
        int expectedMounts = 0;
        for (JsonNode mount : root.path("Mounts")) {
            if ("bind".equals(mount.path("Type").asText())
                    || mount.path("Source").asText().contains("docker.sock")) {
                throw new SecurityException("J2_DOCKER_SEED_CONTAINER_HOST_MOUNT_FORBIDDEN");
            }
            if (IMAGE_GRADLE_HOME.equals(mount.path("Destination").asText())) {
                throw new SecurityException("J2_DOCKER_SEED_ANONYMOUS_GRADLE_VOLUME_FORBIDDEN");
            }
            if ("/input".equals(mount.path("Destination").asText())) {
                expectedMounts++;
                if (!"volume".equals(mount.path("Type").asText())
                        || !expectedVolume.equals(mount.path("Name").asText())
                        || !mount.path("RW").asBoolean()) {
                    throw new SecurityException("J2_DOCKER_SEED_CONTAINER_VOLUME_MISMATCH");
                }
            }
        }
        if (expectedMounts != 1) {
            throw new SecurityException("J2_DOCKER_SEED_CONTAINER_VOLUME_MISSING");
        }
    }

    private ContainerInspection inspectOwnershipHelper(
            String name,
            Map<String, String> expectedLabels,
            String expectedVolume
    ) throws Exception {
        CommandResult result = control(List.of("container", "inspect", name));
        JsonNode array = mapper.readTree(result.outputText());
        if (!array.isArray() || array.size() != 1) {
            throw new SecurityException("J2_DOCKER_OWNERSHIP_HELPER_INSPECT_INVALID");
        }
        JsonNode root = array.get(0);
        requireLabels(root.path("Config").path("Labels"), expectedLabels,
                "J2_DOCKER_OWNERSHIP_HELPER_LABEL_MISMATCH");
        JsonNode host = root.path("HostConfig");
        JsonNode capAdd = host.path("CapAdd");
        JsonNode tmpfs = host.path("Tmpfs");
        if (!"none".equals(host.path("NetworkMode").asText())
                || !host.path("ReadonlyRootfs").asBoolean()
                || !containsText(host.path("CapDrop"), "ALL")
                || capAdd.size() != 1 || !containsCapability(capAdd, "CHOWN")
                || !containsNoNewPrivileges(host.path("SecurityOpt"))
                || host.path("PidsLimit").asInt() != properties.pidsLimit()
                || host.path("Memory").asLong() != properties.memoryBytes()
                || host.path("NanoCpus").asLong()
                        != Math.round(properties.cpus() * 1_000_000_000L)
                || !"0:0".equals(root.path("Config").path("User").asText())
                || !tmpfs.has(IMAGE_GRADLE_HOME)) {
            throw new SecurityException("J2_DOCKER_OWNERSHIP_HELPER_POLICY_MISMATCH");
        }
        int expectedMounts = 0;
        for (JsonNode mount : root.path("Mounts")) {
            if ("bind".equals(mount.path("Type").asText())
                    || mount.path("Source").asText().contains("docker.sock")) {
                throw new SecurityException("J2_DOCKER_OWNERSHIP_HELPER_HOST_MOUNT_FORBIDDEN");
            }
            if (IMAGE_GRADLE_HOME.equals(mount.path("Destination").asText())) {
                throw new SecurityException("J2_DOCKER_OWNERSHIP_HELPER_ANONYMOUS_VOLUME_FORBIDDEN");
            }
            if ("/workspace".equals(mount.path("Destination").asText())) {
                expectedMounts++;
                if (!"volume".equals(mount.path("Type").asText())
                        || !expectedVolume.equals(mount.path("Name").asText())
                        || !mount.path("RW").asBoolean()) {
                    throw new SecurityException("J2_DOCKER_OWNERSHIP_HELPER_VOLUME_MISMATCH");
                }
            }
        }
        if (expectedMounts != 1) {
            throw new SecurityException("J2_DOCKER_OWNERSHIP_HELPER_VOLUME_MISSING");
        }
        return new ContainerInspection(requiredText(root, "Id"), result.outputHash());
    }

    private void recoverOwnedObjects(
            SandboxNames names,
            Map<String, String> baseLabels,
            Path ownerMarker
    ) throws Exception {
        removeContainerIfPresent(names.runContainer(), labels(baseLabels, "run-container"));
        removeContainerIfPresent(names.ownershipHelperContainer(),
                labels(baseLabels, "ownership-helper"));
        removeContainerIfPresent(names.seedContainer(), labels(baseLabels, "seed-container"));
        removeVolumeIfPresent(names.sourceVolume(), labels(baseLabels, "source-volume"), ownerMarker);
    }

    private void removeContainerIfPresent(String name, Map<String, String> labels) throws Exception {
        CommandResult list = control(List.of(
                "container", "ls", "-a", "--filter", "name=^/" + name + "$",
                "--format", "{{.Names}}"));
        if (list.outputText().trim().isEmpty()) return;
        if (!name.equals(list.outputText().trim())) {
            throw new SecurityException("J2_DOCKER_CONTAINER_DISCOVERY_AMBIGUOUS");
        }
        removeContainer(name, labels);
    }

    private void removeContainer(String name, Map<String, String> labels) throws Exception {
        requireContainerLabels(name, labels);
        control(List.of("container", "rm", "--force", name));
    }

    private void removeVolumeIfPresent(
            String name,
            Map<String, String> labels,
            Path ownerMarker
    ) throws Exception {
        CommandResult list = control(List.of(
                "volume", "ls", "--filter", "name=^" + name + "$",
                "--format", "{{.Name}}"));
        if (list.outputText().trim().isEmpty()) return;
        if (!name.equals(list.outputText().trim())) {
            throw new SecurityException("J2_DOCKER_VOLUME_DISCOVERY_AMBIGUOUS");
        }
        removeVolume(name, labels, ownerMarker);
    }

    private void removeVolume(String name, Map<String, String> labels, Path ownerMarker)
            throws Exception {
        if (!Files.isRegularFile(ownerMarker, LinkOption.NOFOLLOW_LINKS)) {
            throw new SecurityException("J2_DOCKER_OWNER_MARKER_MISSING");
        }
        inspectVolume(name, labels);
        verifyVolumeMarker(name, sha256File(ownerMarker));
        control(List.of("volume", "rm", name));
    }

    private void verifyVolumeMarker(String volumeName, String expectedHash) throws Exception {
        CommandResult result = control(volumeMarkerVerificationArguments(volumeName));
        requireVolumeMarkerOutput(result.outputText(), expectedHash);
    }

    List<String> volumeMarkerVerificationArguments(String volumeName) {
        List<String> args = new ArrayList<>(List.of("run", "--rm"));
        Collections.addAll(args,
                "--network", "none",
                "--read-only",
                "--cap-drop", "ALL",
                "--security-opt", "no-new-privileges:true",
                "--user", "0:0",
                "--pids-limit", Integer.toString(properties.pidsLimit()),
                "--memory", Long.toString(properties.memoryBytes()),
                "--cpus", Double.toString(properties.cpus()),
                "--mount", "type=volume,source=" + volumeName + ",target=/input,readonly",
                "--entrypoint", "/usr/bin/sha256sum",
                properties.image(), "/input/.j2-owner-marker");
        return List.copyOf(args);
    }

    static void requireVolumeMarkerOutput(String output, String expectedHash) {
        if (output == null || expectedHash == null
                || !output.startsWith(expectedHash + " ")) {
            throw new SecurityException("J2_DOCKER_VOLUME_MARKER_MISMATCH");
        }
    }

    private void requireContainerLabels(String name, Map<String, String> labels) throws Exception {
        CommandResult result = control(List.of("container", "inspect", name));
        JsonNode array = mapper.readTree(result.outputText());
        if (!array.isArray() || array.size() != 1) {
            throw new SecurityException("J2_DOCKER_CONTAINER_INSPECT_INVALID");
        }
        requireLabels(array.get(0).path("Config").path("Labels"), labels,
                "J2_DOCKER_FOREIGN_CONTAINER");
    }

    private String inspectVolume(String name, Map<String, String> labels) throws Exception {
        CommandResult result = control(List.of("volume", "inspect", name));
        JsonNode array = mapper.readTree(result.outputText());
        if (!array.isArray() || array.size() != 1
                || !name.equals(array.get(0).path("Name").asText())) {
            throw new SecurityException("J2_DOCKER_VOLUME_INSPECT_INVALID");
        }
        requireLabels(array.get(0).path("Labels"), labels, "J2_DOCKER_FOREIGN_VOLUME");
        return result.outputHash();
    }

    private void dockerCp(Path source, String destination) throws Exception {
        control(List.of("container", "cp", source.toString(), destination));
    }

    private void dockerCp(String source, Path destination) throws Exception {
        control(List.of("container", "cp", source, destination.toString()));
    }

    private void killContainerBestEffort(String container) {
        try {
            command(List.of("container", "kill", container), properties.controlTimeout(), null, true);
        } catch (Exception ignored) {
            // The original timeout remains authoritative; exact-label cleanup follows.
        }
    }

    private CommandResult control(List<String> args) throws Exception {
        CommandResult result = command(args, properties.controlTimeout(), null, false);
        if (result.timedOut() || !result.outputComplete() || result.exitCode() != 0) {
            throw new IllegalStateException("J2_DOCKER_CONTROL_FAILED_" + result.failureCode());
        }
        return result;
    }

    private CommandResult command(
            List<String> args,
            Duration timeout,
            Runnable onTimeout,
            boolean allowFailure
    ) throws Exception {
        return command(args, timeout, onTimeout, allowFailure, MAX_INSPECT_BYTES);
    }

    private CommandResult command(
            List<String> args,
            Duration timeout,
            Runnable onTimeout,
            boolean allowFailure,
            int retainedOutputLimit
    ) throws Exception {
        if (commandRunner != null) {
            return commandRunner.run(
                    List.copyOf(args), timeout, onTimeout, allowFailure, retainedOutputLimit);
        }
        List<String> command = new ArrayList<>();
        command.add(dockerExecutable.toString());
        command.addAll(args);
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.environment().clear();
        builder.environment().putAll(dockerEnvironment);
        Process process = builder.start();
        BoundedCapture capture = new BoundedCapture(retainedOutputLimit);
        Thread reader = Thread.ofVirtual().start(() -> capture.read(process.getInputStream()));
        boolean completed = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        if (!completed) {
            if (onTimeout != null) onTimeout.run();
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
        }
        reader.join(properties.outputDrainTimeout().toMillis());
        if (reader.isAlive()) {
            capture.markIncomplete();
            reader.interrupt();
        }
        CapturedOutput output = capture.finish();
        int exitCode = completed && !process.isAlive() ? process.exitValue() : -1;
        CommandResult result = new CommandResult(
                exitCode, !completed, output.hash(), output.bytes(), output.truncated(),
                output.complete(), output.text());
        if (!allowFailure && (result.timedOut() || !result.outputComplete()
                || result.exitCode() != 0)) {
            throw new IllegalStateException("J2_DOCKER_COMMAND_FAILED_" + result.failureCode());
        }
        return result;
    }

    private void requireRequest(J2DockerSandboxRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.requestId() == null || !isHash(request.bindingHash())
                || request.orderedTestIds() == null || request.orderedTestIds().isEmpty()
                || !Files.isDirectory(request.sourceRoot(), LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(request.ownerMarker(), LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("J2_DOCKER_REQUEST_INVALID");
        }
    }

    private Map<String, String> ownershipLabels(
            J2DockerSandboxRequest request,
            String markerHash
    ) {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put(LABEL_OWNER, "qa-agent-platform");
        labels.put(LABEL_KIND, "j2-regression-ci");
        labels.put(LABEL_REQUEST, request.requestId().toString());
        labels.put(LABEL_BINDING, request.bindingHash());
        labels.put(LABEL_POLICY, securityPolicyHash);
        labels.put(LABEL_MARKER, markerHash);
        labels.put(LABEL_IMAGE, digestFromReference(properties.image()));
        return Collections.unmodifiableMap(labels);
    }

    private Map<String, String> labels(Map<String, String> base, String role) {
        Map<String, String> result = new LinkedHashMap<>(base);
        result.put(LABEL_ROLE, role);
        return Collections.unmodifiableMap(result);
    }

    private SandboxNames names(J2DockerSandboxRequest request) {
        String compact = request.requestId().toString().replace("-", "");
        String suffix = compact + "-" + request.bindingHash().substring(0, 8);
        return new SandboxNames(
                "qa-j2-seed-" + suffix,
                "qa-j2-owner-" + suffix,
                "qa-j2-run-" + suffix,
                "qa-j2-src-" + suffix);
    }

    private void appendLabels(List<String> command, Map<String, String> labels) {
        labels.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            command.add("--label");
            command.add(entry.getKey() + "=" + entry.getValue());
        });
    }

    private void requireLabels(JsonNode actual, Map<String, String> expected, String code) {
        for (Map.Entry<String, String> entry : expected.entrySet()) {
            if (!entry.getValue().equals(actual.path(entry.getKey()).asText())) {
                throw new SecurityException(code);
            }
        }
    }

    private String ownedObjectsLabelsHash(Map<String, String> baseLabels) {
        return sha256(canonical(
                POLICY_VERSION,
                canonicalMap(labels(baseLabels, "source-volume")),
                canonicalMap(labels(baseLabels, "seed-container")),
                canonicalMap(labels(baseLabels, "ownership-helper")),
                canonicalMap(labels(baseLabels, "run-container"))));
    }

    private List<String> securityPolicy() {
        return List.of(
                "image=" + properties.image(),
                "imageId=" + properties.expectedImageId(),
                "network=none", "rootfs=read-only", "capDrop=ALL",
                "noNewPrivileges=true", "user=" + properties.user(),
                "pids=" + properties.pidsLimit(), "memory=" + properties.memoryBytes(),
                "cpus=" + properties.cpus(), "tmpfs=" + properties.tmpfsBytes(),
                "tmpfsOwner=" + properties.user() + ",mode=0700",
                "imageGradleHome=read-only-tmpfs",
                "javaTmpdir=/run/tmp",
                "reportExport=bounded-base64-over-docker-exec",
                "mount=input-owned-volume-readonly", "hostBind=false", "dockerSocket=false",
                "ownershipHelper=root:0:0,capAdd=CHOWN,capDrop=ALL",
                "executionUser=" + properties.user() + ",capAdd=none,capDrop=ALL",
                "gradleOffline=true", "gradleRoDepCache=" + properties.readOnlyCachePath(),
                "cacheManifest="
                        + properties.readOnlyCacheManifestSha256());
    }

    private String treeManifestHash(Path root) throws Exception {
        List<Path> files;
        try (Stream<Path> stream = Files.walk(root)) {
            files = stream.filter(path -> !path.equals(root))
                    .sorted(Comparator.comparing(path -> normalizedRelative(root, path)))
                    .limit(MAX_SOURCE_FILES + 1L).toList();
        }
        if (files.size() > MAX_SOURCE_FILES) {
            throw new SecurityException("J2_DOCKER_SOURCE_FILE_LIMIT_EXCEEDED");
        }
        MessageDigest digest = digest();
        long total = 0;
        for (Path file : files) {
            if (Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) continue;
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new SecurityException("J2_DOCKER_SOURCE_LINK_UNSUPPORTED");
            }
            long size = Files.size(file);
            if (size > MAX_SOURCE_FILE_BYTES) {
                throw new SecurityException("J2_DOCKER_SOURCE_FILE_TOO_LARGE");
            }
            total = Math.addExact(total, size);
            if (total > MAX_SOURCE_TOTAL_BYTES) {
                throw new SecurityException("J2_DOCKER_SOURCE_TOTAL_SIZE_EXCEEDED");
            }
            update(digest, normalizedRelative(root, file));
            update(digest, Long.toString(size));
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[16 * 1024];
                for (int read; (read = input.read(buffer)) >= 0;) {
                    digest.update(buffer, 0, read);
                }
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private boolean offlineMiss(String output) {
        String normalized = output.toLowerCase(Locale.ROOT);
        return normalized.contains("no cached version")
                || normalized.contains("available for offline mode")
                || normalized.contains("could not resolve all files");
    }

    private Path resolveExecutable(String configured) {
        List<Path> candidates = new ArrayList<>();
        Path direct = Path.of(configured);
        if (direct.isAbsolute() || configured.contains("/") || configured.contains("\\")) {
            candidates.add(direct);
        } else {
            String path = System.getenv("PATH");
            if (path != null) {
                for (String directory : path.split(Pattern.quote(File.pathSeparator))) {
                    if (!directory.isBlank()) {
                        candidates.add(Path.of(directory).resolve(
                                isWindows() ? configured + ".exe" : configured));
                    }
                }
            }
        }
        for (Path candidate : candidates) {
            try {
                Path real = candidate.toAbsolutePath().normalize().toRealPath();
                if (Files.isRegularFile(real, LinkOption.NOFOLLOW_LINKS)) return real;
            } catch (Exception ignored) {
                // Continue through the deterministic candidate list.
            }
        }
        throw new IllegalStateException("J2_DOCKER_EXECUTABLE_NOT_FOUND");
    }

    private Map<String, String> dockerEnvironment(Path executable) {
        Map<String, String> environment = new LinkedHashMap<>();
        environment.put("PATH", executable.getParent().toString());
        if (isWindows()) {
            String systemRoot = System.getenv("SystemRoot");
            if (systemRoot == null || systemRoot.isBlank()) {
                throw new IllegalStateException("J2_DOCKER_SYSTEM_ROOT_MISSING");
            }
            Path root;
            try {
                root = Path.of(systemRoot).toAbsolutePath().normalize().toRealPath();
            } catch (Exception error) {
                throw new IllegalStateException("J2_DOCKER_SYSTEM_ROOT_INVALID", error);
            }
            environment.put("SystemRoot", root.toString());
            environment.put("ComSpec", root.resolve("System32/cmd.exe").toString());
        }
        return Collections.unmodifiableMap(environment);
    }

    private Exception cleanup(CheckedAction action, Exception previous) {
        try {
            action.run();
            return previous;
        } catch (Exception error) {
            if (previous != null) previous.addSuppressed(error);
            return previous == null ? error : previous;
        }
    }

    private String normalizedRelative(Path root, Path value) {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path normalizedValue = value.toAbsolutePath().normalize();
        if (!normalizedValue.startsWith(normalizedRoot)) {
            throw new SecurityException("J2_DOCKER_HOST_PATH_ESCAPE");
        }
        return normalizedRoot.relativize(normalizedValue).toString().replace('\\', '/');
    }

    private String requiredText(JsonNode node, String field) {
        String value = node.path(field).asText();
        if (value.isBlank()) throw new SecurityException("J2_DOCKER_INSPECT_FIELD_MISSING_" + field);
        return value;
    }

    private boolean containsText(JsonNode array, String expected) {
        for (JsonNode value : array) if (expected.equals(value.asText())) return true;
        return false;
    }

    private boolean containsNoNewPrivileges(JsonNode values) {
        return containsText(values, "no-new-privileges:true")
                || containsText(values, "no-new-privileges");
    }

    private boolean containsCapability(JsonNode values, String expected) {
        for (JsonNode value : values) {
            String actual = value.asText();
            if (expected.equals(actual) || ("CAP_" + expected).equals(actual)) return true;
        }
        return false;
    }

    private String digestFromReference(String image) {
        return image.substring(image.indexOf("@sha256:") + 1);
    }

    private String javaMajor(String version) {
        String value = version == null ? "" : version.trim();
        if (value.startsWith("jdk-")) value = value.substring(4);
        int dot = value.indexOf('.');
        int plus = value.indexOf('+');
        int end = dot >= 0 ? dot : plus >= 0 ? plus : value.length();
        return value.substring(0, Math.max(0, end));
    }

    private String javaRuntimePrefix(String version) {
        String value = version.startsWith("jdk-") ? version.substring(4) : version;
        int plus = value.indexOf('+');
        return plus < 0 ? value : value.substring(0, plus);
    }

    private boolean hasExpectedLauncherJvm(String output) {
        String runtimePrefix = javaRuntimePrefix(properties.expectedJavaVersion());
        return output.lines().anyMatch(line -> line.startsWith("Launcher JVM:")
                && line.contains(runtimePrefix)
                && line.contains(properties.expectedJavaVersion()));
    }

    private String canonicalMap(Map<String, String> values) {
        return values.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> canonicalText(entry.getKey(), entry.getValue()))
                .reduce("", String::concat);
    }

    private String canonicalText(Object... values) {
        return new String(canonical(values), StandardCharsets.UTF_8);
    }

    private byte[] canonical(Object... values) {
        StringBuilder result = new StringBuilder();
        for (Object value : values) {
            String text = value == null ? "<null>" : value.toString();
            result.append(text.length()).append(':').append(text).append(';');
        }
        return result.toString().getBytes(StandardCharsets.UTF_8);
    }

    private String sha256(byte[] value) {
        return HexFormat.of().formatHex(digest().digest(value));
    }

    private String sha256File(Path file) {
        try (InputStream input = Files.newInputStream(file)) {
            MessageDigest digest = digest();
            byte[] buffer = new byte[16 * 1024];
            for (int read; (read = input.read(buffer)) >= 0;) digest.update(buffer, 0, read);
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception error) {
            throw new IllegalStateException("J2_DOCKER_EXECUTABLE_NOT_HASHABLE", error);
        }
    }

    private MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(java.nio.ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    private boolean isHash(String value) {
        return value != null && SHA_256.matcher(value).matches();
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private record ImageInspection(String imageId, String inspectionHash) { }

    private record ContainerInspection(String containerId, String inspectionHash) { }

    private record SandboxNames(
            String seedContainer,
            String ownershipHelperContainer,
            String runContainer,
            String sourceVolume
    ) { }

    record CommandResult(
            int exitCode,
            boolean timedOut,
            String outputHash,
            long outputBytes,
            boolean outputTruncated,
            boolean outputComplete,
            String outputText
    ) {
        String failureCode() {
            return timedOut ? "TIMED_OUT" : !outputComplete ? "OUTPUT_INCOMPLETE"
                    : "EXIT_" + exitCode + "_" + outputHash;
        }
    }

    @FunctionalInterface
    interface DockerCommandRunner {
        CommandResult run(
                List<String> args,
                Duration timeout,
                Runnable onTimeout,
                boolean allowFailure,
                int retainedOutputLimit
        ) throws Exception;
    }

    private record CapturedOutput(
            String hash,
            long bytes,
            boolean truncated,
            boolean complete,
            String text
    ) { }

    private final class BoundedCapture {
        private final int limit;
        private final ByteArrayOutputStream retained = new ByteArrayOutputStream();
        private final MessageDigest digest = digest();
        private long bytes;
        private boolean truncated;
        private volatile boolean complete = true;

        BoundedCapture(int limit) {
            this.limit = limit;
        }

        void read(InputStream source) {
            try (InputStream input = source) {
                byte[] buffer = new byte[8 * 1024];
                for (int read; (read = input.read(buffer)) >= 0;) {
                    accept(buffer, read);
                }
            } catch (Exception error) {
                markIncomplete();
            }
        }

        private synchronized void accept(byte[] buffer, int length) {
            digest.update(buffer, 0, length);
            bytes += length;
            int accepted = Math.min(length, Math.max(0, limit - retained.size()));
            if (accepted > 0) retained.write(buffer, 0, accepted);
            if (accepted < length) truncated = true;
        }

        synchronized void markIncomplete() {
            complete = false;
        }

        synchronized CapturedOutput finish() {
            return new CapturedOutput(
                    HexFormat.of().formatHex(digest.digest()), bytes, truncated, complete,
                    retained.toString(StandardCharsets.UTF_8));
        }
    }

    @FunctionalInterface
    private interface CheckedAction {
        void run() throws Exception;
    }
}
