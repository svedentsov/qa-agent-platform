package com.svedentsov.qa.projects.application;

import reactor.core.publisher.Mono;

/** SQL-backed, project-scoped read port for catalog pagination. */
public interface ProjectCatalogQueryRepository {

    Mono<ProjectCatalogQueryPage> findPage(ProjectCatalogQuery query);
}
