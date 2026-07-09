package com.svedentsov.qa.agent.testanalysis.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TestVerifierAgentTest {

    private final TestVerifierAgent agent = new TestVerifierAgent();

    @Test
    void verifiesRequirementCoverage() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "requirementsText", "Payment authorization must reject negative amount with HTTP 400.",
                "testCode", "@Test void paymentAuthorizationRejectsNegativeAmount() { response.expectStatus().is4xxClientError(); assertThat(status).isEqualTo(400); }"
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary()).contains("PASSED");
    }
}
