package com.svedentsov.rag.evaluation.domain;

import com.svedentsov.rag.evaluation.model.EvaluationHistory;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface EvaluationHistoryRepository extends ReactiveCrudRepository<EvaluationHistory, UUID> {

    Flux<EvaluationHistory> findAllBy(Pageable pageable);
}
