package com.svedentsov.qa.iam.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record UpdateRolePermissionsRequest(
        Set<@Size(max = 100) String> permissions,
        @Min(0) long version,
        @Size(max = 500) String reason
) {
    public UpdateRolePermissionsRequest {
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
    }
}
