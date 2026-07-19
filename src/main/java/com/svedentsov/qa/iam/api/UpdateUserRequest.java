package com.svedentsov.qa.iam.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateUserRequest(
        @NotBlank @Size(max = 200) String displayName,
        @Email @Size(max = 320) String email,
        @NotNull UserStatus status,
        @Min(0) long version,
        @Size(max = 500) String reason
) {
    public enum UserStatus {
        ACTIVE,
        DISABLED,
        LOCKED
    }
}
