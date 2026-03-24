package com.svedentsov.rag.monitoring.domain;

import com.svedentsov.rag.monitoring.model.TrainingDataPair;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface TrainingDataRepository extends ReactiveCrudRepository<TrainingDataPair, UUID> {
}
