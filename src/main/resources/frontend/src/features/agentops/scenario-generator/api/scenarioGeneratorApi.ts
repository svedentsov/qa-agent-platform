import { api } from '../../../../api';
import {
  GeneratedScenarioCard,
  GeneratedScenarioDetails,
  ScenarioBulkStatusUpdateRequest,
  ScenarioBulkStatusUpdateResponse,
  ScenarioCatalog,
  ScenarioCatalogParams,
  ScenarioGenerationEstimate,
  ScenarioGenerationPreview,
  ScenarioGenerationPreset,
  ScenarioGenerationProgress,
  ScenarioGenerationRequest,
  ScenarioGenerationRun,
  ScenarioGeneratorContext,
  ScenarioGeneratorWorkspace,
  ScenarioSelectionRun,
  ScenarioSelectionRunRequest,
} from '../types';

const BASE_URL = '/agentops/scenario-generator';

export const scenarioGeneratorApi = {
  async getWorkspace(projectId?: string | null): Promise<ScenarioGeneratorWorkspace> {
    const response = await api.get<ScenarioGeneratorWorkspace>(`${BASE_URL}/workspace`, {
      params: { projectId },
    });
    return response.data;
  },

  async getContext(params: {
    projectId?: string | null;
    agentId?: string | null;
    domainCode?: string | null;
    goal?: string | null;
    knowledgeSourceIds?: string[];
    periodDays?: number;
  }): Promise<ScenarioGeneratorContext> {
    const response = await api.get<ScenarioGeneratorContext>(`${BASE_URL}/context`, {
      params: {
        projectId: params.projectId,
        agentId: params.agentId,
        domainCode: params.domainCode,
        goal: params.goal,
        knowledgeSourceIds: params.knowledgeSourceIds?.join(','),
        periodDays: params.periodDays ?? 30,
      },
    });
    return response.data;
  },

  async generate(payload: ScenarioGenerationRequest): Promise<ScenarioGenerationRun> {
    const response = await api.post<ScenarioGenerationRun>(`${BASE_URL}/generation-runs`, payload);
    return response.data;
  },

  async preview(payload: ScenarioGenerationRequest): Promise<ScenarioGenerationPreview> {
    const response = await api.post<ScenarioGenerationPreview>(`${BASE_URL}/generation-runs/preview`, payload);
    return response.data;
  },

  async cancel(generationRunId: string): Promise<ScenarioGenerationProgress> {
    const response = await api.post<ScenarioGenerationProgress>(`${BASE_URL}/generation-runs/${generationRunId}/cancel`);
    return response.data;
  },

  async retry(generationRunId: string): Promise<ScenarioGenerationRun> {
    const response = await api.post<ScenarioGenerationRun>(`${BASE_URL}/generation-runs/${generationRunId}/retry`);
    return response.data;
  },

  async estimate(payload: ScenarioGenerationRequest): Promise<ScenarioGenerationEstimate> {
    const response = await api.post<ScenarioGenerationEstimate>(`${BASE_URL}/estimate`, payload);
    return response.data;
  },

  async getProgress(generationRunId: string): Promise<ScenarioGenerationProgress> {
    const response = await api.get<ScenarioGenerationProgress>(`${BASE_URL}/generation-runs/${generationRunId}/progress`);
    return response.data;
  },

  async getCatalog(params: ScenarioCatalogParams): Promise<ScenarioCatalog> {
    const response = await api.get<ScenarioCatalog>(`${BASE_URL}/scenarios`, {
      params,
    });
    return response.data;
  },

  async getDetails(scenarioId: string): Promise<GeneratedScenarioDetails> {
    const response = await api.get<GeneratedScenarioDetails>(`${BASE_URL}/scenarios/${scenarioId}`);
    return response.data;
  },

  async updateStatus(
    scenarioId: string,
    lifecycleStatus: string,
    manualApprovalStatus?: string,
    comment?: string
  ): Promise<GeneratedScenarioCard> {
    const response = await api.patch<GeneratedScenarioCard>(`${BASE_URL}/scenarios/${scenarioId}/status`, {
      lifecycleStatus,
      manualApprovalStatus,
      comment,
    });
    return response.data;
  },

  async bulkUpdateStatus(payload: ScenarioBulkStatusUpdateRequest): Promise<ScenarioBulkStatusUpdateResponse> {
    const response = await api.patch<ScenarioBulkStatusUpdateResponse>(`${BASE_URL}/scenarios/status`, payload);
    return response.data;
  },

  async publish(scenarioId: string): Promise<GeneratedScenarioCard> {
    const response = await api.post<GeneratedScenarioCard>(`${BASE_URL}/scenarios/${scenarioId}/publish`);
    return response.data;
  },

  async dismissDuplicate(scenarioId: string, duplicateId: string): Promise<GeneratedScenarioDetails> {
    const response = await api.post<GeneratedScenarioDetails>(
      `${BASE_URL}/scenarios/${scenarioId}/duplicates/${duplicateId}/dismiss`
    );
    return response.data;
  },

  async archiveCurrentDuplicate(scenarioId: string, duplicateId: string): Promise<GeneratedScenarioDetails> {
    const response = await api.post<GeneratedScenarioDetails>(
      `${BASE_URL}/scenarios/${scenarioId}/duplicates/${duplicateId}/archive-current`
    );
    return response.data;
  },

  async archiveDuplicate(scenarioId: string, duplicateId: string): Promise<GeneratedScenarioDetails> {
    const response = await api.post<GeneratedScenarioDetails>(
      `${BASE_URL}/scenarios/${scenarioId}/duplicates/${duplicateId}/archive-duplicate`
    );
    return response.data;
  },

  async runSelected(payload: ScenarioSelectionRunRequest): Promise<ScenarioSelectionRun> {
    const response = await api.post<ScenarioSelectionRun>(`${BASE_URL}/scenarios/run-selected`, payload);
    return response.data;
  },

  async savePreset(payload: {
    projectId?: string | null;
    name: string;
    description?: string | null;
    settings: Record<string, unknown>;
    defaultPreset?: boolean;
    createdBy?: string | null;
  }): Promise<ScenarioGenerationPreset> {
    const response = await api.post<ScenarioGenerationPreset>(`${BASE_URL}/presets`, payload);
    return response.data;
  },

  progressStreamUrl(generationRunId: string): string {
    return `/api/v1${BASE_URL}/generation-runs/${encodeURIComponent(generationRunId)}/progress/stream`;
  },
};
