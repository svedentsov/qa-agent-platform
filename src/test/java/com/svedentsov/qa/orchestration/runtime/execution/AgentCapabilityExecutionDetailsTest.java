package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeMiddleware;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentCapabilityExecutionDetailsTest {

    @Test
    void exportsControlledFailureDetails() {
        assertThat(AgentCapabilityExecutionFailureDetails.empty().toMap()).isEmpty();
        Map<String, Object> unsupported = AgentCapabilityExecutionFailureDetails
                .unsupportedDecision(AgentRuntimeDecisionType.FINAL_ANSWER)
                .toMap();
        Map<String, Object> missingApproved = AgentCapabilityExecutionFailureDetails
                .approvedDecisionMissing("approval-1")
                .toMap();
        Map<String, Object> approvedUnsupported = AgentCapabilityExecutionFailureDetails
                .approvedUnsupported("approval-1", AgentRuntimeDecisionType.CALL_RAG)
                .toMap();

        assertThat(unsupported)
                .containsEntry("decisionType", "FINAL_ANSWER")
                .doesNotContainKey("approvalId");
        assertThat(missingApproved)
                .containsEntry("approvalId", "approval-1")
                .doesNotContainKey("decisionType");
        assertThat(approvedUnsupported)
                .containsEntry("approvalId", "approval-1")
                .containsEntry("decisionType", "CALL_RAG");
        assertThatThrownBy(() -> unsupported.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> missingApproved.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> approvedUnsupported.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsFinalAnswerDetails() {
        Map<String, Object> details = AgentRuntimeFinalAnswerDetails.planner().toMap();

        assertThat(details)
                .containsEntry("source", "planner");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsFinalAnswerSourceBeforeExportingDetails() {
        String secret = "TOKEN_SECRET_FINAL_ANSWER_SOURCE_20260630";

        assertThat(new AgentRuntimeFinalAnswerDetails("planner token=" + secret).toMap().toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void exportsMiddlewareTraceDetails() {
        AgentRuntimeMiddleware middleware = new AgentRuntimeMiddleware() {
            @Override
            public String name() {
                return "audit-middleware";
            }

            @Override
            public Mono<AgentRuntimeObservation> aroundCapabilityCall(
                    AgentRuntimeDecision decision,
                    AgentRuntimeState state,
                    UUID taskId,
                    RuntimeCapabilityExecution next
            ) {
                return next.execute();
            }
        };

        Map<String, Object> details = AgentRuntimeMiddlewareTraceDetails.from(List.of(middleware)).toMap();

        assertThat(details)
                .containsEntry("count", 1)
                .containsEntry("redacted", true);
        assertThat(details.get("names").toString()).contains("audit-middleware");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> names(details).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsMiddlewareNamesBeforeExportingTraceDetails() {
        String secret = "TOKEN_SECRET_MIDDLEWARE_TRACE_20260630";
        AgentRuntimeMiddleware middleware = new AgentRuntimeMiddleware() {
            @Override
            public String name() {
                return "audit token=" + secret;
            }

            @Override
            public Mono<AgentRuntimeObservation> aroundCapabilityCall(
                    AgentRuntimeDecision decision,
                    AgentRuntimeState state,
                    UUID taskId,
                    RuntimeCapabilityExecution next
            ) {
                return next.execute();
            }
        };

        Map<String, Object> details = AgentRuntimeMiddlewareTraceDetails.from(List.of(middleware)).toMap();

        assertThat(details)
                .containsEntry("count", 1)
                .containsEntry("redacted", true);
        assertThat(details.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @Test
    void exportsArtifactMetadataDetailsWithoutRawContent() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "Большой ответ",
                Map.of("raw", "SECRET")
        );

        Map<String, Object> details = AgentRuntimeArtifactMetadataDetails
                .from(observation, "aggregate_turn_output_budget", 100, 500)
                .toMap();

        assertThat(details)
                .containsEntry("capabilityName", "CALL_RAG")
                .containsEntry("status", "SUCCESS")
                .containsEntry("artifactReason", "aggregate_turn_output_budget")
                .containsEntry("aggregateOutputCharsBefore", 100)
                .containsEntry("aggregateOutputCharsAfter", 500);
        assertThat(details.toString()).doesNotContain("SECRET");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsApprovalAndArtifactMetadataBeforeExportingDetails() {
        Map<String, Object> failure = AgentCapabilityExecutionFailureDetails
                .approvedDecisionMissing("approval TOKEN_SECRET_CAPABILITY_EXECUTION_20260630")
                .toMap();
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG TOKEN_SECRET_ARTIFACT_METADATA_20260630",
                AgentRuntimeObservation.Status.SUCCESS,
                "summary",
                Map.of()
        );
        Map<String, Object> metadata = AgentRuntimeArtifactMetadataDetails
                .from(observation, "reason TOKEN_SECRET_ARTIFACT_METADATA_20260630", 100, 500)
                .toMap();

        assertThat(failure.toString())
                .doesNotContain("TOKEN_SECRET_CAPABILITY_EXECUTION_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(metadata.toString())
                .doesNotContain("TOKEN_SECRET_ARTIFACT_METADATA_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(metadata)
                .containsEntry("aggregateOutputCharsBefore", 100)
                .containsEntry("aggregateOutputCharsAfter", 500);
        assertThatThrownBy(() -> metadata.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @SuppressWarnings("unchecked")
    private List<String> names(Map<String, Object> details) {
        return (List<String>) details.get("names");
    }
}
