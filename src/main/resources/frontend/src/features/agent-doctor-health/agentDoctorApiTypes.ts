export type DiagnosisStatus =
  | 'OPEN'
  | 'REVIEW_REQUIRED'
  | 'REPAIR_APPROVED'
  | 'REPAIR_APPLIED'
  | 'VERIFYING'
  | 'RESOLVED'
  | 'PARTIALLY_RESOLVED'
  | 'REGRESSED'
  | 'DISMISSED';

export type RepairReviewDecision = 'APPROVE' | 'REJECT';

export interface AgentHealthScore {
  reliability: number;
  efficiency: number;
  policyCompliance: number;
  toolEffectiveness: number;
  memoryQuality: number;
  skillQuality: number;
  evidenceQuality: number;
  recoveryAbility: number;
  overall: number;
  reasons: string[];
}

export interface AgentDoctorDiagnostics {
  enabled: boolean;
  scheduledScansEnabled: boolean;
  repairProposalsEnabled: boolean;
  autoVerifyEnabled: boolean;
  totalScans: number;
  totalDiagnoses: number;
  diagnosesByStatus: Record<string, number>;
  diagnosesBySeverity: Record<string, number>;
  repairsByStatus: Record<string, number>;
  lastScan?: AgentHealthScan | null;
  checkedAt?: string | null;
}

export interface AgentHealthScan {
  id: string;
  agentId: string;
  runtimeMode?: string | null;
  projectId?: string | null;
  windowStart: string;
  windowEnd: string;
  score: AgentHealthScore;
  signalCount: number;
  symptomCount: number;
  diagnosisCount: number;
  criticalCount: number;
  createdAt?: string | null;
}

export interface AgentHealthSignal {
  id: string;
  scanId: string;
  agentId: string;
  runtimeMode?: string | null;
  type: string;
  severity: string;
  title: string;
  summary: string;
  measurements: Record<string, unknown>;
  evidence: Array<Record<string, unknown>>;
  observedAt?: string | null;
}

export interface AgentRepairProposal {
  id: string;
  diagnosisId: string;
  status: string;
  actionType: string;
  riskLevel: string;
  title: string;
  description: string;
  parameters: Record<string, unknown>;
  expectedEffects: string[];
  verificationSteps: string[];
  requiresApproval: boolean;
  reviewedBy?: string | null;
  reviewReason?: string | null;
  reviewedAt?: string | null;
  appliedAt?: string | null;
  createdAt?: string | null;
}

export interface AgentDiagnosis {
  id: string;
  scanId: string;
  status: DiagnosisStatus;
  category: string;
  severity: string;
  title: string;
  explanation: string;
  symptoms: Array<Record<string, unknown>>;
  probableCauses: string[];
  evidence: Array<Record<string, unknown>>;
  repairProposals: AgentRepairProposal[];
  latestVerification?: AgentDoctorVerificationResponse | null;
  confidence: number;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface AgentHealthScanDetail {
  scan: AgentHealthScan;
  signals: AgentHealthSignal[];
  diagnoses: AgentDiagnosis[];
}

export interface RunAgentDoctorScanRequest {
  agentId?: string;
  runtimeMode?: string;
  projectId?: string;
  windowStart?: string;
  windowEnd?: string;
  includeRepairProposals?: boolean;
}

export interface ReviewAgentDoctorRepairRequest {
  reviewer?: string;
  decision: RepairReviewDecision;
  reason?: string;
}

export interface AgentDoctorReasonRequest {
  reviewer?: string;
  reason?: string;
}

export interface AgentDoctorVerificationResponse {
  diagnosisId: string;
  status: DiagnosisStatus;
  scoreOverall: number;
  baselineScanId?: string | null;
  verificationScanId?: string | null;
  baselineScoreOverall?: number | null;
  verificationScoreOverall?: number | null;
  baselineSymptomCount?: number | null;
  verificationSymptomCount?: number | null;
  verifiedAt?: string | null;
}
