import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { SourceHealthResponse } from '../../types';
import { SourceHealthWorkspace } from './SourceHealthWorkspace';

const data: SourceHealthResponse = {
  sources: [
    {
      sourceId: 'source-1',
      code: 'llm_telemetry',
      name: 'LLM Telemetry',
      sourceType: 'telemetry',
      owner: 'platform',
      schemaVersion: 'v3.14',
      healthScore: 96,
      riskLevel: 'LOW',
      signalsCount: 128000000,
      metricsUsedCount: 12,
      completenessPercent: 99.2,
      freshnessP95Seconds: 120,
      errorRatePercent: 0.18,
      lastSyncAt: '2026-04-24T10:00:00.000Z',
    },
    {
      sourceId: 'source-2',
      code: 'review_feedback',
      name: 'Reviewer Feedback',
      sourceType: 'human_feedback',
      owner: 'quality',
      schemaVersion: 'v1.7',
      healthScore: 72,
      riskLevel: 'HIGH',
      signalsCount: 8600000,
      metricsUsedCount: 6,
      completenessPercent: 91.3,
      freshnessP95Seconds: 780,
      errorRatePercent: 1.12,
      lastSyncAt: '2026-04-24T09:00:00.000Z',
    },
  ],
  events: [
    {
      id: 'event-1',
      sourceId: 'source-2',
      eventType: 'freshness_degradation',
      severity: 'HIGH',
      title: 'Reviewer Feedback задерживается',
      description: 'P95 freshness вышел за целевой диапазон.',
      detectedAt: '2026-04-24T09:30:00.000Z',
    },
  ],
};

describe('SourceHealthWorkspace', () => {
  afterEach(cleanup);

  it('renders source table, health summary and quality events', () => {
    render(<SourceHealthWorkspace data={data} />);

    expect(screen.getByText('84 /100')).toBeTruthy();
    expect(screen.getByText('LLM Telemetry')).toBeTruthy();
    expect(screen.getByText('Reviewer Feedback')).toBeTruthy();
    expect(screen.getByText('Reviewer Feedback задерживается')).toBeTruthy();
  });

  it('renders a stable empty state for partial backend responses', () => {
    render(<SourceHealthWorkspace data={{} as SourceHealthResponse} />);

    expect(screen.getByText('По текущим фильтрам источники не найдены.')).toBeTruthy();
    expect(screen.getByText('Анализ влияния пока без сигналов.')).toBeTruthy();
    expect(screen.getByText('Открытых событий нет.')).toBeTruthy();
  });

  it('renders error state', () => {
    render(<SourceHealthWorkspace errorMessage="cannot load sources" />);

    expect(screen.getByText(/cannot load sources/)).toBeTruthy();
  });
});
