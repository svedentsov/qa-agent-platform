package com.svedentsov.qa.monitoring.AuditLoggingService;

import com.svedentsov.qa.monitoring.domain.RagAuditLogRepository;
import com.svedentsov.qa.monitoring.model.RagAuditLog;
import com.svedentsov.qa.rag.domain.model.QueryFormationStep;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.shared.exception.ProcessingException;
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

    /**
     * Writes an audit row for a project that was resolved by an already-authorized server
     * boundary. The project is deliberately explicit so callers cannot silently reuse a
     * browser-provided or guessed scope.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Mono<Void> logInteraction(
            UUID projectId,
            String requestId,
            UUID taskId,
            UUID sessionId,
            String originalQuery,
            List<SourceCitation> sourceCitations,
            String finalPrompt,
            String llmAnswer,
            List<QueryFormationStep> queryFormationHistory
    ) {
        if (projectId == null) {
            return Mono.error(new ProcessingException("RAG_AUDIT_PROJECT_SCOPE_REQUIRED"));
        }
        String username = "anonymous";

        RagAuditLog auditLog = RagAuditLog.builder()
                .requestId(requestId)
                .projectId(projectId)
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
