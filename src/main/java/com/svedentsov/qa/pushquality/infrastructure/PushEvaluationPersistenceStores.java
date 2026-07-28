package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushEvaluationContextReader;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushEvaluationFactWriter;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushEvaluationProjectionReader;

/**
 * Narrow persistence roles behind the batch-evaluation transaction facade.
 */
final class PushEvaluationPersistenceStores {

    private PushEvaluationPersistenceStores() {
    }

    interface ContextReadStore extends PushEvaluationContextReader {
    }

    interface CompletionFactWriter extends PushEvaluationFactWriter {
    }

    interface ProjectionReadStore extends PushEvaluationProjectionReader {
    }
}
