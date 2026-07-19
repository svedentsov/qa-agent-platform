package com.svedentsov.qa.shared.security.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.AuditEventFactory;
import com.svedentsov.qa.audit.application.AuditEventWriter;
import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.web.RequestIdFilter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.util.context.Context;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultAuthCanonicalAuditProducerTest {

    private static final UUID USER_ID = UUID.fromString("10000000-0000-0000-0000-000000000071");
    private static final UUID SOURCE_ID = UUID.fromString("10000000-0000-0000-0000-000000000072");
    private static final Instant OCCURRED_AT = Instant.parse("2026-07-16T15:00:00Z");

    @Test
    void successfulLoginUsesDirectWriterAndOnlyTrustedIamSubject() {
        Fixture fixture = fixture();
        Authentication authentication = authentication();

        StepVerifier.create(fixture.producer.loginSucceeded(SOURCE_ID, OCCURRED_AT, authentication)
                        .contextWrite(Context.of(RequestIdFilter.REACTOR_CONTEXT_KEY, "request-71")))
                .verifyComplete();

        ArgumentCaptor<AuditEventDraft> draft = ArgumentCaptor.forClass(AuditEventDraft.class);
        ArgumentCaptor<TrustedAuditContext> context = ArgumentCaptor.forClass(TrustedAuditContext.class);
        verify(fixture.eventWriter).append(draft.capture(), context.capture());
        verify(fixture.outboxWriter, never()).enqueue(any(), any());

        assertThat(draft.getValue().eventType()).isEqualTo("auth.login.succeeded");
        assertThat(draft.getValue().source().recordId()).isEqualTo(SOURCE_ID.toString());
        assertThat(draft.getValue().source().recordType()).isEqualTo("login_attempt");
        assertThat(draft.getValue().target().id()).isEqualTo(USER_ID.toString());
        assertThat(draft.getValue().metadata()).containsEntry("authMethod", "PASSWORD");
        assertThat(context.getValue().actor().type()).isEqualTo(AuditActorType.HUMAN);
        assertThat(context.getValue().actor().id()).isEqualTo(USER_ID.toString());
        assertThat(context.getValue().actor().displaySnapshot()).isNull();
        assertThat(context.getValue().initiator()).isEqualTo(context.getValue().actor());
        assertThat(context.getValue().remoteAddress()).isNull();
        assertThat(context.getValue().userAgent()).isNull();
        assertThat(context.getValue().correlation().requestId()).isEqualTo("request-71");
        assertPrivacySafe(draft.getValue(), context.getValue());
        assertThat(factory().materialize(draft.getValue(), context.getValue()).eventType())
                .isEqualTo("auth.login.succeeded");
    }

    @Test
    void failureAndThrottleUseDurableOutboxAndSystemActorWithoutAttemptedIdentity() {
        Fixture fixture = fixture();

        StepVerifier.create(fixture.producer.loginFailed(SOURCE_ID, OCCURRED_AT))
                .verifyComplete();
        StepVerifier.create(fixture.producer.loginThrottled(SOURCE_ID, OCCURRED_AT))
                .verifyComplete();
        StepVerifier.create(fixture.producer.reauthenticationFailed(SOURCE_ID, OCCURRED_AT))
                .verifyComplete();
        StepVerifier.create(fixture.producer.reauthenticationThrottled(SOURCE_ID, OCCURRED_AT))
                .verifyComplete();

        ArgumentCaptor<AuditEventDraft> drafts = ArgumentCaptor.forClass(AuditEventDraft.class);
        ArgumentCaptor<TrustedAuditContext> contexts = ArgumentCaptor.forClass(TrustedAuditContext.class);
        verify(fixture.outboxWriter, org.mockito.Mockito.times(4))
                .enqueue(drafts.capture(), contexts.capture());
        verify(fixture.eventWriter, never()).append(any(), any());

        assertThat(drafts.getAllValues())
                .extracting(AuditEventDraft::eventType)
                .containsExactly(
                        "auth.login.failed",
                        "auth.login.throttled",
                        "auth.login.failed",
                        "auth.login.throttled"
                );
        assertThat(drafts.getAllValues())
                .extracting(draft -> draft.source().recordType())
                .containsExactly(
                        "login_attempt", "login_attempt",
                        "reauthentication_attempt", "reauthentication_attempt"
                );
        assertThat(drafts.getAllValues())
                .allSatisfy(draft -> {
                    assertThat(draft.target().id()).isEqualTo(SOURCE_ID.toString());
                    assertThat(draft.target().displaySnapshot()).isNull();
                });
        assertThat(contexts.getAllValues())
                .allSatisfy(context -> {
                    assertThat(context.actor().type()).isEqualTo(AuditActorType.SYSTEM);
                    assertThat(context.actor().id()).isEqualTo("authentication-gateway");
                    assertThat(context.initiator()).isNull();
                    assertThat(context.remoteAddress()).isNull();
                    assertThat(context.userAgent()).isNull();
                });
        for (int index = 0; index < drafts.getAllValues().size(); index++) {
            assertPrivacySafe(drafts.getAllValues().get(index), contexts.getAllValues().get(index));
            assertThat(factory().materialize(
                    drafts.getAllValues().get(index), contexts.getAllValues().get(index)
            ).eventType()).isEqualTo(drafts.getAllValues().get(index).eventType());
        }
    }

    @Test
    void reauthenticationAndLogoutUseDirectWriterWithDistinctCanonicalTypes() {
        Fixture fixture = fixture();
        Authentication authentication = authentication();

        StepVerifier.create(fixture.producer.reauthenticationSucceeded(
                SOURCE_ID, OCCURRED_AT, authentication
        )).verifyComplete();
        StepVerifier.create(fixture.producer.logoutCompleted(
                SOURCE_ID, OCCURRED_AT, authentication
        )).verifyComplete();

        ArgumentCaptor<AuditEventDraft> drafts = ArgumentCaptor.forClass(AuditEventDraft.class);
        verify(fixture.eventWriter, org.mockito.Mockito.times(2)).append(drafts.capture(), any());
        assertThat(drafts.getAllValues())
                .extracting(AuditEventDraft::eventType)
                .containsExactly("auth.reauthentication.succeeded", "auth.logout.completed");
        assertThat(drafts.getAllValues().get(0).metadata()).containsEntry("authMethod", "PASSWORD");
        assertThat(drafts.getAllValues().get(1).metadata()).containsEntry("authMethod", "SESSION");
    }

    @Test
    void successfulEventRejectsNonIamPrincipalInsteadOfInventingHumanActor() {
        Fixture fixture = fixture();
        UserDetails user = User.withUsername("raw-login@example.test")
                .password("{noop}secret")
                .authorities("ROLE_USER")
                .build();
        Authentication untrusted = UsernamePasswordAuthenticationToken.authenticated(
                user, null, user.getAuthorities()
        );

        StepVerifier.create(fixture.producer.loginSucceeded(SOURCE_ID, OCCURRED_AT, untrusted))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("trusted HUMAN IAM principal"))
                .verify();
        verify(fixture.eventWriter, never()).append(any(), any());
        verify(fixture.outboxWriter, never()).enqueue(any(), any());
    }

    @Test
    void missingProducerIsFailClosed() {
        StepVerifier.create(AuthCanonicalAuditProducer.failClosedUnconfigured()
                        .loginFailed(SOURCE_ID, OCCURRED_AT))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("producer is required"))
                .verify();
    }

    private Fixture fixture() {
        AuditEventWriter eventWriter = mock(AuditEventWriter.class);
        AuditOutboxWriter outboxWriter = mock(AuditOutboxWriter.class);
        when(eventWriter.append(any(), any())).thenReturn(Mono.empty());
        when(outboxWriter.enqueue(any(), any())).thenReturn(Mono.empty());
        AuditTrustedContextResolver resolver = new AuditTrustedContextResolver(
                mock(SecurityContextAccessor.class)
        );
        return new Fixture(
                new DefaultAuthCanonicalAuditProducer(resolver, eventWriter, outboxWriter),
                eventWriter,
                outboxWriter
        );
    }

    private Authentication authentication() {
        List<SimpleGrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_ADMIN"));
        IamUserPrincipal principal = new IamUserPrincipal(
                USER_ID,
                IamAccountType.HUMAN,
                IamIdentitySource.LOCAL,
                "raw-login@example.test",
                "Raw Display Name",
                "raw-email@example.test",
                "{noop}raw-password",
                IamUserStatus.ACTIVE,
                true,
                false,
                null,
                null,
                "authorization-stamp",
                OCCURRED_AT,
                OCCURRED_AT,
                List.of("ADMIN"),
                Set.of("AUDIT_VIEW"),
                List.copyOf(authorities)
        );
        return UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities);
    }

    private void assertPrivacySafe(AuditEventDraft draft, TrustedAuditContext context) {
        String persisted = (draft.toString() + context).toLowerCase();
        assertThat(persisted)
                .doesNotContain(
                        "raw-login", "raw-email", "raw-password", "raw display",
                        "127.0.0.1", "user-agent", "authorization-stamp"
                );
    }

    private AuditEventFactory factory() {
        return new AuditEventFactory(new ObjectMapper().findAndRegisterModules(), "test");
    }

    private record Fixture(
            DefaultAuthCanonicalAuditProducer producer,
            AuditEventWriter eventWriter,
            AuditOutboxWriter outboxWriter
    ) {
    }
}
