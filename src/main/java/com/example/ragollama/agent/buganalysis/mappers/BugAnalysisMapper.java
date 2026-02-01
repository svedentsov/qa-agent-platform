package com.example.ragollama.agent.buganalysis.mappers;

import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.buganalysis.model.BugAnalysisReport;
import com.example.ragollama.agent.buganalysis.model.BugReportSummary;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

@Component
@Slf4j
public class BugAnalysisMapper {

    @SuppressWarnings("unchecked")
    public BugAnalysisReport toReport(List<AgentResult> results) {
        if (results == null || results.isEmpty()) {
            log.warn("BugAnalysisMapper получил пустой список результатов. Возвращается пустой отчет.");
            return new BugAnalysisReport(
                    new BugReportSummary("Анализ не выполнен", Collections.emptyList(), "", ""),
                    false,
                    Collections.emptyList()
            );
        }

        AgentResult finalResult = results.getLast();
        var details = finalResult.details();

        BugReportSummary summary = (BugReportSummary) details.get("bugReportSummary");
        boolean isDuplicate = (boolean) details.getOrDefault("isDuplicate", false);
        List<String> candidates = (List<String>) details.getOrDefault("candidates", List.of());

        if (summary == null) {
            throw new IllegalStateException("Результат конвейера не содержит обязательный 'bugReportSummary'.");
        }

        return new BugAnalysisReport(summary, isDuplicate, candidates);
    }
}
