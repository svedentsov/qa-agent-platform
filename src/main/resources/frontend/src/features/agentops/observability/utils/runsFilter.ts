import { AgentRunRowDto, RunsDrillDownFilter } from '../types';

export const matchesRunsDrillDownFilter = (run: AgentRunRowDto, filter: RunsDrillDownFilter): boolean => {
  if (filter.modelName && run.modelName.toLowerCase() !== filter.modelName.toLowerCase()) {
    return false;
  }

  if (filter.agentLevel && run.agentLevel.toLowerCase() !== filter.agentLevel.toLowerCase()) {
    return false;
  }

  if (filter.statuses && filter.statuses.length > 0) {
    const normalizedStatus = run.status.toLowerCase();
    const hasAllowedStatus = filter.statuses.some((status) => normalizedStatus.includes(status.toLowerCase()));
    if (!hasAllowedStatus) {
      return false;
    }
  }

  if (filter.minDurationMs && (run.durationMs ?? 0) < filter.minDurationMs) {
    return false;
  }

  if (filter.text && filter.text.trim().length > 0) {
    const normalizedText = filter.text.toLowerCase();
    const haystack = `${run.agentName} ${run.agentLevel} ${run.modelName} ${run.status}`.toLowerCase();
    if (!haystack.includes(normalizedText)) {
      return false;
    }
  }

  return true;
};

export const buildRunsFilterHints = (filter: RunsDrillDownFilter): string[] => {
  const hints: string[] = [];
  if (filter.modelName) hints.push(`Модель: ${filter.modelName}`);
  if (filter.agentLevel) hints.push(`Уровень: ${filter.agentLevel}`);
  if (filter.statuses && filter.statuses.length > 0) hints.push(`Статусы: ${filter.statuses.join(', ')}`);
  if (filter.minDurationMs) hints.push(`Длительность >= ${(filter.minDurationMs / 1000).toFixed(1)}s`);
  return hints;
};

