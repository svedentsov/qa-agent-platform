import { api } from '../../../../api';
import type {
  PackageDetailDto,
  ScenarioLibraryQuery,
  ScenarioLibrarySavedViewRequest,
  ScenarioLibraryResponse,
  SavedViewDto,
  ScenarioPackageBulkActionRequest,
  ScenarioPackageBulkActionResponse,
  ScenarioPackageCopyRequest,
  ScenarioPackageRunRequest,
  ScenarioPackageStatusUpdateRequest,
  ScenarioQualityPolicyUpdateRequest,
  SupportQualityRunStartResponse,
} from '../types';

const stripEmpty = (params: object) =>
  Object.fromEntries(
    Object.entries(params).filter(([, value]) => value !== undefined && value !== null && value !== '')
  );

export const scenarioLibraryApi = {
  async getLibrary(query: ScenarioLibraryQuery = {}): Promise<ScenarioLibraryResponse> {
    const response = await api.get<ScenarioLibraryResponse>('/agentops/scenario-library', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getPackageDetail(packageId: string, projectId?: string): Promise<PackageDetailDto> {
    const response = await api.get<PackageDetailDto>(`/agentops/scenario-library/packages/${packageId}`, {
      params: stripEmpty({ projectId }),
    });
    return response.data;
  },

  async runPackage(packageId: string, payload: ScenarioPackageRunRequest): Promise<SupportQualityRunStartResponse> {
    const response = await api.post<SupportQualityRunStartResponse>(
      `/agentops/scenario-library/packages/${packageId}/runs`,
      payload
    );
    return response.data;
  },

  async copyPackage(packageId: string, payload: ScenarioPackageCopyRequest): Promise<PackageDetailDto> {
    const response = await api.post<PackageDetailDto>(
      `/agentops/scenario-library/packages/${packageId}/copy`,
      payload
    );
    return response.data;
  },

  async updateStatus(packageId: string, payload: ScenarioPackageStatusUpdateRequest): Promise<PackageDetailDto> {
    const response = await api.patch<PackageDetailDto>(
      `/agentops/scenario-library/packages/${packageId}/status`,
      payload
    );
    return response.data;
  },

  async requestApproval(packageId: string, payload: ScenarioPackageStatusUpdateRequest): Promise<PackageDetailDto> {
    const response = await api.post<PackageDetailDto>(
      `/agentops/scenario-library/packages/${packageId}/approval-request`,
      payload
    );
    return response.data;
  },

  async approve(packageId: string, payload: ScenarioPackageStatusUpdateRequest): Promise<PackageDetailDto> {
    const response = await api.post<PackageDetailDto>(
      `/agentops/scenario-library/packages/${packageId}/approve`,
      payload
    );
    return response.data;
  },

  async updateQualityPolicy(packageId: string, payload: ScenarioQualityPolicyUpdateRequest): Promise<PackageDetailDto> {
    const response = await api.patch<PackageDetailDto>(
      `/agentops/scenario-library/packages/${packageId}/quality-policy`,
      payload
    );
    return response.data;
  },

  async saveView(payload: ScenarioLibrarySavedViewRequest): Promise<SavedViewDto> {
    const response = await api.post<SavedViewDto>('/agentops/scenario-library/saved-views', payload);
    return response.data;
  },

  async deleteView(viewId: string): Promise<void> {
    await api.delete<void>(`/agentops/scenario-library/saved-views/${viewId}`);
  },

  async applyBulkAction(payload: ScenarioPackageBulkActionRequest): Promise<ScenarioPackageBulkActionResponse> {
    const response = await api.patch<ScenarioPackageBulkActionResponse>(
      '/agentops/scenario-library/packages/bulk',
      payload
    );
    return response.data;
  },
};
