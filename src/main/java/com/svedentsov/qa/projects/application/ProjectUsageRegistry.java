package com.svedentsov.qa.projects.application;

import reactor.core.publisher.Mono;

import java.util.UUID;

/** Read-only project usage boundary used by detail and safe-delete workflows. */
public interface ProjectUsageRegistry {

    Mono<ProjectUsageSnapshot> summarize(UUID projectId);
}
