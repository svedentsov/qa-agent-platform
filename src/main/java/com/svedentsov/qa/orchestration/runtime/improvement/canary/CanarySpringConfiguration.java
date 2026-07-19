package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class CanarySpringConfiguration {

    @Bean
    CanaryHashing canaryHashing(ObjectMapper objectMapper) {
        return new CanaryHashing(objectMapper);
    }

    @Bean
    CanaryService reviewedCanaryService(
            LearningEvaluationResultPort evaluationPort,
            HumanApprovalVerifier approvalVerifier,
            CanaryObservationPort observationPort,
            CanaryRollbackPort rollbackPort,
            EmergencyStopVerifier emergencyStopVerifier,
            CanaryRepository repository,
            CanaryHashing hashing,
            CanaryAuthorityReceiptStore authorityReceiptStore,
            CanaryRouteOutcomeStore routeOutcomeStore,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource,
            CanaryMetrics metrics
    ) {
        return new CanaryService(
                evaluationPort, approvalVerifier, observationPort, rollbackPort,
                emergencyStopVerifier, repository, hashing,
                authorityReceiptStore, routeOutcomeStore, timeSource, idSource, metrics);
    }
}
