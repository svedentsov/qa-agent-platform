package com.svedentsov.qa.orchestration.memory;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Описывает вложенный компонент Agent Experience Confidence Scorer, используемый в контуре памяти опыта агентов.
 */
@Component
public class AgentExperienceConfidenceScorer {

    public Confidence score(AgentExperienceCreateRequest request, AgentExperienceSafetyChecker.SafetyResult safety) {
        List<String> reasons = new ArrayList<>();
        double evidenceStrength = request.sourceTrajectoryId() == null ? 0.35d : 0.78d;
        double reproducibility = request.type() == ExperienceType.FAILURE_LESSON ? 0.52d : 0.68d;
        double freshness = 1.0d;
        double reuseValue = request.applicability().isEmpty() ? 0.50d : 0.72d;
        double contradictionRisk = 0.08d;
        double privacyRisk = safety.safe() ? 0.0d : 0.90d;
        if (request.sourceTrajectoryId() != null) {
            reasons.add("has_runtime_trajectory");
        }
        if (!request.applicability().isEmpty()) {
            reasons.add("has_applicability");
        }
        if (!safety.safe()) {
            reasons.add("safety_blocked");
        }
        double overall = clamp(
                evidenceStrength * 0.30d
                        + reproducibility * 0.20d
                        + freshness * 0.15d
                        + reuseValue * 0.25d
                        - contradictionRisk * 0.10d
                        - privacyRisk * 0.20d
        );
        return new Confidence(
                evidenceStrength,
                reproducibility,
                freshness,
                reuseValue,
                contradictionRisk,
                privacyRisk,
                overall,
                reasons
        );
    }

    private double clamp(double value) {
        return Math.max(0.0d, Math.min(1.0d, value));
    }

    /**
     * Хранит компактный набор данных Confidence, передаваемый внутри контура памяти опыта агентов.
     */
    public record Confidence(
            double evidenceStrength,
            double reproducibility,
            double freshness,
            double reuseValue,
            double contradictionRisk,
            double privacyRisk,
            double overall,
            List<String> reasons
    ) {
        public Confidence {
            reasons = List.copyOf(reasons == null ? List.of() : reasons);
        }

        Map<String, Object> toMap() {
            return Map.of(
                    "evidenceStrength", evidenceStrength,
                    "reproducibility", reproducibility,
                    "freshness", freshness,
                    "reuseValue", reuseValue,
                    "contradictionRisk", contradictionRisk,
                    "privacyRisk", privacyRisk,
                    "overall", overall,
                    "reasons", reasons
            );
        }
    }
}
