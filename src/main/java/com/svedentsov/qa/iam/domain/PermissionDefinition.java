package com.svedentsov.qa.iam.domain;

import java.util.Objects;
import java.util.Set;

public record PermissionDefinition(
        String code,
        String category,
        String name,
        String description,
        PermissionRiskLevel riskLevel,
        PermissionAudience audience,
        PermissionGrantPolicy grantPolicy,
        boolean directGrantAllowed,
        int displayOrder,
        boolean enabled,
        Set<String> dependencies
) {

    public PermissionDefinition {
        code = requireText(code, "code");
        category = requireText(category, "category");
        name = requireText(name, "name");
        description = Objects.requireNonNullElse(description, "").trim();
        riskLevel = Objects.requireNonNull(riskLevel, "riskLevel");
        audience = Objects.requireNonNull(audience, "audience");
        grantPolicy = Objects.requireNonNull(grantPolicy, "grantPolicy");
        dependencies = Set.copyOf(Objects.requireNonNull(dependencies, "dependencies"));
        if (!code.matches("[A-Z][A-Z0-9_]{2,99}")) {
            throw new IllegalArgumentException("Invalid permission code: " + code);
        }
        if (directGrantAllowed
                && (audience != PermissionAudience.HUMAN
                || grantPolicy != PermissionGrantPolicy.ASSIGNABLE)) {
            throw new IllegalArgumentException("Direct grant policy is unsafe for " + code);
        }
        if (dependencies.contains(code)) {
            throw new IllegalArgumentException("Permission cannot depend on itself: " + code);
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
