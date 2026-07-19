package com.svedentsov.qa.iam.application;

import com.svedentsov.qa.audit.application.AuditEventWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultIamCanonicalAuditProducerTest {

    @Test
    void mapsUserCreationToBoundedCanonicalDraftUsingTrustedContext() {
        AuditTrustedContextResolver resolver = mock(AuditTrustedContextResolver.class);
        AuditEventWriter writer = mock(AuditEventWriter.class);
        TrustedAuditContext context = new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.HUMAN, "admin-1", "Admin"),
                null, null, null, "authenticated", null, null, null,
                AuditResourceScope.instance(), AuditCorrelation.empty()
        );
        when(resolver.currentIdentity(
                eq(AuditActorType.HUMAN), eq(AuditResourceScope.instance()),
                any(AuditCorrelation.class), eq(null), eq(null)
        )).thenReturn(Mono.just(context));
        when(writer.append(any(AuditEventDraft.class), eq(context))).thenReturn(Mono.empty());
        DefaultIamCanonicalAuditProducer producer = new DefaultIamCanonicalAuditProducer(resolver, writer);
        UUID legacyId = UUID.fromString("00000000-0000-0000-0000-000000000611");
        UUID userId = UUID.fromString("00000000-0000-0000-0000-000000000612");
        Instant occurredAt = Instant.parse("2026-07-16T14:00:00Z");

        StepVerifier.create(producer.userCreated(legacyId, userId, occurredAt)).verifyComplete();

        ArgumentCaptor<AuditEventDraft> draft = ArgumentCaptor.forClass(AuditEventDraft.class);
        verify(writer).append(draft.capture(), eq(context));
        assertThat(draft.getValue().eventType()).isEqualTo("access.user.created");
        assertThat(draft.getValue().occurredAt()).isEqualTo(occurredAt);
        assertThat(draft.getValue().target().id()).isEqualTo(userId.toString());
        assertThat(draft.getValue().source().recordId()).isEqualTo(legacyId.toString());
        assertThat(draft.getValue().changes().toString())
                .contains("status", "roles")
                .doesNotContain("email", "password", "credential");
        assertThat(draft.getValue().metadata().toString())
                .doesNotContain("email", "password", "credential");
    }
}
