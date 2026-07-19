package com.svedentsov.qa.iam.domain;

import java.util.UUID;

public record StoredPermissionGrant(
        String permissionCode,
        PermissionProvenance.Source source,
        UUID sourceId,
        String sourceCode
) {
}
