package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadModels.Capabilities;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadModels.Comparison;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadModels.ComparisonPage;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadModels.Detail;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadModels.EvidenceItemPage;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadModels.Matrix;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadService.MatrixQuery;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.SERVICE_UNAVAILABLE;

/**
 * Canonical, side-effect-free read API for evaluator quality dynamics.
 * Every payload carries the same server-authoritative capability snapshot.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
public final class PushEvaluatorQualityReadController {

    private final PushEvaluatorQualityReadService reads;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushEvaluatorQualityReadController(
        PushEvaluatorQualityReadService reads,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.reads = reads;
        this.capabilities = capabilities;
    }

    @GetMapping("/push-quality/evaluator-quality/matrix")
    public Mono<ResponseEntity<Matrix>> matrix(
        @PathVariable UUID projectId,
        @RequestParam(required = false) Integer windowDays,
        @RequestParam(required = false) String runScope,
        @RequestParam(required = false) String metric,
        @RequestParam(name = "q", required = false) String search,
        @RequestParam(required = false) Boolean changesOnly,
        @RequestParam(required = false) String cursor,
        @RequestParam(required = false) Integer limit,
        @RequestParam(required = false) String snapshotToken,
        @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false)
        String ifNoneMatch
    ) {
        return enabledCapabilities(projectId)
            .flatMap(access -> reads.matrix(new MatrixQuery(
                projectId, windowDays, runScope, metric, search, changesOnly,
                cursor, limit, snapshotToken
            ), access))
            .map(value -> matrixResponse(value, ifNoneMatch));
    }

    @GetMapping("/push-evaluators/{evaluatorCode}/quality")
    public Mono<ResponseEntity<Detail>> detail(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @RequestParam(required = false) Integer windowDays,
        @RequestParam(required = false) String runScope,
        @RequestParam(required = false) String metric
    ) {
        return enabledCapabilities(projectId)
            .flatMap(access -> reads.evaluatorDetail(
                projectId, evaluatorCode, windowDays, runScope, metric, access
            ))
            .map(value -> noStore(value, value.readModelVersion()));
    }

    @GetMapping("/push-evaluators/{evaluatorCode}/quality-comparisons")
    public Mono<ResponseEntity<ComparisonPage>> comparisons(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @RequestParam(required = false) String cursor,
        @RequestParam(required = false) Integer limit
    ) {
        return enabledCapabilities(projectId)
            .flatMap(access -> reads.comparisonPage(
                projectId, evaluatorCode, cursor, limit, access
            ))
            .map(value -> noStore(value, value.readModelVersion()));
    }

    @GetMapping(
        "/push-evaluators/{evaluatorCode}/quality-comparisons/{comparisonId}"
    )
    public Mono<ResponseEntity<Comparison>> comparison(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @PathVariable UUID comparisonId
    ) {
        return enabledCapabilities(projectId)
            .flatMap(access -> reads.comparison(
                projectId, evaluatorCode, comparisonId, access
            ))
            .map(value -> noStore(value, value.readModelVersion()));
    }

    @GetMapping(
        "/push-evaluators/{evaluatorCode}/quality-comparisons/{comparisonId}/items"
    )
    public Mono<ResponseEntity<EvidenceItemPage>> items(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @PathVariable UUID comparisonId,
        @RequestParam(name = "transition", required = false) String filter,
        @RequestParam(required = false) String cursor,
        @RequestParam(required = false) Integer limit
    ) {
        return enabledCapabilities(projectId)
            .flatMap(access -> reads.comparisonItems(
                projectId, evaluatorCode, comparisonId, filter, cursor, limit,
                access
            ))
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(value));
    }

    private Mono<Capabilities> enabledCapabilities(UUID projectId) {
        return capabilities.capabilities(projectId).flatMap(value ->
            value.reasonCodes().contains("READ_MODEL_FEATURE_DISABLED")
                ? Mono.error(new PushQualityFailure(
                    SERVICE_UNAVAILABLE, "EVALUATOR_QUALITY_READ_MODEL_DISABLED"
                ))
                : Mono.just(value)
        );
    }

    private static ResponseEntity<Matrix> matrixResponse(
        Matrix value,
        String ifNoneMatch
    ) {
        if (matches(ifNoneMatch, value.etag())) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                .cacheControl(CacheControl.noStore())
                .eTag(value.etag())
                .build();
        }
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .eTag(value.etag())
            .body(value);
    }

    private static <T> ResponseEntity<T> noStore(T body, long version) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .eTag("eqd-" + version)
            .body(body);
    }

    private static boolean matches(String header, String etag) {
        if (header == null || header.isBlank() || etag == null) return false;
        String expected = stripEtag(etag);
        for (String candidate : header.split(",")) {
            if ("*".equals(candidate.trim())
                || expected.equals(stripEtag(candidate))) return true;
        }
        return false;
    }

    private static String stripEtag(String value) {
        String result = value == null ? "" : value.trim();
        if (result.startsWith("W/")) result = result.substring(2).trim();
        if (result.length() >= 2 && result.startsWith("\"")
            && result.endsWith("\"")) {
            result = result.substring(1, result.length() - 1);
        }
        return result;
    }
}
