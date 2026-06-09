package com.svedentsov.qa.agent.finops.domain;

import com.svedentsov.qa.agent.finops.model.LlmUsageLog;
import com.svedentsov.qa.shared.llm.model.LlmResponse;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Slf4j
@Service
@RequiredArgsConstructor
public class LlmUsageTracker {

    private static final String SYSTEM_ACTOR = "system";

    private final LlmUsageLogRepository usageLogRepository;
    private final SecurityContextAccessor securityContextAccessor;

    @Transactional
    public Mono<Void> trackUsage(String modelName, LlmResponse response) {
        Usage usage = response.usage();
        if (usage == null) {
            log.warn("Не удалось записать использование для модели {}, так как метаданные Usage отсутствуют.", modelName);
            return Mono.empty();
        }
        return securityContextAccessor.getCurrentUsername()
                .onErrorReturn(SYSTEM_ACTOR)
                .flatMap(username -> {
                    LlmUsageLog logEntry = LlmUsageLog.builder()
                            .username(username)
                            .modelName(modelName)
                            .promptTokens((long) usage.getPromptTokens())
                            .completionTokens((long) usage.getCompletionTokens())
                            .totalTokens((long) usage.getTotalTokens())
                            .build();

                    return usageLogRepository.save(logEntry)
                            .doOnSuccess(saved -> log.debug(
                                    "Записано использование LLM для пользователя '{}': {} токенов.",
                                    username,
                                    saved.getTotalTokens()))
                            .then();
                });
    }
}
