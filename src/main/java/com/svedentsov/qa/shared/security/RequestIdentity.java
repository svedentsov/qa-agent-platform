package com.svedentsov.qa.shared.security;

import org.springframework.http.HttpHeaders;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public record RequestIdentity(
        String username,
        String userId,
        List<String> roles,
        List<String> permissions
) {

    public static final Class<RequestIdentity> CONTEXT_KEY = RequestIdentity.class;

    private static final String USER_NAME_HEADER = "X-User-Name";
    private static final String USER_ID_HEADER = "X-User-Id";
    private static final String USER_ROLES_HEADER = "X-User-Roles";
    private static final String USER_ROLE_HEADER = "X-User-Role";
    private static final String USER_PERMISSIONS_HEADER = "X-User-Permissions";
    private static final String USER_PERMISSION_HEADER = "X-User-Permission";
    private static final String AGENTOPS_PERMISSIONS_HEADER = "X-AgentOps-Permissions";

    public RequestIdentity {
        username = hasText(username) ? username.trim() : null;
        userId = hasText(userId) ? userId.trim() : username;
        roles = List.copyOf(roles == null ? List.of() : roles);
        permissions = List.copyOf(permissions == null ? List.of() : permissions);
    }

    public static RequestIdentity fromHeaders(HttpHeaders headers, String defaultUsername) {
        return fromHeaders(headers, defaultUsername, List.of());
    }

    public static RequestIdentity fromHeaders(HttpHeaders headers, String defaultUsername, List<String> fallbackPermissions) {
        String username = firstText(
                firstHeader(headers, USER_NAME_HEADER),
                firstHeader(headers, USER_ID_HEADER),
                defaultUsername
        );
        String userId = firstText(firstHeader(headers, USER_ID_HEADER), username);
        List<String> rawRoles = headerValues(headers, USER_ROLES_HEADER, USER_ROLE_HEADER);
        List<String> rawPermissions = headerValues(headers, USER_PERMISSIONS_HEADER, USER_PERMISSION_HEADER, AGENTOPS_PERMISSIONS_HEADER);
        List<String> effectivePermissions = split(rawPermissions).isEmpty()
                ? (fallbackPermissions == null ? List.of() : fallbackPermissions)
                : rawPermissions;
        return new RequestIdentity(
                username,
                userId,
                normalizeRoles(rawRoles),
                normalizePermissions(effectivePermissions)
        );
    }

    public List<String> authorities() {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        values.addAll(roles);
        values.addAll(permissions);
        return List.copyOf(values);
    }

    private static List<String> normalizeRoles(List<String> values) {
        return split(values).stream()
                .map(value -> value.toUpperCase(Locale.ROOT))
                .map(value -> value.startsWith("ROLE_") || value.startsWith("AGENTOPS_") ? value : "ROLE_" + value)
                .distinct()
                .toList();
    }

    private static List<String> normalizePermissions(List<String> values) {
        return split(values).stream()
                .map(value -> value.toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
    }

    private static List<String> split(List<String> values) {
        Set<String> result = new LinkedHashSet<>();
        for (String value : values) {
            if (!hasText(value)) {
                continue;
            }
            for (String part : value.split("[,;\\s]+")) {
                if (hasText(part)) {
                    result.add(part.trim());
                }
            }
        }
        return new ArrayList<>(result);
    }

    private static List<String> headerValues(HttpHeaders headers, String... names) {
        List<String> values = new ArrayList<>();
        if (headers == null) {
            return values;
        }
        for (String name : names) {
            values.addAll(headers.getOrEmpty(name));
        }
        return values;
    }

    private static String firstHeader(HttpHeaders headers, String name) {
        return headers == null ? null : headers.getFirst(name);
    }

    private static String firstText(String... values) {
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
