package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import reactor.core.publisher.Mono;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;

/**
 * Единственная граница будущего изолированного браузера. Реализация обязана применять переданную
 * политику на своей стороне; этот пакет не содержит Selenium, Playwright или управление браузером.
 */
public interface ExploratoryBrowserPort {
    Mono<BrowserSessionClaim> open(OpenSessionRequest request);

    Mono<BrowserActionClaim> perform(PerformActionRequest request);

    Mono<BrowserSessionClosedClaim> close(CloseSessionRequest request);
}
