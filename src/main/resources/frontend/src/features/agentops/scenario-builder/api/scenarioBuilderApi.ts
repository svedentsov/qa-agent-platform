import { api } from '../../../../api';
import {
  ScenarioBuilderDraftRequest,
  ScenarioBuilderDraftResponse,
  ScenarioBuilderEstimateResponse,
  ScenarioBuilderLaunchResponse,
  ScenarioBuilderPipelineStep,
  ScenarioBuilderPreviewResponse,
  ScenarioBuilderRunDiagnosticsResponse,
  ScenarioBuilderRuntimeIntegrityAuditResponse,
  ScenarioBuilderWorkspaceResponse,
} from '../types';

export const scenarioBuilderApi = {
  async getWorkspace(): Promise<ScenarioBuilderWorkspaceResponse> {
    const response = await api.get<ScenarioBuilderWorkspaceResponse>('/agentops/scenario-builder/workspace');
    return response.data;
  },

  async getDraft(draftId: string): Promise<ScenarioBuilderDraftResponse> {
    const response = await api.get<ScenarioBuilderDraftResponse>(`/agentops/scenario-builder/drafts/${draftId}`);
    return response.data;
  },

  async createDraft(payload: ScenarioBuilderDraftRequest): Promise<ScenarioBuilderDraftResponse> {
    const response = await api.post<ScenarioBuilderDraftResponse>('/agentops/scenario-builder/drafts', payload);
    return response.data;
  },

  async updateDraft(draftId: string, payload: ScenarioBuilderDraftRequest): Promise<ScenarioBuilderDraftResponse> {
    const response = await api.put<ScenarioBuilderDraftResponse>(`/agentops/scenario-builder/drafts/${draftId}`, payload);
    return response.data;
  },

  async preview(payload: ScenarioBuilderDraftRequest): Promise<ScenarioBuilderPreviewResponse> {
    const response = await api.post<ScenarioBuilderPreviewResponse>('/agentops/scenario-builder/preview', payload);
    return response.data;
  },

  async estimate(payload: ScenarioBuilderDraftRequest): Promise<ScenarioBuilderEstimateResponse> {
    const response = await api.post<ScenarioBuilderEstimateResponse>('/agentops/scenario-builder/estimate', payload);
    return response.data;
  },

  async launch(payload: ScenarioBuilderDraftRequest): Promise<ScenarioBuilderLaunchResponse> {
    const response = await api.post<ScenarioBuilderLaunchResponse>('/agentops/scenario-builder/launch', payload);
    return response.data;
  },

  async getRunSteps(runId: string): Promise<ScenarioBuilderPipelineStep[]> {
    const response = await api.get<ScenarioBuilderPipelineStep[]>(`/agentops/scenario-builder/runs/${runId}/steps`);
    return response.data;
  },

  async getRunDiagnostics(runId: string): Promise<ScenarioBuilderRunDiagnosticsResponse> {
    const response = await api.get<ScenarioBuilderRunDiagnosticsResponse>(`/agentops/scenario-builder/runs/${runId}/diagnostics`);
    return response.data;
  },

  async rebuildRunSteps(runId: string): Promise<ScenarioBuilderRunDiagnosticsResponse> {
    const response = await api.post<ScenarioBuilderRunDiagnosticsResponse>(`/agentops/scenario-builder/runs/${runId}/steps/rebuild`);
    return response.data;
  },

  async auditRuntimeIntegrity(params?: { projectId?: string | null; limit?: number }): Promise<ScenarioBuilderRuntimeIntegrityAuditResponse> {
    const response = await api.get<ScenarioBuilderRuntimeIntegrityAuditResponse>('/agentops/scenario-builder/audit/runtime-integrity', {
      params: {
        projectId: params?.projectId,
        limit: params?.limit,
      },
    });
    return response.data;
  },
};
