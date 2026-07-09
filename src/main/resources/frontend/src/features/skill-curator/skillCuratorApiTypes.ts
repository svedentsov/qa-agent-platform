export type CandidateSource = 'RUNTIME_TRAJECTORY' | 'TASK_RESULT' | 'BACKGROUND_CURATOR' | 'MANUAL_SEED';
export type CandidateStatus = 'EXTRACTED' | 'DRAFT' | 'BLOCKED_BY_SAFETY' | 'PROMOTED' | 'SUPERSEDED';
export type ProposalAction = 'CREATE' | 'UPDATE' | 'MERGE' | 'DEPRECATE' | 'REJECT';
export type ProposalStatus = 'DRAFT' | 'READY_FOR_REVIEW' | 'CHANGES_REQUESTED' | 'APPROVED' | 'APPLIED' | 'REJECTED' | 'SUPERSEDED';
export type DuplicateRiskLevel = 'NONE' | 'THEMATIC' | 'NEAR' | 'EXACT';

export interface SkillScope {
    projectId: string;
    domain: string;
    agentIds: string[];
    tags: string[];
    allowedRuntimeModes: string[];
    global: boolean;
}

export interface SkillEvidence {
    trajectoryId?: string | null;
    sessionId?: string | null;
    taskId?: string | null;
    evidenceRefs: string[];
    eventNames: string[];
    summary: string;
    sourceScope: SkillScope;
    observedAt: string;
}

export interface SkillSafetyAssessment {
    safeToPropose: boolean;
    containsSecrets: boolean;
    containsPii: boolean;
    promptInjectionRisk: boolean;
    unsafeShellRisk: boolean;
    externalIntegrationRisk: boolean;
    hiddenInstructionRisk: boolean;
    verdict: string;
    warnings: string[];
    blockers: string[];
    checkedAt: string;
}

export interface SkillDuplicateAssessment {
    level: DuplicateRiskLevel;
    targetSkillId?: string | null;
    targetSkillSlug?: string | null;
    similarity: number;
    recommendation: string;
    evidence: string[];
}

export interface SkillQualityScore {
    usefulness: number;
    safety: number;
    freshness: number;
    reusePotential: number;
    duplicateRisk: number;
    evidenceStrength: number;
    overall: number;
    reasons: string[];
}

export interface SkillReviewDecision {
    decisionStatus: ProposalStatus;
    actor: string;
    reason: string;
    decidedAt: string;
}

export interface SkillProvenance {
    createdBy: string;
    createdByAgent: string;
    sourceTraceId: string;
    sourceTaskId: string;
    evidenceArtifactIds: string[];
    modelProvider: string;
    modelName: string;
    runtimeModeId: string;
    runtimeModeFingerprint: string;
    createdAt: string;
}

export interface AgentSkillCandidate {
    candidateId: string;
    title: string;
    summary: string;
    proposedBody: string;
    source: CandidateSource;
    status: CandidateStatus;
    proposedScope: SkillScope;
    evidence: SkillEvidence;
    safety?: SkillSafetyAssessment | null;
    duplicates?: SkillDuplicateAssessment | null;
    initialScore?: SkillQualityScore | null;
    metadata: Record<string, unknown>;
    createdAt: string;
    updatedAt: string;
}

export interface AgentSkillProposal {
    proposalId: string;
    candidateId?: string | null;
    action: ProposalAction;
    targetSkillId?: string | null;
    targetSkillVersionId?: string | null;
    targetSkillSlug?: string | null;
    title: string;
    summary: string;
    proposedSkillMd: string;
    diff: string;
    status: ProposalStatus;
    score?: SkillQualityScore | null;
    review?: SkillReviewDecision | null;
    provenance?: SkillProvenance | null;
    safety?: SkillSafetyAssessment | null;
    duplicates?: SkillDuplicateAssessment | null;
    finalSkillId?: string | null;
    finalSkillVersionId?: string | null;
    metadata: Record<string, unknown>;
    createdAt: string;
    updatedAt: string;
    appliedAt?: string | null;
}

export interface AgentSkillCurationResult {
    candidate: AgentSkillCandidate;
    proposal?: AgentSkillProposal | null;
    decision: string;
    message: string;
}

export interface AgentSkillCuratorDiagnostics {
    enabled: boolean;
    backgroundEnabled: boolean;
    autoProposalEnabled: boolean;
    writerEnabled: boolean;
    globalScopeApprovalRequired: boolean;
    candidatesByStatus: Record<string, number>;
    proposalsByStatus: Record<string, number>;
    safetyBlockedTotal: number;
    duplicateRiskTotal: number;
    appliedTotal: number;
    checkedAt: string;
}

export interface AgentSkillCuratorRunReport {
    scanned: number;
    candidatesCreated: number;
    proposalsCreated: number;
    notes: string[];
    startedAt: string;
    finishedAt: string;
}

export interface SkillCuratorReviewRequest {
    actor?: string;
    reason?: string;
}
