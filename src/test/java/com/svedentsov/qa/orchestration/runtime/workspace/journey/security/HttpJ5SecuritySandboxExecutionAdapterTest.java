package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5SecurityLaunchManifestRepository.LaunchManifest;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HttpJ5SecuritySandboxExecutionAdapterTest {

    private static final String TOKEN = "runner-token-" + "a".repeat(40);
    private static final String HMAC = "runner-hmac-" + "b".repeat(40);
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void startsExactManifestAndRereadsSignedOfficialReceipt() throws Exception {
        SecurityJourneySnapshot snapshot = SecurityJourneyTestFixtures.approved(false);
        SecurityExecutionRequest request = SecurityJourneyTestFixtures.executionRequest(snapshot);
        SecurityExecutionHandle handle = SecurityJourneyTestFixtures.handle(request);
        AuthoritativeSecurityExecution official = SecurityJourneyTestFixtures.authoritative(
            snapshot, request, handle, "", false, List.of());
        AtomicInteger launches = new AtomicInteger();
        AtomicInteger reads = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        URI runnerUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        LaunchManifest manifest = manifest(snapshot, request, runnerUri, handle);
        server.createContext("/v1/security-executions", exchange -> {
            launches.incrementAndGet();
            assertThat(exchange.getRequestMethod()).isEqualTo("POST");
            assertThat(exchange.getRequestHeaders().getFirst("Authorization"))
                .isEqualTo("Bearer " + TOKEN);
            assertThat(exchange.getRequestHeaders().getFirst("Idempotency-Key"))
                .isEqualTo(request.idempotencyKey());
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(body).contains(manifest.manifestId().toString())
                .contains(request.binding().bindingHash())
                .doesNotContain(TOKEN).doesNotContain(HMAC);
            signed(exchange, 202, mapper.writeValueAsString(handle), HMAC);
        });
        server.createContext("/v1/security-executions/" + handle.externalRunId() + "/official",
            exchange -> {
                reads.incrementAndGet();
                assertThat(exchange.getRequestMethod()).isEqualTo("GET");
                signed(exchange, 200, mapper.writeValueAsString(official), HMAC);
            });
        server.start();

        J5SecurityLaunchManifestRepository repository = mock(
            J5SecurityLaunchManifestRepository.class);
        when(repository.findByBindingHash(request.binding().bindingHash()))
            .thenReturn(reactor.core.publisher.Mono.just(manifest));
        var connection = new J5SecurityServerProfileCatalog.RunnerConnection(
            runnerUri, TOKEN, HMAC,
            handle.provider(), handle.project(), Duration.ofSeconds(5));
        var adapter = new HttpJ5SecuritySandboxExecutionAdapter(
            repository, connection, mapper,
            Clock.fixed(SecurityJourneyTestFixtures.NOW.plusSeconds(12), ZoneOffset.UTC));

        SecurityExecutionHandle accepted = adapter.startIdempotent(request).block();
        AuthoritativeSecurityExecution reread = adapter.fetchOfficial(accepted).block();

        assertThat(accepted).isEqualTo(handle);
        assertThat(reread).isEqualTo(official);
        assertThat(launches).hasValue(1);
        assertThat(reads).hasValue(1);
    }

    @Test
    void rejectsOfficialBodyWithInvalidSignature() throws Exception {
        SecurityJourneySnapshot snapshot = SecurityJourneyTestFixtures.approved(false);
        SecurityExecutionRequest request = SecurityJourneyTestFixtures.executionRequest(snapshot);
        SecurityExecutionHandle handle = SecurityJourneyTestFixtures.handle(request);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        URI runnerUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        LaunchManifest manifest = manifest(snapshot, request, runnerUri, handle);
        server.createContext("/v1/security-executions/" + handle.externalRunId() + "/official",
            exchange -> signed(exchange, 200,
                mapper.writeValueAsString(SecurityJourneyTestFixtures.authoritative(
                    snapshot, request, handle, "", false, List.of())), "wrong-" + HMAC));
        server.start();
        J5SecurityLaunchManifestRepository repository = mock(
            J5SecurityLaunchManifestRepository.class);
        when(repository.findByBindingHash(request.binding().bindingHash()))
            .thenReturn(reactor.core.publisher.Mono.just(manifest));
        var connection = new J5SecurityServerProfileCatalog.RunnerConnection(
            runnerUri, TOKEN, HMAC,
            handle.provider(), handle.project(), Duration.ofSeconds(5));
        var adapter = new HttpJ5SecuritySandboxExecutionAdapter(
            repository, connection, mapper,
            Clock.fixed(SecurityJourneyTestFixtures.NOW.plusSeconds(12), ZoneOffset.UTC));

        assertThatThrownBy(() -> adapter.fetchOfficial(handle).block())
            .isInstanceOf(SecurityException.class)
            .hasMessage("J5_RUNNER_SIGNED_BODY_INVALID");
    }

    private LaunchManifest manifest(
        SecurityJourneySnapshot snapshot,
        SecurityExecutionRequest request,
        URI runnerUri,
        SecurityExecutionHandle handle
    ) {
        String origin = runnerUri.getScheme() + "://" + runnerUri.getHost() + ":"
            + runnerUri.getPort();
        return new LaunchManifest(
            "j5-security-launch-manifest-v1", UUID.randomUUID(),
            snapshot.scope().workspaceId(), UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), "1".repeat(64), "2".repeat(64), snapshot,
            request.binding(), request.orderedScenarioIds(), sha256(origin),
            handle.provider(), handle.project(), "runner-orders-sandbox",
            "orders-fixtures-v1", "orders-source-v1", snapshot.createdAt(), "3".repeat(64));
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static void signed(
        HttpExchange exchange,
        int status,
        String body,
        String secret
    ) throws IOException {
        try {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            String digest = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes));
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.getResponseHeaders().set("X-J5-Content-SHA256", digest);
            exchange.getResponseHeaders().set("X-J5-Content-HMAC-SHA256",
                HexFormat.of().formatHex(mac.doFinal(bytes)));
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        } catch (GeneralSecurityException error) {
            throw new IOException("Cannot sign J5 runner response", error);
        }
    }
}
