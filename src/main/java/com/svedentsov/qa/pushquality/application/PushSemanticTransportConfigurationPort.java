package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;

/** Safe live transport facts: no endpoint, credentials or provider calls. */
public interface PushSemanticTransportConfigurationPort {
    TransportConfiguration current();
}
