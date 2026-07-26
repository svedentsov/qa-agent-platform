package com.svedentsov.qa.agent.events.security;

import com.svedentsov.qa.shared.security.SecurityBoundaryMetrics;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class WebhookEnvelopeSecurityService {

    private static final int MAX_BODY_BYTES = 1_048_576;
    private static final int DEFAULT_MAX_REPLAY_ENTRIES = 10_000;

    private final Map<String, Instant> processedDigests = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration replayTtl;
    private final int maxReplayEntries;
    private final SecurityBoundaryMetrics metrics;

    public WebhookEnvelopeSecurityService() {
        this(Clock.systemUTC(), Duration.ofHours(24), DEFAULT_MAX_REPLAY_ENTRIES, null);
    }

    @Autowired
    public WebhookEnvelopeSecurityService(SecurityBoundaryMetrics metrics) {
        this(Clock.systemUTC(), Duration.ofHours(24), DEFAULT_MAX_REPLAY_ENTRIES, metrics);
    }

    WebhookEnvelopeSecurityService(Clock clock, Duration replayTtl, int maxReplayEntries) {
        this(clock, replayTtl, maxReplayEntries, null);
    }

    private WebhookEnvelopeSecurityService(
            Clock clock,
            Duration replayTtl,
            int maxReplayEntries,
            SecurityBoundaryMetrics metrics
    ) {
        this.clock = clock;
        this.replayTtl = replayTtl;
        this.maxReplayEntries = maxReplayEntries;
        this.metrics = metrics;
    }

    public void requireBodyWithinLimit(String payload) {
        int size = payload == null ? 0 : payload.getBytes(StandardCharsets.UTF_8).length;
        if (size > MAX_BODY_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Тело вебхука превышает допустимый размер.");
        }
    }

    public void requireHeader(String value, String headerName) {
        if (!StringUtils.hasText(value)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Отсутствует обязательный заголовок вебхука: " + safe(headerName));
        }
    }

    public void requireDeclaredBodyWithinLimit(ServerHttpRequest request) {
        long contentLength = request == null ? -1 : request.getHeaders().getContentLength();
        if (contentLength > MAX_BODY_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Тело вебхука превышает допустимый размер.");
        }
    }

    public void requireLoopbackWhenInsecureMode(ServerHttpRequest request, boolean insecureMode, String integrationName) {
        if (!insecureMode) {
            return;
        }
        if (!isLoopback(request)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Небезопасный режим вебхука разрешен только для локального адреса: " + safe(integrationName));
        }
    }

    public boolean markFirstDelivery(String platform, String eventType, String actorKey, String payload) {
        String digest = digest(safe(platform) + "|" + safe(eventType) + "|" + safe(actorKey) + "|" + safe(payload));
        Instant now = clock.instant();
        processedDigests.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
        if (processedDigests.size() >= maxReplayEntries && !processedDigests.containsKey(digest)) {
            recordWebhookRejection(platform, "replay_capacity");
            return false;
        }

        AtomicBoolean accepted = new AtomicBoolean(false);
        processedDigests.compute(digest, (ignored, existing) -> {
            if (existing == null || !existing.isAfter(now)) {
                accepted.set(true);
                return now.plus(replayTtl);
            }
            return existing;
        });
        boolean firstDelivery = accepted.get();
        if (!firstDelivery) {
            recordWebhookRejection(platform, "replay");
        }
        return firstDelivery;
    }

    public void releaseDelivery(String platform, String eventType, String actorKey, String payload) {
        String digest = digest(safe(platform) + "|" + safe(eventType) + "|" + safe(actorKey) + "|" + safe(payload));
        processedDigests.remove(digest);
    }

    public ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Авторизация вебхука не пройдена.");
    }

    private String digest(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 недоступен", ex);
        }
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private void recordWebhookRejection(String platform, String reason) {
        if (metrics != null) {
            metrics.webhookRejected(platform, reason);
        }
    }

    private boolean isLoopback(ServerHttpRequest request) {
        if (request == null) {
            return false;
        }
        String remote = request.getRemoteAddress() == null || request.getRemoteAddress().getAddress() == null
                ? null
                : request.getRemoteAddress().getAddress().getHostAddress();
        return isLoopbackAddress(remote);
    }

    private boolean isLoopbackAddress(String value) {
        if (!StringUtils.hasText(value)) {
            return false;
        }
        try {
            InetAddress address = InetAddress.getByName(value);
            return address.isLoopbackAddress() || address.isAnyLocalAddress();
        } catch (UnknownHostException ignored) {
            return "localhost".equalsIgnoreCase(value);
        }
    }
}
