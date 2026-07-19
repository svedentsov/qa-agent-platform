package com.svedentsov.qa.skills.application;

import com.svedentsov.qa.assistant.contract.AssistantSkillInvocation;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Нейтральная точка расширения для выбора неизменяемой версии навыка перед выполнением.
 * Реализация может вернуть пустой результат, если для вызова нет пробного маршрута.
 */
public interface SkillRuntimeVersionSelector {

    Mono<AssistantSkillInvocation> select(SelectionRequest request);

    record SelectionRequest(
            String agentId,
            UUID runId,
            AssistantSkillInvocation defaultSkill
    ) {
        public SelectionRequest {
            runId = Objects.requireNonNull(runId, "runId");
            defaultSkill = Objects.requireNonNull(defaultSkill, "defaultSkill");
        }
    }
}
