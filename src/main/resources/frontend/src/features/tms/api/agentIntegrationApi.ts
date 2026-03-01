import { AgentIntegrationConfig, TestCaseJiraLink, TestExecutionLog } from '../types';

const API_BASE = '/api/v1/agent/integrations';

// ========== Integration Config API ==========

export const integrationApi = {
  getConfigs: async (projectId?: string, integrationType?: string): Promise<AgentIntegrationConfig[]> => {
    const params = new URLSearchParams();
    if (projectId) params.append('projectId', projectId);
    if (integrationType) params.append('integrationType', integrationType);
    
    const response = await fetch(`${API_BASE}/configs?${params}`);
    return response.json();
  },

  createConfig: async (config: Partial<AgentIntegrationConfig>): Promise<AgentIntegrationConfig> => {
    const response = await fetch(`${API_BASE}/configs`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(config),
    });
    return response.json();
  },

  updateConfig: async (id: string, config: Partial<AgentIntegrationConfig>): Promise<AgentIntegrationConfig> => {
    const response = await fetch(`${API_BASE}/configs/${id}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(config),
    });
    return response.json();
  },

  deleteConfig: async (id: string): Promise<void> => {
    await fetch(`${API_BASE}/configs/${id}`, { method: 'DELETE' });
  },
};

// ========== Jira Integration API ==========

export const jiraApi = {
  getLinks: async (testCaseId?: string, projectId?: string): Promise<TestCaseJiraLink[]> => {
    const params = new URLSearchParams();
    if (testCaseId) params.append('testCaseId', testCaseId);
    if (projectId) params.append('projectId', projectId);
    
    const response = await fetch(`${API_BASE}/jira/links?${params}`);
    return response.json();
  },

  createLink: async (link: Partial<TestCaseJiraLink>): Promise<TestCaseJiraLink> => {
    const response = await fetch(`${API_BASE}/jira/links`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(link),
    });
    return response.json();
  },

  getLinksBySyncStatus: async (status: string): Promise<TestCaseJiraLink[]> => {
    const response = await fetch(`${API_BASE}/jira/links/sync-status/${status}`);
    return response.json();
  },
};

// ========== CI/CD Integration API ==========

export const cicdApi = {
  getExecutions: async (params: {
    testCaseId?: string;
    projectId?: string;
    provider?: string;
    status?: string;
  }): Promise<TestExecutionLog[]> => {
    const searchParams = new URLSearchParams();
    if (params.testCaseId) searchParams.append('testCaseId', params.testCaseId);
    if (params.projectId) searchParams.append('projectId', params.projectId);
    if (params.provider) searchParams.append('provider', params.provider);
    if (params.status) searchParams.append('status', params.status);
    
    const response = await fetch(`${API_BASE}/cicd/executions?${searchParams}`);
    return response.json();
  },

  getExecutionById: async (executionId: string): Promise<TestExecutionLog> => {
    const response = await fetch(`${API_BASE}/cicd/executions/${executionId}`);
    return response.json();
  },

  createExecution: async (execution: Partial<TestExecutionLog>): Promise<TestExecutionLog> => {
    const response = await fetch(`${API_BASE}/cicd/executions`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(execution),
    });
    return response.json();
  },

  getLatestExecution: async (testCaseId: string): Promise<TestExecutionLog | null> => {
    const response = await fetch(`${API_BASE}/cicd/executions/latest/${testCaseId}`);
    return response.ok ? response.json() : null;
  },
};

// ========== Integration Status ==========

export const getIntegrationStatus = async (): Promise<{ totalConfigs: number; status: string }> => {
  const response = await fetch(`${API_BASE}/status`);
  return response.json();
};
