package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.api.PushRunApiContracts.UpdateEvaluationMetadataRequest;
import com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationMetadataService;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService.ApiVersion.V1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluationMetadataControllerTest {

    private static final UUID RUN_ID = UUID.fromString(
        "5b000000-0000-0000-0000-000000000002"
    );
    private static final UUID PROJECT_ID = UUID.fromString(
        "5b000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-26T09:00:00Z"
    );

    @Test
    void patchReturnsUpdatedEtagInHeaderAndResponseBody() {
        PushEvaluationMetadataService service = mock(
            PushEvaluationMetadataService.class
        );
        PushAuditTransportVersionService versions = mock(
            PushAuditTransportVersionService.class
        );
        PushEvaluationMetadataController controller =
            new PushEvaluationMetadataController(service, versions);
        StatusProjection updated = statusProjection();
        when(versions.requireRun(RUN_ID, V1)).thenReturn(Mono.empty());
        when(service.update(
            RUN_ID,
            "\"push-draft-3\"",
            "Launch audit",
            "Description"
        )).thenReturn(Mono.just(updated));

        ResponseEntity<PushRunApiContracts.EvaluationResponse> response =
            controller.updateMetadata(
                RUN_ID,
                "\"push-draft-3\"",
                new UpdateEvaluationMetadataRequest(
                    "Launch audit",
                    "Description"
                )
            ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getHeaders().getETag())
            .isEqualTo("\"push-draft-4\"");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().etag())
            .isEqualTo("\"push-draft-4\"");
        assertThat(response.getBody().auditName()).isEqualTo("Launch audit");
        assertThat(response.getBody().auditDescription())
            .isEqualTo("Description");
        verify(versions).requireRun(RUN_ID, V1);
    }

    private static StatusProjection statusProjection() {
        return new StatusProjection(
            RUN_ID,
            PROJECT_ID,
            "c".repeat(64),
            "source.csv",
            SourceState.AVAILABLE,
            NOW.plusSeconds(3_600),
            new Preflight(
                PreflightStatus.READY,
                "UTF-8",
                ",",
                List.of(
                    "user_id",
                    "insight_title",
                    "insight_description",
                    "push_title",
                    "push_text"
                ),
                1,
                20,
                InputSchemaSnapshot.v2(),
                List.of()
            ),
            RunStatus.UPLOADED,
            0,
            1,
            0,
            0,
            null,
            null,
            0,
            RunType.INITIAL,
            null,
            null,
            4,
            NOW.minusSeconds(20),
            NOW.minusSeconds(20),
            null,
            NOW,
            null,
            null,
            null,
            List.of(),
            NOW,
            null,
            "Launch audit",
            "Description"
        );
    }
}
