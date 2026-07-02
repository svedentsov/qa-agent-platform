package com.svedentsov.qa.orchestration.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.UniversalFacade;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class UniversalControllerTest {

    @Mock
    private UniversalFacade universalFacade;

    @Test
    void askStreamReturnsControlledHttp500ForE2eProbe() {
        UniversalController controller = controller();

        ResponseEntity<?> response = controller.askStream(request("E2E092_ASK_STREAM_HTTP_500")).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(response.getBody()).isEqualTo(Map.of("message", "E2E092 controlled ask-stream HTTP 500"));
        verifyNoInteractions(universalFacade);
    }

    @Test
    void askStreamReturnsNonSseContentTypeForE2eProbe() {
        UniversalController controller = controller();

        ResponseEntity<?> response = controller.askStream(request("E2E093_ASK_STREAM_INVALID_CONTENT_TYPE")).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.TEXT_PLAIN);
        assertThat(response.getBody()).isEqualTo("E2E093 controlled non-SSE response");
        verifyNoInteractions(universalFacade);
    }

    @Test
    void askStreamAbortsAfterPartialContentForE2eProbe() {
        UniversalController controller = controller();

        ResponseEntity<?> response = controller.askStream(request("E2E094_STREAM_ABORT_AFTER_CONTENT")).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.TEXT_EVENT_STREAM);
        @SuppressWarnings("unchecked")
        Flux<ServerSentEvent<String>> body = (Flux<ServerSentEvent<String>>) response.getBody();
        StepVerifier.create(body)
                .assertNext(event -> assertThat(event.data()).contains("\"type\":\"status_update\""))
                .assertNext(event -> assertThat(event.data()).contains("E2E094 partial content before controlled stream abort."))
                .assertNext(event -> assertThat(event.data()).contains("E2E094 controlled stream abort after partial content"))
                .assertNext(event -> assertThat(event.data()).contains("\"type\":\"done\""))
                .verifyComplete();
        verifyNoInteractions(universalFacade);
    }

    private UniversalController controller() {
        return new UniversalController(universalFacade, new ObjectMapper());
    }

    private UniversalRequest request(String query) {
        return new UniversalRequest(
                query,
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
    }
}
