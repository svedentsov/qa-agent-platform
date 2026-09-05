package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
        .FloorEvaluation;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
        .FloorEvaluationState;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
        .RowDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.CorrectedSelection;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.EvaluatorExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.PushEvaluationFilter;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSelection;
import com.svedentsov.qa.pushquality.domain.PushReportFingerprint;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreFloorScope;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreThresholdOperator;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import com.svedentsov.qa.pushquality.infrastructure.InMemoryPushArtifactStore;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityStorageProperties;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.publisher.Flux;

import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushExportCsvWriterTest {

    @TempDir
    Path temporary;

    @Test
    void annotatedCsvHasCanonicalColumnsAndEscapesEverySourceTextField()
            throws Exception {
        UUID projectId = uuid("annotated-project");
        UUID runId = uuid("annotated-run");
        var artifacts = artifacts();
        String source = "id,insight_title,insight_description,push_title,push_text\r\n"
                + "=recipient,=insight,@insight description,\"  +title\",@description\r\n";
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                        source.getBytes(StandardCharsets.UTF_8)
                ))
        ).block();
        NormalizedContent content = new NormalizedContent(
                "  +title",
                "@description",
                "=insight",
                "@insight description"
        );
        ExportRow row = row(
                runId,
                "a".repeat(64),
                PushContentFingerprints.normalizedContentHash(content)
        );
        ExportRunContext context = context(projectId, runId);
        ExportSnapshot snapshot = new ExportSnapshot(
                context,
                List.of(),
                PushReportFingerprint.selectionFingerprint(
                        projectId,
                        runId,
                        List.of()
                )
        );
        var writer = new PushExportCsvWriter(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                (ignoredProject, ignoredRaw) -> "a".repeat(64),
                new PushCsvSpreadsheetSanitizer(),
                repository(context, row)
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.writeAnnotated(snapshot, output).block();

        assertThat(sha256(output.toByteArray()))
                .matches("[0-9a-f]{64}");

        try (CSVParser parsed = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .get()
                .parse(new StringReader(output.toString(StandardCharsets.UTF_8)))) {
            assertThat(parsed.getHeaderNames()).containsExactly(
                    "id",
                    "insight_title",
                    "insight_description",
                    "push_title",
                    "push_text",
                    "system_verdict",
                    "effective_verdict",
                    "quality_score",
                    "max_severity",
                    "issue_codes",
                    "evidence",
                    "claim_types",
                    "cluster_id",
                    "requires_human_review",
                    "initial_row_evaluation_id",
                    "evaluation_profile_version",
                    "model_capability_profile_version",
                    "model_fingerprint",
                    "decision_policy_outcome"
            );
            var record = parsed.getRecords().getFirst();
            assertThat(record.get("id"))
                    .isEqualTo("'=recipient");
            assertThat(record.get("insight_title")).isEqualTo("'=insight");
            assertThat(record.get("insight_description"))
                    .isEqualTo("'@insight description");
            assertThat(record.get("push_title")).isEqualTo("'  +title");
            assertThat(record.get("push_text")).isEqualTo("'@description");
            assertThat(record.get("system_verdict")).isEqualTo("WARN");
            assertThat(record.get("quality_score")).isEqualTo("75.5");
            assertThat(record.get("decision_policy_outcome")).isEmpty();
        }
    }

    @Test
    void annotatedCsvExportsTypedFiredFloorLineage() throws Exception {
        UUID projectId = uuid("policy-annotated-project");
        UUID runId = uuid("policy-annotated-run");
        var artifacts = artifacts();
        String source = "id,insight_title,insight_description,push_title,push_text\r\n"
                + "recipient,Insight,Context,Title,Description\r\n";
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                        source.getBytes(StandardCharsets.UTF_8)
                ))
        ).block();
        NormalizedContent content = new NormalizedContent(
                "Title",
                "Description",
                "Insight",
                "Context"
        );
        ExportRow base = row(
                runId,
                "a".repeat(64),
                PushContentFingerprints.normalizedContentHash(content)
        );
        UUID evaluatorVersionId = uuid("policy-evaluator-version");
        FloorEvaluation breached = new FloorEvaluation(
                ScoreFloorScope.EVALUATOR,
                "CHECK_POLICY",
                evaluatorVersionId,
                new BigDecimal("0.75"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                new BigDecimal("0.70"),
                ReviewAction.REVIEW,
                FloorEvaluationState.BREACHED,
                true,
                false
        );
        RowDecisionProvenance outcome = RowDecisionProvenance.fromPolicyEvaluation(
                "push-score-decision-policy-snapshot-v1",
                "d".repeat(64),
                new BigDecimal("0.90"),
                Verdict.PASS,
                Verdict.REVIEW,
                false,
                List.of(breached),
                List.of()
        );
        ExportRow row = new ExportRow(
                base.rowId(),
                base.originRowId(),
                base.rowEvaluationId(),
                base.rowNumber(),
                base.userIdHmac(),
                base.contentHash(),
                "REVIEW",
                "REVIEW",
                new BigDecimal("90.000"),
                base.maximumSeverity(),
                base.issueCodes(),
                base.evidenceJson(),
                base.claimTypes(),
                base.clusterId(),
                base.requiresHumanReview(),
                base.profileVersion(),
                base.ruleVersion(),
                base.modelCapabilityProfileVersion(),
                base.modelFingerprint(),
                base.evaluatorResultsJson(),
                outcome
        );
        ExportRunContext legacyContext = context(projectId, runId);
        ExportRunContext context = new ExportRunContext(
                legacyContext.projectId(),
                legacyContext.runId(),
                legacyContext.sourceSha256(),
                legacyContext.sourceState(),
                legacyContext.inputSchema(),
                legacyContext.decisionVersion(),
                legacyContext.totalRows(),
                legacyContext.profileVersion(),
                legacyContext.configFingerprint(),
                "push-score-decision-policy-v1",
                "d".repeat(64)
        );
        ExportSnapshot snapshot = new ExportSnapshot(
                context,
                List.of(),
                PushReportFingerprint.selectionFingerprint(
                        projectId,
                        runId,
                        List.of()
                )
        );
        var writer = new PushExportCsvWriter(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                (ignoredProject, ignoredRaw) -> "a".repeat(64),
                new PushCsvSpreadsheetSanitizer(),
                repository(context, row)
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.writeAnnotated(snapshot, output).block();

        try (CSVParser parsed = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .get()
                .parse(new StringReader(output.toString(StandardCharsets.UTF_8)))) {
            String policyJson = parsed.getRecords().getFirst()
                    .get("decision_policy_outcome");
            assertThat(policyJson)
                    .contains("\"policyDigest\":\"" + "d".repeat(64))
                    .contains("\"state\":\"BREACHED\"")
                    .contains("\"evaluatorVersionId\":\""
                            + evaluatorVersionId + "\"")
                    .contains("\"minimumScore\":0.75")
                    .contains("\"observedScore\":0.70")
                    .contains("\"advisory\":true");
        }
    }

    @Test
    void detailedEvaluatorCsvHasOneRecordPerCheckWithReadableMetadata()
            throws Exception {
        UUID projectId = uuid("detailed-project");
        UUID runId = uuid("detailed-run");
        var artifacts = artifacts();
        String source = "id,insight_title,insight_description,push_title,push_text\r\n"
                + "recipient,Push insight,Push context,Push title,Push description\r\n";
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                        source.getBytes(StandardCharsets.UTF_8)
                ))
        ).block();
        NormalizedContent content = new NormalizedContent(
                "Push title",
                "Push description",
                "Push insight",
                "Push context"
        );
        String evaluatorResults = """
                [{
                  "evaluatorCode":"CHECK_ONE",
                  "evaluatorName":"Первая проверка",
                  "evaluatorDescription":"Описание первой проверки",
                  "familyCode":"STYLE",
                  "scoreGroupId":"QUALITY",
                  "applicability":"APPLICABLE",
                  "status":"COMPLETED",
                  "executionStatus":"COMPLETED",
                  "rawScore":0.75,
                  "score":75,
                  "reason":"=Нужна формула",
                  "evidence":[{"field":"title","quote":"Push"}],
                  "safeSummaryCode":"EVALUATOR_SCORE_AVAILABLE",
                  "outcomeCode":null,
                  "evaluatorVersion":3,
                  "evaluatorVersionId":"00000000-0000-4000-8000-000000000003",
                  "scoreScaleVersion":"scale-v2",
                  "configuredFormulaWeight":2,
                  "effectiveFormulaWeight":0.4,
                  "weightedFormulaContribution":0.3,
                  "scoreContribution":30,
                  "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
                  "resultSchemaVersion":"result-v2"
                },{
                  "evaluatorCode":"CHECK_TWO",
                  "evaluatorName":"Вторая проверка",
                  "evaluatorDescription":"Описание второй проверки",
                  "familyCode":"FORMAT",
                  "applicability":"APPLICABLE",
                  "status":"COMPLETED",
                  "executionStatus":"COMPLETED",
                  "rawScore":1,
                  "score":100,
                  "reason":"Соответствует",
                  "evidence":[]
                }]
                """;
        ExportRow row = row(
                runId,
                1,
                "a".repeat(64),
                PushContentFingerprints.normalizedContentHash(content),
                evaluatorResults
        );
        ExportRunContext context = context(projectId, runId);
        ExportSnapshot snapshot = new ExportSnapshot(
                context,
                List.of(),
                PushReportFingerprint.selectionFingerprint(
                        projectId,
                        runId,
                        List.of()
                )
        );
        var writer = new PushExportCsvWriter(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                (ignoredProject, ignoredRaw) -> "a".repeat(64),
                new PushCsvSpreadsheetSanitizer(),
                repository(context, row)
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.writeEvaluatorResults(snapshot, output).block();

        try (CSVParser parsed = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .get()
                .parse(new StringReader(
                        output.toString(StandardCharsets.UTF_8)
                ))) {
            assertThat(parsed.getHeaderNames()).containsSequence(
                    "получатель",
                    "заголовок_инсайта",
                    "описание_инсайта",
                    "заголовок_пуша",
                    "содержимое_пуша",
                    "статус_строки",
                    "итоговый_вердикт_строки",
                    "оценка_строки",
                    "оценка_проверки",
                    "код_проверки",
                    "название_проверки",
                    "описание_проверки",
                    "группа_проверки"
            );
            assertThat(parsed.getHeaderNames()).contains(
                    "статус",
                    "балл_0_1",
                    "балл_0_100",
                    "итог"
            );
            var records = parsed.getRecords();
            assertThat(records).hasSize(2);
            assertThat(records.getFirst().get("получатель"))
                    .isEqualTo("recipient");
            assertThat(records.getFirst().get("заголовок_инсайта"))
                    .isEqualTo("Push insight");
            assertThat(records.getFirst().get("описание_инсайта"))
                    .isEqualTo("Push context");
            assertThat(records.getFirst().get("заголовок_пуша"))
                    .isEqualTo("Push title");
            assertThat(records.getFirst().get("оценка_строки"))
                    .isEqualTo("75.5");
            assertThat(records.getFirst().get("оценка_проверки"))
                    .isEqualTo("75");
            assertThat(records.getFirst().get("название_проверки"))
                    .isEqualTo("Первая проверка");
            assertThat(records.getFirst().get("описание_проверки"))
                    .isEqualTo("Описание первой проверки");
            assertThat(records.getFirst().get("группа_проверки"))
                    .isEqualTo("STYLE");
            assertThat(records.getFirst().get("балл_0_1"))
                    .isEqualTo("0.75");
            assertThat(records.getFirst().get("балл_0_100"))
                    .isEqualTo("75");
            assertThat(records.getFirst().get("итог"))
                    .isEqualTo("'=Нужна формула");
            assertThat(records.getFirst().get("доказательства"))
                    .contains("Push");
            assertThat(records.get(1).get("код_проверки"))
                    .isEqualTo("CHECK_TWO");
        }
    }

    @Test
    void detailedEvaluatorCsvMarksEveryUnstartedCheckWithoutFakeScores()
            throws Exception {
        UUID projectId = uuid("paused-detailed-project");
        UUID runId = uuid("paused-detailed-run");
        var artifacts = artifacts();
        String source = "id,insight_title,insight_description,push_title,push_text\r\n"
                + "recipient-1,,,Completed title,Completed description\r\n"
                + "recipient-2,,,Pending title,Pending description\r\n";
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                        source.getBytes(StandardCharsets.UTF_8)
                ))
        ).block();
        ExportRunContext context = new ExportRunContext(
                projectId,
                runId,
                "b".repeat(64),
                "AVAILABLE",
                InputSchemaSnapshot.v2(),
                1,
                2,
                1,
                "c".repeat(64)
        );
        EvaluatorExportRow completed = new EvaluatorExportRow(
                com.svedentsov.qa.pushquality.domain.PushStableIds.forRunRow(
                        runId,
                        1,
                        "row"
                ),
                1,
                "a".repeat(64),
                PushContentFingerprints.normalizedContentHash(
                        new NormalizedContent(
                                "Completed title",
                                "Completed description"
                        )
                ),
                "COMPLETED",
                "PASS",
                BigDecimal.valueOf(90),
                """
                    [{"evaluatorCode":"CHECK_ONE","status":"COMPLETED",
                      "executionStatus":"COMPLETED","score":80,
                      "reason":"Проверка выполнена"},
                     {"evaluatorCode":"CHECK_TWO","status":"COMPLETED",
                      "executionStatus":"COMPLETED","score":100,
                      "reason":"Проверка выполнена"}]
                    """
        );
        EvaluatorExportRow pending = new EvaluatorExportRow(
                com.svedentsov.qa.pushquality.domain.PushStableIds.forRunRow(
                        runId,
                        2,
                        "row"
                ),
                2,
                "a".repeat(64),
                PushContentFingerprints.normalizedContentHash(
                        new NormalizedContent(
                                "Pending title",
                                "Pending description"
                        )
                ),
                "NOT_STARTED",
                null,
                null,
                """
                    [{"evaluatorCode":"CHECK_ONE","status":"NOT_CALCULATED",
                      "executionStatus":"NOT_STARTED",
                      "reason":"Проверка не запускалась"},
                     {"evaluatorCode":"CHECK_TWO","status":"NOT_CALCULATED",
                      "executionStatus":"NOT_STARTED",
                      "reason":"Проверка не запускалась"}]
                    """
        );
        ExportRepository repository = mock(ExportRepository.class);
        when(repository.loadEvaluatorResultRowPage(
                projectId,
                runId,
                0,
                PushExportReportService.ROW_PAGE_SIZE
        )).thenReturn(reactor.core.publisher.Mono.just(
                List.of(completed, pending)
        ));
        when(repository.findReportableRun(runId)).thenReturn(
                reactor.core.publisher.Mono.just(context)
        );
        ExportSnapshot snapshot = new ExportSnapshot(
                context,
                List.of(),
                PushReportFingerprint.selectionFingerprint(
                        projectId,
                        runId,
                        List.of()
                )
        );
        var writer = new PushExportCsvWriter(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                (ignoredProject, ignoredRaw) -> "a".repeat(64),
                new PushCsvSpreadsheetSanitizer(),
                repository
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.writeEvaluatorResults(snapshot, output).block();

        try (CSVParser parsed = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .get()
                .parse(new StringReader(
                        output.toString(StandardCharsets.UTF_8)
                ))) {
            var records = parsed.getRecords();
            assertThat(records).hasSize(4);
            assertThat(records.subList(0, 2))
                    .allSatisfy(record -> {
                        assertThat(record.get("статус_строки"))
                                .isEqualTo("COMPLETED");
                        assertThat(record.get("статус"))
                                .isEqualTo("COMPLETED");
                        assertThat(record.get("оценка_проверки"))
                                .isNotBlank();
                    });
            assertThat(records.subList(2, 4))
                    .allSatisfy(record -> {
                        assertThat(record.get("статус_строки"))
                                .isEqualTo("NOT_STARTED");
                        assertThat(record.get("статус"))
                                .isEqualTo("NOT_CALCULATED");
                        assertThat(record.get("технический_статус"))
                                .isEqualTo("NOT_STARTED");
                        assertThat(record.get("оценка_строки")).isBlank();
                        assertThat(record.get("оценка_проверки")).isBlank();
                        assertThat(record.get("балл_0_1")).isBlank();
                        assertThat(record.get("балл_0_100")).isBlank();
                        assertThat(record.get("итог"))
                                .isEqualTo("Проверка не запускалась");
                    });
        }
    }

    @Test
    void correctedCsvUsesOnlyTheExplicitSelectedRevisionAndLeavesSourceImmutable()
            throws Exception {
        UUID projectId = uuid("corrected-project");
        UUID runId = uuid("corrected-run");
        var artifacts = artifacts();
        String source = "id,insight_title,insight_description,push_title,push_text\r\n"
                + "u-1,original insight,original context,original title,original description\r\n";
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                        source.getBytes(StandardCharsets.UTF_8)
                ))
        ).block();
        NormalizedContent original = new NormalizedContent(
                "original title",
                "original description",
                "original insight",
                "original context"
        );
        NormalizedContent edited = new NormalizedContent(
                "=edited title",
                "edited description",
                "edited insight",
                "edited context"
        );
        UUID artifactId = uuid("corrected-artifact");
        artifacts.storeNormalizedRow(
                projectId,
                runId,
                artifactId,
                edited
        ).block();
        ExportRow row = row(
                runId,
                "a".repeat(64),
                PushContentFingerprints.normalizedContentHash(original)
        );
        CorrectedSelection selection = new CorrectedSelection(
                row.rowId(),
                row.originRowId(),
                uuid("corrected-evaluation"),
                uuid("corrected-revision"),
                artifactId,
                1,
                PushContentFingerprints.normalizedContentHash(edited),
                "PASS",
                BigDecimal.valueOf(91),
                "LOW",
                List.of(),
                1,
                "rules-v1",
                null,
                null
        );
        ExportRunContext context = context(projectId, runId);
        var requested = List.of(
                new com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSelection(
                        row.rowId(),
                        selection.rowEvaluationId()
                )
        );
        ExportSnapshot snapshot = new ExportSnapshot(
                context,
                List.of(selection),
                PushReportFingerprint.selectionFingerprint(
                        projectId,
                        runId,
                        requested
                )
        );
        var writer = new PushExportCsvWriter(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                (ignoredProject, ignoredRaw) -> "a".repeat(64),
                new PushCsvSpreadsheetSanitizer(),
                repository(context, row)
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.writeCorrected(snapshot, output).block();

        assertThat(sha256(output.toByteArray()))
                .isEqualTo(
                        "3d770857a02b38ec8f9be8876a646778"
                                + "4479fe6c1c0069b8cee4a69917d478cb"
                );

        String result = output.toString(StandardCharsets.UTF_8);
        assertThat(result)
                .contains("'=edited title")
                .contains(selection.rowEvaluationId().toString())
                .contains(selection.contentRevisionId().toString())
                .contains("evaluation_profile_version")
                .contains("model_capability_profile_version")
                .doesNotContain("recommendation_policy_version")
                .doesNotContain("calibration_profile_version")
                .doesNotContain("original title");
        String restored = artifacts.readSource(
                projectId,
                runId,
                input -> new String(
                        input.readAllBytes(),
                        StandardCharsets.UTF_8
                )
        ).block();
        assertThat(restored).isEqualTo(source);
    }

    @Test
    void annotatedCsvUsesTheSharedHistoricalFilteredSelection()
            throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        var artifacts = artifacts();
        String source = "id,insight_title,insight_description,push_title,push_text\r\n"
                + "u-1,first insight,first context,first title,first description\r\n"
                + "u-2,second insight,second context,second title,second description\r\n";
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                        source.getBytes(StandardCharsets.UTF_8)
                ))
        ).block();
        ExportRow second = row(
                runId,
                2,
                "a".repeat(64),
                PushContentFingerprints.normalizedContentHash(
                        new NormalizedContent(
                                "second title",
                                "second description",
                                "second insight",
                                "second context"
                        )
                )
        );
        ExportRunContext context = new ExportRunContext(
                projectId,
                runId,
                "b".repeat(64),
                "AVAILABLE",
                InputSchemaSnapshot.v2(),
                2,
                2,
                1,
                "c".repeat(64)
        );
        PushEvaluationFilter filter = new PushEvaluationFilter(
                List.of(),
                List.of("WARN"),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of()
        );
        SnapshotSelection selection = new SnapshotSelection(
                projectId,
                runId,
                1,
                Instant.parse("2026-07-28T10:00:00Z"),
                Instant.parse("2026-07-28T09:59:00Z"),
                "c".repeat(64),
                filter,
                filter.fingerprint(),
                "d".repeat(64),
                1,
                false
        );
        ExportSnapshot snapshot = new ExportSnapshot(
                context,
                List.of(),
                filter.fingerprint(),
                selection
        );
        ExportRepository repository = mock(ExportRepository.class);
        when(repository.loadRowPage(
                selection,
                0,
                PushExportReportService.ROW_PAGE_SIZE
        )).thenReturn(reactor.core.publisher.Mono.just(
                List.of(second)
        ));
        when(repository.findCompletedRun(runId))
                .thenReturn(reactor.core.publisher.Mono.just(context));
        var writer = new PushExportCsvWriter(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                (ignoredProject, raw) -> "a".repeat(64),
                new PushCsvSpreadsheetSanitizer(),
                repository
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.writeAnnotated(snapshot, output).block();

        String result = output.toString(StandardCharsets.UTF_8);
        assertThat(result)
                .contains("u-2")
                .contains("second title")
                .doesNotContain("u-1")
                .doesNotContain("first title");
    }

    private InMemoryPushArtifactStore artifacts() {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 17);
        return new InMemoryPushArtifactStore();
    }

    private static ExportRunContext context(UUID projectId, UUID runId) {
        return new ExportRunContext(
                projectId,
                runId,
                "b".repeat(64),
                "AVAILABLE",
                InputSchemaSnapshot.v2(),
                1,
                1,
                1,
                "c".repeat(64)
        );
    }

    private static ExportRow row(
            UUID runId,
            String userIdHmac,
            String contentHash
    ) {
        return row(runId, 1, userIdHmac, contentHash);
    }

    private static ExportRow row(
            UUID runId,
            int rowNumber,
            String userIdHmac,
            String contentHash
    ) {
        return row(runId, rowNumber, userIdHmac, contentHash, null);
    }

    private static ExportRow row(
            UUID runId,
            int rowNumber,
            String userIdHmac,
            String contentHash,
            String evaluatorResultsJson
    ) {
        return new ExportRow(
                com.svedentsov.qa.pushquality.domain.PushStableIds.forRunRow(
                        runId,
                        rowNumber,
                        "row"
                ),
                com.svedentsov.qa.pushquality.domain.PushStableIds.forRunRow(
                        runId,
                        rowNumber,
                        "origin"
                ),
                com.svedentsov.qa.pushquality.domain.PushStableIds.forRunRow(
                        runId,
                        rowNumber,
                        "evaluation"
                ),
                rowNumber,
                userIdHmac,
                contentHash,
                "WARN",
                "WARN",
                BigDecimal.valueOf(75.5),
                "MEDIUM",
                List.of("RULE_B", "RULE_A"),
                "[{\"field\":\"title\"}]",
                List.of("PROMO"),
                null,
                true,
                1,
                "rules-v1",
                null,
                null,
                evaluatorResultsJson
        );
    }

    private static ExportRepository repository(
            ExportRunContext context,
            ExportRow row
    ) {
        ExportRepository repository = mock(ExportRepository.class);
        when(repository.loadRowPage(
                context.projectId(),
                context.runId(),
                0,
                PushExportReportService.ROW_PAGE_SIZE
        )).thenReturn(reactor.core.publisher.Mono.just(List.of(row)));
        if (row.evaluatorResultsJson() != null) {
            EvaluatorExportRow evaluatorRow = new EvaluatorExportRow(
                    row.rowId(),
                    row.rowNumber(),
                    row.userIdHmac(),
                    row.contentHash(),
                    "COMPLETED",
                    row.effectiveVerdict(),
                    row.qualityScore(),
                    row.evaluatorResultsJson()
            );
            when(repository.loadEvaluatorResultRowPage(
                    context.projectId(),
                    context.runId(),
                    0,
                    PushExportReportService.ROW_PAGE_SIZE
            )).thenReturn(reactor.core.publisher.Mono.just(
                    List.of(evaluatorRow)
            ));
        }
        when(repository.findCompletedRun(context.runId()))
                .thenReturn(reactor.core.publisher.Mono.just(context));
        when(repository.findReportableRun(context.runId()))
                .thenReturn(reactor.core.publisher.Mono.just(context));
        return repository;
    }

    private static String sha256(byte[] value) throws Exception {
        return java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256")
                        .digest(value)
        );
    }

    private static UUID uuid(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }
}
