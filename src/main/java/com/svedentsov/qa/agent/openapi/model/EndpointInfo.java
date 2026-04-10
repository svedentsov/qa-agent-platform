package com.svedentsov.qa.agent.openapi.model;

import org.springframework.http.HttpMethod;

public record EndpointInfo(
        String path,
        HttpMethod method
) {
}
