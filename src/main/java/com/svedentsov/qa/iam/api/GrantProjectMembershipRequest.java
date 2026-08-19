package com.svedentsov.qa.iam.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Idempotent project-membership grant payload; target user is path-bound. */
public record GrantProjectMembershipRequest(
        @NotBlank @Size(max = 500) String reason
) {
}
