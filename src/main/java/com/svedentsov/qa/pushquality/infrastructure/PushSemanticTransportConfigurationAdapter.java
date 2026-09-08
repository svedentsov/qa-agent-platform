package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticTransportConfigurationPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.infrastructure.PushSemanticProviderConfiguration.PushSemanticProviderSettings;
import org.springframework.stereotype.Component;

@Component
public final class PushSemanticTransportConfigurationAdapter implements PushSemanticTransportConfigurationPort {
    private final PushSemanticProviderSettings settings;

    public PushSemanticTransportConfigurationAdapter(PushSemanticProviderSettings settings) {
        this.settings = java.util.Objects.requireNonNull(settings);
    }

    @Override
    public TransportConfiguration current() {
        return new TransportConfiguration(PushSemanticProviderConfiguration.TRANSPORT_VERSION,
            settings.responseTimeout().toMillis(), PushSemanticProviderConfiguration.CONNECT_TIMEOUT_MILLIS,
            settings.maxResponseBytes());
    }
}
