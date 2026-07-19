package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.AllowedOrigin;

import java.net.IDN;
import java.net.InetAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Разрешает только буквальные loopback-адреса, localhost и имена .test,
 * которые в момент открытия целиком разрешаются в loopback.
 */
public final class LoopbackTestAddressPolicy {

    public ValidatedOrigins validate(List<AllowedOrigin> origins, String startUri) {
        List<AllowedOrigin> values = List.copyOf(origins == null ? List.of() : origins);
        if (values.isEmpty() || values.stream().anyMatch(AllowedOrigin::includeSubdomains)) {
            throw rejected("J4_LOCAL_ORIGIN_SET_INVALID");
        }
        Set<String> testHosts = new LinkedHashSet<>();
        for (AllowedOrigin origin : values) {
            String host = normalized(origin.host());
            if (isLiteralLoopback(host) || "localhost".equals(host)) {
                continue;
            }
            if (!host.endsWith(".test") || !resolvesOnlyToLoopback(host)) {
                throw rejected("J4_LOCAL_ORIGIN_NOT_LOOPBACK");
            }
            testHosts.add(host);
        }
        URI start = safeUri(startUri);
        if (start.getRawQuery() != null || start.getRawFragment() != null
                || values.stream().noneMatch(origin -> origin.matches(start.toASCIIString()))) {
            throw rejected("J4_LOCAL_START_URI_NOT_ALLOWED");
        }
        return new ValidatedOrigins(values, List.copyOf(testHosts));
    }

    public boolean allows(List<AllowedOrigin> origins, String target) {
        return allows(origins, target, false);
    }

    /** Background resources may have cache-busting queries; they are never persisted, only hashed. */
    public boolean allowsNetworkRequest(List<AllowedOrigin> origins, String target) {
        return allows(origins, target, true);
    }

    private boolean allows(List<AllowedOrigin> origins, String target, boolean allowQuery) {
        URI uri;
        try {
            uri = safeUri(target);
        } catch (RuntimeException error) {
            return false;
        }
        if ((!allowQuery && uri.getRawQuery() != null) || uri.getRawFragment() != null) {
            return false;
        }
        String host = normalized(uri.getHost());
        if (!(isLiteralLoopback(host) || "localhost".equals(host)
                || host.endsWith(".test") && resolvesOnlyToLoopback(host))) {
            return false;
        }
        return origins.stream().anyMatch(origin -> origin.matches(uri.toASCIIString()));
    }

    /** Pinning for Chromium prevents a later DNS answer from escaping loopback. */
    public List<String> chromiumResolverArguments(ValidatedOrigins origins) {
        if (origins.testHosts().isEmpty()) {
            return List.of();
        }
        List<String> rules = new ArrayList<>();
        origins.testHosts().forEach(host -> rules.add("MAP " + host + " 127.0.0.1"));
        rules.add("EXCLUDE localhost");
        return List.of("--host-resolver-rules=" + String.join(",", rules));
    }

    private boolean resolvesOnlyToLoopback(String host) {
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            return addresses.length > 0
                    && java.util.Arrays.stream(addresses).allMatch(InetAddress::isLoopbackAddress);
        } catch (Exception error) {
            return false;
        }
    }

    private boolean isLiteralLoopback(String host) {
        String unwrapped = host.startsWith("[") && host.endsWith("]")
                ? host.substring(1, host.length() - 1) : host;
        if (unwrapped.contains(":")) {
            try {
                return InetAddress.getByName(unwrapped).isLoopbackAddress();
            } catch (Exception error) {
                return false;
            }
        }
        String[] parts = unwrapped.split("\\.", -1);
        if (parts.length != 4) {
            return false;
        }
        try {
            int first = Integer.parseInt(parts[0]);
            for (String part : parts) {
                if (part.isEmpty() || part.length() > 1 && part.startsWith("0")) return false;
                int value = Integer.parseInt(part);
                if (value < 0 || value > 255) return false;
            }
            return first == 127;
        } catch (NumberFormatException error) {
            return false;
        }
    }

    private URI safeUri(String value) {
        URI uri = URI.create(Objects.requireNonNull(value, "value"));
        if (!uri.isAbsolute() || uri.getHost() == null || uri.getUserInfo() != null
                || !("http".equalsIgnoreCase(uri.getScheme())
                || "https".equalsIgnoreCase(uri.getScheme()))) {
            throw rejected("J4_LOCAL_URI_INVALID");
        }
        return uri;
    }

    private String normalized(String host) {
        String value = Objects.requireNonNull(host, "host").strip().toLowerCase(Locale.ROOT);
        if (value.startsWith("[") && value.endsWith("]")) {
            return value;
        }
        return IDN.toASCII(value, IDN.USE_STD3_ASCII_RULES);
    }

    private IllegalArgumentException rejected(String code) {
        return new IllegalArgumentException(code);
    }

    public record ValidatedOrigins(List<AllowedOrigin> origins, List<String> testHosts) {
        public ValidatedOrigins {
            origins = List.copyOf(origins);
            testHosts = List.copyOf(testHosts);
        }
    }
}
