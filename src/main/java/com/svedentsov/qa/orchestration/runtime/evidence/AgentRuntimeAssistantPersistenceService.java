package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingCitation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Commits one runtime assistant message and its exact ordered Evidence Ledger links atomically. */
@Service
public class AgentRuntimeAssistantPersistenceService {

    private final ChatMessageRepository chatMessageRepository;
    private final EvidenceQueryPort evidenceQuery;
    private final CitationLinkPort citationLink;
    private final AgentRuntimeEvidenceLedgerService compatibilityLedger;
    private final TransactionalOperator transactionalOperator;
    private final AgentRuntimeTurnCommitRepository turnCommitRepository;

    public AgentRuntimeAssistantPersistenceService(
            ChatMessageRepository chatMessageRepository,
            AgentRuntimeEvidenceLedgerService evidenceLedger
    ) {
        this.chatMessageRepository = Objects.requireNonNull(chatMessageRepository, "chatMessageRepository");
        this.evidenceQuery = Objects.requireNonNull(evidenceLedger, "evidenceLedger");
        this.citationLink = null;
        this.compatibilityLedger = evidenceLedger;
        this.transactionalOperator = null;
        this.turnCommitRepository = null;
    }

    public AgentRuntimeAssistantPersistenceService(
            ChatMessageRepository chatMessageRepository,
            AgentRuntimeEvidenceLedgerService evidenceLedger,
            AgentRuntimeTurnCommitRepository turnCommitRepository
    ) {
        this.chatMessageRepository = Objects.requireNonNull(chatMessageRepository, "chatMessageRepository");
        this.evidenceQuery = Objects.requireNonNull(evidenceLedger, "evidenceLedger");
        this.citationLink = null;
        this.compatibilityLedger = evidenceLedger;
        this.turnCommitRepository = Objects.requireNonNull(turnCommitRepository, "turnCommitRepository");
        this.transactionalOperator = null;
    }

    public AgentRuntimeAssistantPersistenceService(
            ChatMessageRepository chatMessageRepository,
            AgentRuntimeEvidenceLedgerService evidenceLedger,
            ReactiveTransactionManager transactionManager
    ) {
        this.chatMessageRepository = Objects.requireNonNull(chatMessageRepository, "chatMessageRepository");
        this.evidenceQuery = Objects.requireNonNull(evidenceLedger, "evidenceLedger");
        this.citationLink = null;
        this.compatibilityLedger = evidenceLedger;
        this.turnCommitRepository = null;
        this.transactionalOperator = TransactionalOperator.create(
                Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    public AgentRuntimeAssistantPersistenceService(
            ChatMessageRepository chatMessageRepository,
            AgentRuntimeEvidenceLedgerService evidenceLedger,
            AgentRuntimeTurnCommitRepository turnCommitRepository,
            ReactiveTransactionManager transactionManager
    ) {
        this.chatMessageRepository = Objects.requireNonNull(chatMessageRepository, "chatMessageRepository");
        this.evidenceQuery = Objects.requireNonNull(evidenceLedger, "evidenceLedger");
        this.citationLink = null;
        this.compatibilityLedger = evidenceLedger;
        this.turnCommitRepository = Objects.requireNonNull(turnCommitRepository, "turnCommitRepository");
        this.transactionalOperator = TransactionalOperator.create(
                Objects.requireNonNull(transactionManager, "transactionManager"));
    }

    @Autowired
    AgentRuntimeAssistantPersistenceService(
            ChatMessageRepository chatMessageRepository,
            EvidenceQueryPort evidenceQuery,
            CitationLinkPort citationLink,
            AgentRuntimeTurnCommitRepository turnCommitRepository,
            ReactiveTransactionManager transactionManager
    ) {
        this.chatMessageRepository = Objects.requireNonNull(chatMessageRepository, "chatMessageRepository");
        this.evidenceQuery = Objects.requireNonNull(evidenceQuery, "evidenceQuery");
        this.citationLink = Objects.requireNonNull(citationLink, "citationLink");
        this.compatibilityLedger = null;
        this.turnCommitRepository = Objects.requireNonNull(turnCommitRepository, "turnCommitRepository");
        this.transactionalOperator = TransactionalOperator.create(
                Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    public Mono<AgentRuntimeSavedAssistant> save(
            ChatMessage assistant,
            AgentRuntimeCorrelationIds correlation,
            List<UUID> usedEvidenceIds
    ) {
        Mono<AgentRuntimeSavedAssistant> operation = Mono.defer(() -> {
            ChatMessage message = validateAssistant(assistant, correlation);
            List<UUID> selected = List.copyOf(usedEvidenceIds == null ? List.of() : usedEvidenceIds);
            return evidenceQuery.evidenceForSelection(correlation, selected)
                    .flatMap(records -> {
                        List<UUID> resolved = records.stream()
                                .map(AgentRuntimeEvidenceRecord::evidenceId)
                                .toList();
                        if (!resolved.equals(selected)) {
                            return Mono.error(new IllegalArgumentException(
                                    "Final answer evidence manifest is missing or has wrong runtime coordinates"
                            ));
                        }
                        return chatMessageRepository.save(message)
                                .switchIfEmpty(Mono.error(new IllegalStateException(
                                        "Assistant message persistence returned no row"
                                )))
                                .flatMap(saved -> linkGroundingCitations(saved.getId(), records)
                                .map(citations -> {
                                    List<AgentRuntimeCitation> runtimeCitations = citations.stream()
                                            .map(AgentRuntimeGroundingCitationAdapter::toRuntime)
                                            .toList();
                                    return new AgentRuntimeSavedAssistant(
                                            saved,
                                            runtimeCitations,
                                            AgentRuntimeCitationProjector.projectGrounding(citations)
                                    );
                                })
                                .flatMap(result -> turnCommitRepository == null
                                        ? Mono.just(result)
                                        : turnCommitRepository.commit(saved, correlation, resolved).thenReturn(result)));
                    });
        });
        return transactionalOperator == null
                ? operation
                : transactionalOperator.transactional(operation);
    }

    private Mono<List<GroundingCitation>> linkGroundingCitations(
            UUID assistantMessageId,
            List<AgentRuntimeEvidenceRecord> evidence
    ) {
        if (compatibilityLedger != null) {
            return compatibilityLedger.linkCitations(assistantMessageId, evidence)
                    .map(values -> values.stream()
                            .map(AgentRuntimeGroundingCitationAdapter::toGrounding)
                            .toList());
        }
        return citationLink.linkEvidenceCitations(assistantMessageId, evidence);
    }

    private static ChatMessage validateAssistant(
            ChatMessage assistant,
            AgentRuntimeCorrelationIds correlation
    ) {
        ChatMessage message = Objects.requireNonNull(assistant, "assistant");
        AgentRuntimeCorrelationIds ids = Objects.requireNonNull(correlation, "correlation");
        if (message.getRole() != MessageRole.ASSISTANT) {
            throw new IllegalArgumentException("runtime persistence accepts only ASSISTANT messages");
        }
        if (!Objects.equals(message.getSessionId(), ids.sessionId())) {
            throw new IllegalArgumentException("assistant session does not match runtime correlation");
        }
        if (!Objects.equals(message.getParentId(), ids.turnId())) {
            throw new IllegalArgumentException("assistant parent does not match accepted runtime turn");
        }
        if (!Objects.equals(message.getBranchId(), ids.branchId())) {
            throw new IllegalArgumentException("assistant branch does not match accepted runtime branch");
        }
        if (!Objects.equals(message.getTurnId(), ids.turnId())) {
            throw new IllegalArgumentException("assistant turn does not match accepted runtime turn");
        }
        if (!Objects.equals(message.getTaskId(), ids.taskId())) {
            throw new IllegalArgumentException("assistant task does not match runtime correlation");
        }
        return message;
    }
}
