package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenExecutionCandidatePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PushGoldenExecutionIntakeAuditServiceTest {
    private final UUID project = UUID.randomUUID(), dataset = UUID.randomUUID(), candidate = UUID.randomUUID();
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PermissionDecisionService permissions = mock(PermissionDecisionService.class);
    private final PushGoldenExecutionCandidatePort candidates = mock(PushGoldenExecutionCandidatePort.class);
    private final PushGoldenExecutionIntakeAuditService service = new PushGoldenExecutionIntakeAuditService(projects, permissions, candidates);

    @BeforeEach
    void setup() {
        when(projects.requireProjectAccess(project)).thenReturn(Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor("actor", java.util.Optional.ofNullable("actor"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED)));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
    }

    private PushGoldenExecutionCandidatePort.Intake item(UUID scope) {
        var source = new PushEvaluatorAttemptExchangeBindingPort.Selection(scope, "TEST_RULE", UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), "member", UUID.randomUUID(), UUID.randomUUID(), 1);
        return new PushGoldenExecutionCandidatePort.Intake(UUID.randomUUID(), candidate, dataset, source, "a".repeat(64), "b".repeat(64), "c".repeat(64), "actor", Instant.now(),
            PushGoldenExecutionCandidatePort.ContentRepresentation.ORIGINAL_V2);
    }

    @Test
    void noScopeOrAnyMissingPermissionStopsRepositoryRead() {
        for (var permission : List.of(PUSH_QUALITY_GOLDEN_CURATE, PUSH_QUALITY_PROFILE_READ, PUSH_QUALITY_LLM_TRACE_READ)) {
            when(permissions.require(anyString())).thenReturn(Mono.empty());
            when(permissions.require(permission)).thenReturn(Mono.error(new IllegalStateException("denied")));
            assertThatThrownBy(() -> service.read(project, dataset, candidate, null, 10).block()).hasMessage("denied");
        }
        when(projects.requireProjectAccess(project)).thenReturn(Mono.empty());
        assertThatThrownBy(() -> service.read(project, dataset, candidate, null, 10).block()).hasMessageContaining("GOLDEN_INTAKE_AUDIT_UNAVAILABLE");
        verifyNoInteractions(candidates);
    }

    @Test
    void lookaheadProducesCursorWithoutLeakingTheExtraItem() {
        var first = item(project);
        var second = item(project);
        when(candidates.intakes(project, dataset, candidate, null, 2)).thenReturn(Flux.just(first, second));
        var page = service.read(project, dataset, candidate, null, 1).block();
        assertThat(page.items()).containsExactly(first);
        assertThat(page.nextAfterId()).isEqualTo(first.id());
        when(candidates.intakes(project, dataset, candidate, first.id(), 2)).thenReturn(Flux.just(second));
        var last = service.read(project, dataset, candidate, first.id(), 1).block();
        assertThat(last.items()).containsExactly(second);
        assertThat(last.nextAfterId()).isNull();
    }

    @Test
    void foreignRepositoryItemAndInvalidLimitAreRejected() {
        when(candidates.intakes(project, dataset, candidate, null, 2)).thenReturn(Flux.just(item(UUID.randomUUID())));
        assertThatThrownBy(() -> service.read(project, dataset, candidate, null, 1).block()).hasMessageContaining("GOLDEN_INTAKE_AUDIT_SCOPE_CHANGED");
        assertThatThrownBy(() -> service.read(project, dataset, candidate, null, 101).block()).hasMessageContaining("GOLDEN_INTAKE_AUDIT_QUERY_INVALID");
    }
}
