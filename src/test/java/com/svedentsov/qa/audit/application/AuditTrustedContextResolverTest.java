package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.web.RequestIdFilter;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AuditTrustedContextResolverTest {

    @Test
    void resolvesActorAndRequestIdOnlyFromTrustedReactorContext() {
        SecurityContextAccessor accessor = new SecurityContextAccessor("");
        AuditTrustedContextResolver resolver = new AuditTrustedContextResolver(accessor);
        RequestIdentity identity = RequestIdentity.authenticated(
                "alice", "user-42", List.of("ADMIN"), List.of("AUDIT_VIEW"), List.of(), List.of()
        );

        var operation = resolver.currentIdentity(
                        AuditActorType.HUMAN,
                        AuditResourceScope.instance(),
                        AuditCorrelation.empty(),
                        "127.0.0.1",
                        "test-agent"
                )
                .contextWrite(context -> context.put(RequestIdFilter.REACTOR_CONTEXT_KEY, "request-42"));

        StepVerifier.create(accessor.runAs(identity, operation))
                .assertNext(context -> {
                    assertThat(context.actor().id()).isEqualTo("user-42");
                    assertThat(context.actor().displaySnapshot()).isEqualTo("alice");
                    assertThat(context.initiator()).isEqualTo(context.actor());
                    assertThat(context.initiator().id()).isEqualTo("user-42");
                    assertThat(context.correlation().requestId()).isEqualTo("request-42");
                    assertThat(context.scope()).isEqualTo(AuditResourceScope.instance());
                })
                .verifyComplete();
    }

    @Test
    void rejectsClientAssertedIdentity() {
        SecurityContextAccessor accessor = new SecurityContextAccessor("");
        AuditTrustedContextResolver resolver = new AuditTrustedContextResolver(accessor);
        RequestIdentity untrusted = new RequestIdentity(
                "spoofed", "spoofed-id", List.of("ADMIN"), List.of("AUDIT_VIEW"),
                List.of(), List.of(), RequestIdentity.TrustLevel.CLIENT_ASSERTED
        );

        StepVerifier.create(resolver.currentIdentity(
                        AuditActorType.HUMAN,
                        AuditResourceScope.instance(),
                        AuditCorrelation.empty(),
                        null,
                        null
                ).contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, untrusted)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("Trusted request identity"))
                .verify();
    }

    @Test
    void preservesExplicitAgentResponsibilityChainAndSystemInitiator() {
        AuditTrustedContextResolver resolver = new AuditTrustedContextResolver(new SecurityContextAccessor(""));
        AuditPrincipal initiator = new AuditPrincipal(AuditActorType.SYSTEM, "schedule:nightly", null);
        AuditPrincipal parent = new AuditPrincipal(AuditActorType.AGENT, "executive-governor", null);
        AuditPrincipal child = new AuditPrincipal(AuditActorType.AGENT, "test-case-generator", null);

        var context = resolver.agentContext(
                child, initiator, parent, AuditResourceScope.instance(), AuditCorrelation.empty()
        );

        assertThat(context.actor()).isEqualTo(child);
        assertThat(context.initiator()).isEqualTo(initiator);
        assertThat(context.parentActor()).isEqualTo(parent);
        assertThat(resolver.systemContext(
                "audit-reconciliation", AuditResourceScope.instance(), AuditCorrelation.empty()
        ).actor().type()).isEqualTo(AuditActorType.SYSTEM);
    }
}
