package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import java.io.InputStream;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Fingerprints the packaged jar or the actual main classes and runtime resources used by bootRun. */
public final class ClasspathJ4DeploymentArtifactFingerprint
        implements J4DeploymentArtifactFingerprint {

    private static final String RESOURCE_ANCHOR =
            "db/migration/V409__Harden_j4_deployment_proof_versions.sql";
    private static final long MAXIMUM_TOTAL_BYTES = 2L * 1024L * 1024L * 1024L;
    private static final int MAXIMUM_FILES = 100_000;
    private static final int BUFFER_SIZE = 64 * 1024;

    private final Path packagedArtifact;
    private final Path classesRoot;
    private final Path resourcesRoot;

    public static ClasspathJ4DeploymentArtifactFingerprint from(
            Class<?> applicationAnchor,
            ClassLoader classLoader
    ) {
        Objects.requireNonNull(applicationAnchor, "applicationAnchor");
        Objects.requireNonNull(classLoader, "classLoader");
        try {
            URL codeSource = Objects.requireNonNull(
                    applicationAnchor.getProtectionDomain().getCodeSource(),
                    "application code source").getLocation();
            if (!"file".equalsIgnoreCase(codeSource.getProtocol())) {
                throw new SecurityException("J4_DEPLOYMENT_CODE_SOURCE_UNSUPPORTED");
            }
            Path location = Path.of(codeSource.toURI()).toAbsolutePath().normalize();
            if (Files.isRegularFile(location, LinkOption.NOFOLLOW_LINKS)) {
                return new ClasspathJ4DeploymentArtifactFingerprint(location, null, null);
            }
            if (!Files.isDirectory(location, LinkOption.NOFOLLOW_LINKS)) {
                throw new SecurityException("J4_DEPLOYMENT_CODE_SOURCE_MISSING");
            }
            Path resources = resourceRoot(classLoader);
            return new ClasspathJ4DeploymentArtifactFingerprint(null, location, resources);
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            throw new SecurityException("J4_DEPLOYMENT_CODE_SOURCE_INVALID", error);
        }
    }

    ClasspathJ4DeploymentArtifactFingerprint(Path classesRoot, Path resourcesRoot) {
        this(null, classesRoot, resourcesRoot);
    }

    private ClasspathJ4DeploymentArtifactFingerprint(
            Path packagedArtifact,
            Path classesRoot,
            Path resourcesRoot
    ) {
        this.packagedArtifact = normalized(packagedArtifact);
        this.classesRoot = normalized(classesRoot);
        this.resourcesRoot = normalized(resourcesRoot);
        if (this.packagedArtifact == null
                && (this.classesRoot == null || this.resourcesRoot == null)) {
            throw new IllegalArgumentException("J4 deployment artifact roots are incomplete");
        }
    }

    @Override
    public String fingerprint() {
        return compute();
    }

    private String compute() {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            HashBudget budget = new HashBudget();
            frame(digest, "j4-deployment-artifact-v2");
            if (packagedArtifact != null) {
                hashFile(digest, budget, packagedArtifact, "application.jar");
            } else {
                hashTree(digest, budget, classesRoot, "classes/",
                        relative -> relative.endsWith(".class"));
                hashRuntimeResources(digest, budget);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            throw new SecurityException("J4_DEPLOYMENT_FINGERPRINT_FAILED", error);
        }
    }

    private void hashRuntimeResources(MessageDigest digest, HashBudget budget)
            throws Exception {
        hashTree(digest, budget, resourcesRoot.resolve("db/migration"),
                "resources/db/migration/", ignored -> true);
        hashTree(digest, budget, resourcesRoot.resolve("static"),
                "resources/static/", ignored -> true);
        Path metaInf = resourcesRoot.resolve("META-INF");
        if (Files.isDirectory(metaInf, LinkOption.NOFOLLOW_LINKS)) {
            hashTree(digest, budget, metaInf, "resources/META-INF/", ignored -> true);
        }
        List<Path> configuration = new ArrayList<>();
        try (Stream<Path> stream = Files.list(resourcesRoot)) {
            stream.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> runtimeConfiguration(path.getFileName().toString()))
                    .forEach(configuration::add);
        }
        configuration.sort(Comparator.comparing(path -> path.getFileName().toString()));
        for (Path file : configuration) {
            hashFile(digest, budget, file,
                    "resources/" + file.getFileName());
        }
    }

    private void hashTree(
            MessageDigest digest,
            HashBudget budget,
            Path root,
            String namespace,
            Predicate<String> included
    ) throws Exception {
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new SecurityException("J4_DEPLOYMENT_FINGERPRINT_ROOT_MISSING");
        }
        List<Path> files = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(root)) {
            stream.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> included.test(relative(root, path)))
                    .forEach(files::add);
        }
        files.sort(Comparator.comparing(path -> relative(root, path)));
        if (files.isEmpty()) {
            throw new SecurityException("J4_DEPLOYMENT_FINGERPRINT_ROOT_EMPTY");
        }
        for (Path file : files) {
            hashFile(digest, budget, file, namespace + relative(root, file));
        }
    }

    private void hashFile(
            MessageDigest digest,
            HashBudget budget,
            Path file,
            String logicalName
    ) throws Exception {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new SecurityException("J4_DEPLOYMENT_FINGERPRINT_FILE_INVALID");
        }
        long size = Files.size(file);
        budget.include(size);
        frame(digest, logicalName);
        digest.update(ByteBuffer.allocate(Long.BYTES).putLong(size).array());
        byte[] buffer = new byte[BUFFER_SIZE];
        try (InputStream input = Files.newInputStream(file)) {
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) digest.update(buffer, 0, read);
            }
        }
    }

    private static Path resourceRoot(ClassLoader classLoader) throws Exception {
        URL resource = Objects.requireNonNull(
                classLoader.getResource(RESOURCE_ANCHOR), "J4 runtime resource anchor");
        if (!"file".equalsIgnoreCase(resource.getProtocol())) {
            throw new SecurityException("J4_DEPLOYMENT_RESOURCE_SOURCE_UNSUPPORTED");
        }
        Path anchor = Path.of(resource.toURI()).toAbsolutePath().normalize();
        Path root = anchor;
        for (int index = 0; index < RESOURCE_ANCHOR.split("/").length; index++) {
            root = Objects.requireNonNull(root.getParent(), "J4 resource root");
        }
        return root;
    }

    private static boolean runtimeConfiguration(String fileName) {
        return fileName.matches("application(?:-[^/]+)?\\.(?:yml|yaml|properties)");
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    private static void frame(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    private static Path normalized(Path value) {
        return value == null ? null : value.toAbsolutePath().normalize();
    }

    private static final class HashBudget {
        private int files;
        private long bytes;

        void include(long size) {
            files++;
            bytes = Math.addExact(bytes, size);
            if (files > MAXIMUM_FILES || bytes > MAXIMUM_TOTAL_BYTES) {
                throw new SecurityException("J4_DEPLOYMENT_FINGERPRINT_BUDGET_EXCEEDED");
            }
        }
    }
}
