package com.svedentsov.qa.agentops.application.service;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Data
@Component
@ConfigurationProperties(prefix = "agentops.scenario-library.quality-policy")
public class ScenarioLibraryQualityPolicyProperties {

    private PolicyProperties standard = new PolicyProperties();
    private PolicyProperties strict = new PolicyProperties();
    private PolicyProperties exploratory = new PolicyProperties();

    @Data
    public static class PolicyProperties {
        private BigDecimal scoreMin;
        private BigDecimal scoreCriticalMin;
        private BigDecimal coverageMin;
        private int maxFailed30d;
        private int failedWarningMin;
        private int failedCriticalMin;
        private boolean requireApproval;
    }
}
