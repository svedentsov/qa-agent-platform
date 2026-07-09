package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.analytics.model.ReleaseReadinessReport;
import com.svedentsov.qa.agent.analytics.model.RiskMatrixItem;
import com.svedentsov.qa.agent.analytics.model.RiskMatrixReport;
import com.svedentsov.qa.agent.dashboard.model.QaDashboard;
import com.svedentsov.qa.tms.domain.testrun.model.DebtType;
import com.svedentsov.qa.tms.domain.testrun.model.TestDebtReport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class QaCommandCenterService {

    private final AgentPipelineExecutionService orchestratorService;

    public Mono<QaDashboard> generateDashboard(String baseRef, String headRef) {
        String minimalJacocoReport = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><!DOCTYPE report PUBLIC \"-//JACOCO//DTD Report 1.1//EN\" \"report.dtd\"><report name=\"qa-agent-platform\"></report>";

        AgentContext context = new AgentContext(Map.of(
                "oldRef", baseRef,
                "newRef", headRef,
                "jacocoReportContent", minimalJacocoReport,
                "days", 30
        ));

        Mono<List<AgentResult>> readinessMono = orchestratorService.runPipeline("release-readiness-pipeline", context);
        Mono<List<AgentResult>> testDebtMono = orchestratorService.runPipeline("test-debt-report-pipeline", context);
        Mono<List<AgentResult>> riskMatrixMono = orchestratorService.runPipeline("risk-matrix-generation-pipeline", context);

        return Mono.zip(readinessMono, testDebtMono, riskMatrixMono)
                .map(tuple -> {
                    ReleaseReadinessReport readinessReport = extractReport(tuple.getT1(), "releaseReadinessReport", ReleaseReadinessReport.class);
                    TestDebtReport testDebtReport = extractReport(tuple.getT2(), "testDebtReport", TestDebtReport.class);
                    RiskMatrixReport riskMatrixReport = extractReport(tuple.getT3(), "riskMatrixReport", RiskMatrixReport.class);

                    return buildDashboard(readinessReport, testDebtReport, riskMatrixReport);
                });
    }

    private QaDashboard buildDashboard(ReleaseReadinessReport readiness, TestDebtReport debt, RiskMatrixReport matrix) {
        QaDashboard.TestDebtSummary.TestDebtSummaryBuilder debtSummaryBuilder = QaDashboard.TestDebtSummary.builder();
        if (debt != null && debt.items() != null) {
            debtSummaryBuilder
                    .flakyTestCount((int) debt.items().stream().filter(i -> i.type() == DebtType.FLAKY_TEST).count())
                    .slowTestCount((int) debt.items().stream().filter(i -> i.type() == DebtType.SLOW_TEST).count())
                    .disabledTestCount((int) debt.items().stream().filter(i -> i.type() == DebtType.DISABLED_TEST).count())
                    .missingCoverageFileCount((int) debt.items().stream().filter(i -> i.type() == DebtType.MISSING_COVERAGE).count());
        }

        List<RiskMatrixItem> topRisks = (matrix != null && matrix.items() != null)
                ? matrix.items().stream().limit(5).collect(Collectors.toList())
                : List.of();

        return QaDashboard.builder()
                .releaseReadiness(readiness)
                .testDebtSummary(debtSummaryBuilder.build())
                .topRisks(topRisks)
                .build();
    }

    private <T> T extractReport(List<AgentResult> results, String detailKey, Class<T> clazz) {
        try {
            if (results.isEmpty() || results.getLast().details() == null) {
                return null;
            }
            return clazz.cast(results.getLast().details().get(detailKey));
        } catch (Exception e) {
            log.error("Не удалось извлечь отчет '{}' из результатов агента", detailKey, e);
            return null;
        }
    }
}
