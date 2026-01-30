package com.example.ragollama.agent.analytics.domain;

import com.example.ragollama.agent.analytics.model.CustomerImpactAnalysis;
import com.example.ragollama.agent.analytics.model.FileQualityImpact;
import org.springframework.stereotype.Service;

@Service
public class RiskScoringService {

    public int calculateLikelihood(FileQualityImpact qualityImpact) {
        if (qualityImpact == null) return 1;
        double score = qualityImpact.defectProbability() * 0.6 + qualityImpact.maintainabilityRisk() * 0.4;
        return (int) Math.round(score / 2.0); // Приводим к шкале 1-5
    }

    public int calculateImpact(CustomerImpactAnalysis customerImpact) {
        if (customerImpact == null) return 1;

        return switch (customerImpact.severity().toLowerCase()) {
            case "high" -> 5; // Breaking change
            case "medium" -> 3;
            case "low" -> 2;
            default -> 1;
        };
    }
}
