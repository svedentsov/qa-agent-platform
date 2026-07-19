package com.svedentsov.qa.orchestration.runtime.postrun;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Описывает вложенный компонент Post Run Review Properties, используемый в контуре post-run анализа agent runtime.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.agent-runtime.post-run-review")
public class PostRunReviewProperties {

    private boolean enabled = false;
    private boolean asyncEnabled = true;
    private boolean shadowMode = false;
    private boolean createCandidatesInShadow = false;
    private boolean runForSuccessfulTrajectories = true;
    private boolean runForFailedTrajectories = true;
    private boolean runForNoOpSignals = false;
    private boolean recordNoOp = true;
    private boolean allowPolicyRecommendations = false;
    private boolean autoPromote = false;
    private boolean aiReviewerEnabled = false;
    private String reviewerVersion = "v1";
    private int maxCandidatesPerReview = 3;
    private int maxEvidenceChars = 12000;
    private Duration reviewerTimeout = Duration.ofSeconds(45);
    private int retryLimit = 3;
    private Duration retryDelay = Duration.ofMinutes(5);
    private int maxQueuedReviews = 500;
    private int maxFailedRetryableReviews = 100;
    private boolean circuitBreakerEnabled = true;
    private String workerId = "";
    private Duration leaseTtl = Duration.ofMinutes(2);
    private Duration heartbeatInterval = Duration.ofSeconds(20);
    private long pollDelayMs = 1000L;
    private Duration reconciliationLookback = Duration.ofDays(30);
    private Duration evidenceMaxAge = Duration.ofDays(30);
    private int reconciliationBatchSize = 100;
    private List<String> skipReviewerRuntimeModes = new ArrayList<>(List.of("POST_RUN_REVIEWER"));
}
