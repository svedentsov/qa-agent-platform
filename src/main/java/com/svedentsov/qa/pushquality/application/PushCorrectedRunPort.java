package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .AdmissionCommand;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .CorrectionSource;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.CreatedRun;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .ReplayQuery;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .SelectedCorrection;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Atomic persistence boundary for corrected-run admission.
 */
public interface PushCorrectedRunPort {

    Mono<CreatedRun> findReplay(ReplayQuery query);

    Mono<CreatedRun> admit(AdmissionCommand command);

    Mono<CorrectionSource> findCorrectionSource(
            UUID projectId,
            UUID parentRunId,
            UUID sourceRowId,
            UUID rowEvaluationId
    );

    Mono<SelectedCorrection> findSelectedCorrection(
            UUID projectId,
            UUID childRunId
    );
}
