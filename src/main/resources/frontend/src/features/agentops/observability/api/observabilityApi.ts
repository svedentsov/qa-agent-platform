import { api } from '../../../../api';
import {
  CostPerformanceDashboardResponse,
  ObservabilityQuery,
} from '../types';

const BASE = '/agentops/observability';

export const observabilityApi = {
  getCostPerformanceDashboard: async (query: ObservabilityQuery): Promise<CostPerformanceDashboardResponse> => {
    const response = await api.get<CostPerformanceDashboardResponse>(`${BASE}/cost-performance`, { params: query });
    return response.data;
  },
};
