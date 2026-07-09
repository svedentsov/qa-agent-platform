package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Описывает вложенный компонент Post Run Evaluation Report Writer, используемый в контуре post-run анализа agent runtime.
 */
public class PostRunEvaluationReportWriter {

    private final ObjectMapper objectMapper;

    public PostRunEvaluationReportWriter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper == null ? new ObjectMapper().findAndRegisterModules() : objectMapper;
    }

    public Path write(PostRunEvaluationReport report, Path reportDir) throws IOException {
        if (report == null) {
            throw new IllegalArgumentException("report is required");
        }
        Path safeDir = reportDir == null
                ? Path.of("build", "reports", "agent-runtime", "post-run-eval")
                : reportDir;
        Files.createDirectories(safeDir);
        String fileName = safeFileName(report.runId()) + ".json";
        Path target = safeDir.resolve(fileName);
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(target.toFile(), report);
        return target;
    }

    private String safeFileName(String value) {
        if (value == null || value.isBlank()) {
            return "post-run-eval-report";
        }
        return value.trim().replaceAll("[^a-zA-Z0-9._-]+", "_");
    }
}
