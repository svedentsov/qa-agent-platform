package com.svedentsov.qa.iam.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.Set;
import java.util.UUID;

public record UpdateUserAccessRequest(
        @NotEmpty Set<UUID> roleIds,
        Set<@Size(max = 100) String> directPermissions,
        @Min(0) long version,
        @Size(max = 500) String reason,
        boolean confirmed
) {
    public UpdateUserAccessRequest {
        roleIds = roleIds == null ? Set.of() : Set.copyOf(roleIds);
        directPermissions = directPermissions == null ? Set.of() : Set.copyOf(directPermissions);
    }
}
