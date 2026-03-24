package com.svedentsov.rag.orchestration;

import com.svedentsov.rag.agent.routing.QueryIntent;
import com.svedentsov.rag.agent.routing.RouterAgentService;
import com.svedentsov.rag.orchestration.dto.UniversalRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Slf4j
@Service
@RequiredArgsConstructor
public class IntentRouter {

    private final RouterAgentService routerAgentService;

    public Mono<QueryIntent> determineIntent(UniversalRequest request) {
        return routerAgentService.route(request);
    }
}
