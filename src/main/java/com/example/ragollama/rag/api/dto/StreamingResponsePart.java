package com.example.ragollama.rag.api.dto;

import com.example.ragollama.rag.domain.model.QueryFormationStep;
import com.example.ragollama.rag.domain.model.SourceCitation;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        include = JsonTypeInfo.As.PROPERTY,
        property = "type"
)
@JsonSubTypes({
        @JsonSubTypes.Type(value = StreamingResponsePart.Content.class, name = "content"),
        @JsonSubTypes.Type(value = StreamingResponsePart.Sources.class, name = "sources"),
        @JsonSubTypes.Type(value = StreamingResponsePart.Done.class, name = "done"),
        @JsonSubTypes.Type(value = StreamingResponsePart.Error.class, name = "error"),
        @JsonSubTypes.Type(value = StreamingResponsePart.Statistics.class, name = "stats")})
@JsonInclude(JsonInclude.Include.NON_NULL)
public sealed interface StreamingResponsePart {

    record Content(String text) implements StreamingResponsePart {}

    record Sources(List<SourceCitation> sources, List<QueryFormationStep> queryFormationHistory,
                   String finalPrompt) implements StreamingResponsePart {}

    record Done(String message) implements StreamingResponsePart {}

    record Error(String message) implements StreamingResponsePart {}

    @Schema(description = "Метрики генерации")
    record Statistics(
            String model,
            Integer totalTokens,
            Long durationMs,
            Double tokensPerSecond
    ) implements StreamingResponsePart {}
}
