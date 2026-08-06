package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.application.PushProfilePromptCompiler;
import com.svedentsov.qa.pushquality.application
        .PushSemanticOutputSchemaRegistry;
import com.svedentsov.qa.pushquality.application.PushSemanticRubricRegistry;
import com.svedentsov.qa.pushquality.application
        .PushSemanticTaskContractRegistry;

/** Small package-private fixture for prompt-domain contract tests. */
final class PushProfilePromptCompilerFixture {

    PushSemanticTaskContractRegistry contracts() {
        return new PushSemanticTaskContractRegistry(
                new PushSemanticRubricRegistry(),
                new PushSemanticOutputSchemaRegistry()
        );
    }

    PushProfilePromptCompiler compiler(
            PushSemanticTaskContractRegistry contracts
    ) {
        return new PushProfilePromptCompiler(contracts);
    }
}
