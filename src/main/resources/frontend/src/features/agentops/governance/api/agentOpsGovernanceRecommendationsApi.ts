import { api } from '../../../../api';
import {
  MetricNoteQuery,
  MetricNoteRequest,
  MetricNoteResponse,
  RecommendationQuery,
  RecommendationRequest,
  RecommendationResponse,
  ReviewerInputRequest,
  ReviewerInputResponse,
} from '../types';
import { stripEmpty } from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceRecommendationsApi = {
  async recordReviewerInput(runId: string, payload: ReviewerInputRequest): Promise<ReviewerInputResponse> {
    const response = await api.post<ReviewerInputResponse>(`/agentops/runs/${runId}/reviewer-input`, payload);
    return response.data;
  },

  async getRecommendations(query: RecommendationQuery = {}): Promise<RecommendationResponse[]> {
    const response = await api.get<RecommendationResponse[]>('/agentops/recommendations', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async createRecommendation(payload: RecommendationRequest): Promise<RecommendationResponse> {
    const response = await api.post<RecommendationResponse>('/agentops/recommendations', payload);
    return response.data;
  },

  async updateRecommendationStatus(
    recommendationId: string,
    payload: {
      status: 'open' | 'in_progress' | 'done' | 'dismissed';
      assignedTo?: string;
      dueAt?: string;
      actualImpact?: Record<string, unknown>;
      comment?: string;
      updatedBy?: string;
    }
  ): Promise<RecommendationResponse> {
    const response = await api.patch<RecommendationResponse>(`/agentops/recommendations/${recommendationId}/status`, payload);
    return response.data;
  },

  async getMetricNotes(query: MetricNoteQuery = {}): Promise<MetricNoteResponse[]> {
    const response = await api.get<MetricNoteResponse[]>('/agentops/metric-notes', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async createMetricNote(payload: MetricNoteRequest): Promise<MetricNoteResponse> {
    const response = await api.post<MetricNoteResponse>('/agentops/metric-notes', payload);
    return response.data;
  },

  async updateMetricNoteStatus(noteId: string, payload: { status: 'open' | 'resolved' | 'archived'; updatedBy?: string }): Promise<MetricNoteResponse> {
    const response = await api.patch<MetricNoteResponse>(`/agentops/metric-notes/${noteId}/status`, payload);
    return response.data;
  },
};
