import type { AgentOpsStatus } from '../types';

export interface MetricLibraryTemplateResponse {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  status: AgentOpsStatus;
  version: string;
  recommended: boolean;
  supportedAgentTypes: string[];
  templateConfig: Record<string, unknown>;
  createdAt: string;
  updatedAt: string;
}

export interface MetricLibraryTemplateComparisonResponse {
  leftTemplate: MetricLibraryTemplateResponse;
  rightTemplate: MetricLibraryTemplateResponse;
  groupWeightDiffs: Array<{
    groupCode: string;
    leftWeight: number;
    rightWeight: number;
    delta: number;
  }>;
  supportedAgentTypeDiffs: string[];
  configDiffKeys: string[];
}
