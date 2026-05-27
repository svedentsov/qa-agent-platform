import { api } from '../../../../api';
import type {
  AddReleaseCommentRequest,
  PublishPackageRequest,
  ReviewerDecisionRequest,
  ScenarioPackageReleaseReadinessResponse,
  SchedulePublicationRequest,
} from '../types';

const BASE = '/agentops/scenario-library/packages';

const stripEmpty = (params: Record<string, unknown>) =>
  Object.fromEntries(Object.entries(params).filter(([, value]) => value !== undefined && value !== null && value !== ''));

export const scenarioReleaseApprovalApi = {
  async getReadiness(
    packageId: string,
    params: { projectId?: string; targetEnvironment?: string } = {}
  ): Promise<ScenarioPackageReleaseReadinessResponse> {
    const response = await api.get<ScenarioPackageReleaseReadinessResponse>(
      `${BASE}/${packageId}/release-readiness`,
      { params: stripEmpty(params) }
    );
    return response.data;
  },

  async runChecks(packageId: string, params: { projectId?: string; targetEnvironment?: string } = {}) {
    const response = await api.post<ScenarioPackageReleaseReadinessResponse>(
      `${BASE}/${packageId}/release-readiness/checks/run?${new URLSearchParams(stripEmpty(params) as Record<string, string>)}`.replace(/\?$/, '')
    );
    return response.data;
  },

  async addComment(packageId: string, payload: AddReleaseCommentRequest, params: { projectId?: string; targetEnvironment?: string } = {}) {
    const response = await api.post<ScenarioPackageReleaseReadinessResponse>(
      `${BASE}/${packageId}/release-readiness/comments?${new URLSearchParams(stripEmpty(params) as Record<string, string>)}`.replace(/\?$/, ''),
      payload
    );
    return response.data;
  },

  async decideReviewer(
    packageId: string,
    roleCode: string,
    payload: ReviewerDecisionRequest,
    params: { projectId?: string; targetEnvironment?: string } = {}
  ) {
    const response = await api.post<ScenarioPackageReleaseReadinessResponse>(
      `${BASE}/${packageId}/release-readiness/reviewers/${encodeURIComponent(roleCode)}/decision?${new URLSearchParams(stripEmpty(params) as Record<string, string>)}`.replace(/\?$/, ''),
      payload
    );
    return response.data;
  },

  async publish(packageId: string, payload: PublishPackageRequest, params: { projectId?: string } = {}) {
    const response = await api.post<ScenarioPackageReleaseReadinessResponse>(
      `${BASE}/${packageId}/publish?${new URLSearchParams(stripEmpty(params) as Record<string, string>)}`.replace(/\?$/, ''),
      payload
    );
    return response.data;
  },

  async schedule(packageId: string, payload: SchedulePublicationRequest, params: { projectId?: string } = {}) {
    const response = await api.post<ScenarioPackageReleaseReadinessResponse>(
      `${BASE}/${packageId}/publication-schedule?${new URLSearchParams(stripEmpty(params) as Record<string, string>)}`.replace(/\?$/, ''),
      payload
    );
    return response.data;
  },

  async runRollbackTest(packageId: string, params: { projectId?: string; targetEnvironment?: string } = {}) {
    const response = await api.post<ScenarioPackageReleaseReadinessResponse>(
      `${BASE}/${packageId}/rollback-test?${new URLSearchParams(stripEmpty(params) as Record<string, string>)}`.replace(/\?$/, '')
    );
    return response.data;
  },

  async sendReminders(packageId: string, params: { projectId?: string; targetEnvironment?: string } = {}) {
    const response = await api.post<ScenarioPackageReleaseReadinessResponse>(
      `${BASE}/${packageId}/approval-reminders?${new URLSearchParams(stripEmpty(params) as Record<string, string>)}`.replace(/\?$/, '')
    );
    return response.data;
  },
};
