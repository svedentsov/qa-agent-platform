package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.svedentsov.qa.pushquality.application.PushProjectSemanticBudgetPort;
import com.svedentsov.qa.pushquality.application.PushProjectSemanticBudgetService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.io.IOException;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/semantic-budget")
@Tag(name="Push Evaluator Library")
public final class PushProjectSemanticBudgetController {
    public record UpdateRequest(
        @NotNull @Min(0) @JsonDeserialize(using=ExactLongDeserializer.class) Long expectedRevision,
        @NotNull @Min(0) @JsonDeserialize(using=ExactLongDeserializer.class) Long monthlyCallLimit,
        @NotNull @Min(0) @JsonDeserialize(using=ExactLongDeserializer.class) Long monthlyTokenLimit,
        @NotNull @Min(0) @JsonDeserialize(using=ExactLongDeserializer.class) Long diagnosticCallLimit,
        @NotNull @Min(0) @JsonDeserialize(using=ExactLongDeserializer.class) Long diagnosticTokenLimit
    ) {
        @JsonAnySetter public void rejectUnknown(String name,Object value) { throw new IllegalArgumentException("Unknown project budget field"); }
        PushProjectSemanticBudgetPort.Limits limits() { return new PushProjectSemanticBudgetPort.Limits(monthlyCallLimit,monthlyTokenLimit,diagnosticCallLimit,diagnosticTokenLimit); }
    }
    /** Do not silently truncate a fractional ceiling or coerce strings/booleans. */
    public static final class ExactLongDeserializer extends StdDeserializer<Long> {
        public ExactLongDeserializer() { super(Long.class); }
        @Override public Long deserialize(JsonParser parser,DeserializationContext context) throws IOException {
            if(!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                return context.reportInputMismatch(Long.class,"Project budget fields must be integer JSON numbers");
            }
            return parser.getLongValue();
        }
    }
    private final PushProjectSemanticBudgetService service;
    public PushProjectSemanticBudgetController(PushProjectSemanticBudgetService service) { this.service=java.util.Objects.requireNonNull(service); }

    @GetMapping(produces="application/json")
    @Operation(operationId="readPushProjectSemanticBudget")
    public Mono<ResponseEntity<PushProjectSemanticBudgetPort.Snapshot>> read(@PathVariable UUID projectId) {
        return service.read(projectId).map(PushProjectSemanticBudgetController::response);
    }
    @PutMapping(consumes="application/json",produces="application/json")
    @Operation(operationId="updatePushProjectSemanticBudget")
    public Mono<ResponseEntity<PushProjectSemanticBudgetPort.Snapshot>> update(@PathVariable UUID projectId,@Valid @RequestBody UpdateRequest request) {
        return service.update(projectId,request.expectedRevision(),request.limits()).map(PushProjectSemanticBudgetController::response);
    }
    private static ResponseEntity<PushProjectSemanticBudgetPort.Snapshot> response(PushProjectSemanticBudgetPort.Snapshot value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
    }
}
