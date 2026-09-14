package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushGoldenExecutionSourcePreparation;

import com.svedentsov.qa.pushquality.application.PushGoldenExecutionIntakePreparationService;
import com.svedentsov.qa.pushquality.application.PushGoldenExecutionIntakeService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

/** Author-only redacted preview; this endpoint is not the blind reviewer projection. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}")
public final class PushGoldenExecutionIntakeController {
    private static final String PROFILE="/executions/{runId}/attempts/{attemptId}/members/{memberId}/golden-candidates";
    private static final String DIAGNOSTIC="/versions/{versionId}/test-runs/{runId}/attempts/{attemptId}/members/{memberId}/golden-candidates";
    public record Preview(UUID datasetId,long datasetRevision,String confirmationDigest,Instant expiresAt,
                          String title,String body,String campaignContext,String insightTitle,String insightDescription,
                          String contentPreparationVersion) {
        @Override public String toString() { return "GoldenIntakePreview[REDACTED]"; }
    }
    public record CreateBody(@NotNull UUID datasetId,
                             @NotBlank @Pattern(regexp="[a-f0-9]{64}") String confirmationDigest,
                             @NotNull PushGoldenExecutionIntakeService.ExpectedResult expectedResult,
                             @NotBlank @Size(max=4000) String rationale) {
        @Override public String toString() { return "GoldenIntakeCreateBody[REDACTED]"; }
    }
    private final PushGoldenExecutionIntakePreparationService preparation;
    private final PushGoldenExecutionIntakeService intake;
    public PushGoldenExecutionIntakeController(PushGoldenExecutionIntakePreparationService preparation,
                                               PushGoldenExecutionIntakeService intake) {
        this.preparation=Objects.requireNonNull(preparation); this.intake=Objects.requireNonNull(intake);
    }
    @GetMapping(value={PROFILE+"/preview",DIAGNOSTIC+"/preview"},produces=MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<Preview>> preview(@PathVariable UUID projectId,@PathVariable String evaluatorCode,
        @PathVariable UUID runId,@PathVariable UUID attemptId,@PathVariable String memberId,
        @PathVariable(required=false) UUID versionId,@RequestParam UUID datasetId) {
        var source=versionId==null?preparation.profile(projectId,evaluatorCode,runId,attemptId,memberId,datasetId)
            :preparation.diagnostic(projectId,evaluatorCode,versionId,runId,attemptId,memberId,datasetId);
        return source.map(value->{
            var content=value.prepared().content();
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Preview(datasetId,value.datasetRevision(),
                value.confirmationDigest(),value.expiresAt(),content.title(),content.body(),content.campaignContext(),
                content.insightTitle(),content.insightDescription(),PushGoldenExecutionSourcePreparation.VERSION));
        });
    }
    @PostMapping(value={PROFILE,DIAGNOSTIC},consumes=MediaType.APPLICATION_JSON_VALUE,produces=MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushGoldenExecutionIntakeService.Result>> create(@PathVariable UUID projectId,
        @PathVariable String evaluatorCode,@PathVariable UUID runId,@PathVariable UUID attemptId,
        @PathVariable String memberId,@PathVariable(required=false) UUID versionId,@Valid @RequestBody CreateBody body) {
        return intake.create(new PushGoldenExecutionIntakeService.Request(projectId,evaluatorCode,versionId,runId,attemptId,
            memberId,body.datasetId(),body.confirmationDigest(),body.expectedResult(),body.rationale()))
            .map(value->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value));
    }
}
