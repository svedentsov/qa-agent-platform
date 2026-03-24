package com.svedentsov.rag.agent.testanalysis.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.svedentsov.rag.tms.domain.integration.model.TraceabilityLinkInfo;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет от XAI Test Oracle с анализом тестового покрытия")
@JsonIgnoreProperties(ignoreUnknown = true)
public record TestOracleReport(
        @Schema(description = "Матрица трассируемости от теста к требованию")
        List<TraceabilityLinkInfo> traceabilityMatrix,
        @Schema(description = "Требования, не покрытые тестами")
        List<String> coverageGaps,
        @Schema(description = "Общая оценка тестового набора от AI")
        String overallAssessment
) {
}
