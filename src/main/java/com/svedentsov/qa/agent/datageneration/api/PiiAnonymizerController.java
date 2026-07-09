package com.svedentsov.qa.agent.datageneration.api;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.datageneration.impl.PiiAnonymizerAgent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/agents/pii-anonymizer")
@RequiredArgsConstructor
public class PiiAnonymizerController {

    private final PiiAnonymizerAgent piiAnonymizerAgent;

    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PiiAnonymizerResponse>> anonymize(@RequestBody PiiAnonymizerRequest request) {
        return piiAnonymizerAgent.execute(new AgentContext(payload(request)))
                .map(result -> {
                    PiiAnonymizerResponse response = PiiAnonymizerResponse.from(result, method(request));
                    return result.status() == AgentResult.Status.SUCCESS
                            ? ResponseEntity.ok(response)
                            : ResponseEntity.badRequest().body(response);
                })
                .onErrorResume(error -> {
                    log.warn("PII anonymizer API failed", error);
                    return Mono.just(ResponseEntity.badRequest().body(PiiAnonymizerResponse.failure(error.getMessage(), method(request))));
                });
    }

    private Map<String, Object> payload(PiiAnonymizerRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (hasText(request.text())) {
            payload.put("text", request.text().trim());
        }
        if (request.records() != null && !request.records().isEmpty()) {
            payload.put("records", request.records());
        }
        if (request.fieldsToAnonymize() != null && !request.fieldsToAnonymize().isEmpty()) {
            payload.put("fieldsToAnonymize", request.fieldsToAnonymize());
        }
        payload.put("method", method(request));
        payload.put("locale", hasText(request.locale()) ? request.locale().trim() : "ru");
        return payload;
    }

    private String method(PiiAnonymizerRequest request) {
        return hasText(request.method()) ? request.method().trim().toUpperCase(Locale.ROOT) : "REPLACE";
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    public record PiiAnonymizerRequest(
            String text,
            List<Map<String, Object>> records,
            List<String> fieldsToAnonymize,
            String method,
            String locale
    ) {
    }

    public record PiiAnonymizerResponse(
            boolean success,
            String anonymizedText,
            List<Map<String, Object>> anonymizedRecords,
            List<?> detections,
            int detectionsCount,
            String method,
            String error
    ) {

        private static PiiAnonymizerResponse from(AgentResult result, String fallbackMethod) {
            Map<String, Object> details = result.details() != null ? result.details() : Map.of();
            List<?> detections = details.get("detections") instanceof List<?> values ? values : List.of();
            String method = details.get("method") != null ? details.get("method").toString() : fallbackMethod;
            int detectionsCount = details.get("detectionsCount") instanceof Number count
                    ? count.intValue()
                    : detections.size();

            return new PiiAnonymizerResponse(
                    result.status() == AgentResult.Status.SUCCESS,
                    details.get("anonymizedText") instanceof String text ? text : null,
                    anonymizedRecords(details.get("anonymizedRecords")),
                    detections,
                    detectionsCount,
                    method,
                    result.status() == AgentResult.Status.SUCCESS ? null : result.summary()
            );
        }

        private static PiiAnonymizerResponse failure(String error, String method) {
            return new PiiAnonymizerResponse(false, null, List.of(), List.of(), 0, method, error);
        }

        @SuppressWarnings("unchecked")
        private static List<Map<String, Object>> anonymizedRecords(Object value) {
            return value instanceof List<?> records ? (List<Map<String, Object>>) records : List.of();
        }
    }
}
