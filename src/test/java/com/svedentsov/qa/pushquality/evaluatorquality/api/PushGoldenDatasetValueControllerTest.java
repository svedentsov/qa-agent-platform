package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetValueService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGoldenDatasetValueControllerTest {

    private static final UUID PROJECT = UUID.fromString(
        "76990000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET = UUID.fromString(
        "76990000-0000-4000-8000-000000000002"
    );

    @Test
    void returnsNoStorePageWithActualValue() {
        var service = mock(PushGoldenDatasetValueService.class);
        var value = new PushGoldenDatasetValueService.Value(
            UUID.fromString("76990000-0000-4000-8000-000000000003"),
            1, "source-1", "Заголовок", "Текст", "Инсайт",
            "Описание инсайта",
            List.of("positive"), "ELIGIBLE", null,
            3, Instant.parse("2026-09-11T15:00:00Z"),
            Instant.parse("2026-09-11T15:30:00Z")
        );
        var page = new PushGoldenDatasetValueService.Page(
            DATASET, "TOV_LETTER_YO", 0, 100, 600, 1, List.of(value)
        );
        when(service.list(PROJECT, DATASET, 0, 100))
            .thenReturn(Mono.just(page));
        var controller = new PushGoldenDatasetValueController(service);

        var response = controller.list(PROJECT, DATASET, 0, 100).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl())
            .isEqualTo("no-store");
        assertThat(response.getBody()).isEqualTo(page);
        assertThat(response.getBody().items()).singleElement()
            .satisfies(item -> assertThat(item.body())
                .isEqualTo("Текст"));
        verify(service).list(PROJECT, DATASET, 0, 100);
    }
}
