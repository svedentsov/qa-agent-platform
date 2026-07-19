package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.util.List;

@Configuration
public class QaAssistantFallbackConfiguration {

    @Bean
    @ConditionalOnMissingBean(QaAssistantContextVerifier.class)
    QaAssistantContextVerifier unavailableContextVerifier() {
        return (scope, claims) -> claims.isEmpty()
            ? Mono.just(List.of())
            : Mono.error(new IllegalStateException(
                "QA_ASSISTANT_CONTEXT_VERIFIER_NOT_CONFIGURED"
            ));
    }

    @Bean
    @ConditionalOnMissingBean(QaAssistantApprovalVerifier.class)
    QaAssistantApprovalVerifier unavailableApprovalVerifier() {
        return (scope, plan, claim) -> Mono.error(new IllegalStateException(
            "QA_ASSISTANT_APPROVAL_VERIFIER_NOT_CONFIGURED"
        ));
    }

    @Bean
    @ConditionalOnMissingBean(QaJourneyLauncherPort.class)
    QaJourneyLauncherPort unavailableJourneyLauncher() {
        return new QaJourneyLauncherPort() {
            @Override
            public Mono<QaAssistantContracts.OfficialRunHandle> start(
                QaAssistantContracts.StartRunRequest request
            ) {
                return Mono.error(new IllegalStateException(
                    "QA_ASSISTANT_JOURNEY_LAUNCHER_NOT_CONFIGURED"
                ));
            }

            @Override
            public Mono<QaAssistantContracts.OfficialRunProgressClaim> fetchOfficialProgress(
                QaAssistantContracts.OfficialRunHandle handle
            ) {
                return Mono.error(new IllegalStateException(
                    "QA_ASSISTANT_JOURNEY_LAUNCHER_NOT_CONFIGURED"
                ));
            }
        };
    }
}
