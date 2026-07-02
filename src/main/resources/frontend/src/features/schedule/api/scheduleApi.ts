import { api } from '../../../api';
import {
  ScheduledJobResponse,
  JobExecutionResponse,
  CreateScheduledJobRequest,
  JobStatsResponse,
  SchedulePreviewResponse,
  ScheduleReliabilityLoadDashboardResponse,
  ScheduleFailureActionResponse,
  ScheduleFailureDashboardResponse,
  ScheduledJobFailureDetail,
  ScheduledJobSummaryResponse,
  JobExecutionHistoryResponse,
  JobExecutionDetailResponse,
  ExecutionAttemptTimelineItem,
  JobExecutionArtifactResponse,
  JobExecutionLogResponse,
  ScheduleAuditResponse,
  ScheduleParameterCopyResponse,
  RescheduleJobRequest,
  ScheduleResourcePoolResponse,
  ScheduleResourceRequirementRequest,
  ScheduleResourceRequirementResponse,
  ScheduleMappingDetail,
  ScheduleMappingLevel,
  ScheduleMappingRow,
  ScheduleMappingValidationResponse,
  ScheduleTimelineResponse,
  ScheduleTargetType,
  ScheduleValidationStatus,
  UpdateScheduledJobRequest,
  JobStatus,
  JobTriggerType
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

export interface ExecutionHistoryParams {
  from?: string;
  to?: string;
  status?: string;
  page?: number;
  size?: number;
  sort?: string;
}

export interface ReliabilityLoadParams {
  window?: string;
  from?: string;
  to?: string;
  limit?: number;
}

export interface FailureDashboardParams {
  window?: string;
  from?: string;
  to?: string;
  status?: string;
  handler?: string;
  owner?: string;
  failureType?: string;
  query?: string;
  limit?: number;
  offset?: number;
}

export interface ScheduleMappingsParams {
  query?: string;
  targetType?: ScheduleTargetType;
  level?: ScheduleMappingLevel;
  enabled?: boolean;
  status?: JobStatus;
  validationStatus?: ScheduleValidationStatus;
  owner?: string;
  page?: number;
  size?: number;
  sort?: string;
}

export interface ScheduleTimelineParams {
  from: string;
  to: string;
  timeZone?: string;
  bucketMinutes?: number;
  status?: JobStatus[];
  handler?: string;
  triggerType?: JobTriggerType[];
  enabled?: boolean;
  projectId?: string;
  targetType?: ScheduleTargetType[];
  query?: string;
}

export const getJobs = async (params?: JobsParams): Promise<ScheduledJobResponse[]> => {
  const queryParams = new URLSearchParams();
  if (params?.page !== undefined) queryParams.set('page', String(params.page));
  if (params?.size !== undefined) queryParams.set('size', String(params.size));
  const query = queryParams.toString();
  const response = await api.get<ScheduledJobResponse[]>(query ? `${BASE_URL}?${query}` : BASE_URL);
  return response.data;
};

export const getJob = async (id: number): Promise<ScheduledJobResponse> => {
  const response = await api.get<ScheduledJobResponse>(`${BASE_URL}/${id}`);
  return response.data;
};

export const getJobSummary = async (id: number): Promise<ScheduledJobSummaryResponse> => {
  const response = await api.get<ScheduledJobSummaryResponse>(`${BASE_URL}/${id}/summary`);
  return response.data;
};

export const createJob = async (data: CreateScheduledJobRequest): Promise<ScheduledJobResponse> => {
  const response = await api.post<ScheduledJobResponse>(BASE_URL, data);
  return response.data;
};

export const updateJob = async (id: number, data: UpdateScheduledJobRequest): Promise<ScheduledJobResponse> => {
  const response = await api.patch<ScheduledJobResponse>(`${BASE_URL}/${id}`, data);
  return response.data;
};

export const rescheduleJob = async (id: number, data: RescheduleJobRequest): Promise<ScheduledJobResponse> => {
  const response = await api.patch<ScheduledJobResponse>(`${BASE_URL}/${id}/reschedule`, data);
  return response.data;
};

export const validateJob = async (data: CreateScheduledJobRequest, previewCount = 5): Promise<SchedulePreviewResponse> => {
  const response = await api.post<SchedulePreviewResponse>(`${BASE_URL}/validate?previewCount=${previewCount}`, data);
  return response.data;
};

export const previewJob = async (data: CreateScheduledJobRequest, previewCount = 5): Promise<SchedulePreviewResponse> => {
  const response = await api.post<SchedulePreviewResponse>(`${BASE_URL}/preview?previewCount=${previewCount}`, data);
  return response.data;
};

export const deleteJob = async (id: number): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/${id}`);
};

export const enableJob = async (id: number): Promise<ScheduledJobResponse> => {
  const response = await api.patch<ScheduledJobResponse>(`${BASE_URL}/${id}/enable`);
  return response.data;
};

export const disableJob = async (id: number): Promise<ScheduledJobResponse> => {
  const response = await api.patch<ScheduledJobResponse>(`${BASE_URL}/${id}/disable`);
  return response.data;
};

export const executeJob = async (id: number): Promise<JobExecutionResponse> => {
  const response = await api.post<JobExecutionResponse>(`${BASE_URL}/${id}/execute`);
  return response.data;
};

export const cancelJob = async (id: number): Promise<void> => {
  await api.post<void>(`${BASE_URL}/${id}/cancel`);
};

export const getJobExecutions = async (jobId: number, params?: ExecutionsParams): Promise<JobExecutionResponse[]> => {
  const queryParams = new URLSearchParams();
  if (params?.page !== undefined) queryParams.set('page', String(params.page));
  if (params?.size !== undefined) queryParams.set('size', String(params.size));
  const query = queryParams.toString();
  const response = await api.get<JobExecutionResponse[]>(`${BASE_URL}/${jobId}/executions${query ? '?' + query : ''}`);
  return response.data;
};

export const getJobExecutionHistory = async (
  jobId: number,
  params?: ExecutionHistoryParams
): Promise<JobExecutionHistoryResponse> => {
  const queryParams = new URLSearchParams();
  if (params?.from) queryParams.set('from', params.from);
  if (params?.to) queryParams.set('to', params.to);
  if (params?.status) queryParams.set('status', params.status);
  if (params?.page !== undefined) queryParams.set('page', String(params.page));
  if (params?.size !== undefined) queryParams.set('size', String(params.size));
  if (params?.sort) queryParams.set('sort', params.sort);
  const query = queryParams.toString();
  const response = await api.get<JobExecutionHistoryResponse>(`${BASE_URL}/${jobId}/executions/history${query ? '?' + query : ''}`);
  return response.data;
};

export const getExecutionDetail = async (executionId: number): Promise<JobExecutionDetailResponse> => {
  const response = await api.get<JobExecutionDetailResponse>(`${BASE_URL}/executions/${executionId}`);
  return response.data;
};

export const getExecutionAttempts = async (executionId: number): Promise<ExecutionAttemptTimelineItem[]> => {
  const response = await api.get<ExecutionAttemptTimelineItem[]>(`${BASE_URL}/executions/${executionId}/attempts`);
  return response.data;
};

export const getExecutionArtifacts = async (executionId: number): Promise<JobExecutionArtifactResponse[]> => {
  const response = await api.get<JobExecutionArtifactResponse[]>(`${BASE_URL}/executions/${executionId}/artifacts`);
  return response.data;
};

export const getExecutionLogs = async (
  executionId: number,
  params?: Pick<ExecutionsParams, 'page' | 'size'>
): Promise<JobExecutionLogResponse> => {
  const queryParams = new URLSearchParams();
  if (params?.page !== undefined) queryParams.set('page', String(params.page));
  if (params?.size !== undefined) queryParams.set('size', String(params.size));
  const query = queryParams.toString();
  const response = await api.get<JobExecutionLogResponse>(`${BASE_URL}/executions/${executionId}/logs${query ? '?' + query : ''}`);
  return response.data;
};

export const getScheduleAudit = async (
  jobId: number,
  params?: Pick<ExecutionsParams, 'page' | 'size'>
): Promise<ScheduleAuditResponse> => {
  const queryParams = new URLSearchParams();
  if (params?.page !== undefined) queryParams.set('page', String(params.page));
  if (params?.size !== undefined) queryParams.set('size', String(params.size));
  const query = queryParams.toString();
  const response = await api.get<ScheduleAuditResponse>(`${BASE_URL}/${jobId}/audit${query ? '?' + query : ''}`);
  return response.data;
};

export const copyScheduleParameters = async (jobId: number): Promise<ScheduleParameterCopyResponse> => {
  const response = await api.post<ScheduleParameterCopyResponse>(`${BASE_URL}/${jobId}/parameters/copy`);
  return response.data;
};

export const getStats = async (): Promise<JobStatsResponse> => {
  const response = await api.get<JobStatsResponse>(`${BASE_URL}/stats`);
  return response.data;
};

export const getScheduleMappings = async (params?: ScheduleMappingsParams): Promise<ScheduleMappingRow[]> => {
  const queryParams = new URLSearchParams();
  if (params?.query) queryParams.set('query', params.query);
  if (params?.targetType) queryParams.set('targetType', params.targetType);
  if (params?.level) queryParams.set('level', params.level);
  if (params?.enabled !== undefined) queryParams.set('enabled', String(params.enabled));
  if (params?.status) queryParams.set('status', params.status);
  if (params?.validationStatus) queryParams.set('validationStatus', params.validationStatus);
  if (params?.owner) queryParams.set('owner', params.owner);
  if (params?.page !== undefined) queryParams.set('page', String(params.page));
  if (params?.size !== undefined) queryParams.set('size', String(params.size));
  if (params?.sort) queryParams.set('sort', params.sort);
  const query = queryParams.toString();
  const response = await api.get<ScheduleMappingRow[]>(`${BASE_URL}/mappings${query ? '?' + query : ''}`);
  return response.data;
};

export const getScheduleMapping = async (jobId: number): Promise<ScheduleMappingDetail> => {
  const response = await api.get<ScheduleMappingDetail>(`${BASE_URL}/mappings/${jobId}`);
  return response.data;
};

export const validateScheduleMapping = async (jobId: number): Promise<ScheduleMappingValidationResponse> => {
  const response = await api.post<ScheduleMappingValidationResponse>(`${BASE_URL}/mappings/${jobId}/validate`);
  return response.data;
};

export const enableScheduleMapping = async (jobId: number): Promise<ScheduleMappingDetail> => {
  const response = await api.patch<ScheduleMappingDetail>(`${BASE_URL}/mappings/${jobId}/enable`);
  return response.data;
};

export const disableScheduleMapping = async (jobId: number): Promise<ScheduleMappingDetail> => {
  const response = await api.patch<ScheduleMappingDetail>(`${BASE_URL}/mappings/${jobId}/disable`);
  return response.data;
};

export const getScheduleTimeline = async (params: ScheduleTimelineParams): Promise<ScheduleTimelineResponse> => {
  const queryParams = new URLSearchParams();
  queryParams.set('from', params.from);
  queryParams.set('to', params.to);
  if (params.timeZone) queryParams.set('timeZone', params.timeZone);
  if (params.bucketMinutes !== undefined) queryParams.set('bucketMinutes', String(params.bucketMinutes));
  appendAll(queryParams, 'status', params.status);
  if (params.handler) queryParams.set('handler', params.handler);
  appendAll(queryParams, 'triggerType', params.triggerType);
  if (params.enabled !== undefined) queryParams.set('enabled', String(params.enabled));
  if (params.projectId) queryParams.set('projectId', params.projectId);
  appendAll(queryParams, 'targetType', params.targetType);
  if (params.query) queryParams.set('query', params.query);
  const response = await api.get<ScheduleTimelineResponse>(`${BASE_URL}/timeline?${queryParams.toString()}`);
  return response.data;
};

export const getScheduleResources = async (): Promise<ScheduleResourcePoolResponse[]> => {
  const response = await api.get<ScheduleResourcePoolResponse[]>(`${BASE_URL}/resources`);
  return response.data;
};

export const getJobResources = async (jobId: number): Promise<ScheduleResourceRequirementResponse[]> => {
  const response = await api.get<ScheduleResourceRequirementResponse[]>(`${BASE_URL}/${jobId}/resources`);
  return response.data;
};

export const replaceJobResources = async (
  jobId: number,
  data: ScheduleResourceRequirementRequest[]
): Promise<ScheduleResourceRequirementResponse[]> => {
  const response = await api.put<ScheduleResourceRequirementResponse[]>(`${BASE_URL}/${jobId}/resources`, data);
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
  const response = await api.get<ScheduleReliabilityLoadDashboardResponse>(`${BASE_URL}/reliability-load${query ? '?' + query : ''}`);
  return response.data;
};

export const getFailureDashboard = async (
  params?: FailureDashboardParams
): Promise<ScheduleFailureDashboardResponse> => {
  const queryParams = failureQueryParams(params);
  const query = queryParams.toString();
  const response = await api.get<ScheduleFailureDashboardResponse>(`${BASE_URL}/failures${query ? '?' + query : ''}`);
  return response.data;
};

export const getFailureDetail = async (
  executionId: number,
  params?: Pick<FailureDashboardParams, 'window' | 'from' | 'to'>
): Promise<ScheduledJobFailureDetail> => {
  const queryParams = failureQueryParams(params);
  const query = queryParams.toString();
  const response = await api.get<ScheduledJobFailureDetail>(`${BASE_URL}/failures/${executionId}${query ? '?' + query : ''}`);
  return response.data;
};

export const retryFailureNow = async (executionId: number): Promise<ScheduleFailureActionResponse> => {
  const response = await api.post<ScheduleFailureActionResponse>(`${BASE_URL}/failures/${executionId}/retry-now`);
  return response.data;
};

export const cancelFailure = async (executionId: number): Promise<ScheduleFailureActionResponse> => {
  const response = await api.post<ScheduleFailureActionResponse>(`${BASE_URL}/failures/${executionId}/cancel`);
  return response.data;
};

export const escalateFailure = async (executionId: number): Promise<ScheduleFailureActionResponse> => {
  const response = await api.post<ScheduleFailureActionResponse>(`${BASE_URL}/failures/${executionId}/escalate`);
  return response.data;
};

export const createFailureIssue = async (executionId: number): Promise<ScheduleFailureActionResponse> => {
  const response = await api.post<ScheduleFailureActionResponse>(`${BASE_URL}/failures/${executionId}/issue`);
  return response.data;
};

export const updateJobTimeout = async (jobId: number, timeoutMs: number): Promise<ScheduleFailureActionResponse> => {
  const response = await api.patch<ScheduleFailureActionResponse>(`${BASE_URL}/jobs/${jobId}/timeout`, { timeoutMs });
  return response.data;
};

const failureQueryParams = (params?: FailureDashboardParams | Pick<FailureDashboardParams, 'window' | 'from' | 'to'>) => {
  const queryParams = new URLSearchParams();
  if (!params) return queryParams;
  if (params.window) queryParams.set('window', params.window);
  if (params.from) queryParams.set('from', params.from);
  if (params.to) queryParams.set('to', params.to);
  if ('status' in params && params.status) queryParams.set('status', params.status);
  if ('handler' in params && params.handler) queryParams.set('handler', params.handler);
  if ('owner' in params && params.owner) queryParams.set('owner', params.owner);
  if ('failureType' in params && params.failureType) queryParams.set('failureType', params.failureType);
  if ('query' in params && params.query) queryParams.set('query', params.query);
  if ('limit' in params && params.limit !== undefined) queryParams.set('limit', String(params.limit));
  if ('offset' in params && params.offset !== undefined) queryParams.set('offset', String(params.offset));
  return queryParams;
};

const appendAll = (queryParams: URLSearchParams, key: string, values?: string[]) => {
  values?.forEach(value => {
    if (value) {
      queryParams.append(key, value);
    }
  });
};
