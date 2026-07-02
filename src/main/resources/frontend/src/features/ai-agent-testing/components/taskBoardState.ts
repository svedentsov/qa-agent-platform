import { useQuery } from '@tanstack/react-query';
import { api } from '../../../api';
import type {
  AgentRuntimeTaskBoardSnapshot,
  AgentRuntimeTaskLease,
  AgentRuntimeTaskStatus,
  AgentRuntimeTaskWorkerCommand,
} from '../../../types';
import {
  agentRuntimeLinkLabel,
  agentRuntimeTaskActionLabel,
  agentRuntimeTaskStatusLabel,
} from './runtimeDisplayLabels';

export const BOARD_QUERY_KEY = ['agent-runtime', 'task-boards'] as const;
export const ASYNC_DELEGATION_QUERY_KEY = ['agent-runtime', 'async-delegations'] as const;
export const RUNTIME_PROCESS_QUERY_KEY = ['agent-runtime', 'processes'] as const;

export const statusOrder: AgentRuntimeTaskStatus[] = [
  'QUEUED',
  'CLAIMED',
  'RUNNING',
  'SUCCEEDED',
  'FAILED',
  'BLOCKED',
  'CANCELLED',
];

export type TaskAction = 'heartbeat' | 'running' | 'complete' | 'fail';

export const compactId = (value?: string | null) => {
  if (!value) return '-';
  return value.length > 16 ? `${value.slice(0, 8)}...${value.slice(-4)}` : value;
};

export const formatTime = (value?: string | null) => {
  if (!value) return '-';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '-';
  return new Intl.DateTimeFormat('ru-RU', {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).format(date);
};

export const statusLabel = (status: AgentRuntimeTaskStatus | string) => {
  return agentRuntimeTaskStatusLabel(status);
};

export const firstLease = (
  leases: AgentRuntimeTaskLease[],
  taskId: string
) => leases.find((lease) => lease.taskId === taskId);

export const safeJson = (raw?: string | null) => {
  if (!raw) return '-';
  try {
    return JSON.stringify(JSON.parse(raw), null, 2);
  } catch {
    return raw;
  }
};

export const runtimeLinkLabel = (name: string) => {
  return agentRuntimeLinkLabel(name);
};

export const commandPayload = (workerId: string, leaseTtlSeconds: number): AgentRuntimeTaskWorkerCommand => ({
  workerId: workerId.trim() || 'исполнитель-агентского-режима',
  leaseTtlSeconds,
});

export const isAccessDeniedError = (error: unknown) => {
  const status = (error as { status?: number } | null)?.status;
  const message = (error as Error | null)?.message || '';
  return status === 403 || /access denied|outside the current runtime isolation scope|доступ|изоляцион/i.test(message);
};

export const localizedErrorMessage = (error: unknown, fallback: string) => {
  return (error as Error | null)?.message || fallback;
};

export const taskActionLabel = (action: TaskAction) => {
  return agentRuntimeTaskActionLabel(action);
};

export const scopedSessionParams = (sessionId?: string | null) => (
  sessionId ? { sessionId } : undefined
);

export const useTaskBoardSnapshot = (boardId: string, sessionId?: string | null) => useQuery<AgentRuntimeTaskBoardSnapshot>({
  queryKey: ['agent-runtime', 'task-board', boardId, sessionId || 'global'],
  queryFn: () => api.getAgentRuntimeTaskBoardSnapshot(boardId, scopedSessionParams(sessionId)),
  enabled: Boolean(boardId),
  retry: (failureCount, error) => !isAccessDeniedError(error) && failureCount < 2,
  refetchInterval: (query) => {
    const hasActiveTasks = query.state.data?.tasks.some((task) => ['CLAIMED', 'RUNNING'].includes(task.status));
    return hasActiveTasks ? 3000 : false;
  },
});
