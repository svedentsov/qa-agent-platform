import { api } from '../../../../api';
import {
  EvaluationProfileDraftSaveRequest,
  EvaluationProfileEditorWorkspaceQuery,
  EvaluationProfileEditorWorkspaceResponse,
  EvaluationProfilePresetDto,
} from '../types';
import {
  stripEmpty,
  withCanonicalDomainParams,
  withQueryString,
} from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceEvaluationProfileEditorApi = {
  async getEvaluationProfilePresets(): Promise<EvaluationProfilePresetDto[]> {
    const response = await api.get<EvaluationProfilePresetDto[]>('/agentops/evaluation-profile-editor/presets');
    return response.data;
  },

  async getEvaluationProfileEditorWorkspace(
    query: EvaluationProfileEditorWorkspaceQuery = {}
  ): Promise<EvaluationProfileEditorWorkspaceResponse> {
    const response = await api.get<EvaluationProfileEditorWorkspaceResponse>('/agentops/evaluation-profile-editor/workspace', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async createEvaluationProfileDraft(
    payload: EvaluationProfileDraftSaveRequest
  ): Promise<EvaluationProfileEditorWorkspaceResponse> {
    const response = await api.post<EvaluationProfileEditorWorkspaceResponse>('/agentops/evaluation-profile-editor/drafts', {
      ...payload,
      updatedBy: payload.updatedBy?.trim() || undefined,
    });
    return response.data;
  },

  async saveEvaluationProfileDraft(
    modelVersionId: string,
    payload: EvaluationProfileDraftSaveRequest
  ): Promise<EvaluationProfileEditorWorkspaceResponse> {
    const response = await api.put<EvaluationProfileEditorWorkspaceResponse>(
      `/agentops/evaluation-profile-editor/drafts/${modelVersionId}`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async applyEvaluationProfilePreset(
    modelVersionId: string,
    presetCode: string,
    requestedBy?: string
  ): Promise<EvaluationProfileEditorWorkspaceResponse> {
    const response = await api.post<EvaluationProfileEditorWorkspaceResponse>(
      withQueryString(`/agentops/evaluation-profile-editor/drafts/${modelVersionId}/apply-preset`, { presetCode, requestedBy })
    );
    return response.data;
  },

  async publishEvaluationProfileDraft(
    modelVersionId: string,
    requestedBy?: string
  ): Promise<EvaluationProfileEditorWorkspaceResponse> {
    const response = await api.post<EvaluationProfileEditorWorkspaceResponse>(
      withQueryString(`/agentops/evaluation-profile-editor/drafts/${modelVersionId}/publish`, { requestedBy })
    );
    return response.data;
  },
};
