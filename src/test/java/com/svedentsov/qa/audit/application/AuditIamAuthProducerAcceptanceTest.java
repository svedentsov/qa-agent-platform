package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.domain.AuditEventCatalog;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.iam.application.DefaultIamCanonicalAuditProducer;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.security.DefaultAuthorizationDeniedCanonicalAuditProducer;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.security.auth.DefaultAuthCanonicalAuditProducer;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditIamAuthProducerAcceptanceTest {

    private static final Instant NOW = Instant.parse("2026-07-16T16:00:00Z");
    private static final UUID USER_ID = uuid(700);

    @Test
    void p0IamAndAuthenticationExpectedActualCoverageIsExactlyOneHundredPercent() {
        List<Captured> captured = new ArrayList<>();
        AuditEventWriter writer = (draft, context) -> capture(captured, draft, context);
        AuditOutboxWriter outbox = (draft, context) -> capture(captured, draft, context);
        SecurityContextAccessor security = new SecurityContextAccessor("");
        AuditTrustedContextResolver resolver = new AuditTrustedContextResolver(security);

        DefaultAuthCanonicalAuditProducer authentication =
                new DefaultAuthCanonicalAuditProducer(resolver, writer, outbox);
        Authentication principal = authentication();
        Flux.concat(
                authentication.loginSucceeded(uuid(701), NOW, principal),
                authentication.loginFailed(uuid(702), NOW),
                authentication.loginThrottled(uuid(703), NOW),
                authentication.reauthenticationSucceeded(uuid(704), NOW, principal),
                authentication.logoutCompleted(uuid(705), NOW, principal)
        ).then().block();

        DefaultIamCanonicalAuditProducer iam = new DefaultIamCanonicalAuditProducer(resolver, writer);
        DefaultAuthorizationDeniedCanonicalAuditProducer denied =
                new DefaultAuthorizationDeniedCanonicalAuditProducer(
                        outbox, resolver
                );
        RequestIdentity admin = RequestIdentity.authenticated(
                "admin", USER_ID.toString(), List.of("ADMIN"),
                List.of("IAM_USERS_MANAGE"), List.of(), List.of()
        );
        security.runAs(admin, Flux.concat(
                iam.userCreated(uuid(711), uuid(811), NOW),
                iam.userProfileUpdated(
                        uuid(712), uuid(812), NOW,
                        Set.of("displayName", "email", "status"), "ACTIVE", "LOCKED"
                ),
                iam.userAccessReplaced(
                        uuid(713), uuid(813), NOW,
                        Set.of("USER"), Set.of("ADMIN", "USER"),
                        Set.of("PLATFORM_USE"), Set.of("IAM_USERS_MANAGE", "PLATFORM_USE")
                ),
                iam.temporaryPasswordReset(uuid(714), uuid(814), NOW),
                iam.userPasswordChanged(uuid(715), uuid(815), NOW),
                iam.userSessionsRevoked(uuid(716), uuid(816), NOW),
                iam.rolePermissionsReplaced(
                        uuid(717), uuid(817), NOW,
                        Set.of("PLATFORM_USE"), Set.of("ORCHESTRATION_VIEW", "PLATFORM_USE")
                ),
                iam.bootstrapCompleted(uuid(718), uuid(818), NOW),
                iam.recoveryCompleted(uuid(719), uuid(819), NOW, "recovery-operator"),
                iam.projectMembershipGranted(
                        uuid(720), uuid(820), uuid(920), uuid(1020), NOW
                ),
                iam.projectMembershipRevoked(
                        uuid(721), uuid(820), uuid(920), uuid(1020), NOW
                ),
                denied.authorizationDenied(uuid(722), NOW, "AUDIT_VIEW_SENSITIVE")
        ).then()).block();

        Set<String> expected = AuditEventCatalog.eventTypes().stream()
                .filter(type -> type.startsWith("auth.")
                        || type.startsWith("authorization.")
                        || type.startsWith("access."))
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        Set<String> actual = captured.stream()
                .map(item -> item.draft().eventType())
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));

        assertThat(expected).hasSize(18);
        assertThat(captured).hasSize(expected.size());
        assertThat(actual).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(captured.stream().map(item -> sourceIdentity(item.draft())).distinct().count())
                .isEqualTo(captured.size());

        AuditEventFactory factory = new AuditEventFactory(
                new ObjectMapper().findAndRegisterModules(), "producer-acceptance",
                Clock.fixed(NOW.plusSeconds(1), ZoneOffset.UTC), UUID::randomUUID
        );
        StringBuilder persistedCorpus = new StringBuilder();
        captured.forEach(item -> {
            var envelope = factory.materialize(item.draft(), item.context());
            persistedCorpus.append(factory.serialize(envelope));
            assertThat(AuditProducerCoverageRegistry.entries())
                    .containsKey(envelope.eventType());
            assertThat(item.draft().changes()).as(envelope.eventType() + " safe diff")
                    .satisfies(changes -> assertAllowedDiffFields(item.draft()));
        });
        assertThat(persistedCorpus.toString())
                .doesNotContain(
                        "private-login@example.test", "private-email@example.test",
                        "PRIVATE_PASSWORD_VALUE", "Raw Private Display", "authorization-stamp"
                );
    }

    @Test
    void iamDiffBoundaryRejectsUnknownFieldsStatusesAndFreeTextCodes() {
        AuditEventWriter writer = (draft, context) -> Mono.empty();
        DefaultIamCanonicalAuditProducer producer = new DefaultIamCanonicalAuditProducer(
                new AuditTrustedContextResolver(new SecurityContextAccessor("")), writer
        );

        assertThatThrownBy(() -> producer.userProfileUpdated(
                uuid(721), uuid(821), NOW, Set.of("password"), "ACTIVE", "LOCKED"
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported IAM profile Audit fields");
        assertThatThrownBy(() -> producer.userProfileUpdated(
                uuid(722), uuid(822), NOW, Set.of("status"), "ACTIVE", "private free text"
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("supported stable value");
        assertThatThrownBy(() -> producer.userAccessReplaced(
                uuid(723), uuid(823), NOW,
                Set.of("USER"), Set.of("USER\nPRIVATE_PASSWORD_VALUE"), Set.of(), Set.of()
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("stable machine codes");
    }

    private Mono<Void> capture(
            List<Captured> target,
            AuditEventDraft draft,
            TrustedAuditContext context
    ) {
        return Mono.fromRunnable(() -> target.add(new Captured(draft, context)));
    }

    private void assertAllowedDiffFields(AuditEventDraft draft) {
        if (!(draft.changes() instanceof Iterable<?> changes)) {
            return;
        }
        Set<String> allowed = AuditEventCatalog.require(draft.eventType()).allowedChangeFields();
        for (Object change : changes) {
            if (change instanceof java.util.Map<?, ?> diff) {
                assertThat(diff.get("field")).isIn(allowed.toArray());
            }
        }
    }

    private String sourceIdentity(AuditEventDraft draft) {
        return draft.source().system() + ":" + draft.source().recordType() + ":"
                + draft.source().recordId() + ":" + draft.source().sequence();
    }

    private Authentication authentication() {
        List<SimpleGrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_ADMIN"));
        IamUserPrincipal principal = new IamUserPrincipal(
                USER_ID,
                IamAccountType.HUMAN,
                IamIdentitySource.LOCAL,
                "private-login@example.test",
                "Raw Private Display",
                "private-email@example.test",
                "{noop}PRIVATE_PASSWORD_VALUE",
                IamUserStatus.ACTIVE,
                true,
                false,
                null,
                null,
                "authorization-stamp",
                NOW,
                NOW,
                List.of("ADMIN"),
                Set.of("IAM_USERS_MANAGE"),
                List.copyOf(authorities)
        );
        return UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities);
    }

    private static UUID uuid(long suffix) {
        return UUID.fromString("00000000-0000-0000-0000-%012d".formatted(suffix));
    }

    private record Captured(AuditEventDraft draft, TrustedAuditContext context) {
    }
}
