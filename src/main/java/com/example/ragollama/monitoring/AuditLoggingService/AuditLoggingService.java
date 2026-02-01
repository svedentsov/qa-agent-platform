package com.example.ragollama.monitoring.AuditLoggingService;

import com.example.ragollama.monitoring.domain.RagAuditLogRepository;
import com.example.ragollama.monitoring.model.RagAuditLog;
import com.example.ragollama.rag.domain.model.QueryFormationStep;
import com.example.ragollama.rag.domain.model.SourceCitation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditLoggingService {

    private final RagAuditLogRepository auditLogRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Mono<Void> logInteraction(
            String requestId,
            UUID taskId,
            UUID sessionId,
            String originalQuery,
            List<SourceCitation> sourceCitations,
            String finalPrompt,
            String llmAnswer,
            List<QueryFormationStep> queryFormationHistory
    ) {
        String username = "anonymous";

        RagAuditLog auditLog = RagAuditLog.builder()
                .requestId(requestId)
                .taskId(taskId)
                .sessionId(sessionId)
                .username(username)
                .originalQuery(originalQuery)
                .sourceCitations(sourceCitations)
                .finalPrompt(finalPrompt)
                .llmAnswer(llmAnswer)
                .queryFormationHistory(queryFormationHistory)
                .build();

        return auditLogRepository.save(auditLog)
                .doOnSuccess(saved -> log.debug("Аудиторская запись для requestId {} успешно сохранена.", requestId))
                .doOnError(e -> log.error("Не удалось сохранить аудиторскую запись для requestId {}: {}", requestId, e.getMessage(), e))
                .then();
    }
}
