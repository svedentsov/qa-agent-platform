export interface MetricRelationsQuery {
  modelVersionId?: string;
  projectId?: string;
  agentName?: string;
  agentLevel?: string;
  domain?: string;
  relationType?: 'all' | 'positive' | 'negative' | 'neutral' | string;
  influenceType?: 'all' | 'direct' | 'indirect' | string;
  criticalOnly?: boolean;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  selectedSourceMetricCode?: string;
  selectedTargetMetricCode?: string;
}

export interface MetricRelationNodeDto {
  metricId: string;
  metricCode: string;
  metricName: string;
  groupCode?: string | null;
  groupName?: string | null;
  groupColor?: string | null;
  direction?: string | null;
  rawValue?: number | null;
  normalizedScore?: number | null;
  compareNormalizedScore?: number | null;
  scoreDelta?: number | null;
  compareStatus?: string | null;
  status?: string | null;
  hardGate: boolean;
}

export interface MetricRelationEdgeDto {
  relationId: string;
  sourceMetricCode: string;
  sourceMetricName: string;
  targetMetricCode: string;
  targetMetricName: string;
  relationType: 'positive' | 'negative' | 'neutral' | string;
  influenceType: 'direct' | 'indirect' | string;
  strength?: number | null;
  confidence?: number | null;
  critical: boolean;
  conflictRisk: 'low' | 'medium' | 'high' | string;
}

export interface MetricRelationMatrixRowDto extends MetricRelationEdgeDto {
  sharedSignals: string[];
  aggregationImpact?: string | null;
}

export interface MetricRelationDetailsDto {
  relationId: string;
  source?: MetricRelationNodeDto | null;
  target?: MetricRelationNodeDto | null;
  relationType: string;
  influenceType: string;
  strength?: number | null;
  confidence?: number | null;
  critical: boolean;
  conflictRisk: string;
  sharedSignals: string[];
  aggregationImpact?: string | null;
  explanation?: string | null;
  whyItMatters: string[];
  recommendations: string[];
  aggregateImpacts: Array<{
    metricCode: string;
    metricName: string;
    impact?: string | null;
    tone: string;
  }>;
}

export interface MetricRelationRuleDto {
  code: string;
  title: string;
  severity: string;
  condition: string;
  active: boolean;
  description?: string | null;
  metricCodes: string[];
}

export interface MetricRelationRecommendationDto {
  title: string;
  description?: string | null;
  priority: string;
  source: string;
  metricCodes: string[];
}

export interface MetricRelationsResponse {
  headerMeta: {
    generatedAt: string;
    modelVersionId?: string | null;
    dataFreshness?: string | null;
  };
  filters: {
    domain?: string | null;
    agentLevel?: string | null;
    relationType?: string | null;
    influenceType?: string | null;
    criticalOnly: boolean;
  };
  nodes: MetricRelationNodeDto[];
  edges: MetricRelationEdgeDto[];
  matrix: MetricRelationMatrixRowDto[];
  selectedRelation?: MetricRelationDetailsDto | null;
  rules: MetricRelationRuleDto[];
  recommendations: MetricRelationRecommendationDto[];
}
