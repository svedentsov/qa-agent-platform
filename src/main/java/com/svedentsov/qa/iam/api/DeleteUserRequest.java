package com.svedentsov.qa.iam.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DeleteUserRequest(
        @Min(0) long version,
        @NotBlank @Size(max = 500) String reason
) {
}
