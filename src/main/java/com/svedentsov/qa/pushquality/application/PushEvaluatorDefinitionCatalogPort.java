package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .StoredEvaluatorDefinition;
import reactor.core.publisher.Flux;

import java.util.UUID;

/** Read-only projection used to merge project definitions into the catalog. */
@FunctionalInterface
public interface PushEvaluatorDefinitionCatalogPort {

    Flux<StoredEvaluatorDefinition> findAll(UUID projectId);
}
