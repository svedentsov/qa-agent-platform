import type {
  AIAgentTestingAnalytics,
  AIAgentTestingRun,
} from '../types';
import { aiRunStatusLabel } from './runtimeDisplayLabels';

export const SELECTED_AGENT_STORAGE_KEY = 'ai-agent-testing.selected-agent';

export const fallbackAnalytics: AIAgentTestingAnalytics = {
  agentsCount: 0,
  totalRuns: 0,
  passedRuns: 0,
  failedRuns: 0,
  runningRuns: 0,
  testbenchRuns: 0,
  successRate: 0,
  successRateDelta: 0,
  avgResponseTimeSeconds: 0,
  avgResponseTimeDeltaSeconds: 0,
};

export function getStoredAgentName(): string {
  if (typeof window === 'undefined') {
    return '';
  }
  return window.localStorage.getItem(SELECTED_AGENT_STORAGE_KEY) ?? '';
}

export function formatPercent(value?: number | null): string {
  if (value == null || Number.isNaN(value)) {
    return 'нет данных';
  }
  return `${value.toFixed(1)}%`;
}

export function formatDelta(value: number, suffix = '%'): string {
  if (!Number.isFinite(value) || value === 0) {
    return `0${suffix}`;
  }
  return `${value > 0 ? '+' : ''}${value.toFixed(suffix === '%' ? 1 : 2)}${suffix}`;
}

export function formatRelativeTime(value?: string | null): string {
  if (!value) {
    return 'запусков нет';
  }
  const timestamp = new Date(value).getTime();
  if (!Number.isFinite(timestamp)) {
    return 'недавно';
  }
  const diffMs = Date.now() - timestamp;
  const minutes = Math.max(1, Math.round(diffMs / 60000));
  if (minutes < 60) {
    return `${minutes} мин назад`;
  }
  const hours = Math.round(minutes / 60);
  if (hours < 24) {
    return `${hours} ч назад`;
  }
  return `${Math.round(hours / 24)} дн назад`;
}

export function formatDuration(ms?: number | null): string {
  if (ms == null || Number.isNaN(ms)) {
    return '-';
  }
  if (ms < 1000) {
    return `${ms} мс`;
  }
  return `${(ms / 1000).toFixed(2)} с`;
}

export function statusLabel(status?: string | null): string {
  return aiRunStatusLabel(status);
}

export function isRunActive(run?: AIAgentTestingRun | null): boolean {
  const normalized = (run?.status || '').toUpperCase();
  return ['RUNNING', 'QUEUED', 'IN_PROGRESS'].includes(normalized);
}

export function isRunFailed(run?: AIAgentTestingRun | null): boolean {
  const normalizedStatus = (run?.status || '').toUpperCase();
  const normalizedVerdict = (run?.verdict || '').toUpperCase();
  return ['FAILED', 'FAIL', 'FAILURE', 'CANCELLED'].includes(normalizedStatus)
    || ['FAIL', 'FAILED', 'FAILURE'].includes(normalizedVerdict);
}

export function isRunSuccessful(run?: AIAgentTestingRun | null): boolean {
  const normalizedStatus = (run?.status || '').toUpperCase();
  const normalizedVerdict = (run?.verdict || '').toUpperCase();
  return ['PASSED', 'SUCCESS', 'COMPLETED'].includes(normalizedStatus)
    || ['PASS', 'PASSED', 'SUCCESS'].includes(normalizedVerdict);
}
