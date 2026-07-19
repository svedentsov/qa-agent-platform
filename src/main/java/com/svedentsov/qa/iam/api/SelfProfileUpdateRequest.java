package com.svedentsov.qa.iam.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SelfProfileUpdateRequest(
        @NotBlank @Size(max = 200) String displayName
) {
}
