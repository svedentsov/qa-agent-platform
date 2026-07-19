package com.svedentsov.qa.agent.events.security;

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
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class WebhookEnvelopeSecurityService {

    private static final int MAX_BODY_BYTES = 1_048_576;

    private final Set<String> processedDigests = ConcurrentHashMap.newKeySet();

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

    public void requireToken(String value, String tokenName) {
        if (!StringUtils.hasText(value)) {
            throw unauthorized();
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

    public boolean usesDefaultSecret(String secret) {
        String normalized = safe(secret).trim().toLowerCase(Locale.ROOT);
        return normalized.isBlank()
                || normalized.startsWith("your_")
                || normalized.contains("super_secret")
                || normalized.contains("secret_token")
                || normalized.contains("secret-token")
                || "changeme".equals(normalized);
    }

    public boolean markFirstDelivery(String platform, String eventType, String actorKey, String payload) {
        String digest = digest(safe(platform) + "|" + safe(eventType) + "|" + safe(actorKey) + "|" + safe(payload));
        return processedDigests.add(digest);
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
