import { api } from '../../../../api';
import {
  CostPerformanceDashboardResponse,
  ObservabilityExportFormat,
  ObservabilityPresetDto,
  ObservabilityPresetRequest,
  ObservabilityQuery,
} from '../types';

const BASE = '/agentops/observability';

export const observabilityApi = {
  getCostPerformanceDashboard: async (query: ObservabilityQuery): Promise<CostPerformanceDashboardResponse> => {
    const response = await api.get<CostPerformanceDashboardResponse>(`${BASE}/cost-performance`, { params: query });
    return response.data;
  },

  exportCostPerformance: async (query: ObservabilityQuery, format: ObservabilityExportFormat = 'csv'): Promise<void> => {
    const params = new URLSearchParams();
    params.set('start', query.start);
    params.set('end', query.end);
    if (query.compareStart) params.set('compareStart', query.compareStart);
    if (query.compareEnd) params.set('compareEnd', query.compareEnd);
    if (query.granularity) params.set('granularity', query.granularity);
    if (query.projectId) params.set('projectId', query.projectId);
    if (query.agentGroup) params.set('agentGroup', query.agentGroup);
    if (query.model) params.set('model', query.model);
    params.set('format', format);

    const response = await fetch(`/api/v1${BASE}/cost-performance/export?${params.toString()}`, {
      method: 'GET',
      headers: { Accept: '*/*' },
    });

    if (!response.ok) {
      throw new Error(`Export failed with status ${response.status}`);
    }

    const blob = await response.blob();
    const downloadLink = document.createElement('a');
    const url = window.URL.createObjectURL(blob);
    downloadLink.href = url;
    downloadLink.download = `agentops-observability.${format}`;
    document.body.appendChild(downloadLink);
    downloadLink.click();
    downloadLink.remove();
    window.URL.revokeObjectURL(url);
  },

  getPresets: async (): Promise<ObservabilityPresetDto[]> => {
    const response = await api.get<ObservabilityPresetDto[]>(`${BASE}/presets`);
    return response.data;
  },

  createPreset: async (payload: ObservabilityPresetRequest): Promise<ObservabilityPresetDto> => {
    const response = await api.post<ObservabilityPresetDto>(`${BASE}/presets`, payload);
    return response.data;
  },

  updatePreset: async (presetId: string, payload: ObservabilityPresetRequest): Promise<ObservabilityPresetDto> => {
    const response = await api.put<ObservabilityPresetDto>(`${BASE}/presets/${presetId}`, payload);
    return response.data;
  },

  deletePreset: async (presetId: string): Promise<void> => {
    await api.delete<void>(`${BASE}/presets/${presetId}`);
  },
};
