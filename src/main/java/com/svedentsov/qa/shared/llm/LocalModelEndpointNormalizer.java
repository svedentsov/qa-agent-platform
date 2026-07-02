package com.svedentsov.qa.shared.llm;

import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

@Service
public class LocalModelEndpointNormalizer {

    public String normalizeOpenAiCompatibleBaseUrl(String value) {
        String raw = hasText(value) ? value.trim() : "https://api.openai.com/v1";
        String withoutTrailing = raw.replace('\\', '/').replaceAll("/+$", "");
        URI uri = parse(withoutTrailing);
        String path = normalizePath(uri.getPath());
        if (path.endsWith("/responses")) {
            path = path.substring(0, path.length() - "/responses".length());
        }
        if (isLocal(uri) && !path.endsWith("/v1")) {
            path = path.isBlank() || "/".equals(path) ? "/v1" : path + "/v1";
        }
        if (path.isBlank()) {
            path = "/v1";
        }
        try {
            URI normalized = new URI(
                    uri.getScheme(),
                    uri.getUserInfo(),
                    uri.getHost(),
                    uri.getPort(),
                    path,
                    null,
                    null
            );
            return normalized.toString().replaceAll("/+$", "") + "/";
        } catch (URISyntaxException ex) {
            throw new IllegalArgumentException("Некорректный endpoint локальной модели: " + value, ex);
        }
    }

    public boolean isLocalEndpoint(String value) {
        return isLocal(parse(hasText(value) ? value.trim() : "https://api.openai.com/v1"));
    }

    private String normalizePath(String path) {
        String normalized = path == null ? "" : path.replaceAll("/{2,}", "/");
        return normalized.isBlank() ? "" : normalized.replaceAll("/+$", "");
    }

    private boolean isLocal(URI uri) {
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return false;
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        return "localhost".equals(normalized)
                || "127.0.0.1".equals(normalized)
                || "::1".equals(normalized)
                || normalized.endsWith(".localhost");
    }

    private URI parse(String value) {
        try {
            URI uri = new URI(value);
            if (uri.getScheme() == null || uri.getHost() == null) {
                throw new IllegalArgumentException("Некорректный endpoint локальной модели: " + value);
            }
            return uri;
        } catch (URISyntaxException ex) {
            throw new IllegalArgumentException("Некорректный endpoint локальной модели: " + value, ex);
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
