package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class PostRunReviewAuditServiceTest {

    @Test
    void ignoresEveryIncompleteAuditEnvelope() {
        R2dbcEntityTemplate template = mock(R2dbcEntityTemplate.class, RETURNS_DEEP_STUBS);
        PostRunReviewAuditService service = new PostRunReviewAuditService(template, null, null);
        PostRunReviewRecord missingId = new PostRunReviewRecord();
        PostRunReviewRecord valid = review();

        for (Mono<Void> operation : new Mono[]{
                PostRunReviewAuditService.noop().record(valid, "EVENT", null, null, null),
                service.record(null, "EVENT", null, null, null),
                service.record(missingId, "EVENT", null, null, null),
                service.record(valid, null, null, null, null),
                service.record(valid, " ", null, null, null)
        }) {
            StepVerifier.create(operation).verifyComplete();
        }
    }

    @Test
    void persistsTrimmedRedactedAuditWithCanonicalDetails() {
        R2dbcEntityTemplate template = mock(R2dbcEntityTemplate.class, RETURNS_DEEP_STUBS);
        AtomicReference<PostRunReviewAuditEvent> inserted = new AtomicReference<>();
        when(template.insert(PostRunReviewAuditEvent.class).using(any(PostRunReviewAuditEvent.class)))
                .thenAnswer(invocation -> {
                    PostRunReviewAuditEvent event = invocation.getArgument(0);
                    inserted.set(event);
                    return Mono.just(event);
                });
        Clock clock = Clock.fixed(Instant.parse("2026-07-14T00:00:00Z"), ZoneOffset.UTC);
        PostRunReviewAuditService service = new PostRunReviewAuditService(
                template, new ObjectMapper().findAndRegisterModules(), clock);

        StepVerifier.create(service.record(
                        review(), " EVENT ", " actor ", " reason ",
                        Map.of("token", "SECRET_AUDIT_TOKEN", "count", 1)))
                .verifyComplete();

        assertThat(inserted.get()).isNotNull();
        assertThat(inserted.get().getEventType()).isEqualTo("EVENT");
        assertThat(inserted.get().getActor()).isEqualTo("actor");
        assertThat(inserted.get().getReason()).isEqualTo("reason");
        assertThat(inserted.get().getCreatedAt()).isEqualTo(clock.instant());
        assertThat(inserted.get().getDetailsJson())
                .contains("count")
                .doesNotContain("SECRET_AUDIT_TOKEN");
    }

    @Test
    void defaultsBlankActorReasonEmptyDetailsAndSerializationFailure() throws Exception {
        R2dbcEntityTemplate template = mock(R2dbcEntityTemplate.class, RETURNS_DEEP_STUBS);
        AtomicReference<PostRunReviewAuditEvent> inserted = new AtomicReference<>();
        when(template.insert(PostRunReviewAuditEvent.class).using(any(PostRunReviewAuditEvent.class)))
                .thenAnswer(invocation -> {
                    PostRunReviewAuditEvent event = invocation.getArgument(0);
                    inserted.set(event);
                    return Mono.just(event);
                });
        PostRunReviewAuditService service = new PostRunReviewAuditService(template, null);
        StepVerifier.create(service.record(review(), "EVENT", " ", null, Map.of()))
                .verifyComplete();
        assertThat(inserted.get().getActor()).isNull();
        assertThat(inserted.get().getReason()).isNull();
        assertThat(inserted.get().getDetailsJson()).isEqualTo("{}");

        ObjectMapper broken = spy(new ObjectMapper());
        when(broken.writeValueAsString(any())).thenThrow(new JsonProcessingException("broken") { });
        PostRunReviewAuditService fallback = new PostRunReviewAuditService(
                template, broken, Clock.systemUTC());
        StepVerifier.create(fallback.record(review(), "EVENT", null, null, Map.of("a", 1)))
                .verifyComplete();
        assertThat(inserted.get().getDetailsJson()).isEqualTo("{}");
    }

    private PostRunReviewRecord review() {
        PostRunReviewRecord review = new PostRunReviewRecord();
        review.setId(UUID.randomUUID());
        return review;
    }
}
