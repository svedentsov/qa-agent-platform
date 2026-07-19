package com.svedentsov.qa.audit.config;

import reactor.core.publisher.Mono;

/** Read-only port used by the production startup gate after Flyway completes. */
@FunctionalInterface
public interface AuditDatabasePrivilegeProbe {

    Mono<AuditDatabasePrivilegeAssessment> assess();
}
