package com.svedentsov.qa.audit.api;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditTargetDeepLinkServiceTest {

    private static final UUID RUN_ID = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID SESSION_ID = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID EXECUTION_ID = UUID.fromString("cccccccc-cccc-4ccc-8ccc-cccccccccccc");

    @Test
    void exposesKnownLocalRunLinkOnlyWithTargetPermission() {
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(permissions.can(IamPermissionCatalog.ORCHESTRATION_VIEW)).thenReturn(Mono.just(true));
        AuditTargetReferenceProbe references = mock(AuditTargetReferenceProbe.class);
        when(references.trajectoryExists(SESSION_ID)).thenReturn(Mono.just(true));
        AuditTargetDeepLinkService service = new AuditTargetDeepLinkService(permissions, references);

        AuditApiDtos.EventDetail result = service.authorize(detail(true)).block();

        assertThat(result).isNotNull();
        assertThat(result.targetLink()).isEqualTo(new AuditApiDtos.TargetLink(
                "AGENT_TRAJECTORY", "Открыть траекторию агента",
                "/ai-agent-testing/trajectories?sessionId=" + SESSION_ID + "&executionId=" + EXECUTION_ID
        ));
    }

    @Test
    void omitsLinkWhenPermissionIsDeniedOrTargetSnapshotIsDeleted() {
        PermissionDecisionService denied = mock(PermissionDecisionService.class);
        when(denied.can(IamPermissionCatalog.ORCHESTRATION_VIEW)).thenReturn(Mono.just(false));
        AuditTargetReferenceProbe hiddenReferences = mock(AuditTargetReferenceProbe.class);
        when(hiddenReferences.trajectoryExists(SESSION_ID)).thenReturn(Mono.just(true));
        assertThat(new AuditTargetDeepLinkService(denied, hiddenReferences)
                .authorize(detail(true)).block().targetLink()).isNull();

        PermissionDecisionService permitted = mock(PermissionDecisionService.class);
        when(permitted.can(IamPermissionCatalog.ORCHESTRATION_VIEW)).thenReturn(Mono.just(true));
        AuditTargetReferenceProbe deleted = mock(AuditTargetReferenceProbe.class);
        when(deleted.trajectoryExists(SESSION_ID)).thenReturn(Mono.just(false));
        AuditApiDtos.EventDetail deletedTarget = new AuditTargetDeepLinkService(permitted, deleted)
                .authorize(detail(true)).block();
        assertThat(deletedTarget.event().target().displaySnapshot()).isEqualTo("Run");
        assertThat(deletedTarget.targetLink()).isNull();

        PermissionDecisionService notConsulted = mock(PermissionDecisionService.class);
        AuditTargetReferenceProbe noReference = mock(AuditTargetReferenceProbe.class);
        assertThat(new AuditTargetDeepLinkService(notConsulted, noReference)
                .authorize(detail(false)).block().targetLink()).isNull();
        verify(notConsulted, never()).can(IamPermissionCatalog.ORCHESTRATION_VIEW);
    }

    private AuditApiDtos.EventDetail detail(boolean targetExists) {
        Instant now = Instant.parse("2026-07-16T10:00:00Z");
        AuditApiDtos.EventListItem event = new AuditApiDtos.EventListItem(
                UUID.fromString("80000000-0000-4000-8000-000000000001"),
                "agent.run.started", (short) 1, "AGENT_LIFECYCLE", now, now, now,
                "test", "started", "SUCCESS", "INFO", "audit.agent.run.started", null,
                "agent-runtime-event:1",
                new AuditApiDtos.Principal("AGENT", "agent", "Agent"),
                new AuditApiDtos.Principal("HUMAN", "user", "User"), null,
                targetExists ? new AuditApiDtos.Target("AGENT_RUN", RUN_ID.toString(), "Run") : null,
                new AuditApiDtos.ResourceScope("INSTANCE", "platform", null, null),
                new AuditApiDtos.Correlation(null, null, null, null, SESSION_ID, null, RUN_ID,
                        EXECUTION_ID, null, null, null),
                new AuditApiDtos.Source("agent-runtime", "agent_runtime_native_events", "1", 0, "NATIVE"),
                "INTERNAL", "NONE", "AGENT_LIFECYCLE"
        );
        return new AuditApiDtos.EventDetail(event, JsonNodeFactory.instance.arrayNode(),
                JsonNodeFactory.instance.objectNode(), false, null);
    }
}
