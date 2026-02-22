import {
  AgentTestCaseMapping,
  AgentDelegation,
  CollaborationTimelineEvent,
  AgentApprovalWorkflow,
  TestCasePair,
  TestCaseRecommendation,
  TestCaseObserver,
  AgentNotification,
  CollaborationDashboard,
  CreateAgentMappingRequest,
  CreateDelegationRequest,
  CreateApprovalWorkflowRequest,
  CreateRecommendationRequest,
  CreateObserverRequest,
  ApproveWorkflowRequest,
  UpdateRecommendationFeedbackRequest,
} from '../types';

const BASE_URL = '/api/v1/testcases/collaboration';

// ==================== Active Agents ====================

export const getActiveAgents = async (): Promise<string[]> => {
  const response = await fetch(`${BASE_URL}/agents`);
  if (!response.ok) throw new Error('Failed to fetch active agents');
  return response.json();
};

// ==================== Agent Mappings ====================

export const getAgentMappings = async (params?: {
  agentName?: string;
  testCaseId?: string;
  projectId?: string;
}): Promise<AgentTestCaseMapping[]> => {
  const queryParams = new URLSearchParams();
  if (params?.agentName) queryParams.append('agentName', params.agentName);
  if (params?.testCaseId) queryParams.append('testCaseId', params.testCaseId);
  if (params?.projectId) queryParams.append('projectId', params.projectId);
  
  const response = await fetch(
    `${BASE_URL}/mappings${queryParams.toString() ? '?' + queryParams.toString() : ''}`
  );
  if (!response.ok) throw new Error('Failed to fetch agent mappings');
  return response.json();
};

export const createAgentMapping = async (
  request: CreateAgentMappingRequest
): Promise<AgentTestCaseMapping> => {
  const response = await fetch(`${BASE_URL}/mappings`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to create agent mapping');
  return response.json();
};

export const deleteAgentMapping = async (id: string): Promise<void> => {
  const response = await fetch(`${BASE_URL}/mappings/${id}`, {
    method: 'DELETE',
  });
  if (!response.ok) throw new Error('Failed to delete agent mapping');
};

// ==================== Delegations ====================

export const getDelegations = async (params?: {
  delegateAgent?: string;
  status?: string;
}): Promise<AgentDelegation[]> => {
  const queryParams = new URLSearchParams();
  if (params?.delegateAgent) queryParams.append('delegateAgent', params.delegateAgent);
  if (params?.status) queryParams.append('status', params.status);
  
  const response = await fetch(
    `${BASE_URL}/delegations${queryParams.toString() ? '?' + queryParams.toString() : ''}`
  );
  if (!response.ok) throw new Error('Failed to fetch delegations');
  return response.json();
};

export const createDelegation = async (
  request: CreateDelegationRequest
): Promise<AgentDelegation> => {
  const response = await fetch(`${BASE_URL}/delegations`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to create delegation');
  return response.json();
};

export const acceptDelegation = async (id: string): Promise<AgentDelegation> => {
  const response = await fetch(`${BASE_URL}/delegations/${id}/accept`, {
    method: 'PUT',
  });
  if (!response.ok) throw new Error('Failed to accept delegation');
  return response.json();
};

export const rejectDelegation = async (
  id: string,
  reason: string
): Promise<AgentDelegation> => {
  const response = await fetch(
    `${BASE_URL}/delegations/${id}/reject?reason=${encodeURIComponent(reason)}`,
    {
      method: 'PUT',
    }
  );
  if (!response.ok) throw new Error('Failed to reject delegation');
  return response.json();
};

// ==================== Timeline ====================

export const getTestCaseTimeline = async (
  testCaseId: string
): Promise<CollaborationTimelineEvent[]> => {
  const response = await fetch(`${BASE_URL}/timeline/testcase/${testCaseId}`);
  if (!response.ok) throw new Error('Failed to fetch timeline');
  return response.json();
};

export const getProjectTimeline = async (
  projectId: string
): Promise<CollaborationTimelineEvent[]> => {
  const response = await fetch(`${BASE_URL}/timeline/project/${projectId}`);
  if (!response.ok) throw new Error('Failed to fetch project timeline');
  return response.json();
};

// ==================== Approval Workflows ====================

export const getApprovalWorkflows = async (params?: {
  projectId?: string;
  status?: string;
}): Promise<AgentApprovalWorkflow[]> => {
  const queryParams = new URLSearchParams();
  if (params?.projectId) queryParams.append('projectId', params.projectId);
  if (params?.status) queryParams.append('status', params.status);
  
  const response = await fetch(
    `${BASE_URL}/workflows${queryParams.toString() ? '?' + queryParams.toString() : ''}`
  );
  if (!response.ok) throw new Error('Failed to fetch workflows');
  return response.json();
};

export const createApprovalWorkflow = async (
  request: CreateApprovalWorkflowRequest
): Promise<AgentApprovalWorkflow> => {
  const response = await fetch(`${BASE_URL}/workflows`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to create workflow');
  return response.json();
};

export const approveWorkflow = async (
  id: string,
  notes?: string
): Promise<AgentApprovalWorkflow> => {
  const url = notes
    ? `${BASE_URL}/workflows/${id}/approve?notes=${encodeURIComponent(notes)}`
    : `${BASE_URL}/workflows/${id}/approve`;
  const response = await fetch(url, {
    method: 'PUT',
  });
  if (!response.ok) throw new Error('Failed to approve workflow');
  return response.json();
};

export const rejectWorkflow = async (
  id: string,
  reason: string
): Promise<AgentApprovalWorkflow> => {
  const response = await fetch(
    `${BASE_URL}/workflows/${id}/reject?reason=${encodeURIComponent(reason)}`,
    {
      method: 'PUT',
    }
  );
  if (!response.ok) throw new Error('Failed to reject workflow');
  return response.json();
};

// ==================== Test Case Pairs ====================

export const getTestCasePairs = async (params?: {
  testCaseId?: string;
  pairType?: string;
}): Promise<TestCasePair[]> => {
  const queryParams = new URLSearchParams();
  if (params?.testCaseId) queryParams.append('testCaseId', params.testCaseId);
  if (params?.pairType) queryParams.append('pairType', params.pairType);
  
  const response = await fetch(
    `${BASE_URL}/pairs${queryParams.toString() ? '?' + queryParams.toString() : ''}`
  );
  if (!response.ok) throw new Error('Failed to fetch test case pairs');
  return response.json();
};

export const createTestCasePair = async (
  pair: Omit<TestCasePair, 'id' | 'createdAt' | 'isActive'>
): Promise<TestCasePair> => {
  const response = await fetch(`${BASE_URL}/pairs`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(pair),
  });
  if (!response.ok) throw new Error('Failed to create test case pair');
  return response.json();
};

// ==================== Recommendations ====================

export const getRecommendations = async (
  testCaseId?: string
): Promise<TestCaseRecommendation[]> => {
  const url = testCaseId
    ? `${BASE_URL}/recommendations?testCaseId=${testCaseId}`
    : `${BASE_URL}/recommendations`;
  const response = await fetch(url);
  if (!response.ok) throw new Error('Failed to fetch recommendations');
  return response.json();
};

export const updateRecommendationFeedback = async (
  id: string,
  feedback: UpdateRecommendationFeedbackRequest
): Promise<TestCaseRecommendation> => {
  const response = await fetch(
    `${BASE_URL}/recommendations/${id}/feedback?isRelevant=${feedback.isRelevant}${feedback.feedbackNote ? '&note=' + encodeURIComponent(feedback.feedbackNote) : ''}`,
    {
      method: 'PUT',
    }
  );
  if (!response.ok) throw new Error('Failed to update recommendation feedback');
  return response.json();
};

// ==================== Observers ====================

export const getTestCaseObservers = async (
  testCaseId: string
): Promise<TestCaseObserver[]> => {
  const response = await fetch(`${BASE_URL}/observers/testcase/${testCaseId}`);
  if (!response.ok) throw new Error('Failed to fetch observers');
  return response.json();
};

export const createObserver = async (
  request: CreateObserverRequest
): Promise<TestCaseObserver> => {
  const response = await fetch(`${BASE_URL}/observers`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to create observer');
  return response.json();
};

export const deleteObserver = async (id: string): Promise<void> => {
  const response = await fetch(`${BASE_URL}/observers/${id}`, {
    method: 'DELETE',
  });
  if (!response.ok) throw new Error('Failed to delete observer');
};

// ==================== Notifications ====================

export const getAgentNotifications = async (
  agentName: string,
  status?: string
): Promise<AgentNotification[]> => {
  const url = status
    ? `${BASE_URL}/notifications?agentName=${agentName}&status=${status}`
    : `${BASE_URL}/notifications?agentName=${agentName}`;
  const response = await fetch(url);
  if (!response.ok) throw new Error('Failed to fetch notifications');
  return response.json();
};

export const markNotificationAsRead = async (
  id: string
): Promise<AgentNotification> => {
  const response = await fetch(`${BASE_URL}/notifications/${id}/read`, {
    method: 'PUT',
  });
  if (!response.ok) throw new Error('Failed to mark notification as read');
  return response.json();
};

export const acknowledgeNotification = async (
  id: string
): Promise<AgentNotification> => {
  const response = await fetch(`${BASE_URL}/notifications/${id}/acknowledge`, {
    method: 'PUT',
  });
  if (!response.ok) throw new Error('Failed to acknowledge notification');
  return response.json();
};

// ==================== Dashboard ====================

export const getCollaborationDashboard = async (
  projectId: string
): Promise<CollaborationDashboard> => {
  const response = await fetch(`${BASE_URL}/dashboard/${projectId}`);
  if (!response.ok) throw new Error('Failed to fetch dashboard');
  return response.json();
};

// ==================== Agent Collaboration API ====================

export const agentCollaborationApi = {
  getActiveAgents,
  getAgentMappings,
  createAgentMapping,
  deleteAgentMapping,
  getDelegations,
  createDelegation,
  acceptDelegation,
  rejectDelegation,
  getTestCaseTimeline,
  getProjectTimeline,
  getApprovalWorkflows,
  createApprovalWorkflow,
  approveWorkflow,
  rejectWorkflow,
  getTestCasePairs,
  createTestCasePair,
  getRecommendations,
  updateRecommendationFeedback,
  getTestCaseObservers,
  createObserver,
  deleteObserver,
  getAgentNotifications,
  markNotificationAsRead,
  acknowledgeNotification,
  getCollaborationDashboard,
};
