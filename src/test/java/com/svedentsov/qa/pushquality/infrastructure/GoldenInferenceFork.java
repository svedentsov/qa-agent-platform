package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceProtocol;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceService;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.HttpPushGoldenInferenceTransport;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenInferenceRepository;
import io.r2dbc.spi.ConnectionFactories;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;

/** Test-only process boundary. Requests and responses are read exclusively from the isolated DB. */
public final class GoldenInferenceFork implements AutoCloseable {
    private final Path classpathJar;
    private final List<Process> processes = new ArrayList<>();

    GoldenInferenceFork() throws Exception {
        var entries = new LinkedHashSet<String>();
        for (ClassLoader loader = getClass().getClassLoader(); loader != null; loader = loader.getParent()) {
            if (loader instanceof URLClassLoader urls) {
                for (var url : urls.getURLs()) entries.add(url.toExternalForm());
            }
        }
        for (String path : System.getProperty("java.class.path").split(File.pathSeparator)) {
            entries.add(Path.of(path).toUri().toString());
        }
        var manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, String.join(" ", entries));
        // Windows command length is bounded. This temporary software manifest
        // contains classpath URLs only: no credentials, input, oracle or response.
        classpathJar = Files.createTempFile("golden-native-fork-classpath-", ".jar");
        try (var jar = new JarOutputStream(Files.newOutputStream(classpathJar), manifest)) {
            jar.finish();
        }
    }

    Process start(String databaseUrl, String providerUrl, Lease lease, UUID operationId,
                  State expected, boolean waitAfterCommit) throws Exception {
        var process = startProcess(GoldenInferenceFork.class);
        // Only connection information and IDs cross the pipe; no payload and no
        // command-line credentials. Child logs cannot create payload artifacts.
        try (var out = new DataOutputStream(process.getOutputStream())) {
            out.writeUTF(databaseUrl);
            out.writeUTF(providerUrl);
            out.writeUTF(lease.projectId().toString());
            out.writeUTF(lease.programId().toString());
            out.writeUTF(lease.runId().toString());
            out.writeUTF(lease.workerId());
            out.writeUTF(lease.fencingToken().toString());
            out.writeLong(lease.fenceGeneration());
            out.writeUTF(operationId.toString());
            out.writeUTF(expected.name());
            out.writeBoolean(waitAfterCommit);
        }
        return process;
    }

    Process startProcess(Class<?> testMain) throws Exception {
        if (testMain != GoldenInferenceFork.class && testMain != GoldenWorkerFork.class
                && testMain != GoldenPublicationFork.class) {
            throw new IllegalArgumentException("GOLDEN_TEST_MAIN_NOT_ALLOWED");
        }
        var process = new ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp", classpathJar.toString(), testMain.getName()
        ).redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        processes.add(process);
        return process;
    }

    public static void main(String[] ignored) {
        try (var input = new DataInputStream(System.in)) {
            String databaseUrl = input.readUTF();
            String providerUrl = input.readUTF();
            if (!databaseUrl.matches("r2dbc:postgresql://qa:qa@[^/]+/golden_native")
                || !providerUrl.matches("http://127\\.0\\.0\\.1:[0-9]+")) {
                System.exit(21);
            }
            var lease = new Lease(UUID.fromString(input.readUTF()), UUID.fromString(input.readUTF()),
                UUID.fromString(input.readUTF()), input.readUTF(), UUID.fromString(input.readUTF()), input.readLong());
            UUID operationId = UUID.fromString(input.readUTF());
            State expected = State.valueOf(input.readUTF());
            boolean waitAfterCommit = input.readBoolean();
            var factory = ConnectionFactories.get(databaseUrl);
            var journal = new PostgresPushGoldenInferenceRepository(DatabaseClient.create(factory),
                new R2dbcTransactionManager(factory));
            var transport = new HttpPushGoldenInferenceTransport(WebClient.builder(), providerUrl, "LOCAL_AI");
            var service = new PushGoldenInferenceService(journal, transport, new PushGoldenInferenceProtocol());
            var result = service.dispatch(lease, operationId).block(Duration.ofSeconds(50));
            if (result == null || result.state() != expected) System.exit(22);
            if (waitAfterCommit) new CountDownLatch(1).await();
            System.exit(0);
        } catch (Throwable failure) {
            // A failure report must not stringify an HTTP exchange or DB input.
            System.exit(23);
        }
    }

    @Override
    public void close() throws Exception {
        for (var process : processes) {
            if (process.isAlive()) process.destroyForcibly();
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("GOLDEN_TEST_JVM_NOT_TERMINATED");
            }
        }
        Files.deleteIfExists(classpathJar);
    }
}
