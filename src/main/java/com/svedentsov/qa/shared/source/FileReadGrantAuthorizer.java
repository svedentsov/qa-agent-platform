package com.svedentsov.qa.shared.source;

import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Neutral authorization boundary for reads of legacy file metadata.
 *
 * <p>Web adapters depend on this contract rather than on the orchestration implementation.</p>
 */
public interface FileReadGrantAuthorizer {

    Mono<Boolean> canReadFile(UUID fileId, String userId);
}
