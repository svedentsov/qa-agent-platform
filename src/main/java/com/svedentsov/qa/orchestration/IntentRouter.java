package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.agent.routing.RouterAgentService;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Описывает вложенный компонент Intent Router, используемый в контуре универсального агентского workflow.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntentRouter {

    private final RouterAgentService routerAgentService;

    public Mono<QueryIntent> determineIntent(UniversalRequest request) {
        return routerAgentService.route(request.query());
    }
}
