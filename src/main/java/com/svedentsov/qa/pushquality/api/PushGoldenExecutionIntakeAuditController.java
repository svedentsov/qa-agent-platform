package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushGoldenExecutionIntakeAuditService;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/golden-datasets/{datasetId}/execution-candidates/{candidateId}")
public final class PushGoldenExecutionIntakeAuditController {
    private final PushGoldenExecutionIntakeAuditService service;
    public PushGoldenExecutionIntakeAuditController(PushGoldenExecutionIntakeAuditService service) {
        this.service=java.util.Objects.requireNonNull(service);
    }
    @GetMapping(value="/intakes",produces=MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushGoldenExecutionIntakeAuditService.Page>> read(@PathVariable UUID projectId,
        @PathVariable UUID datasetId,@PathVariable UUID candidateId,@RequestParam(required=false) UUID afterId,
        @RequestParam(defaultValue="25") int limit) {
        return service.read(projectId,datasetId,candidateId,afterId,limit)
            .map(page->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(page));
    }
}
