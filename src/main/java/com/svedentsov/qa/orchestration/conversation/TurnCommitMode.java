package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.rag.domain.model.SourceCitation;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Closed commit authority: ordinary conversation may supply RAG citations, while runtime commits
 * may supply only authoritative Evidence Ledger ids.
 */
public sealed interface TurnCommitMode permits TurnCommitMode.Conversation, TurnCommitMode.Runtime {

    TurnOutcome outcome();

    record Conversation(List<SourceCitation> sourceCitations, TurnOutcome outcome) implements TurnCommitMode {
        public Conversation {
            sourceCitations = ConversationContractSupport.immutableList(
                    sourceCitations,
                    "sourceCitations"
            );
            outcome = Objects.requireNonNull(outcome, "outcome");
        }

        public Conversation(List<SourceCitation> sourceCitations) {
            this(sourceCitations, TurnOutcome.SUCCEEDED);
        }
    }

    record Runtime(
            AgentRuntimeCorrelationIds correlation,
            List<UUID> evidenceIds,
            AgentRuntimeStatus runtimeStatus,
            boolean nativeTranscriptBacked
    ) implements TurnCommitMode {
        public Runtime {
            correlation = Objects.requireNonNull(correlation, "correlation");
            evidenceIds = ConversationContractSupport.immutableList(evidenceIds, "evidenceIds");
            if (new HashSet<>(evidenceIds).size() != evidenceIds.size()) {
                throw new IllegalArgumentException("evidenceIds must not contain duplicates");
            }
            runtimeStatus = Objects.requireNonNull(runtimeStatus, "runtimeStatus");
        }

        public Runtime(
                AgentRuntimeCorrelationIds correlation,
                List<UUID> evidenceIds,
                AgentRuntimeStatus runtimeStatus
        ) {
            this(correlation, evidenceIds, runtimeStatus, true);
        }

        @Override
        public TurnOutcome outcome() {
            return TurnOutcome.fromRuntimeStatus(runtimeStatus);
        }
    }
}
