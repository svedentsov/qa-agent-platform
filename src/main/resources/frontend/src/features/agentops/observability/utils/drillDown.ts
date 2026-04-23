import { CostPerformanceDashboardResponse, RunsDrillDownFilter } from '../types';

const PROBLEM_STATUSES = ['fail', 'error', 'reject', 'partial', 'timeout'];

const inferModelName = (text: string, modelNames: string[]): string | undefined => {
  const lower = text.toLowerCase();
  return modelNames.find((modelName) => lower.includes(modelName.toLowerCase()));
};

const inferAgentLevel = (text: string): string | undefined => {
  const match = text.match(/\bL[2-6]\b/i);
  return match ? match[0].toUpperCase() : undefined;
};

export const buildDrillDownFilter = (
  sourceText: string,
  dashboard: CostPerformanceDashboardResponse,
  source: 'anomaly' | 'recommendation'
): RunsDrillDownFilter => {
  const lower = sourceText.toLowerCase();
  const modelNames = dashboard.modelComparison.map((row) => row.modelName);
  const modelName = inferModelName(sourceText, modelNames);
  const agentLevel = inferAgentLevel(sourceText);
  const hasLatencySignal = lower.includes('latency') || lower.includes('задерж');
  const hasErrorSignal =
    lower.includes('sla') || lower.includes('error') || lower.includes('fail') || lower.includes('reject');

  const filter: RunsDrillDownFilter = {
    label: sourceText,
  };

  if (modelName) {
    filter.modelName = modelName;
  }
  if (agentLevel) {
    filter.agentLevel = agentLevel;
  }
  if (hasErrorSignal || source === 'anomaly') {
    filter.statuses = PROBLEM_STATUSES;
  }
  if (hasLatencySignal) {
    filter.minDurationMs = 3000;
  }

  if (!filter.modelName && !filter.agentLevel && !filter.statuses && !filter.minDurationMs) {
    filter.text = sourceText;
  }

  return filter;
};

