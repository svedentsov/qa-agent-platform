package com.svedentsov.qa.iam.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Single fenced revoke of an active durable project membership. */
public record RevokeProjectMembershipRequest(
        @Min(1) long revision,
        @NotBlank @Size(max = 500) String reason
) {
}
