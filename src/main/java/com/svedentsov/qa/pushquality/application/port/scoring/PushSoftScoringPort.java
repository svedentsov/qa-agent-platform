package com.svedentsov.qa.pushquality.application.port.scoring;

import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.SoftScore;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public interface PushSoftScoringPort {

    SoftScore calculate(Map<String, BigDecimal> suppliedDimensions);

    SoftScore calculateEvaluators(
        List<EvaluatorResultEnvelope> evaluatorResults
    );

    Map<String, BigDecimal> dimensionWeights();
}
