package com.example.ragollama.orchestration;

import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.agent.routing.RouterAgentService;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Сервис-маршрутизатор, отвечающий за определение намерения пользователя.
 * Теперь это stateless-классификатор, который только определяет интент.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntentRouter {

    private final RouterAgentService routerAgentService;

    /**
     * Определяет намерение пользователя на основе его запроса.
     *
     * @param request Универсальный запрос.
     * @return Mono с определенным намерением.
     */
    public Mono<QueryIntent> determineIntent(UniversalRequest request) {
        return routerAgentService.route(request);
    }
}
