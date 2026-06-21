package com.svedentsov.qa.agent.builder.api.dto;

import jakarta.validation.constraints.Size;

public record CustomAgentTestMessage(
        @Size(max = 16) String role,
        @Size(max = 4000) String text
) {
}
