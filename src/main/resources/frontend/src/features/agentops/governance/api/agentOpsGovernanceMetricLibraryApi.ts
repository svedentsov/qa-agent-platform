import { api } from '../../../../api';
import {
  EvaluationModelSummaryResponse,
  MetricLibraryTemplateComparisonResponse,
  MetricLibraryTemplateResponse,
} from '../types';

export const agentOpsGovernanceMetricLibraryApi = {
  async getMetricLibraryTemplates(): Promise<MetricLibraryTemplateResponse[]> {
    const response = await api.get<MetricLibraryTemplateResponse[]>('/agentops/metric-library/templates');
    return response.data;
  },

  async applyMetricLibraryTemplate(
    templateId: string,
    payload: { projectId?: string | null; modelName: string; createdBy?: string; publish: boolean }
  ): Promise<EvaluationModelSummaryResponse> {
    const response = await api.post<EvaluationModelSummaryResponse>(
      `/agentops/metric-library/templates/${templateId}/apply`,
      payload
    );
    return response.data;
  },

  async cloneMetricLibraryTemplate(
    templateId: string,
    payload: { code?: string; name?: string; description?: string; createdBy?: string }
  ): Promise<MetricLibraryTemplateResponse> {
    const response = await api.post<MetricLibraryTemplateResponse>(
      `/agentops/metric-library/templates/${templateId}/clone`,
      payload
    );
    return response.data;
  },

  async compareMetricLibraryTemplates(
    leftTemplateId: string,
    rightTemplateId: string
  ): Promise<MetricLibraryTemplateComparisonResponse> {
    const response = await api.get<MetricLibraryTemplateComparisonResponse>('/agentops/metric-library/templates/compare', {
      params: { leftTemplateId, rightTemplateId },
    });
    return response.data;
  },
};
