package com.svedentsov.qa.orchestration.doctor;

import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Repair Proposal, используемый в контуре диагностики Agent Doctor.
 */
@Getter
@Setter
@Table("agent_repair_proposals")
public class AgentRepairProposal {
    @Id
    private UUID id;
    private UUID diagnosisId;
    private String status;
    private String actionType;
    private String riskLevel;
    private String title;
    private String description;
    private String parametersJson;
    private String expectedEffectsJson;
    private String verificationStepsJson;
    private boolean requiresApproval;
    private String reviewedBy;
    private String reviewReason;
    private Instant reviewedAt;
    private Instant appliedAt;
    private Instant createdAt;
}
