package com.example.ragollama.monitoring.domain;

import com.example.ragollama.monitoring.model.FeedbackLog;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Реактивный репозиторий для FeedbackLog.
 */
@Repository
public interface FeedbackLogRepository extends ReactiveCrudRepository<FeedbackLog, UUID> {
    /**
     * Находит запись обратной связи по идентификатору исходного запроса.
     *
     * @param requestId ID запроса (из X-Request-ID).
     * @return Mono с найденной записью или пустой Mono.
     */
    Mono<FeedbackLog> findByRequestId(String requestId);
}
