package com.svedentsov.qa.iam.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.AuditEventFactory;
import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultAuthorizationDeniedCanonicalAuditProducerTest {

    @Test
    void denialAuditUsesAnIndependentWritableTransaction() throws Exception {
        Transactional transaction = DefaultAuthorizationDeniedCanonicalAuditProducer.class
                .getMethod("authorizationDenied", UUID.class, Instant.class, String.class)
                .getAnnotation(Transactional.class);

        assertThat(transaction).isNotNull();
        assertThat(transaction.propagation()).isEqualTo(Propagation.REQUIRES_NEW);
        assertThat(transaction.readOnly()).isFalse();
    }

    @Test
    void authenticatedDenialUsesTrustedHumanAndOnlyTheServerPermissionCode() {
        AuditOutboxWriter writer = mock(AuditOutboxWriter.class);
        when(writer.enqueue(any(), any())).thenReturn(Mono.empty());
        SecurityContextAccessor security = new SecurityContextAccessor("");
        DefaultAuthorizationDeniedCanonicalAuditProducer producer = producer(writer, security);
        RequestIdentity identity = RequestIdentity.authenticated(
                "trusted-admin", "user-42", List.of("ROLE_USER"), List.of(), List.of(), List.of()
        );

        security.runAs(identity, producer.authorizationDenied(
                UUID.randomUUID(), Instant.parse("2026-07-16T12:00:00Z"), "audit_export"
        )).block();

        ArgumentCaptor<AuditEventDraft> draft = ArgumentCaptor.forClass(AuditEventDraft.class);
        ArgumentCaptor<TrustedAuditContext> context = ArgumentCaptor.forClass(TrustedAuditContext.class);
        verify(writer).enqueue(draft.capture(), context.capture());
        assertThat(draft.getValue().eventType()).isEqualTo("authorization.request.denied");
        assertThat(draft.getValue().outcome()).isEqualTo(AuditOutcome.DENIED);
        assertThat(draft.getValue().target().id()).isEqualTo("AUDIT_EXPORT");
        assertThat(draft.getValue().metadata()).containsKey("permissionCodes");
        assertThat(context.getValue().actor().type()).isEqualTo(AuditActorType.HUMAN);
        assertThat(context.getValue().actor().id()).isEqualTo("user-42");
        assertThatCode(() -> new AuditEventFactory(
                new ObjectMapper().findAndRegisterModules(), "test"
        ).materialize(draft.getValue(), context.getValue())).doesNotThrowAnyException();
    }

    @Test
    void resourceDenialUsesPolicyAndResourceWithoutInventingPermissionCode() {
        AuditOutboxWriter writer = mock(AuditOutboxWriter.class);
        when(writer.enqueue(any(), any())).thenReturn(Mono.empty());
        SecurityContextAccessor security = new SecurityContextAccessor("");
        DefaultAuthorizationDeniedCanonicalAuditProducer producer = producer(
                writer,
                security
        );
        RequestIdentity identity = RequestIdentity.authenticated(
                "project-b-user",
                "user-b",
                List.of("ROLE_USER"),
                List.of(),
                List.of(),
                List.of()
        );
        UUID decisionId = UUID.randomUUID();

        security.runAs(identity, producer.resourceAuthorizationDenied(
                decisionId,
                Instant.parse("2026-07-29T08:00:00Z"),
                "PUSH_QUALITY_PROJECT_SCOPE",
                "PROJECT",
                "7d193b11-3063-48b4-9abc-1df88c866eb1"
        )).block();

        ArgumentCaptor<AuditEventDraft> draft =
                ArgumentCaptor.forClass(AuditEventDraft.class);
        ArgumentCaptor<TrustedAuditContext> context =
                ArgumentCaptor.forClass(TrustedAuditContext.class);
        verify(writer).enqueue(draft.capture(), context.capture());
        assertThat(draft.getValue().eventType())
                .isEqualTo("authorization.request.denied");
        assertThat(draft.getValue().outcome()).isEqualTo(AuditOutcome.DENIED);
        assertThat(draft.getValue().reasonCode())
                .isEqualTo("RESOURCE_SCOPE_REQUIRED");
        assertThat(draft.getValue().target().type()).isEqualTo("PROJECT");
        assertThat(draft.getValue().target().id())
                .isEqualTo("7d193b11-3063-48b4-9abc-1df88c866eb1");
        assertThat(draft.getValue().metadata())
                .containsEntry("policyCode", "PUSH_QUALITY_PROJECT_SCOPE")
                .containsEntry("authorizationDecisionId", decisionId.toString())
                .doesNotContainKey("permissionCodes");
        assertThat(context.getValue().actor().type())
                .isEqualTo(AuditActorType.HUMAN);
        assertThat(context.getValue().actor().id()).isEqualTo("user-b");
        assertThatCode(() -> new AuditEventFactory(
                new ObjectMapper().findAndRegisterModules(),
                "test"
        ).materialize(draft.getValue(), context.getValue()))
                .doesNotThrowAnyException();
    }

    @Test
    void missingTrustedIdentityIsRecordedAsGatewaySystemNotSpoofedHuman() {
        AuditOutboxWriter writer = mock(AuditOutboxWriter.class);
        when(writer.enqueue(any(), any())).thenReturn(Mono.empty());
        DefaultAuthorizationDeniedCanonicalAuditProducer producer = producer(
                writer, new SecurityContextAccessor("")
        );

        producer.authorizationDenied(
                UUID.randomUUID(), Instant.parse("2026-07-16T12:00:00Z"), "AUDIT_VIEW"
        ).block();

        ArgumentCaptor<TrustedAuditContext> context = ArgumentCaptor.forClass(TrustedAuditContext.class);
        verify(writer).enqueue(any(), context.capture());
        assertThat(context.getValue().actor().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(context.getValue().actor().id()).isEqualTo("authorization-gateway");
        assertThat(context.getValue().initiator()).isNull();
    }

    private DefaultAuthorizationDeniedCanonicalAuditProducer producer(
            AuditOutboxWriter writer,
            SecurityContextAccessor security
    ) {
        return new DefaultAuthorizationDeniedCanonicalAuditProducer(
                writer,
                new AuditTrustedContextResolver(security)
        );
    }
}
