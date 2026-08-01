package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .RowSelection;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .StoredSourceRowSummary;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One bounded persistence read for the exact rows selected by a page. */
public interface PushSourceRowSummaryPort {

    Mono<List<StoredSourceRowSummary>> find(
            UUID projectId,
            UUID runId,
            List<RowSelection> selections,
            Instant dataWatermark
    );
}
