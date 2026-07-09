package com.svedentsov.qa.agent.autonomy;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SelfModificationAgentTest {

    private final SelfModificationAgent agent = new SelfModificationAgent();

    @Test
    void validatesDryRunWithoutApplyingPatch() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "dryRun", true,
                "changeRequest", "Add payment callback regression guard",
                "targetFiles", List.of("src/test/java/PaymentCallbackTest.java"),
                "diff", """
                        --- a/src/test/java/PaymentCallbackTest.java
                        +++ b/src/test/java/PaymentCallbackTest.java
                        @@
                        +assertThat(status).isEqualTo(\"AUTHORIZED\");
                        """
        ))).block();

        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary()).contains("Dry run");
        assertThat(result.details()).containsEntry("dryRun", true);

        @SuppressWarnings("unchecked")
        Map<String, Object> plan = (Map<String, Object>) result.details().get("selfModificationPlan");
        assertThat(plan)
                .containsEntry("approvalRequired", true)
                .containsEntry("writeAction", "not-executed");
    }

    @Test
    void nonDryRunReturnsPendingApprovalPlan() {
        AgentResult result = agent.execute(new AgentContext(Map.of(
                "changeRequest", "Apply patch after approval",
                "targetFiles", List.of("src/main/java/PaymentService.java")
        ))).block();

        assertThat(result.status()).isEqualTo(AgentResult.Status.PENDING);
        assertThat(result.details()).containsEntry("approvalRequired", true);
    }
}
