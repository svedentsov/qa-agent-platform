package com.svedentsov.qa.pushquality.dataset.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetIndependentControlIsolationPort.Receipt;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetIndependentControlIsolationService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushDatasetIndependentControlIsolationControllerTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void acceptsOnlyPublicationIdAndReturnsMetadataOnlyReceipt() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID manifestId = UUID.randomUUID();
        JsonNode request = mapper.readTree(
            "{\"profilePublicationId\":\"" + publicationId + "\"}"
        );
        JsonNode auditEvidence = mapper.readTree("{\"status\":\"PASSED\"}");
        JsonNode bindingSnapshot = mapper.readTree(
            "{\"evaluatorCode\":\"TOV_POSITIONING_CLAIM\"}"
        );
        Receipt receipt = new Receipt(
            UUID.randomUUID(), projectId, datasetId, revisionId,
            "a".repeat(64), manifestId, "b".repeat(64), publicationId,
            "TOV_POSITIONING_CLAIM", versionId, 3, "c".repeat(64),
            bindingSnapshot, Instant.parse("2026-09-24T10:00:00Z"),
            "d".repeat(64), 8, 8, 120, "e".repeat(64), "f".repeat(64),
            auditEvidence, "CLEAN", "1".repeat(64), "2".repeat(64),
            "issuer", Instant.parse("2026-09-24T10:01:00Z"), false
        );
        PushDatasetIndependentControlIsolationService service =
            mock(PushDatasetIndependentControlIsolationService.class);
        when(service.attest(projectId, datasetId, revisionId, publicationId,
            "receipt-idempotency-key-1")).thenReturn(Mono.just(receipt));
        PushDatasetIndependentControlIsolationController controller =
            new PushDatasetIndependentControlIsolationController(service);

        StepVerifier.create(controller.attest(projectId, datasetId, revisionId,
                "receipt-idempotency-key-1", request))
            .assertNext(response -> {
                assertThat(response.getStatusCode().value()).isEqualTo(201);
                assertThat(response.getBody()).isNotNull();
                assertThat(response.getBody().status()).isEqualTo("CLEAN");
                assertThat(response.getBody().sourceReadyManifestId())
                    .isEqualTo(manifestId);
                assertThat(response.getBody().evidenceSha256())
                    .isEqualTo("f".repeat(64));
                assertThat(response.getBody().toString())
                    .doesNotContain("auditEvidence", "sourceInput", "oracle");
            })
            .verifyComplete();
        verify(service).attest(projectId, datasetId, revisionId, publicationId,
            "receipt-idempotency-key-1");
    }

    @Test
    void rejectsClientSuppliedAdmissionFields() throws Exception {
        PushDatasetIndependentControlIsolationService service =
            mock(PushDatasetIndependentControlIsolationService.class);
        PushDatasetIndependentControlIsolationController controller =
            new PushDatasetIndependentControlIsolationController(service);
        JsonNode request = mapper.readTree(
            "{\"profilePublicationId\":\"" + UUID.randomUUID()
                + "\",\"status\":\"CLEAN\"}"
        );

        assertThatThrownBy(() -> controller.attest(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            "receipt-idempotency-key-2", request))
            .isInstanceOf(PushQualityFailure.class);
        verifyNoInteractions(service);
    }
}
