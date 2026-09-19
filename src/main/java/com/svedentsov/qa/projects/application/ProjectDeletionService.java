package com.svedentsov.qa.projects.application;

import reactor.core.publisher.Mono;

import java.util.UUID;

/** Transactional hard-delete boundary. Archive remains the normal lifecycle action. */
public interface ProjectDeletionService {

    Mono<Void> deleteIfUnused(UUID projectId);
}
