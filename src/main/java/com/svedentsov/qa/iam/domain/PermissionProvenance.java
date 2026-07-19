package com.svedentsov.qa.iam.domain;

import java.util.UUID;

public record PermissionProvenance(
        Source source,
        UUID sourceId,
        String sourceCode
) {

    public enum Source {
        ROLE,
        DIRECT,
        DEPENDENCY,
        ADMIN_WILDCARD
    }
}
