package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Измеримые цели и пределы J2. Значения задаются в базисных пунктах: 10000 = 100%. */
@Component
@ConfigurationProperties(prefix = "app.agent-workflow.regression")
public class RegressionJourneyProperties {

    private int minimumRecallBasisPoints = 9_000;
    private int minimumPrecisionBasisPoints = 7_000;
    private int maximumSelectedTests = 2_000;
    private String prioritizationAlgorithmVersion = "j2-priority-v1";
    private String ciReceiptVerifierId = "j2-authoritative-ci-v1";

    public int getMinimumRecallBasisPoints() {
        return minimumRecallBasisPoints;
    }

    public void setMinimumRecallBasisPoints(int minimumRecallBasisPoints) {
        this.minimumRecallBasisPoints = minimumRecallBasisPoints;
    }

    public int getMinimumPrecisionBasisPoints() {
        return minimumPrecisionBasisPoints;
    }

    public void setMinimumPrecisionBasisPoints(int minimumPrecisionBasisPoints) {
        this.minimumPrecisionBasisPoints = minimumPrecisionBasisPoints;
    }

    public int getMaximumSelectedTests() {
        return maximumSelectedTests;
    }

    public void setMaximumSelectedTests(int maximumSelectedTests) {
        this.maximumSelectedTests = maximumSelectedTests;
    }

    public String getPrioritizationAlgorithmVersion() {
        return prioritizationAlgorithmVersion;
    }

    public void setPrioritizationAlgorithmVersion(String prioritizationAlgorithmVersion) {
        this.prioritizationAlgorithmVersion = prioritizationAlgorithmVersion;
    }

    public String getCiReceiptVerifierId() {
        return ciReceiptVerifierId;
    }

    public void setCiReceiptVerifierId(String ciReceiptVerifierId) {
        this.ciReceiptVerifierId = ciReceiptVerifierId;
    }
}
