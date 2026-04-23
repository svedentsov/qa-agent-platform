import { describe, expect, it } from 'vitest';
import { AgentRunRowDto, RunsDrillDownFilter } from '../types';
import { buildRunsFilterHints, matchesRunsDrillDownFilter } from './runsFilter';

const runFixture: AgentRunRowDto = {
  runId: 'r1',
  startedAt: new Date().toISOString(),
  agentName: 'Support Agent',
  agentLevel: 'L4',
  modelName: 'gpt-4o',
  status: 'FAILED',
  durationMs: 4500,
  totalTokens: 1234,
  costUsd: 0.12,
};

describe('runsFilter helpers', () => {
  it('matches by model and level', () => {
    const filter: RunsDrillDownFilter = { label: 'x', modelName: 'gpt-4o', agentLevel: 'L4' };
    expect(matchesRunsDrillDownFilter(runFixture, filter)).toBe(true);
  });

  it('rejects when status is outside allowed list', () => {
    const filter: RunsDrillDownFilter = { label: 'x', statuses: ['success'] };
    expect(matchesRunsDrillDownFilter(runFixture, filter)).toBe(false);
  });

  it('matches latency threshold', () => {
    const filter: RunsDrillDownFilter = { label: 'x', minDurationMs: 3000 };
    expect(matchesRunsDrillDownFilter(runFixture, filter)).toBe(true);
  });

  it('builds readable hint chips', () => {
    const filter: RunsDrillDownFilter = {
      label: 'x',
      modelName: 'gpt-4o',
      agentLevel: 'L4',
      statuses: ['fail', 'error'],
      minDurationMs: 3000,
    };
    const hints = buildRunsFilterHints(filter);
    expect(hints).toContain('Модель: gpt-4o');
    expect(hints).toContain('Уровень: L4');
    expect(hints.some((h) => h.startsWith('Статусы:'))).toBe(true);
    expect(hints).toContain('Длительность >= 3.0s');
  });
});

