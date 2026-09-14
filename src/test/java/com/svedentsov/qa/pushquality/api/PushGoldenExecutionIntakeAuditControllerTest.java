package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushGoldenExecutionIntakeAuditService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import static org.mockito.Mockito.*;

class PushGoldenExecutionIntakeAuditControllerTest {
    @Test void carriesExactScopeAndCursorAndDisablesCaching() {
        var service=mock(PushGoldenExecutionIntakeAuditService.class);
        var project=UUID.randomUUID(); var dataset=UUID.randomUUID(); var candidate=UUID.randomUUID(); var cursor=UUID.randomUUID();
        when(service.read(project,dataset,candidate,cursor,10)).thenReturn(Mono.just(new PushGoldenExecutionIntakeAuditService.Page(List.of(),null)));
        var client=WebTestClient.bindToController(new PushGoldenExecutionIntakeAuditController(service)).build();
        client.get().uri("/api/v1/projects/"+project+"/push-quality/golden-datasets/"+dataset+"/execution-candidates/"+candidate
            +"/intakes?afterId="+cursor+"&limit=10").exchange().expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control","no-store").expectBody().jsonPath("$.items").isEmpty();
        verify(service).read(project,dataset,candidate,cursor,10);
    }
}
