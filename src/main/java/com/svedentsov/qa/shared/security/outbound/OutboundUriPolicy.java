package com.svedentsov.qa.shared.security.outbound;

import com.svedentsov.qa.shared.security.SecurityBoundaryMetrics;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.net.IDN;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Fail-closed policy for user-controlled outbound HTTP destinations.
 *
 * <p>The exact host allowlist is the primary rebinding boundary. DNS resolution is additionally
 * checked before each request so a trusted hostname cannot currently resolve to a non-public
 * address. Automatic redirects are disabled at the shared HTTP client and explicit pagination
 * redirects must remain on the validated origin.</p>
 */
@Component
public class OutboundUriPolicy {

    private static final String HTTPS = "https";

    private final Set<String> allowedHosts;
    private final Set<Integer> allowedPorts;
    private final HostResolver resolver;
    private final SecurityBoundaryMetrics metrics;

    @Autowired
    public OutboundUriPolicy(
            @Value("${app.security.outbound.allowed-hosts:}") String allowedHosts,
            @Value("${app.security.outbound.allowed-ports:443}") String allowedPorts,
            SecurityBoundaryMetrics metrics
    ) {
        this(allowedHosts, allowedPorts, InetAddress::getAllByName, metrics);
    }

    OutboundUriPolicy(String allowedHosts, String allowedPorts, HostResolver resolver) {
        this(allowedHosts, allowedPorts, resolver, null);
    }

    private OutboundUriPolicy(
            String allowedHosts,
            String allowedPorts,
            HostResolver resolver,
            SecurityBoundaryMetrics metrics
    ) {
        this.allowedHosts = parseHosts(allowedHosts);
        this.allowedPorts = parsePorts(allowedPorts);
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.metrics = metrics;
    }

    public Mono<URI> requireAllowed(String rawUrl, String purpose) {
        return Mono.fromCallable(() -> validate(rawUrl, purpose))
                .subscribeOn(Schedulers.boundedElastic());
    }

    public URI requireSameOrigin(URI validatedBase, String reference, String purpose) {
        if (validatedBase == null) {
            throw rejected(purpose, "missing validated base URI");
        }
        String candidate = reference == null ? "" : reference.trim();
        if (candidate.isBlank() || candidate.contains("\r") || candidate.contains("\n")) {
            throw rejected(purpose, "invalid redirect reference");
        }
        URI resolved;
        try {
            resolved = validatedBase.resolve(new URI(candidate)).normalize();
        } catch (URISyntaxException error) {
            throw rejected(purpose, "invalid redirect URI");
        }
        if (resolved.getUserInfo() != null
                || resolved.getFragment() != null
                || !HTTPS.equalsIgnoreCase(resolved.getScheme())
                || !normalizeHost(validatedBase.getHost()).equals(normalizeHost(resolved.getHost()))
                || effectivePort(validatedBase) != effectivePort(resolved)) {
            throw rejected(purpose, "cross-origin redirect is forbidden");
        }
        return resolved;
    }

    private URI validate(String rawUrl, String purpose) throws UnknownHostException {
        String candidate = rawUrl == null ? "" : rawUrl.trim();
        if (candidate.isBlank() || candidate.contains("\r") || candidate.contains("\n")) {
            throw rejected(purpose, "URL is required");
        }

        URI uri;
        try {
            uri = new URI(candidate).normalize();
        } catch (URISyntaxException error) {
            throw rejected(purpose, "invalid URI");
        }

        if (!uri.isAbsolute() || !HTTPS.equalsIgnoreCase(uri.getScheme())) {
            throw rejected(purpose, "only HTTPS destinations are allowed");
        }
        if (uri.getUserInfo() != null || uri.getFragment() != null || uri.getRawQuery() != null) {
            throw rejected(purpose, "userinfo, query and fragment are forbidden in a base URL");
        }

        String host = normalizeHost(uri.getHost());
        if (host.isBlank() || isIpLiteral(host)) {
            throw rejected(purpose, "a trusted DNS hostname is required");
        }
        if (allowedHosts.isEmpty() || !allowedHosts.contains(host)) {
            throw rejected(purpose, "destination host is not allowlisted");
        }

        int port = effectivePort(uri);
        if (!allowedPorts.contains(port)) {
            throw rejected(purpose, "destination port is not allowlisted");
        }

        InetAddress[] addresses = resolver.resolve(host);
        if (addresses == null || addresses.length == 0) {
            throw rejected(purpose, "destination host did not resolve");
        }
        if (Arrays.stream(addresses).anyMatch(this::isNonPublic)) {
            throw rejected(purpose, "destination resolved to a non-public address");
        }

        try {
            return new URI(
                    HTTPS,
                    null,
                    host,
                    port == 443 ? -1 : port,
                    normalizedPath(uri.getRawPath()),
                    null,
                    null
            );
        } catch (URISyntaxException error) {
            throw rejected(purpose, "destination could not be normalized");
        }
    }

    private String normalizedPath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return null;
        }
        return rawPath;
    }

    private boolean isNonPublic(InetAddress address) {
        if (address == null
                || address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = Byte.toUnsignedInt(bytes[0]);
            int second = Byte.toUnsignedInt(bytes[1]);
            int third = Byte.toUnsignedInt(bytes[2]);
            return first == 0
                    || first == 10
                    || first == 127
                    || (first == 100 && second >= 64 && second <= 127)
                    || (first == 169 && second == 254)
                    || (first == 172 && second >= 16 && second <= 31)
                    || (first == 192 && second == 0 && third == 0)
                    || (first == 192 && second == 0 && third == 2)
                    || (first == 192 && second == 168)
                    || (first == 198 && (second == 18 || second == 19))
                    || (first == 198 && second == 51 && third == 100)
                    || (first == 203 && second == 0 && third == 113)
                    || first >= 224;
        }
        if (bytes.length == 16) {
            int first = Byte.toUnsignedInt(bytes[0]);
            int second = Byte.toUnsignedInt(bytes[1]);
            boolean uniqueLocal = (first & 0xFE) == 0xFC;
            boolean documentation = first == 0x20 && second == 0x01
                    && Byte.toUnsignedInt(bytes[2]) == 0x0D
                    && Byte.toUnsignedInt(bytes[3]) == 0xB8;
            return uniqueLocal || documentation;
        }
        return true;
    }

    private static Set<String> parseHosts(String raw) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        for (String value : split(raw)) {
            String normalized = normalizeHost(value);
            if (normalized.isBlank() || normalized.contains("*") || isIpLiteral(normalized)) {
                throw new IllegalArgumentException("Outbound host allowlist contains an invalid hostname");
            }
            values.add(normalized);
        }
        return Set.copyOf(values);
    }

    private static Set<Integer> parsePorts(String raw) {
        LinkedHashSet<Integer> values = new LinkedHashSet<>();
        for (String value : split(raw == null || raw.isBlank() ? "443" : raw)) {
            int port;
            try {
                port = Integer.parseInt(value);
            } catch (NumberFormatException error) {
                throw new IllegalArgumentException("Outbound port allowlist contains a non-numeric port", error);
            }
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("Outbound port allowlist contains an invalid port");
            }
            values.add(port);
        }
        return Set.copyOf(values);
    }

    private static String[] split(String raw) {
        if (raw == null || raw.isBlank()) {
            return new String[0];
        }
        return raw.trim().split("[,;\\s]+");
    }

    private static String normalizeHost(String host) {
        if (host == null || host.isBlank()) {
            return "";
        }
        String value = host.trim();
        while (value.endsWith(".")) {
            value = value.substring(0, value.length() - 1);
        }
        try {
            return IDN.toASCII(value, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException error) {
            return "";
        }
    }

    private static boolean isIpLiteral(String host) {
        return host.contains(":")
                || host.matches("^[0-9.]+$")
                || host.matches("(?i)^0x[0-9a-f]+$");
    }

    private static int effectivePort(URI uri) {
        return uri.getPort() == -1 ? 443 : uri.getPort();
    }

    private IllegalArgumentException rejected(String purpose, String reason) {
        if (metrics != null) {
            metrics.outboundRejected(reason);
        }
        String scope = purpose == null || purpose.isBlank() ? "outbound request" : purpose.trim();
        return new IllegalArgumentException(scope + " rejected by outbound URI policy: " + reason);
    }

    @FunctionalInterface
    interface HostResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }
}
