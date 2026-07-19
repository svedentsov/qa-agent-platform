package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.orchestration.runtime.bootstrap.AgentRuntimeCapabilitySnapshotProvider;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeCapabilitySnapshotProviderTest {

    @Test
    void freshAndRecoveryUseOneCatalogBoundary() {
        AgentCapabilityCatalogService catalogService = mock(AgentCapabilityCatalogService.class);
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                3, CapabilityProfile.AGENT, Instant.parse("2026-07-11T00:00:00Z"), List.of(), List.of());
        when(catalogService.build(any())).thenReturn(catalog);
        AgentRuntimeCapabilitySnapshotProvider provider = new AgentRuntimeCapabilitySnapshotProvider(catalogService);
        UniversalRequest request = new UniversalRequest(
                "query", null, null, null, null, null, null, null, null, null, null, null, null);

        assertThat(provider.fresh(request, new AgentContext(Map.of()))).isNotNull();
        assertThat(provider.recovery(request, CapabilityProfile.AGENT)).isSameAs(catalog);

        ArgumentCaptor<AgentCapabilityCatalogRequest> requests = ArgumentCaptor.forClass(AgentCapabilityCatalogRequest.class);
        verify(catalogService, times(2)).build(requests.capture());
        assertThat(requests.getAllValues()).extracting(AgentCapabilityCatalogRequest::profile)
                .containsExactly(CapabilityProfile.CHAT, CapabilityProfile.AGENT);
    }
}
