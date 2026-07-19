package com.svedentsov.qa.iam.domain;

import java.util.UUID;

public record IamRoleGrant(
        UUID id,
        String code,
        String name,
        boolean system,
        boolean editable,
        long securityVersion
) {

    public String authority() {
        return "ROLE_" + code;
    }
}
