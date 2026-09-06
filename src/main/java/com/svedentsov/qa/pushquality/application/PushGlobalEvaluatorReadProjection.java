package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorDefinitionSummary;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorVersionSummary;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorVersionView;

import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.CONTRACT_VERSION;

/** Pure persisted-definition projection shared by independently authorized readers. */
final class PushGlobalEvaluatorReadProjection {

    private PushGlobalEvaluatorReadProjection() {
    }

    static GlobalEvaluatorDefinitionSummary summary(
        StoredGlobalEvaluatorDefinition value
    ) {
        return new GlobalEvaluatorDefinitionSummary(
            value.evaluatorCode(),
            value.familyCode(),
            value.label(),
            value.description(),
            value.executionMechanism(),
            value.lifecycleState(),
            value.definitionRevision(),
            value.currentVersionId(),
            value.productionVersionId(),
            value.createdAt(),
            value.updatedAt()
        );
    }

    static GlobalEvaluatorVersionSummary versionSummary(
        StoredGlobalEvaluatorVersion value
    ) {
        return new GlobalEvaluatorVersionSummary(
            value.versionId(),
            value.version(),
            value.baseVersionId(),
            value.contentDigest(),
            value.promptDigest(),
            value.current(),
            value.production(),
            value.createdBy(),
            value.createdAt()
        );
    }

    static GlobalEvaluatorVersionView view(StoredGlobalEvaluatorVersion value) {
        StoredGlobalEvaluatorDefinition definition = value.definition();
        return new GlobalEvaluatorVersionView(
            CONTRACT_VERSION,
            definition.evaluatorCode(),
            definition.familyCode(),
            definition.label(),
            definition.description(),
            definition.lifecycleState(),
            definition.definitionRevision(),
            value.versionId(),
            value.version(),
            value.baseVersionId(),
            value.content(),
            value.compiledPrompt(),
            value.contentDigest(),
            value.promptDigest(),
            value.modelConfiguration(),
            value.runtimeConfiguration(),
            value.lintIssues(),
            value.current(),
            value.production(),
            value.createdBy(),
            value.createdAt()
        );
    }
}
