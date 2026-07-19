package com.svedentsov.qa.orchestration.runtime.delegation;

import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DurableDelegationPropertiesTest {

    @Test
    void rolloutIsDisabledByDefaultAndDoesNotRequireUnsignedProcessBoundary() {
        DurableDelegationProperties properties = new DurableDelegationProperties();
        AgentContextPacketService packets = mock(AgentContextPacketService.class);
        when(packets.enabled()).thenReturn(false);

        assertThat(properties.isEnabled()).isFalse();
        assertThatCode(properties::afterPropertiesSet).doesNotThrowAnyException();
        assertThatCode(new DurableDelegationStartupValidator(
                properties, packets)::afterPropertiesSet).doesNotThrowAnyException();
    }

    @Test
    void explicitlyEnabledDurabilityFailsFastWithoutSignedContextPackets() {
        DurableDelegationProperties properties = new DurableDelegationProperties();
        properties.setEnabled(true);
        properties.setWorkerId("delegation-test-worker");
        AgentContextPacketService packets = mock(AgentContextPacketService.class);
        when(packets.enabled()).thenReturn(false);

        assertThatThrownBy(new DurableDelegationStartupValidator(
                properties, packets)::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ContextPacket");
    }

    @Test
    void enabledDurabilityRequiresExplicitStableWorkerIdentity() {
        DurableDelegationProperties properties = new DurableDelegationProperties();
        properties.setEnabled(true);

        assertThatThrownBy(properties::afterPropertiesSet)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("workerId must be explicitly configured");
    }

    @Test
    void rejectsUnsafeLeaseAndWorkerConfiguration() {
        DurableDelegationProperties properties = new DurableDelegationProperties();
        properties.setLeaseDuration(Duration.ofSeconds(10));
        properties.setHeartbeatInterval(Duration.ofSeconds(10));
        assertThatThrownBy(properties::afterPropertiesSet)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("shorter than leaseDuration");

        DurableDelegationProperties invalidWorker = new DurableDelegationProperties();
        assertThatThrownBy(() -> invalidWorker.setWorkerId("x".repeat(121)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("workerId");
    }
}
