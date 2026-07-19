package com.svedentsov.qa.orchestration.runtime.workspace.route;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

/**
 * Останавливает запуск приложения, если хотя бы один встроенный маршрут неполон или противоречив.
 */
@Component
public final class WorkspaceRouteStartupValidator implements InitializingBean {
    private final WorkspaceRouteCatalog catalog;
    private final WorkspaceRouteDefinitionValidator validator;

    public WorkspaceRouteStartupValidator(
        WorkspaceRouteCatalog catalog,
        WorkspaceRouteDefinitionValidator validator
    ) {
        this.catalog = catalog;
        this.validator = validator;
    }

    @Override
    public void afterPropertiesSet() {
        validator.validateCatalog(catalog.providers());
    }
}
