import {
  IssueResponse,
  CreateIssueRequest,
  UpdateIssueRequest,
  IssueSearchRequest,
  IssueCommentDto,
  IssueActivityDto,
  IssueLinkDto,
  IssueAnalyticsDto,
  IssueStatus
} from '../types';
import { buildIdentityHeaders } from '../../../api';

const API_BASE = '/api/v1/issues';

const buildHeaders = (includeJson = true): HeadersInit => {
  const headers: Record<string, string> = {
    Accept: 'application/json',
    ...buildIdentityHeaders('/issues')
  };

  if (includeJson) {
    headers['Content-Type'] = 'application/json';
  }

  return headers;
};

const buildTextHeaders = (): HeadersInit => ({
  Accept: 'application/json',
  'Content-Type': 'text/plain;charset=UTF-8',
  ...buildIdentityHeaders('/issues')
});

const parseError = async (response: Response, fallbackMessage: string): Promise<never> => {
  const responseText = await response.text();
  let message = fallbackMessage;

  try {
    const payload = JSON.parse(responseText) as { detail?: string; title?: string };
    message = payload.detail || payload.title || fallbackMessage;
  } catch {
    if (responseText) {
      message = responseText;
    }
  }

  throw new Error(message);
};

export async function getIssueById(id: string): Promise<IssueResponse> {
  const response = await fetch(`${API_BASE}/${id}`, {
    method: 'GET',
    headers: buildHeaders()
  });

  if (!response.ok) {
    return parseError(response, `Не удалось загрузить задачу: ${response.statusText}`);
  }

  return response.json();
}

export async function createIssue(request: CreateIssueRequest): Promise<IssueResponse> {
  const response = await fetch(API_BASE, {
    method: 'POST',
    headers: buildHeaders(),
    body: JSON.stringify(request)
  });

  if (!response.ok) {
    return parseError(response, `Не удалось создать задачу: ${response.statusText}`);
  }

  return response.json();
}

export async function updateIssue(id: string, request: UpdateIssueRequest): Promise<IssueResponse> {
  const response = await fetch(`${API_BASE}/${id}`, {
    method: 'PUT',
    headers: buildHeaders(),
    body: JSON.stringify(request)
  });

  if (!response.ok) {
    return parseError(response, `Не удалось обновить задачу: ${response.statusText}`);
  }

  return response.json();
}

export async function deleteIssue(id: string): Promise<void> {
  const response = await fetch(`${API_BASE}/${id}`, {
    method: 'DELETE',
    headers: buildHeaders(false)
  });

  if (!response.ok) {
    return parseError(response, `Не удалось удалить задачу: ${response.statusText}`);
  }
}

export async function searchIssues(request: IssueSearchRequest): Promise<{ content: IssueResponse[], totalElements: number, totalPages: number }> {
  const response = await fetch(`${API_BASE}/search`, {
    method: 'POST',
    headers: buildHeaders(),
    body: JSON.stringify(request)
  });

  if (!response.ok) {
    return parseError(response, `Не удалось выполнить поиск: ${response.statusText}`);
  }

  return response.json();
}

export async function getIssuesByProject(projectId: string): Promise<IssueResponse[]> {
  const response = await fetch(`${API_BASE}/project/${projectId}`, {
    method: 'GET',
    headers: buildHeaders()
  });

  if (!response.ok) {
    return parseError(response, `Не удалось загрузить задачи проекта: ${response.statusText}`);
  }

  return response.json();
}

export async function getIssuesByAssignee(assigneeId: string): Promise<IssueResponse[]> {
  const response = await fetch(`${API_BASE}/assignee/${assigneeId}`, {
    method: 'GET',
    headers: buildHeaders()
  });

  if (!response.ok) {
    return parseError(response, `Не удалось загрузить задачи исполнителя: ${response.statusText}`);
  }

  return response.json();
}

export async function getIssueAnalytics(): Promise<IssueAnalyticsDto> {
  const response = await fetch(`${API_BASE}/analytics`, {
    method: 'GET',
    headers: buildHeaders()
  });

  if (!response.ok) {
    return parseError(response, `Не удалось загрузить аналитику: ${response.statusText}`);
  }

  return response.json();
}

export async function getIssueComments(issueId: string): Promise<IssueCommentDto[]> {
  const response = await fetch(`${API_BASE}/${issueId}/comments`, {
    method: 'GET',
    headers: buildHeaders()
  });

  if (!response.ok) {
    return parseError(response, `Не удалось загрузить комментарии: ${response.statusText}`);
  }

  return response.json();
}

export async function createIssueComment(issueId: string, content: string): Promise<IssueCommentDto> {
  const response = await fetch(`${API_BASE}/${issueId}/comments`, {
    method: 'POST',
    headers: buildTextHeaders(),
    body: content
  });

  if (!response.ok) {
    return parseError(response, `Не удалось создать комментарий: ${response.statusText}`);
  }

  return response.json();
}

export async function getIssueActivity(issueId: string): Promise<IssueActivityDto[]> {
  const response = await fetch(`${API_BASE}/${issueId}/activity`, {
    method: 'GET',
    headers: buildHeaders()
  });

  if (!response.ok) {
    return parseError(response, `Не удалось загрузить историю изменений: ${response.statusText}`);
  }

  return response.json();
}

export async function getIssueLinks(issueId: string): Promise<IssueLinkDto[]> {
  const response = await fetch(`${API_BASE}/${issueId}/links`, {
    method: 'GET',
    headers: buildHeaders()
  });

  if (!response.ok) {
    return parseError(response, `Не удалось загрузить связи задачи: ${response.statusText}`);
  }

  return response.json();
}

export async function createIssueLink(sourceIssueId: string, targetIssueId: string, linkType: string): Promise<IssueLinkDto> {
  const response = await fetch(`${API_BASE}/${sourceIssueId}/links`, {
    method: 'POST',
    headers: buildHeaders(),
    body: JSON.stringify({ sourceIssueId, targetIssueId, linkType })
  });

  if (!response.ok) {
    return parseError(response, `Не удалось создать связь: ${response.statusText}`);
  }

  return response.json();
}

export async function deleteIssueLink(issueId: string, linkId: string): Promise<void> {
  const response = await fetch(`${API_BASE}/${issueId}/links/${linkId}`, {
    method: 'DELETE',
    headers: buildHeaders(false)
  });

  if (!response.ok) {
    return parseError(response, `Не удалось удалить связь: ${response.statusText}`);
  }
}

// ==================== МАССОВЫЕ ОПЕРАЦИИ ====================

export async function cloneIssue(id: string): Promise<IssueResponse> {
  const response = await fetch(`${API_BASE}/${id}/clone`, {
    method: 'POST',
    headers: buildHeaders(false)
  });

  if (!response.ok) {
    return parseError(response, `Не удалось клонировать задачу: ${response.statusText}`);
  }

  return response.json();
}

export async function bulkDeleteIssues(ids: string[]): Promise<void> {
  const response = await fetch(`${API_BASE}/bulk/delete`, {
    method: 'POST',
    headers: buildHeaders(),
    body: JSON.stringify(ids)
  });

  if (!response.ok) {
    return parseError(response, `Не удалось удалить задачи: ${response.statusText}`);
  }
}

export async function bulkUpdateStatus(ids: string[], status: IssueStatus): Promise<void> {
  const response = await fetch(`${API_BASE}/bulk/status`, {
    method: 'POST',
    headers: buildHeaders(),
    body: JSON.stringify({ ids, status })
  });

  if (!response.ok) {
    return parseError(response, `Не удалось обновить статус задач: ${response.statusText}`);
  }
}

export async function bulkUpdateAssignee(ids: string[], assigneeId: string | null): Promise<void> {
  const response = await fetch(`${API_BASE}/bulk/assignee`, {
    method: 'POST',
    headers: buildHeaders(),
    body: JSON.stringify({ ids, assigneeId })
  });

  if (!response.ok) {
    return parseError(response, `Не удалось назначить исполнителя: ${response.statusText}`);
  }
}

export async function bulkCloneIssues(ids: string[]): Promise<void> {
  const response = await fetch(`${API_BASE}/bulk/clone`, {
    method: 'POST',
    headers: buildHeaders(),
    body: JSON.stringify(ids)
  });

  if (!response.ok) {
    return parseError(response, `Не удалось клонировать задачи: ${response.statusText}`);
  }
}
