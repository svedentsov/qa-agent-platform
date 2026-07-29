package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushExportReportServiceTest {

    @Test
    @Tag("push-quality-soak")
    void fingerprintsOneHundredThousandRowsInBoundedPages() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        int totalRows = 100_000;
        ExportRunContext context = new ExportRunContext(
                projectId,
                runId,
                "a".repeat(64),
                "AVAILABLE",
                new ColumnMapping("user_id", "title", "description"),
                1,
                totalRows,
                1,
                "b".repeat(64)
        );
        ExportSnapshot snapshot = new ExportSnapshot(
                context,
                List.of(),
                com.svedentsov.qa.pushquality.domain.PushReportFingerprint
                        .selectionFingerprint(
                                projectId,
                                runId,
                                List.of()
                        )
        );
        ExportRepository repository = mock(ExportRepository.class);
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger maximumPage = new AtomicInteger();
        long baselineHeap = usedHeapAfterGc();
        AtomicLong peakHeap = new AtomicLong(baselineHeap);
        when(repository.loadRowPage(
                eq(projectId),
                eq(runId),
                anyInt(),
                eq(PushExportReportService.ROW_PAGE_SIZE)
        )).thenAnswer(invocation -> {
            int after = invocation.getArgument(2);
            calls.incrementAndGet();
            int end = Math.min(
                    totalRows,
                    after + PushExportReportService.ROW_PAGE_SIZE
            );
            List<ExportRow> rows = new ArrayList<>(
                    Math.max(0, end - after)
            );
            for (int rowNumber = after + 1;
                 rowNumber <= end;
                 rowNumber++) {
                rows.add(row(runId, rowNumber));
            }
            maximumPage.accumulateAndGet(rows.size(), Math::max);
            if (end > 0 && end % 10_000 == 0) {
                peakHeap.accumulateAndGet(usedHeapAfterGc(), Math::max);
            }
            return Mono.just(rows);
        });
        when(repository.findCompletedRun(runId)).thenReturn(
                Mono.just(context)
        );

        long started = System.nanoTime();
        String fingerprint = new PushExportReportService(repository)
                .fingerprint(ExportType.ANNOTATED_CSV, snapshot)
                .block();
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

        assertThat(fingerprint).matches("[0-9a-f]{64}");
        assertThat(maximumPage).hasValue(
                PushExportReportService.ROW_PAGE_SIZE
        );
        assertThat(calls).hasValue(
                totalRows / PushExportReportService.ROW_PAGE_SIZE + 1
        );
        assertThat(peakHeap.get() - baselineHeap)
                .isLessThan(64L * 1024 * 1024);
        assertThat(elapsed).isLessThan(Duration.ofSeconds(30));
    }

    private static ExportRow row(UUID runId, int rowNumber) {
        return new ExportRow(
                stableUuid(runId + ":row:" + rowNumber),
                stableUuid(runId + ":origin:" + rowNumber),
                stableUuid(runId + ":evaluation:" + rowNumber),
                rowNumber,
                hash("recipient:" + rowNumber),
                hash("content:" + rowNumber),
                "PASS",
                "PASS",
                BigDecimal.valueOf(90),
                "LOW",
                List.of(),
                "[]",
                List.of(),
                null,
                "[]",
                List.of(),
                null,
                false,
                1,
                "rules-v1",
                null,
                null,
                null,
                "recommend-v1"
        );
    }

    private static UUID stableUuid(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String hash(String value) {
        try {
            return java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }

    private static long usedHeapAfterGc() {
        System.gc();
        System.gc();
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }
}
