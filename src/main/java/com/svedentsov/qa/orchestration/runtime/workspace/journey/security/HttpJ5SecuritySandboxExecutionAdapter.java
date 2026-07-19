package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5SecurityLaunchManifestRepository.LaunchManifest;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/**
 * Real J5 runner adapter. It invokes one fixed isolated-runner origin, never follows redirects,
 * authenticates official responses and re-reads the immutable official receipt.
 */
@Component
@ConditionalOnProperty(
    prefix = "app.agent-workflow.security-journey.sandbox",
    name = "enabled",
    havingValue = "true"
)
public final class HttpJ5SecuritySandboxExecutionAdapter
    implements SecuritySandboxExecutionPort {

    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final String DIGEST_HEADER = "X-J5-Content-SHA256";
    private static final String SIGNATURE_HEADER = "X-J5-Content-HMAC-SHA256";

    private final J5SecurityLaunchManifestRepository manifests;
    private final J5SecurityServerProfileCatalog.RunnerConnection connection;
    private final ObjectMapper mapper;
    private final HttpClient client;
    private final Clock clock;

    public HttpJ5SecuritySandboxExecutionAdapter(
        J5SecurityLaunchManifestRepository manifests,
        J5SecurityServerProfileCatalog profiles,
        ObjectMapper mapper
    ) {
        this(manifests, profiles.runnerConnection(), mapper, Clock.systemUTC());
    }

    HttpJ5SecuritySandboxExecutionAdapter(
        J5SecurityLaunchManifestRepository manifests,
        J5SecurityServerProfileCatalog.RunnerConnection connection,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.manifests = Objects.requireNonNull(manifests, "manifests");
        this.connection = Objects.requireNonNull(connection, "connection");
        ObjectMapper source = mapper == null
            ? new ObjectMapper().findAndRegisterModules() : mapper;
        this.mapper = source.copy().findAndRegisterModules()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature())
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
        this.clock = Objects.requireNonNull(clock, "clock");
        this.client = HttpClient.newBuilder()
            .connectTimeout(min(connection.timeout(), Duration.ofSeconds(30)))
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(new DirectOnlyProxySelector())
            .build();
    }

    @Override
    public Mono<SecurityExecutionHandle> startIdempotent(SecurityExecutionRequest request) {
        SecurityExecutionRequest value = Objects.requireNonNull(request, "request");
        return manifests.findByBindingHash(value.binding().bindingHash())
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "J5_LAUNCH_MANIFEST_MISSING")))
            .flatMap(manifest -> Mono.fromCallable(() -> start(value, manifest))
                .subscribeOn(Schedulers.boundedElastic()));
    }

    @Override
    public Mono<AuthoritativeSecurityExecution> fetchOfficial(SecurityExecutionHandle handle) {
        SecurityExecutionHandle value = Objects.requireNonNull(handle, "handle");
        return manifests.findByBindingHash(value.requestBindingHash())
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "J5_LAUNCH_MANIFEST_FOR_HANDLE_MISSING")))
            .flatMap(manifest -> Mono.fromCallable(() -> fetch(value, manifest))
                .subscribeOn(Schedulers.boundedElastic()));
    }

    private SecurityExecutionHandle start(
        SecurityExecutionRequest request,
        LaunchManifest manifest
    ) throws Exception {
        requireRequest(request, manifest);
        String body = json(new RunnerLaunchRequest(
            "j5-security-runner-launch-v1", request, manifest));
        HttpRequest httpRequest = request(originPath("/v1/security-executions"))
            .header("Content-Type", "application/json")
            .header("Idempotency-Key", request.idempotencyKey())
            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
            .build();
        HttpResponse<String> response = send(httpRequest);
        if (response.statusCode() != 200 && response.statusCode() != 201
            && response.statusCode() != 202) {
            throw new IllegalStateException("J5_RUNNER_LAUNCH_REJECTED_HTTP_"
                + response.statusCode());
        }
        verifySignedBody(response);
        SecurityExecutionHandle handle = parse(response.body(), SecurityExecutionHandle.class,
            "J5_RUNNER_HANDLE_INVALID");
        if (!connection.provider().equals(handle.provider())
            || !connection.project().equals(handle.project())
            || !request.binding().bindingHash().equals(handle.requestBindingHash())
            || handle.acceptedAt().isBefore(request.requestedAt())
            || !handle.externalRunId().matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,239}")) {
            throw new SecurityException("J5_RUNNER_HANDLE_BINDING_INVALID");
        }
        return handle;
    }

    private AuthoritativeSecurityExecution fetch(
        SecurityExecutionHandle handle,
        LaunchManifest manifest
    ) throws Exception {
        requireHandle(handle, manifest);
        long deadline = System.nanoTime() + connection.timeout().toNanos();
        URI uri = originPath("/v1/security-executions/"
            + URLEncoder.encode(handle.externalRunId(), StandardCharsets.UTF_8)
            + "/official");
        while (true) {
            HttpResponse<String> response = send(request(uri).GET().build());
            if (response.statusCode() == 200) {
                verifySignedBody(response);
                AuthoritativeSecurityExecution official = parse(response.body(),
                    AuthoritativeSecurityExecution.class, "J5_RUNNER_OFFICIAL_RECEIPT_INVALID");
                requireOfficial(handle, manifest, official);
                return official;
            }
            if (response.statusCode() != 202) {
                throw new IllegalStateException("J5_RUNNER_OFFICIAL_RECEIPT_HTTP_"
                    + response.statusCode());
            }
            if (System.nanoTime() >= deadline) {
                throw new IllegalStateException("J5_RUNNER_OFFICIAL_RECEIPT_TIMEOUT");
            }
            LockSupport.parkNanos(Duration.ofMillis(250).toNanos());
            if (Thread.currentThread().isInterrupted()) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("J5_RUNNER_OFFICIAL_RECEIPT_INTERRUPTED");
            }
        }
    }

    private HttpRequest.Builder request(URI uri) {
        requireSameOrigin(uri);
        return HttpRequest.newBuilder(uri)
            .timeout(connection.timeout())
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + connection.authorizationToken());
    }

    private HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<String> response = client.send(request,
            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        int bytes = response.body() == null ? 0
            : response.body().getBytes(StandardCharsets.UTF_8).length;
        if (bytes == 0 || bytes > MAX_RESPONSE_BYTES) {
            throw new SecurityException("J5_RUNNER_RESPONSE_SIZE_INVALID");
        }
        return response;
    }

    private void requireRequest(SecurityExecutionRequest request, LaunchManifest manifest) {
        if (!request.binding().equals(manifest.binding())
            || !request.orderedScenarioIds().equals(manifest.orderedScenarioIds())
            || !manifest.runnerOriginHash().equals(connectionOriginHash())
            || !manifest.runnerProvider().equals(connection.provider())
            || !manifest.runnerProject().equals(connection.project())
            || !SecurityJourneyHashing.executionBindingHash(request.binding())
                .equals(request.binding().bindingHash())
            || request.requestedAt().isBefore(manifest.snapshot().createdAt())
            || !manifest.snapshot().environment().expiresAt().isAfter(clock.instant())) {
            throw new SecurityException("J5_RUNNER_REQUEST_MANIFEST_MISMATCH");
        }
    }

    private void requireHandle(SecurityExecutionHandle handle, LaunchManifest manifest) {
        if (!connection.provider().equals(handle.provider())
            || !connection.project().equals(handle.project())
            || !manifest.runnerOriginHash().equals(connectionOriginHash())
            || !manifest.runnerProvider().equals(handle.provider())
            || !manifest.runnerProject().equals(handle.project())
            || !manifest.binding().bindingHash().equals(handle.requestBindingHash())) {
            throw new SecurityException("J5_RUNNER_OFFICIAL_HANDLE_NOT_ALLOWED");
        }
    }

    private void requireOfficial(
        SecurityExecutionHandle handle,
        LaunchManifest manifest,
        AuthoritativeSecurityExecution official
    ) {
        if (!handle.equals(official.handle()) || !manifest.binding().equals(official.binding())
            || !official.executedScenarioIds().equals(manifest.orderedScenarioIds())
            || official.scenarioResults().size() != manifest.orderedScenarioIds().size()
            || official.fetchedAt().isAfter(clock.instant().plusSeconds(30))) {
            throw new SecurityException("J5_RUNNER_OFFICIAL_BINDING_INVALID");
        }
        SecurityJourneyIntegrity.requireSnapshot(manifest.snapshot());
    }

    private void verifySignedBody(HttpResponse<String> response) throws Exception {
        byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
        String suppliedDigest = response.headers().firstValue(DIGEST_HEADER)
            .orElseThrow(() -> new SecurityException("J5_RUNNER_DIGEST_HEADER_MISSING"));
        String suppliedSignature = response.headers().firstValue(SIGNATURE_HEADER)
            .orElseThrow(() -> new SecurityException("J5_RUNNER_SIGNATURE_HEADER_MISSING"));
        byte[] expectedDigest = MessageDigest.getInstance("SHA-256").digest(body);
        byte[] actualDigest = decodeHex(suppliedDigest, "J5_RUNNER_DIGEST_HEADER_INVALID");
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(connection.officialHmacSecret()
            .getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] expectedSignature = mac.doFinal(body);
        byte[] actualSignature = decodeHex(suppliedSignature,
            "J5_RUNNER_SIGNATURE_HEADER_INVALID");
        if (!MessageDigest.isEqual(expectedDigest, actualDigest)
            || !MessageDigest.isEqual(expectedSignature, actualSignature)) {
            throw new SecurityException("J5_RUNNER_SIGNED_BODY_INVALID");
        }
    }

    private static byte[] decodeHex(String value, String code) {
        try {
            if (value == null || !value.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(code);
            }
            return HexFormat.of().parseHex(value);
        } catch (RuntimeException error) {
            throw new SecurityException(code, error);
        }
    }

    private URI originPath(String path) {
        String base = connection.baseUri().toString();
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        URI result = URI.create(base + path);
        requireSameOrigin(result);
        return result;
    }

    private void requireSameOrigin(URI uri) {
        URI base = connection.baseUri();
        if (!base.getScheme().equalsIgnoreCase(uri.getScheme())
            || !base.getHost().equalsIgnoreCase(uri.getHost())
            || effectivePort(base) != effectivePort(uri)
            || uri.getUserInfo() != null || uri.getFragment() != null) {
            throw new SecurityException("J5_RUNNER_NETWORK_ORIGIN_EXPANSION_DENIED");
        }
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() >= 0) return uri.getPort();
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private String connectionOriginHash() {
        URI base = connection.baseUri();
        String normalized = base.getScheme().toLowerCase(java.util.Locale.ROOT) + "://"
            + base.getHost().toLowerCase(java.util.Locale.ROOT) + ":" + effectivePort(base);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("J5_RUNNER_ORIGIN_HASH_FAILED", error);
        }
    }

    private <T> T parse(String json, Class<T> type, String code) {
        try {
            return mapper.readValue(json, type);
        } catch (Exception error) {
            throw new SecurityException(code, error);
        }
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException("J5_RUNNER_REQUEST_ENCODING_FAILED", error);
        }
    }

    private static Duration min(Duration left, Duration right) {
        return left.compareTo(right) <= 0 ? left : right;
    }

    private record RunnerLaunchRequest(
        String schemaVersion,
        SecurityExecutionRequest request,
        LaunchManifest manifest
    ) { }

    private static final class DirectOnlyProxySelector extends ProxySelector {
        @Override
        public List<Proxy> select(URI uri) {
            Objects.requireNonNull(uri, "uri");
            return List.of(Proxy.NO_PROXY);
        }

        @Override
        public void connectFailed(URI uri, java.net.SocketAddress address, IOException error) {
            // No proxy is ever selected, so this cannot contain a credential-bearing proxy path.
        }
    }
}
