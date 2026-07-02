package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposal;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeUpdateProposalApiDtosTest {

    @Test
    void proposalRedactsTextFieldsBeforeExportingApiResponse() {
        String secret = "TOKEN_SECRET_UPDATE_PROPOSAL_API_20260701";
        AgentRuntimeUpdateProposal proposal = new AgentRuntimeUpdateProposal();
        proposal.setSourceAgent("agent token=" + secret);
        proposal.setTargetRef("memory token=" + secret);
        proposal.setSummary("summary token=" + secret);
        proposal.setRationale("rationale token=" + secret);
        proposal.setDecidedBy("approver token=" + secret);
        proposal.setDecisionReason("reason token=" + secret);

        AgentRuntimeUpdateProposalApiDtos.Proposal dto = AgentRuntimeUpdateProposalApiDtos.Proposal.from(proposal);

        assertThat(dto.sourceAgent()).isEqualTo("agent token=" + AgentRuntimeRedactor.REDACTED);
        assertThat(dto.targetRef()).isEqualTo("memory token=" + AgentRuntimeRedactor.REDACTED);
        assertThat(dto.summary()).isEqualTo("summary token=" + AgentRuntimeRedactor.REDACTED);
        assertThat(dto.rationale()).isEqualTo("rationale token=" + AgentRuntimeRedactor.REDACTED);
        assertThat(dto.decidedBy()).isEqualTo("approver token=" + AgentRuntimeRedactor.REDACTED);
        assertThat(dto.decisionReason()).isEqualTo("reason token=" + AgentRuntimeRedactor.REDACTED);
        assertThat(dto.toString()).doesNotContain(secret);
        assertThat(dto.payloadRedacted()).isTrue();
        assertThat(dto.detailsRedacted()).isTrue();
    }
}
