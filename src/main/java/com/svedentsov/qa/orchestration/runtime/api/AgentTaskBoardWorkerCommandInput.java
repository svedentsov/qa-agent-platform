package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRequestInputValues;
import com.svedentsov.qa.shared.security.RequestIdentity;
import reactor.util.context.ContextView;

import java.time.Duration;
import java.util.Map;

/**
 * Нормализованный вход команды исполнителя API доски задач.
 */
final class AgentTaskBoardWorkerCommandInput {

    private static final String DEFAULT_WORKER_ID = "исполнитель-агентского-режима";
    private static final Duration DEFAULT_LEASE_TTL = Duration.ofMinutes(5);
    private static final long MAX_LEASE_TTL_SECONDS = 86_400;

    private final AgentTaskBoardApiDtos.WorkerCommand command;

    private AgentTaskBoardWorkerCommandInput(AgentTaskBoardApiDtos.WorkerCommand command) {
        this.command = command;
    }

    static AgentTaskBoardWorkerCommandInput from(AgentTaskBoardApiDtos.WorkerCommand command) {
        return new AgentTaskBoardWorkerCommandInput(command);
    }

    String workerId() {
        return AgentRuntimeRedactor.redactText(AgentRuntimeRequestInputValues.firstNonBlank(command == null ? null : command.workerId(), DEFAULT_WORKER_ID));
    }

    String workerId(ContextView contextView) {
        if (contextView != null && contextView.hasKey(RequestIdentity.CONTEXT_KEY)) {
            RequestIdentity identity = contextView.get(RequestIdentity.CONTEXT_KEY);
            if (identity.trustedForWorkflow()) {
                return AgentRuntimeRedactor.redactText(AgentRuntimeRequestInputValues.firstNonBlank(
                        identity.userId(),
                        identity.username(),
                        DEFAULT_WORKER_ID
                ));
            }
        }
        return workerId();
    }

    Duration leaseTtl() {
        Long seconds = command == null ? null : command.leaseTtlSeconds();
        if (seconds == null || seconds <= 0) {
            return DEFAULT_LEASE_TTL;
        }
        return Duration.ofSeconds(Math.min(seconds, MAX_LEASE_TTL_SECONDS));
    }

    Long fencingToken() {
        Long token = command == null ? null : command.fencingToken();
        if (token == null || token <= 0) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST,
                    "Для worker-команды нужен положительный fencingToken из ответа claim."
            );
        }
        return token;
    }

    String reasonOr(String defaultReason) {
        return AgentRuntimeRedactor.redactText(AgentRuntimeRequestInputValues.firstNonBlank(command == null ? null : command.reason(), defaultReason));
    }

    Map<String, Object> resultPayload(String defaultMessage) {
        return AgentTaskBoardWorkerResultPayload.fromCommand(command, defaultMessage);
    }
}
