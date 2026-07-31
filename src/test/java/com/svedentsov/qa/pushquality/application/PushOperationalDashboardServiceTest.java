package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushOperationalDashboardPort.OperationalDashboardSnapshot;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.GroupKey;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.MetricStatus;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.OperationalObservation;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.PointKind;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.READ_MODEL_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushOperationalDashboardServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW =
            Instant.parse("2026-07-30T08:00:00Z");

    private PushProjectScopeAuthorizer authorizer;
    private PushOperationalDashboardPort repository;
    private PushOperationalDashboardService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        repository = mock(PushOperationalDashboardPort.class);
        service = new PushOperationalDashboardService(
                authorizer,
                repository,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(RequestIdentity.authenticated(
                        "owner",
                        "owner",
                        List.of("USER"),
                        List.of(),
                        List.of(PROJECT_ID.toString()),
                        List.of()
                )));
    }

    @Test
    void alwaysPresentsAllGroupsAndExplicitEmptyStates() {
        when(repository.load(any(), any(), any())).thenReturn(Mono.just(
                new OperationalDashboardSnapshot(
                        READ_MODEL_VERSION,
                        NOW,
                        List.of(new OperationalObservation(
                        GroupKey.THROUGHPUT,
                        "runs_total",
                        "Runs",
                        PointKind.KPI,
                        MetricStatus.AVAILABLE,
                        "runs",
                        BigDecimal.ONE,
                        null,
                        null,
                        null,
                        null,
                        null
                        ))
                )
        ));

        var response = service.dashboard(
                PROJECT_ID,
                NOW.minusSeconds(86_400),
                NOW
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.asOf()).isEqualTo(NOW);
        assertThat(response.generatedAt()).isEqualTo(NOW);
        assertThat(response.readModelVersion())
                .isEqualTo(READ_MODEL_VERSION);
        assertThat(response.registeredGroupCount())
                .isEqualTo(GroupKey.values().length);
        assertThat(response.presentedGroupCount())
                .isEqualTo(GroupKey.values().length);
        assertThat(response.groups())
                .extracting(group -> group.groupKey())
                .containsExactly(GroupKey.values());
        assertThat(response.groups())
                .filteredOn(group -> group.groupKey()
                        == GroupKey.THROUGHPUT)
                .singleElement()
                .satisfies(group -> assertThat(group.status())
                        .isEqualTo(MetricStatus.AVAILABLE));
        assertThat(response.groups())
                .filteredOn(group -> group.groupKey() == GroupKey.LLM)
                .singleElement()
                .satisfies(group -> assertThat(group.status())
                        .isEqualTo(MetricStatus.EMPTY));
    }

    @Test
    void rejectsFutureOnlyWindowBeforeDatabaseAccess() {
        assertThatThrownBy(() -> service.dashboard(
                PROJECT_ID,
                NOW.plusSeconds(10),
                NOW.plusSeconds(30)
        ).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Operational window");

        verify(authorizer, never()).requireProjectAccess(any());
        verify(repository, never()).load(any(), any(), any());
    }
}
