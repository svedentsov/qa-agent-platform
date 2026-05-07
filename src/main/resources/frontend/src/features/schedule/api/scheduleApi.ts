import { api } from '../../../api';
import {
  ScheduledJobResponse,
  JobExecutionResponse,
  CreateScheduledJobRequest,
  JobStatsResponse,
  SchedulePreviewResponse,
  ScheduleReliabilityLoadDashboardResponse
} from '../types/schedule.types';

const BASE_URL = '/schedule';

export interface JobsParams {
  page?: number;
  size?: number;
}

export interface ExecutionsParams {
  page?: number;
  size?: number;
}

export interface ReliabilityLoadParams {
  window?: string;
  from?: string;
  to?: string;
  limit?: number;
}

export const getJobs = async (params?: JobsParams): Promise<ScheduledJobResponse[]> => {
  const queryParams = new URLSearchParams();
  if (params?.page !== undefined) queryParams.set('page', String(params.page));
  if (params?.size !== undefined) queryParams.set('size', String(params.size));
  const query = queryParams.toString();
  const response = await api.get(query ? `${BASE_URL}?${query}` : BASE_URL);
  return response.data;
};

export const getJob = async (id: number): Promise<ScheduledJobResponse> => {
  const response = await api.get(`${BASE_URL}/${id}`);
  return response.data;
};

export const createJob = async (data: CreateScheduledJobRequest): Promise<ScheduledJobResponse> => {
  const response = await api.post(BASE_URL, data);
  return response.data;
};

export const validateJob = async (data: CreateScheduledJobRequest, previewCount = 5): Promise<SchedulePreviewResponse> => {
  const response = await api.post(`${BASE_URL}/validate?previewCount=${previewCount}`, data);
  return response.data;
};

export const previewJob = async (data: CreateScheduledJobRequest, previewCount = 5): Promise<SchedulePreviewResponse> => {
  const response = await api.post(`${BASE_URL}/preview?previewCount=${previewCount}`, data);
  return response.data;
};

export const deleteJob = async (id: number): Promise<void> => {
  await api.delete(`${BASE_URL}/${id}`);
};

export const enableJob = async (id: number): Promise<ScheduledJobResponse> => {
  const response = await api.patch(`${BASE_URL}/${id}/enable`);
  return response.data;
};

export const disableJob = async (id: number): Promise<ScheduledJobResponse> => {
  const response = await api.patch(`${BASE_URL}/${id}/disable`);
  return response.data;
};

export const executeJob = async (id: number): Promise<JobExecutionResponse> => {
  const response = await api.post(`${BASE_URL}/${id}/execute`);
  return response.data;
};

export const cancelJob = async (id: number): Promise<void> => {
  await api.post(`${BASE_URL}/${id}/cancel`);
};

export const getJobExecutions = async (jobId: number, params?: ExecutionsParams): Promise<JobExecutionResponse[]> => {
  const queryParams = new URLSearchParams();
  if (params?.page !== undefined) queryParams.set('page', String(params.page));
  if (params?.size !== undefined) queryParams.set('size', String(params.size));
  const query = queryParams.toString();
  const response = await api.get(`${BASE_URL}/${jobId}/executions${query ? '?' + query : ''}`);
  return response.data;
};

export const getStats = async (): Promise<JobStatsResponse> => {
  const response = await api.get(`${BASE_URL}/stats`);
  return response.data;
};

export const getReliabilityLoadDashboard = async (
  params?: ReliabilityLoadParams
): Promise<ScheduleReliabilityLoadDashboardResponse> => {
  const queryParams = new URLSearchParams();
  if (params?.window) queryParams.set('window', params.window);
  if (params?.from) queryParams.set('from', params.from);
  if (params?.to) queryParams.set('to', params.to);
  if (params?.limit !== undefined) queryParams.set('limit', String(params.limit));
  const query = queryParams.toString();
  const response = await api.get(`${BASE_URL}/reliability-load${query ? '?' + query : ''}`);
  return response.data;
};
