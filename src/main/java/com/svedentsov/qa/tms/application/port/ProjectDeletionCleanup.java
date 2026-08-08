package com.svedentsov.qa.tms.application.port;

import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Deletes storage owned by a project after its database aggregate was removed.
 */
public interface ProjectDeletionCleanup {

    Mono<Void> deleteProjectStorage(UUID projectId);
}
