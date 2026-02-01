package com.example.ragollama.agent.dynamic;

import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface ExecutionStateRepository extends R2dbcRepository<ExecutionState, UUID> {
}
