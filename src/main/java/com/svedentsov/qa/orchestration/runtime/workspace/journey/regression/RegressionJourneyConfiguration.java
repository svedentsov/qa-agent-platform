package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Assembles J2 only when a trusted CI gateway is actually present. */
@Configuration
public class RegressionJourneyConfiguration {

    @Bean
    ImpactRegressionJourneyService impactRegressionJourneyService(
            RegressionScmPort scm,
            RegressionImpactAnalyzerPort impactAnalyzer,
            AffectedTestResolverPort testResolver,
            RegressionOraclePort oracle,
            RegressionSuitePrioritizer prioritizer,
            RegressionSelectionEvaluator evaluator,
            ObjectProvider<RegressionCiGateway> ciGateway,
            ObjectProvider<RegressionCiApprovalVerifierPort> ciApprovalVerifier,
            RegressionCiReceiptVerifier ciVerifier,
            RegressionJourneyRepository repository
    ) {
        return new ImpactRegressionJourneyService(
                scm, impactAnalyzer, testResolver, oracle, prioritizer,
                evaluator, ciGateway.getIfAvailable(), ciApprovalVerifier.getIfAvailable(),
                ciVerifier, repository);
    }
}
