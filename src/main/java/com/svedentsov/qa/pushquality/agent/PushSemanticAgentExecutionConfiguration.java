package com.svedentsov.qa.pushquality.agent;

import com.svedentsov.qa.pushquality.application.PushEvidenceGroundingValidator;
import com.svedentsov.qa.pushquality.application.PushProfileRunPromptMaterialResolver;
import com.svedentsov.qa.pushquality.application.PushSemanticAgentExecutionService;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchReadPort;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchService;
import com.svedentsov.qa.pushquality.application.PushSemanticCacheService;
import com.svedentsov.qa.pushquality.application.PushSemanticEvaluationFingerprintFactory;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort;
import com.svedentsov.qa.pushquality.application.PushSemanticOutputValidator;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderPort;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderRequestFactory;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderResponseGuard;
import com.svedentsov.qa.pushquality.application.PushSemanticStageResultPort;
import com.svedentsov.qa.pushquality.application.PushSemanticTaskOutputDecoder;
import com.svedentsov.qa.pushquality.application.SemanticBudgetLedgerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Host-side wiring for the framework-independent semantic execution flow. */
@Configuration(proxyBeanMethods = false)
public class PushSemanticAgentExecutionConfiguration {

    @Bean
    PushSemanticAgentExecutionService pushSemanticAgentExecutionService(
        PushSemanticBatchService batches,
        PushSemanticBatchReadPort batchReader,
        PushSemanticProviderRequestFactory requests,
        PushSemanticProviderPort provider,
        PushSemanticProviderResponseGuard responses,
        PushSemanticTaskOutputDecoder decoder,
        PushSemanticOutputValidator outputValidator,
        PushSemanticStageResultPort stageResults,
        PushSemanticCacheService semanticCache,
        PushSemanticEvaluationFingerprintFactory fingerprints,
        SemanticBudgetLedgerPort budgets,
        PushProfileRunPromptMaterialResolver profilePrompts,
        PushSemanticLlmExchangePort llmExchanges,
        PushEvidenceGroundingValidator groundingValidator
    ) {
        return new PushSemanticAgentExecutionService(
            batches,
            batchReader,
            requests,
            provider,
            responses,
            decoder,
            outputValidator,
            stageResults,
            semanticCache,
            fingerprints,
            budgets,
            profilePrompts,
            llmExchanges,
            groundingValidator
        );
    }
}
