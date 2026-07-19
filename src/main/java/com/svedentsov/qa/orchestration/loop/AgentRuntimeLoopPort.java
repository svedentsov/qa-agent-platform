package com.svedentsov.qa.orchestration.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeRecoverySnapshot;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Общая граница запуска нового цикла и продолжения сохранённого выполнения. */
public interface AgentRuntimeLoopPort {

    Mono<AgentRuntimeResult> run(
            AgentRuntimeState initialState,
            UUID taskId,
            List<Map<String, Object>> trace
    );

    Mono<AgentRuntimeResult> resume(
            AgentRuntimeRecoverySnapshot recovery,
            UUID taskId,
            List<Map<String, Object>> trace
    );
}
