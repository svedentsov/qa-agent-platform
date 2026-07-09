package com.svedentsov.qa.orchestration.doctor;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Doctor API Dtos, используемый в контуре диагностики Agent Doctor.
 */
public final class AgentDoctorApiDtos {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private AgentDoctorApiDtos() {
    }

    /**
     * Хранит компактный набор данных Run Health Scan Request, передаваемый внутри контура диагностики Agent Doctor.
     */
    public record RunHealthScanRequest(
            String agentId,
            String runtimeMode,
            String projectId,
            Instant windowStart,
            Instant windowEnd,
            Boolean includeRepairProposals
    ) {
    }

    /**
     * Хранит компактный набор данных Review Repair Request, передаваемый внутри контура диагностики Agent Doctor.
     */
    public record ReviewRepairRequest(String reviewer, RepairReviewDecision decision, String reason) {
    }

    /**
     * Хранит компактный набор данных Dismiss Diagnosis Request, передаваемый внутри контура диагностики Agent Doctor.
     */
    public record DismissDiagnosisRequest(String reviewer, String reason) {
    }

    /**
     * Хранит компактный набор данных Agent Doctor Diagnostics, передаваемый внутри контура диагностики Agent Doctor.
     */
    public record AgentDoctorDiagnostics(
            boolean enabled,
            boolean scheduledScansEnabled,
            boolean repairProposalsEnabled,
            boolean autoVerifyEnabled,
            long totalScans,
            long totalDiagnoses,
            Map<String, Long> diagnosesByStatus,
            Map<String, Long> diagnosesBySeverity,
            Map<String, Long> repairsByStatus,
            ScanResponse lastScan,
            Instant checkedAt
    ) {
    }

    /**
     * Хранит компактный набор данных Health Score Response, передаваемый внутри контура диагностики Agent Doctor.
     */
    public record HealthScoreResponse(
            double reliability,
            double efficiency,
            double policyCompliance,
            double toolEffectiveness,
            double memoryQuality,
            double skillQuality,
            double evidenceQuality,
            double recoveryAbility,
            double overall,
            List<String> reasons
    ) {
        static HealthScoreResponse from(Map<String, Object> score) {
            return new HealthScoreResponse(
                    number(score.get("reliability"), 1.0d),
                    number(score.get("efficiency"), 1.0d),
                    number(score.get("policyCompliance"), 1.0d),
                    number(score.get("toolEffectiveness"), 1.0d),
                    number(score.get("memoryQuality"), 1.0d),
                    number(score.get("skillQuality"), 1.0d),
                    number(score.get("evidenceQuality"), 1.0d),
                    number(score.get("recoveryAbility"), 1.0d),
                    number(score.get("overall"), 1.0d),
                    stringList(score.get("reasons"))
            );
        }
    }

    /**
     * Хранит компактный набор данных Scan Response, передаваемый внутри контура диагностики Agent Doctor.
     */
    public record ScanResponse(
            UUID id,
            String agentId,
            String runtimeMode,
            String projectId,
            Instant windowStart,
            Instant windowEnd,
            HealthScoreResponse score,
            int signalCount,
            int symptomCount,
            int diagnosisCount,
            int criticalCount,
            Instant createdAt
    ) {
        static ScanResponse from(AgentHealthScan scan) {
            return new ScanResponse(
                    scan.getId(),
                    scan.getAgentId(),
                    scan.getRuntimeMode(),
                    scan.getProjectId(),
                    scan.getWindowStart(),
                    scan.getWindowEnd(),
                    HealthScoreResponse.from(AgentDoctorJson.parseObject(scan.getScoreJson(), OBJECT_MAPPER)),
                    scan.getSignalCount(),
                    scan.getSymptomCount(),
                    scan.getDiagnosisCount(),
                    scan.getCriticalCount(),
                    scan.getCreatedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Signal Response, передаваемый внутри контура диагностики Agent Doctor.
     */
    public record SignalResponse(
            UUID id,
            UUID scanId,
            String agentId,
            String runtimeMode,
            String type,
            String severity,
            String title,
            String summary,
            Map<String, Object> measurements,
            List<Map<String, Object>> evidence,
            Instant observedAt
    ) {
        static SignalResponse from(AgentHealthSignal signal) {
            return new SignalResponse(
                    signal.getId(),
                    signal.getScanId(),
                    signal.getAgentId(),
                    signal.getRuntimeMode(),
                    signal.getType(),
                    signal.getSeverity(),
                    signal.getTitle(),
                    signal.getSummary(),
                    AgentDoctorJson.parseObject(signal.getMeasurementsJson(), OBJECT_MAPPER),
                    AgentDoctorJson.parseMapList(signal.getEvidenceJson(), OBJECT_MAPPER),
                    signal.getObservedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Repair Proposal Response, передаваемый внутри контура диагностики Agent Doctor.
     */
    public record RepairProposalResponse(
            UUID id,
            UUID diagnosisId,
            String status,
            String actionType,
            String riskLevel,
            String title,
            String description,
            Map<String, Object> parameters,
            List<String> expectedEffects,
            List<String> verificationSteps,
            boolean requiresApproval,
            String reviewedBy,
            String reviewReason,
            Instant reviewedAt,
            Instant appliedAt,
            Instant createdAt
    ) {
        static RepairProposalResponse from(AgentRepairProposal repair) {
            return new RepairProposalResponse(
                    repair.getId(),
                    repair.getDiagnosisId(),
                    repair.getStatus(),
                    repair.getActionType(),
                    repair.getRiskLevel(),
                    repair.getTitle(),
                    repair.getDescription(),
                    AgentDoctorJson.parseObject(repair.getParametersJson(), OBJECT_MAPPER),
                    AgentDoctorJson.parseStringList(repair.getExpectedEffectsJson(), OBJECT_MAPPER),
                    AgentDoctorJson.parseStringList(repair.getVerificationStepsJson(), OBJECT_MAPPER),
                    repair.isRequiresApproval(),
                    repair.getReviewedBy(),
                    repair.getReviewReason(),
                    repair.getReviewedAt(),
                    repair.getAppliedAt(),
                    repair.getCreatedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Diagnosis Response, передаваемый внутри контура диагностики Agent Doctor.
     */
    public record DiagnosisResponse(
            UUID id,
            UUID scanId,
            String status,
            String category,
            String severity,
            String title,
            String explanation,
            List<Map<String, Object>> symptoms,
            List<String> probableCauses,
            List<Map<String, Object>> evidence,
            List<RepairProposalResponse> repairProposals,
            VerificationResponse latestVerification,
            double confidence,
            Instant createdAt,
            Instant updatedAt
    ) {
        static DiagnosisResponse from(AgentDiagnosis diagnosis, List<AgentRepairProposal> repairs) {
            return from(diagnosis, repairs, null);
        }

        static DiagnosisResponse from(
                AgentDiagnosis diagnosis,
                List<AgentRepairProposal> repairs,
                VerificationResponse latestVerification
        ) {
            return new DiagnosisResponse(
                    diagnosis.getId(),
                    diagnosis.getScanId(),
                    diagnosis.getStatus(),
                    diagnosis.getCategory(),
                    diagnosis.getSeverity(),
                    diagnosis.getTitle(),
                    diagnosis.getExplanation(),
                    AgentDoctorJson.parseMapList(diagnosis.getSymptomsJson(), OBJECT_MAPPER),
                    AgentDoctorJson.parseStringList(diagnosis.getProbableCausesJson(), OBJECT_MAPPER),
                    AgentDoctorJson.parseMapList(diagnosis.getEvidenceJson(), OBJECT_MAPPER),
                    repairs.stream().map(RepairProposalResponse::from).toList(),
                    latestVerification,
                    diagnosis.getConfidence(),
                    diagnosis.getCreatedAt(),
                    diagnosis.getUpdatedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Scan Detail Response, передаваемый внутри контура диагностики Agent Doctor.
     */
    public record ScanDetailResponse(
            ScanResponse scan,
            List<SignalResponse> signals,
            List<DiagnosisResponse> diagnoses
    ) {
    }

    /**
     * Хранит компактный набор данных Verification Response, передаваемый внутри контура диагностики Agent Doctor.
     */
    public record VerificationResponse(
            UUID diagnosisId,
            String status,
            double scoreOverall,
            UUID baselineScanId,
            UUID verificationScanId,
            double baselineScoreOverall,
            double verificationScoreOverall,
            int baselineSymptomCount,
            int verificationSymptomCount,
            Instant verifiedAt
    ) {
    }

    static VerificationResponse verificationFrom(AgentDiagnosis diagnosis, AgentDoctorAuditEvent event) {
        Map<String, Object> details = AgentDoctorJson.parseObject(event.getDetailsJson(), OBJECT_MAPPER);
        double verificationScore = number(details.get("verificationScoreOverall"), 0.0d);
        return new VerificationResponse(
                diagnosis.getId(),
                diagnosis.getStatus(),
                verificationScore,
                uuid(details.get("baselineScanId")),
                uuid(details.get("verificationScanId")),
                number(details.get("baselineScoreOverall"), verificationScore),
                verificationScore,
                integer(details.get("baselineSymptomCount"), 0),
                integer(details.get("verificationSymptomCount"), 0),
                event.getCreatedAt()
        );
    }

    private static double number(Object value, double fallback) {
        return value instanceof Number number ? number.doubleValue() : fallback;
    }

    private static int integer(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private static UUID uuid(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(String.valueOf(value));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static List<String> stringList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }
}
