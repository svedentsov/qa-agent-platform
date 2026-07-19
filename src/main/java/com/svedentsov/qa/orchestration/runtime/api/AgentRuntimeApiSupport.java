package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRequestInputValues;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

import java.util.UUID;

/**
 * Общие нормализаторы HTTP-слоя агентского runtime.
 */
final class AgentRuntimeApiSupport {

    private AgentRuntimeApiSupport() {
    }

    static Mono<AgentRuntimeIsolationEnvelope> isolationEnvelope(UUID sessionId) {
        return Mono.deferContextual(contextView -> {
            RequestIdentity identity = contextView.hasKey(RequestIdentity.CONTEXT_KEY)
                    ? contextView.get(RequestIdentity.CONTEXT_KEY)
                    : null;
            UniversalRequest request = new UniversalRequest(
                    null,
                    sessionId,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    InteractionMode.AGENT
            );
            return Mono.just(AgentRuntimeIsolationEnvelope.from(request, identity));
        });
    }

    static String actor(String actorUserId, String actor, ContextView contextView) {
        return AgentRuntimeRequestInputValues.firstNonBlank(
                contextView.hasKey(RequestIdentity.CONTEXT_KEY)
                        ? contextView.<RequestIdentity>get(RequestIdentity.CONTEXT_KEY).userId()
                        : null,
                contextView.hasKey(RequestIdentity.CONTEXT_KEY)
                        ? contextView.<RequestIdentity>get(RequestIdentity.CONTEXT_KEY).username()
                        : null,
                actorUserId,
                actor,
                "agent-runtime-user"
        );
    }

    static String authenticatedActor(ContextView contextView) {
        if (contextView == null || !contextView.hasKey(RequestIdentity.CONTEXT_KEY)) {
            throw new AccessDeniedException("Authenticated agent-runtime reviewer is required.");
        }
        RequestIdentity identity = contextView.get(RequestIdentity.CONTEXT_KEY);
        String actor = AgentRuntimeRequestInputValues.firstNonBlank(
                identity.userId(),
                identity.username()
        );
        if (actor == null || actor.isBlank()) {
            throw new AccessDeniedException("Authenticated agent-runtime reviewer is required.");
        }
        return actor;
    }

    static String humanReadableRuntimePreview(String value) {
        String preview = AgentRuntimeRedactor.redactText(AgentRuntimeRequestInputValues.firstNonBlank(value));
        int taskIndex = preview.indexOf("Задача:");
        if (taskIndex >= 0) {
            preview = preview.substring(taskIndex + "Задача:".length()).trim();
        }
        preview = preview
                .replaceFirst("(?is)^\\s*(?:use|используй)\\s+delegate\\s+task\\s+target\\s+[\\w.-]+\\s*", "")
                .replaceFirst("(?is)^\\s*(?:background\\s+child\\s+result\\s+reentry|background\\s+result|late\\s+result|result\\s+re-?entry|async\\s+delegate)\\s*[.;:]?\\s*", "")
                .replaceAll("(?i)\\bdelegate\\s+task\\b", "делегированная задача")
                .replaceAll("(?i)\\bbackground\\s+child\\b", "фоновая дочерняя задача")
                .replaceAll("(?i)\\bbackground\\s+result\\b", "фоновый результат")
                .replaceAll("(?i)\\blate\\s+result\\b", "поздний результат")
                .replaceAll("(?i)\\bresult\\s+re-?entry\\b", "возврат результата")
                .replaceAll("(?i)\\bread-only\\b", "только для чтения")
                .replaceAll("(?i)\\bhandle\\b", "идентификатор")
                .replaceAll("(?i)\\btarget\\s+[\\w.-]+\\b", "цель")
                .replaceAll("\\s+", " ")
                .trim();
        return AgentRuntimeRequestInputValues.firstNonBlank(preview, "-");
    }
}
