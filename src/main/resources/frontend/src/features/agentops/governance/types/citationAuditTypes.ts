export interface CitationAuditQuery {
  projectId?: string;
  agentName?: string;
  modelVersionId?: string;
  environment?: string;
  scenarioPackageCode?: string;
  status?: string;
  reviewerId?: string;
  start?: string;
  end?: string;
  selectedClaimId?: string;
  query?: string;
  offset?: number;
  limit?: number;
  sort?: string;
}

export interface CitationAuditFilterOption {
  value: string;
  label: string;
  count: number;
}

export interface CitationAuditScenarioTab {
  code: string;
  label: string;
  answerCount: number;
  claimCount: number;
  status?: string | null;
  active: boolean;
  iconKey?: string | null;
}

export interface CitationAuditKpi {
  code: string;
  label: string;
  value?: number | null;
  unit?: string | null;
  delta?: number | null;
  deltaLabel?: string | null;
  direction?: string | null;
  quality?: string | null;
  tooltip?: string | null;
}

export interface CitationAuditClaimRow {
  index: number;
  linkId?: string | null;
  runId?: string | null;
  claimText: string;
  sourceDocument?: string | null;
  sourceType?: string | null;
  sourcePage?: string | null;
  citationSpan?: string | null;
  citationCoverage?: number | null;
  supportStrength?: string | null;
  conflictRisk?: string | null;
  freshnessLabel?: string | null;
  freshnessDays?: number | null;
  reviewerDecision?: string | null;
  decisionReason?: string | null;
  confidencePercent?: number | null;
  hallucinationRiskPercent?: number | null;
  riskLevel?: string | null;
  suggestedAction?: string | null;
  selected: boolean;
  tone?: string | null;
}

export interface CitationAuditSourceDiagnostic {
  sourcePath?: string | null;
  authorityLevel?: string | null;
  version?: string | null;
  freshnessStatus?: string | null;
  conflictReason?: string | null;
}

export interface CitationAuditCitationFragment {
  documentTitle?: string | null;
  documentType?: string | null;
  page?: string | null;
  section?: string | null;
  text?: string | null;
  coveragePercent?: number | null;
  sourceRole?: string | null;
  sourceUri?: string | null;
  documentDate?: string | null;
  diagnostics?: CitationAuditSourceDiagnostic | null;
  highlightTerms: string[];
  primary: boolean;
}

export interface CitationAuditRelatedDocument {
  title?: string | null;
  documentType?: string | null;
  page?: string | null;
  date?: string | null;
  relevance?: number | null;
  authorityLevel?: string | null;
  version?: string | null;
  conflictRisk?: string | null;
  sourceUri?: string | null;
}

export interface CitationAuditUnsupportedPart {
  text: string;
  reason?: string | null;
  severity?: string | null;
  suggestedAction?: string | null;
}

export interface CitationAuditQualityImpact {
  coverageContribution?: number | null;
  supportContribution?: number | null;
  conflictContribution?: number | null;
  freshnessContribution?: number | null;
  totalContribution?: number | null;
}

export interface CitationAuditClaimAssessment {
  decisionCode?: string | null;
  decisionLabel?: string | null;
  confidencePercent?: number | null;
  hallucinationRiskPercent?: number | null;
  riskLevel?: string | null;
  coverageReason?: string | null;
  supportReason?: string | null;
  conflictReason?: string | null;
  freshnessReason?: string | null;
  suggestedAction?: string | null;
  gateStatus?: string | null;
}

export interface CitationAuditReviewerQuickAction {
  code: string;
  label: string;
  relationStatus?: string | null;
  verified?: boolean | null;
  reasonTemplate?: string | null;
}

export interface CitationAuditReviewer {
  decision?: string | null;
  reviewerId?: string | null;
  reviewerName?: string | null;
  reviewedAt?: string | null;
  note?: string | null;
  reason?: string | null;
  history: Array<{
    decision?: string | null;
    reviewerId?: string | null;
    reviewedAt?: string | null;
    note?: string | null;
    reason?: string | null;
  }>;
}

export interface CitationAuditProblemBucket {
  code: string;
  label: string;
  count: number;
  tone?: string | null;
}

export interface CitationAuditResponse {
  header: {
    title: string;
    subtitle?: string | null;
    periodLabel?: string | null;
    updatedAt?: string | null;
    dataFreshnessStatus?: string | null;
    totalAnswers: number;
    totalClaims: number;
    modelName?: string | null;
    environment?: string | null;
  };
  filters: {
    answerOptions: CitationAuditFilterOption[];
    statusOptions: CitationAuditFilterOption[];
    reviewerOptions: CitationAuditFilterOption[];
    environmentOptions: CitationAuditFilterOption[];
    modelOptions: CitationAuditFilterOption[];
    selected: CitationAuditQuery;
  };
  scenarioTabs: CitationAuditScenarioTab[];
  kpis: CitationAuditKpi[];
  claimTable: {
    columns: Array<{ key: string; label: string; width?: string | null }>;
    rows: CitationAuditClaimRow[];
    pagination: {
      offset: number;
      limit: number;
      returned: number;
      total: number;
      hasMore: boolean;
    };
    legend: Array<{ code: string; label: string; tone?: string | null }>;
  };
  selectedClaim?: {
    positionLabel?: string | null;
    claim?: CitationAuditClaimRow | null;
    answerFragment?: string | null;
    primaryCitation?: CitationAuditCitationFragment | null;
    additionalSources: CitationAuditCitationFragment[];
    relatedDocuments: CitationAuditRelatedDocument[];
    unsupportedParts: CitationAuditUnsupportedPart[];
    qualityImpact?: CitationAuditQualityImpact | null;
    reviewer?: CitationAuditReviewer | null;
    assessment?: CitationAuditClaimAssessment | null;
    quickActions: CitationAuditReviewerQuickAction[];
    conflictSources: CitationAuditCitationFragment[];
  } | null;
  scoreSummary: {
    score?: number | null;
    label?: string | null;
    quality?: string | null;
    maxScore?: number | null;
    qualityGateStatus?: string | null;
    qualityGateReason?: string | null;
    contributions: Array<{
      code: string;
      label: string;
      value?: number | null;
      unit?: string | null;
      tone?: string | null;
    }>;
  };
  pageMeta: {
    generatedAt?: string | null;
    selectedClaimId?: string | null;
    supportedCount: number;
    partialCount: number;
    unsupportedCount: number;
    contradictedCount: number;
    unverifiedCount: number;
    problemCount: number;
    waitingReviewCount: number;
    staleSourceCount: number;
    warnings: string[];
    topProblemSources: CitationAuditProblemBucket[];
    debug?: Record<string, unknown> | null;
  };
}
