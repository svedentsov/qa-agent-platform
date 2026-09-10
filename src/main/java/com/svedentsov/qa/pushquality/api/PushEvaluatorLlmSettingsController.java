package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort.Values;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorLlmSettingsContracts.AvailableModelsView;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorLlmSettingsContracts.EvaluatorSettingsView;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorLlmSettingsContracts.ProjectSettingsView;
import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/llm-settings")
@Tag(name = "Push Evaluator Library")
public final class PushEvaluatorLlmSettingsController {

    private final PushEvaluatorLlmSettingsService service;

    public PushEvaluatorLlmSettingsController(
        PushEvaluatorLlmSettingsService service
    ) {
        this.service = java.util.Objects.requireNonNull(service, "service");
    }

    @GetMapping(produces = "application/json")
    @Operation(operationId = "readPushProjectLlmSettings")
    public Mono<ResponseEntity<ProjectSettingsView>> readProject(
        @PathVariable UUID projectId
    ) {
        return service.readProject(projectId).map(this::response);
    }

    @PutMapping(consumes = "application/json", produces = "application/json")
    @Operation(operationId = "updatePushProjectLlmSettings")
    public Mono<ResponseEntity<ProjectSettingsView>> updateProject(
        @PathVariable UUID projectId,
        @Valid @RequestBody UpdateRequest request
    ) {
        return service.updateProject(
            projectId,
            request.expectedRevision(),
            request.values()
        ).map(this::response);
    }

    @GetMapping(value = "/models", produces = "application/json")
    @Operation(operationId = "listPushProjectLlmModels")
    public Mono<ResponseEntity<AvailableModelsView>> models(
        @PathVariable UUID projectId
    ) {
        return service.availableModels(projectId).map(this::response);
    }

    @GetMapping(value = "/evaluators/{evaluatorCode}", produces = "application/json")
    @Operation(operationId = "readPushEvaluatorLlmSettings")
    public Mono<ResponseEntity<EvaluatorSettingsView>> readEvaluator(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode
    ) {
        return service.readEvaluator(projectId, evaluatorCode)
            .map(this::response);
    }

    @PutMapping(
        value = "/evaluators/{evaluatorCode}",
        consumes = "application/json",
        produces = "application/json"
    )
    @Operation(operationId = "updatePushEvaluatorLlmSettings")
    public Mono<ResponseEntity<EvaluatorSettingsView>> updateEvaluator(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @Valid @RequestBody UpdateRequest request
    ) {
        return service.updateEvaluator(
            projectId,
            evaluatorCode,
            request.expectedRevision(),
            request.values()
        ).map(this::response);
    }

    @DeleteMapping(
        value = "/evaluators/{evaluatorCode}",
        produces = "application/json"
    )
    @Operation(operationId = "inheritPushProjectLlmSettings")
    public Mono<ResponseEntity<EvaluatorSettingsView>> inherit(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @RequestParam @Min(0) long expectedRevision
    ) {
        return service.inheritProjectSettings(
            projectId,
            evaluatorCode,
            expectedRevision
        ).map(this::response);
    }

    private <T> ResponseEntity<T> response(T value) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(value);
    }

    public record UpdateRequest(
        @NotNull @Min(0) Long expectedRevision,
        @NotBlank @Size(max = 200) String modelName,
        @NotNull @JsonDeserialize(using = TemperatureDeserializer.class)
        BigDecimal temperature
    ) {
        @JsonAnySetter
        public void rejectUnknown(String name, Object value) {
            throw new IllegalArgumentException("Unknown LLM settings field");
        }

        Values values() {
            return new Values(
                PushLlmProvider.OLLAMA,
                modelName,
                temperature
            );
        }
    }

    /**
     * Accepts a JSON number or a Russian decimal string, never booleans/null.
     */
    public static final class TemperatureDeserializer
        extends StdDeserializer<BigDecimal> {

        public TemperatureDeserializer() {
            super(BigDecimal.class);
        }

        @Override
        public BigDecimal deserialize(
            JsonParser parser,
            DeserializationContext context
        ) throws IOException {
            if (parser.hasToken(JsonToken.VALUE_NUMBER_INT)
                || parser.hasToken(JsonToken.VALUE_NUMBER_FLOAT)) {
                return parser.getDecimalValue();
            }
            if (parser.hasToken(JsonToken.VALUE_STRING)) {
                String source = parser.getText().trim();
                if (source.matches("[0-9]+(?:[.,][0-9]{1,4})?")) {
                    try {
                        return new BigDecimal(source.replace(',', '.'));
                    } catch (NumberFormatException ignored) {
                        // Report the same bounded transport validation below.
                    }
                }
            }
            return context.reportInputMismatch(
                BigDecimal.class,
                "Температура должна быть числом от 0 до 2"
            );
        }
    }
}
