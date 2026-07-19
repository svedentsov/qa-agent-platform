package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.svedentsov.qa.audit.api.AuditApiDtos;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryException;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
import com.svedentsov.qa.audit.security.AuditFieldPolicy;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class AuditSensitiveViewServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-16T10:00:00Z");
    private static final AuditAuthorizedScope SCOPE = AuditAuthorizedScope.instanceAdmin(
            "admin-id", List.of("ROLE_ADMIN", "AUDIT_VIEW_SENSITIVE")
    );
    private static final RequestIdentity IDENTITY = RequestIdentity.authenticated(
            "admin", "admin-id", List.of("ROLE_ADMIN"),
            List.of("AUDIT_VIEW", "AUDIT_VIEW_SENSITIVE"), List.of(), List.of()
    );

    @Test
    void appendsCanonicalSelfAuditBeforeReturningSensitiveEvidence() {
        AuditQueryEvent event = event("auth.login.failed");
        AtomicReference<AuditEventDraft> writtenDraft = new AtomicReference<>();
        AtomicReference<TrustedAuditContext> writtenContext = new AtomicReference<>();
        AtomicReference<AuditRuntimeSourceReceipt> receipt = new AtomicReference<>();
        AuditEventWriter writer = (draft, context) -> {
            writtenDraft.set(draft);
            writtenContext.set(context);
            return Mono.empty();
        };
        AuditSensitiveViewService service = service(
                event,
                writer,
                value -> Mono.fromRunnable(() -> receipt.set(value))
        );

        AuditApiDtos.EventDetail detail = withIdentity(service.reveal(event.eventId().toString(), SCOPE)).block();

        assertThat(detail).isNotNull();
        assertThat(detail.restrictedFieldsOmitted()).isFalse();
        assertThat(detail.metadata().path("failureCode").asText()).isEqualTo("INVALID_CREDENTIALS");
        assertThat(writtenDraft.get().eventType()).isEqualTo("audit.event.sensitive_viewed");
        assertThat(writtenDraft.get().target().id()).isEqualTo(event.eventId().toString());
        assertThat(writtenContext.get().actor().id()).isEqualTo("admin-id");
        assertThat(receipt.get()).isNotNull();
        assertThat(receipt.get().producerId()).isEqualTo("audit-sensitive-view-boundary");
        assertThat(receipt.get().expectedEventType()).isEqualTo(writtenDraft.get().eventType());
        assertThat(receipt.get().sourceRecordId())
                .isEqualTo(writtenDraft.get().source().recordId());
        assertThat(receipt.get().occurredAt()).isEqualTo(writtenDraft.get().occurredAt());
    }

    @Test
    void writerFailurePreventsDisclosureAndViewingSelfAuditDoesNotRecurse() {
        AuditQueryEvent sensitive = event("auth.login.failed");
        AuditSensitiveViewService failing = service(
                sensitive,
                (draft, context) -> Mono.error(new IllegalStateException("write rejected"))
        );
        StepVerifier.create(withIdentity(failing.reveal(sensitive.eventId().toString(), SCOPE)))
                .expectErrorSatisfies(error -> assertThat(((AuditQueryException) error).code())
                        .isEqualTo("AUDIT_SOURCE_INCOMPLETE"))
                .verify();

        AtomicInteger writes = new AtomicInteger();
        AtomicReference<AuditEventDraft> recursiveDraft = new AtomicReference<>();
        AuditQueryEvent selfAudit = event("audit.event.sensitive_viewed");
        AuditSensitiveViewService nonRecursive = service(selfAudit, (draft, context) -> {
            writes.incrementAndGet();
            recursiveDraft.set(draft);
            return Mono.empty();
        });
        withIdentity(nonRecursive.reveal(selfAudit.eventId().toString(), SCOPE)).block();
        assertThat(writes).hasValue(0);
        assertThat(recursiveDraft).hasNullValue();
    }

    private AuditSensitiveViewService service(AuditQueryEvent event, AuditEventWriter writer) {
        return service(event, writer, AuditRuntimeSourceReceiptWriter.noopForIsolatedTests());
    }

    private AuditSensitiveViewService service(
            AuditQueryEvent event,
            AuditEventWriter writer,
            AuditRuntimeSourceReceiptWriter runtimeReceipts
    ) {
        AuditQueryRepository repository = new AuditQueryRepository() {
            @Override
            public Mono<List<AuditQueryEvent>> findPage(PageRequest request, AuditAuthorizedScope scope) {
                return Mono.just(List.of());
            }

            @Override
            public Mono<AuditQueryEvent> findById(UUID eventId, AuditAuthorizedScope scope) {
                return event.eventId().equals(eventId) ? Mono.just(event) : Mono.empty();
            }
        };
        SecurityContextAccessor security = new SecurityContextAccessor("");
        return new AuditSensitiveViewService(
                repository, writer, runtimeReceipts,
                new AuditTrustedContextResolver(security), new AuditFieldPolicy(),
                Duration.ofSeconds(1), Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    private <T> Mono<T> withIdentity(Mono<T> publisher) {
        return publisher.contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, IDENTITY));
    }

    private AuditQueryEvent event(String eventType) {
        return new AuditQueryEvent(
                UUID.randomUUID(), eventType, (short) 1, "SECURITY_ACCESS",
                NOW.minusSeconds(1), NOW.minusSeconds(1), NOW.minusSeconds(1),
                "test", "viewed", "FAILURE", "WARNING", "audit." + eventType,
                "INVALID_CREDENTIALS", null,
                "HUMAN", "user-id", "Masked user", null, null, null,
                null, null, null, "USER_LOGIN", "masked:user", null,
                null, null, "INSTANCE", null,
                "request-1", "correlation-1", null, null,
                null, null, null, null, null, null, null,
                "auth", "login_attempt", UUID.randomUUID().toString(), 0, "NATIVE",
                "SENSITIVE", "NOT_REQUIRED", "SECURITY_ACCESS",
                JsonNodeFactory.instance.arrayNode(),
                JsonNodeFactory.instance.objectNode().put("failureCode", "INVALID_CREDENTIALS")
        );
    }
}
