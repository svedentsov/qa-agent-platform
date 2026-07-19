package com.svedentsov.qa.shared.security.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReauthenticationRequest(
        @NotBlank @Size(max = 256) String password
) {
}
