import { api } from '../../../api';
import {
  EnhancedPipelineRequest,
  PipelineExecution,
  PipelineGenerationRequest,
} from '../types';

const BASE_URL = '/tms';

export const runGenerationPipeline = async (
  projectId: string,
  request: PipelineGenerationRequest
): Promise<PipelineExecution> => {
  const response = await api.post<PipelineExecution>(`${BASE_URL}/projects/${projectId}/pipelines/generate`, request);
  return response.data;
};

export const runEnhancedPipeline = async (
  projectId: string,
  request: EnhancedPipelineRequest
): Promise<PipelineExecution> => {
  const response = await api.post<PipelineExecution>(`${BASE_URL}/projects/${projectId}/pipelines/enhanced-generate`, request);
  return response.data;
};

export const getPipelineExecution = async (executionId: string): Promise<PipelineExecution> => {
  const response = await api.get<PipelineExecution>(`${BASE_URL}/pipelines/executions/${executionId}`);
  return response.data;
};

export const cancelPipelineExecution = async (executionId: string): Promise<PipelineExecution> => {
  const response = await api.post<PipelineExecution>(`${BASE_URL}/pipelines/executions/${executionId}/cancel`);
  return response.data;
};

export const getProjectPipelineExecutions = async (
  projectId: string,
  limit = 10
): Promise<PipelineExecution[]> => {
  const response = await api.get<PipelineExecution[]>(`${BASE_URL}/projects/${projectId}/pipelines/executions?limit=${limit}`);
  return response.data;
};
