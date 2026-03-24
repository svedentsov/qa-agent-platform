package com.svedentsov.rag.agent.review;

import com.svedentsov.rag.agent.AgentOrchestratorService;
import com.svedentsov.rag.agent.dynamic.ExecutionState;
import com.svedentsov.rag.agent.dynamic.ExecutionStateRepository;
import com.svedentsov.rag.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewService {

    private final ExecutionStateRepository executionStateRepository;
    private final AgentOrchestratorService orchestratorService;

    public Mono<Void> approve(UUID executionId) {
        log.info("Выполнение {} утверждено пользователем. Запуск возобновления...", executionId);
        return orchestratorService.resumeExecution(executionId);
    }

    @Transactional
    public Mono<Void> reject(UUID executionId) {
        return findAndValidateState(executionId)
                .doOnNext(state -> log.warn("Выполнение {} отклонено пользователем. Завершение работы.", executionId))
                .flatMap(state -> {
                    state.setStatus(ExecutionState.Status.FAILED);
                    return executionStateRepository.save(state);
                })
                .then();
    }

    private Mono<ExecutionState> findAndValidateState(UUID executionId) {
        return executionStateRepository.findById(executionId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Выполнение с ID " + executionId + " не найдено.")))
                .handle((state, sink) -> {
                    if (state.getStatus() != ExecutionState.Status.PENDING_APPROVAL) {
                        sink.error(new IllegalStateException("Выполнение " + executionId + " не ожидает утверждения. Текущий статус: " + state.getStatus()));
                    } else {
                        sink.next(state);
                    }
                });
    }
}
