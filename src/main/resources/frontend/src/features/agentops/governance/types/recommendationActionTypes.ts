import type { AgentOpsStatus } from '../types';

export interface RecommendationResponse {
  id: string;
  projectId?: string | null;
  agentName?: string | null;
  sourceId?: string | null;
  metricId?: string | null;
  scorecardId?: string | null;
  priority: string;
  title: string;
  description?: string | null;
  expectedImpact?: Record<string, unknown> | null;
  status: AgentOpsStatus;
  assignedTo?: string | null;
  dueAt?: string | null;
  lastComment?: string | null;
  lastStatusChangedAt?: string | null;
  completedAt?: string | null;
  actualImpact?: Record<string, unknown> | null;
  closedAt?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface RecommendationRequest {
  projectId?: string | null;
  agentName?: string | null;
  sourceId?: string | null;
  metricId?: string | null;
  scorecardId?: string | null;
  priority?: string | null;
  title: string;
  description: string;
  expectedImpact?: Record<string, unknown> | null;
  assignedTo?: string | null;
  dueAt?: string | null;
  lastComment?: string | null;
  actualImpact?: Record<string, unknown> | null;
  status?: string | null;
}

export interface MetricNoteQuery {
  projectId?: string;
  metricCode?: string;
  runId?: string;
  status?: string;
  limit?: number;
}

export interface MetricNoteRequest {
  projectId?: string | null;
  metricCode: string;
  runId?: string | null;
  scorecardId?: string | null;
  noteType?: string | null;
  body: string;
  status?: string | null;
  createdBy?: string | null;
  updatedBy?: string | null;
}

export interface MetricNoteResponse {
  id: string;
  projectId?: string | null;
  metricCode?: string | null;
  runId?: string | null;
  scorecardId?: string | null;
  noteType?: string | null;
  body: string;
  status: string;
  createdBy?: string | null;
  updatedBy?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface ReviewerInputRequest {
  projectId?: string;
  decision: 'accepted' | 'rejected' | 'needs_changes' | 'overridden';
  comment?: string;
  score?: number;
  reviewerId?: string;
  reviewedAt?: string;
  qualityStatus?: string;
  usedMetricCodes?: string[];
  provenance?: Record<string, unknown>;
  createdBy?: string;
}

export interface ReviewerInputResponse {
  runId: string;
  decision: string;
  score?: number | null;
  reviewerId?: string | null;
  reviewedAt?: string | null;
  qualityStatus?: string | null;
  recordedSignals: string[];
  recordedAt?: string | null;
}

export interface RecommendationQuery {
  projectId?: string;
  agentName?: string;
  status?: string;
  limit?: number;
}
