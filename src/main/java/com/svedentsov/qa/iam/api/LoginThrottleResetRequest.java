package com.svedentsov.qa.iam.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginThrottleResetRequest(
        @NotBlank @Size(max = 254) String username,
        @NotBlank @Size(max = 500) String reason
) {
}
