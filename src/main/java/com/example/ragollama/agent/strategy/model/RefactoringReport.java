package com.example.ragollama.agent.strategy.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Стратегический отчет с предложениями по рефакторингу")
@JsonIgnoreProperties(ignoreUnknown = true)
public record RefactoringReport(
        String summary,
        List<RefactoringCandidate> refactoringCandidates
) {
}
