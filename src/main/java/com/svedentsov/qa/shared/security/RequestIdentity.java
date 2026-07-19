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
        List<String> permissions,
        List<String> projectIds,
        List<String> tenantIds,
        TrustLevel trustLevel
) {

    public static final Class<RequestIdentity> CONTEXT_KEY = RequestIdentity.class;

    private static final String USER_NAME_HEADER = "X-User-Name";
    private static final String USER_ID_HEADER = "X-User-Id";

    public RequestIdentity {
        username = hasText(username) ? username.trim() : null;
        userId = hasText(userId) ? userId.trim() : username;
        roles = List.copyOf(roles == null ? List.of() : roles);
        permissions = List.copyOf(permissions == null ? List.of() : permissions);
        projectIds = normalizeIdentifiers(projectIds);
        tenantIds = normalizeIdentifiers(tenantIds);
        trustLevel = trustLevel == null ? TrustLevel.CLIENT_ASSERTED : trustLevel;
    }

    public RequestIdentity(String username, String userId, List<String> roles, List<String> permissions) {
        this(username, userId, roles, permissions, List.of(), List.of(), TrustLevel.SERVER_INTERNAL);
    }

    public RequestIdentity(
            String username,
            String userId,
            List<String> roles,
            List<String> permissions,
            List<String> projectIds,
            List<String> tenantIds
    ) {
        this(username, userId, roles, permissions, projectIds, tenantIds, TrustLevel.SERVER_INTERNAL);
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
        return new RequestIdentity(
                username,
                userId,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                TrustLevel.CLIENT_ASSERTED
        );
    }

    public static RequestIdentity authenticated(
            String username,
            String userId,
            List<String> roles,
            List<String> permissions,
            List<String> projectIds,
            List<String> tenantIds
    ) {
        return new RequestIdentity(
                username,
                userId,
                normalizeRoles(roles == null ? List.of() : roles),
                normalizePermissions(permissions == null ? List.of() : permissions),
                normalizeIdentifiers(projectIds == null ? List.of() : projectIds),
                normalizeIdentifiers(tenantIds == null ? List.of() : tenantIds),
                TrustLevel.AUTHENTICATED
        );
    }

    public static RequestIdentity serverFixed(
            String username,
            String userId,
            List<String> roles,
            List<String> permissions,
            List<String> projectIds,
            List<String> tenantIds
    ) {
        return new RequestIdentity(
                username,
                userId,
                normalizeRoles(roles == null ? List.of() : roles),
                normalizePermissions(permissions == null ? List.of() : permissions),
                normalizeIdentifiers(projectIds == null ? List.of() : projectIds),
                normalizeIdentifiers(tenantIds == null ? List.of() : tenantIds),
                TrustLevel.SERVER_FIXED
        );
    }

    public boolean trustedForWorkflow() {
        return trustLevel != TrustLevel.CLIENT_ASSERTED;
    }

    public enum TrustLevel {
        CLIENT_ASSERTED,
        AUTHENTICATED,
        SERVER_FIXED,
        SERVER_INTERNAL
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

    private static List<String> normalizeIdentifiers(List<String> values) {
        return split(values).stream()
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
