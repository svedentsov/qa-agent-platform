package com.svedentsov.qa.agentops.application.service;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Data
@Component
@ConfigurationProperties(prefix = "agentops.scenario-coverage-matrix")
public class ScenarioCoverageMatrixProperties {

    private int defaultLookbackDays;
    private int defaultStaleAfterDays;
    private int defaultLimit;
    private int maxLimit;
    private int trendDays;
    private int recommendationLimit;
    private int selectedCellScenarioLimit;
    private int selectedCellRunLimit;
    private int environmentStatusLimit;
    private int maxFailedCellsForHighRisk;
    private int recommendationEffortSmallMax;
    private int recommendationEffortMediumMax;
    private String defaultGrouping;
    private String defaultDensity;
    private String defaultDimensionKey;
    private String defaultCheckType;
    private String defaultPackageVersion;
    private String defaultGeneratedVersion;
    private String defaultGeneratedDomain;
    private BigDecimal targetCoveragePercent;
    private BigDecimal warningCoveragePercent;
    private BigDecimal criticalCoveragePercent;
    private BigDecimal duplicateScoreThreshold;
    private BigDecimal existenceWeight;
    private BigDecimal freshnessWeight;
    private BigDecimal passRateWeight;
    private BigDecimal recommendationRiskWeight;
    private BigDecimal recommendationImpactWeight;
    private BigDecimal recommendationEffortWeight;
    private List<String> levelOrder = new ArrayList<>();
    private Map<String, String> levelLabels = new LinkedHashMap<>();
    private List<String> criticalDimensions = new ArrayList<>();
    private List<String> risks = new ArrayList<>();
    private List<String> groupings = new ArrayList<>();
    private Map<String, DimensionProperties> dimensions = new LinkedHashMap<>();

    @Data
    public static class DimensionProperties {
        private String label;
        private String description;
        private BigDecimal weight;
        private int defaultTarget;
        private boolean enabled = true;
        private Map<String, Integer> targets = new LinkedHashMap<>();
    }
}
