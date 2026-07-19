package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.assistant.contract.AssistantPromptUsage;
import com.svedentsov.qa.prompt.application.service.PromptUserResolver;
import com.svedentsov.qa.prompt.application.service.UserPromptService;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Records prompt usage after, and only after, acceptance has inserted a new durable USER turn. */
@Service
class PromptUsageRecorder {

    private final UserPromptService userPromptService;
    private final PromptUserResolver promptUserResolver;

    public PromptUsageRecorder(
            UserPromptService userPromptService,
            PromptUserResolver promptUserResolver
    ) {
        this.userPromptService = Objects.requireNonNull(userPromptService, "userPromptService");
        this.promptUserResolver = Objects.requireNonNull(promptUserResolver, "promptUserResolver");
    }

    /**
     * Records each non-null prompt identifier once. Callers must invoke this publisher only from
     * the new-insert branch of turn acceptance, never from an idempotent retry path.
     */
    public Mono<Void> recordForNewTurn(List<AssistantPromptUsage> promptUsages) {
        if (promptUsages == null || promptUsages.isEmpty()) {
            return Mono.empty();
        }
        List<UUID> promptIds = promptUsages.stream()
                .filter(Objects::nonNull)
                .map(AssistantPromptUsage::promptId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (promptIds.isEmpty()) {
            return Mono.empty();
        }
        return Mono.defer(promptUserResolver::resolve)
                .flatMapMany(userId -> Flux.fromIterable(promptIds)
                        .concatMap(promptId -> userPromptService.incrementUsage(promptId, userId)))
                .then();
    }
}
