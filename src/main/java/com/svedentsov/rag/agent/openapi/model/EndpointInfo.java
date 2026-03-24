package com.svedentsov.rag.agent.openapi.model;

import org.springframework.http.HttpMethod;

public record EndpointInfo(
        String path,
        HttpMethod method
) {
}
