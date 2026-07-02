export interface SecurityComplianceDashboardQuery {
  projectId?: string;
  modelVersionId?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  environment?: string;
  agentLevel?: string;
  agentName?: string;
  limit?: number;
}

export interface SecurityComplianceDashboardResponse {
  headerMeta: {
    generatedAt?: string | null;
    projectId?: string | null;
    modelVersionId?: string | null;
    periodStart?: string | null;
    periodEnd?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    environment?: string | null;
    agentLevel?: string | null;
    agentName?: string | null;
    dataFreshness?: string | null;
  };
  kpis: SecurityComplianceKpi[];
  trendSeries: SecurityComplianceTrendSeries[];
  frameworkScores: SecurityComplianceFrameworkScore[];
  policyMatrix: SecurityCompliancePolicyMatrix;
  activeBlockers: SecurityComplianceBlocker[];
  failedControls: SecurityComplianceFailedControl[];
  checkStatus: SecurityComplianceCheckStatus;
  recommendations: SecurityComplianceRecommendation[];
  auditEvidence: SecurityComplianceAuditEvidence[];
  dataQuality: {
    status: string;
    warnings: string[];
    missingMetrics: string[];
    details?: Record<string, unknown> | null;
  };
}

export interface SecurityComplianceKpi {
  key: string;
  title: string;
  value?: number | null;
  formattedValue?: string | null;
  unit?: string | null;
  delta?: number | null;
  formattedDelta?: string | null;
  deltaDirection?: string | null;
  severity?: string | null;
  status?: string | null;
  sourceMetricCode?: string | null;
  details?: string | null;
  drillDownPath?: string | null;
}

export interface SecurityComplianceTrendSeries {
  key: string;
  title: string;
  unit?: string | null;
  sourceMetricCode?: string | null;
  points: Array<{
    timestamp?: string | null;
    value?: number | null;
    formattedValue?: string | null;
    status?: string | null;
  }>;
}

export interface SecurityComplianceFrameworkScore {
  code: string;
  name: string;
  score?: number | null;
  formattedScore?: string | null;
  status?: string | null;
  passedControls: number;
  totalControls: number;
  topGaps: string[];
}

export interface SecurityCompliancePolicyMatrix {
  agentTypes: Array<{
    code: string;
    name: string;
    sortOrder: number;
  }>;
  rows: Array<{
    controlCode: string;
    policyName: string;
    frameworkCode?: string | null;
    frameworkName?: string | null;
    severity?: string | null;
    applicability?: string | null;
    cells: Array<{
      agentTypeCode: string;
      status: string;
      statusLabel?: string | null;
      applicability?: string | null;
      evidenceCount: number;
      drillDownPath?: string | null;
    }>;
  }>;
}

export interface SecurityComplianceBlocker {
  id: string;
  title: string;
  description?: string | null;
  severity?: string | null;
  source?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  metricCode?: string | null;
  controlCode?: string | null;
  detectedAt?: string | null;
  ageLabel?: string | null;
  drillDownPath?: string | null;
}

export interface SecurityComplianceFailedControl {
  controlCode: string;
  name: string;
  frameworkCode?: string | null;
  severity?: string | null;
  status?: string | null;
  score?: number | null;
  formattedScore?: string | null;
  affectedAgents: number;
  drillDownPath?: string | null;
}

export interface SecurityComplianceCheckStatus {
  total: number;
  completed: number;
  inProgress: number;
  pendingAction: number;
  overdue: number;
  segments: Array<{
    key: string;
    label: string;
    count: number;
    percent: number;
    color?: string | null;
  }>;
}

export interface SecurityComplianceRecommendation {
  id?: string | null;
  title: string;
  description?: string | null;
  priority?: string | null;
  status?: string | null;
  agentName?: string | null;
  metricCode?: string | null;
  controlCode?: string | null;
  drillDownPath?: string | null;
}

export interface SecurityComplianceAuditEvidence {
  id?: string | null;
  evidenceId?: string | null;
  controlCode?: string | null;
  controlName?: string | null;
  frameworkCode?: string | null;
  source?: string | null;
  period?: string | null;
  collectedAt?: string | null;
  verified: boolean;
  status?: string | null;
  uri?: string | null;
  drillDownPath?: string | null;
}
