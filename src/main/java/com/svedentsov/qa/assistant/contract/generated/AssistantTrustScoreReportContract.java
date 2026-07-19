package com.svedentsov.qa.assistant.contract.generated;

/** Generated from assistant-contract-v1.schema.json. Do not edit manually. */
public interface AssistantTrustScoreReportContract {
    int finalScore();
    int confidenceScore();
    int recencyScore();
    int authorityScore();
    String justification();
}
