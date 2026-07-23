package com.svedentsov.qa.orchestration.adapter;

import com.svedentsov.qa.assistant.contract.AssistantConversationPort;
import com.svedentsov.qa.assistant.contract.AssistantBranchOption;
import com.svedentsov.qa.assistant.contract.AssistantEvidenceCitation;
import com.svedentsov.qa.orchestration.runtime.branch.AgentChatBranchService;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeCitation;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceLedgerService;
import org.springframework.stereotype.Component;
import reactor.adapter.JdkFlowAdapter;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Flow;

/** Projects durable branch and evidence services through neutral conversation types. */
@Component
final class AssistantConversationAdapter implements AssistantConversationPort {
    private final AgentRuntimeEvidenceLedgerService evidenceLedger;
    private final AgentChatBranchService branchService;

    AssistantConversationAdapter(
        AgentRuntimeEvidenceLedgerService evidenceLedger,
        AgentChatBranchService branchService
    ) {
        this.evidenceLedger = Objects.requireNonNull(evidenceLedger, "evidenceLedger");
        this.branchService = Objects.requireNonNull(branchService, "branchService");
    }

    @Override
    public Flow.Publisher<UUID> resolveActiveBranch(UUID sessionId, String actorId) {
        return JdkFlowAdapter.publisherToFlowPublisher(branchService.resolveActiveBranch(sessionId, actorId));
    }

    @Override
    public Flow.Publisher<UUID> switchToAssistant(UUID sessionId, UUID assistantMessageId, String actorId) {
        return JdkFlowAdapter.publisherToFlowPublisher(
            branchService.switchToAssistant(sessionId, assistantMessageId, actorId)
        );
    }

    @Override
    public Flow.Publisher<UUID> findActiveBranchId(UUID sessionId) {
        return JdkFlowAdapter.publisherToFlowPublisher(branchService.findActiveBranchId(sessionId));
    }

    @Override
    public Flow.Publisher<AssistantBranchOption> listBranches(UUID sessionId, String actorId) {
        return JdkFlowAdapter.publisherToFlowPublisher(
                branchService.listBranches(sessionId, actorId).map(option -> new AssistantBranchOption(
                        option.branchId(),
                        option.parentBranchId(),
                        option.forkPointTurnId(),
                        option.forkPointInclusive(),
                        option.active(),
                        option.assistantMessageId(),
                        option.createdAt()
                ))
        );
    }

    @Override
    public Flow.Publisher<AssistantEvidenceCitation> citationsForMessages(List<UUID> assistantMessageIds) {
        return JdkFlowAdapter.publisherToFlowPublisher(
            evidenceLedger.citationsForMessages(assistantMessageIds).map(AssistantConversationAdapter::toContract)
        );
    }

    private static AssistantEvidenceCitation toContract(AgentRuntimeCitation citation) {
        return new AssistantEvidenceCitation(
            citation.citationId(),
            citation.assistantMessageId(),
            citation.ordinal(),
            citation.evidenceId(),
            citation.sourceId(),
            citation.versionId(),
            citation.chunkId(),
            citation.contentHash(),
            citation.excerpt(),
            citation.sourceName(),
            citation.score()
        );
    }
}
