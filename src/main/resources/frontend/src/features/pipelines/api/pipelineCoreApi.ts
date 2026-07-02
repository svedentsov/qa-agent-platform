import type {
    AgentRuntimeJsonObject,
} from '../../../types';
import type { AgentResult } from '../../agents/types';
import type {
    CustomPipeline,
    ExecutionComparison,
    PipelineDefinition,
    PipelineExecution,
    PipelineRunTemplate,
    PipelineStats,
} from '../types/pipelineApiTypes';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type ApiClientVoid = (endpoint: string, options?: RequestInit) => Promise<void>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface PipelineApiDependencies {
    apiClient: ApiClient;
    apiClientVoid: ApiClientVoid;
    handleApi: HandleApi;
}

export const createPipelineApi = ({apiClient, apiClientVoid, handleApi}: PipelineApiDependencies) => ({
    getPipelines: () =>
        handleApi(() => apiClient<PipelineDefinition[]>('/pipelines')),
    getPipelineByName: (name: string) =>
        handleApi(() => apiClient<PipelineDefinition>(`/pipelines/${name}`)),
    runPipeline: (name: string, args: AgentRuntimeJsonObject) =>
        handleApi(() => apiClient<AgentResult>(`/pipelines/${name}/run`, {
            method: 'POST',
            body: JSON.stringify(args)
        })),
    getPipelineExecutions: (pipelineName: string, page: number = 0, size: number = 20) =>
        handleApi(() => apiClient<PipelineExecution[]>(`/pipelines/${pipelineName}/executions?page=${page}&size=${size}`)),
    getPipelineStats: (pipelineName: string) =>
        handleApi(() => apiClient<PipelineStats>(`/pipelines/${pipelineName}/stats`)),
    getRecentPipelineExecutions: (limit: number = 50) =>
        handleApi(() => apiClient<PipelineExecution[]>(`/pipelines/executions/recent?limit=${limit}`)),
    getPipelineExecutionById: (executionId: string) =>
        handleApi(() => apiClient<PipelineExecution>(`/pipelines/executions/${executionId}`)),
    getPipelineExecutionsByStatus: (status: string, limit: number = 50) =>
        handleApi(() => apiClient<PipelineExecution[]>(`/pipelines/executions/by-status/${status}?limit=${limit}`)),
    getCustomPipelines: (page: number = 0, size: number = 20) =>
        handleApi(() => apiClient<CustomPipeline[]>(`/pipelines/custom?page=${page}&size=${size}`)),
    getPipelineTemplates: () =>
        handleApi(() => apiClient<CustomPipeline[]>('/pipelines/custom/templates')),
    getCustomPipelineById: (id: string) =>
        handleApi(() => apiClient<CustomPipeline>(`/pipelines/custom/${id}`)),
    getCustomPipelineByName: (name: string) =>
        handleApi(() => apiClient<CustomPipeline>(`/pipelines/custom/by-name/${name}`)),
    createCustomPipeline: (pipeline: Partial<CustomPipeline>) =>
        handleApi(() => apiClient<CustomPipeline>('/pipelines/custom', {
            method: 'POST',
            body: JSON.stringify(pipeline)
        })),
    updateCustomPipeline: (id: string, pipeline: Partial<CustomPipeline>) =>
        handleApi(() => apiClient<CustomPipeline>(`/pipelines/custom/${id}`, {
            method: 'PUT',
            body: JSON.stringify(pipeline)
        })),
    deleteCustomPipeline: (id: string) =>
        handleApi(() => apiClientVoid(`/pipelines/custom/${id}`, {method: 'DELETE'})),
    createFromTemplate: (templateId: string, name: string, createdBy?: string) =>
        handleApi(() => apiClient<CustomPipeline>(`/pipelines/custom/from-template/${templateId}`, {
            method: 'POST',
            body: JSON.stringify({name, createdBy})
        })),
    getPipelineRunTemplates: (pipelineName: string) =>
        handleApi(() => apiClient<PipelineRunTemplate[]>(`/pipelines/${pipelineName}/templates`)),
    getDefaultRunTemplate: (pipelineName: string) =>
        handleApi(() => apiClient<PipelineRunTemplate>(`/pipelines/${pipelineName}/templates/default`)),
    getRunTemplateByName: (pipelineName: string, templateName: string) =>
        handleApi(() => apiClient<PipelineRunTemplate>(`/pipelines/${pipelineName}/templates/${templateName}`)),
    getRunTemplateById: (id: string) =>
        handleApi(() => apiClient<PipelineRunTemplate>(`/pipelines/templates/${id}`)),
    createRunTemplate: (pipelineName: string, template: Partial<PipelineRunTemplate>) =>
        handleApi(() => apiClient<PipelineRunTemplate>(`/pipelines/${pipelineName}/templates`, {
            method: 'POST',
            body: JSON.stringify(template)
        })),
    updateRunTemplate: (id: string, template: Partial<PipelineRunTemplate>) =>
        handleApi(() => apiClient<PipelineRunTemplate>(`/pipelines/templates/${id}`, {
            method: 'PUT',
            body: JSON.stringify(template)
        })),
    deleteRunTemplate: (id: string) =>
        handleApi(() => apiClientVoid(`/pipelines/templates/${id}`, {method: 'DELETE'})),
    compareExecutions: (execution1Id: string, execution2Id: string) =>
        handleApi(() => apiClient<ExecutionComparison>(`/pipelines/executions/compare?execution1Id=${execution1Id}&execution2Id=${execution2Id}`)),
});
