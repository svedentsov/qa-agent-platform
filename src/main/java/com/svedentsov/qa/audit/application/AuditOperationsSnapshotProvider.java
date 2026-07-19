package com.svedentsov.qa.audit.application;

import reactor.core.publisher.Mono;

public interface AuditOperationsSnapshotProvider {

    Mono<AuditOperationsSnapshot> snapshot();
}
