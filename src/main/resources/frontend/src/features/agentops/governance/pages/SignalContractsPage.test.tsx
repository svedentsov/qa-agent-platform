import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { SignalContractsPage } from './SignalContractsPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useSignalContracts: vi.fn(() => ({
    data: {
      items: [
        {
          id: 'contract-1',
          code: 'llm_telemetry_event',
          displayName: 'LLM Telemetry Event',
          status: 'active',
          currentVersionId: 'version-1',
          version: 'v1.3',
          lifecycleStatus: 'current',
          fieldCount: 5,
          requiredFieldCount: 2,
          compatibleMetricCount: 3,
          breakingChangeCount: 0,
          validationStatus: 'valid',
          source: { id: 'source-1', code: 'llm_telemetry', name: 'LLM Telemetry' },
          owner: 'agentops',
          updatedAt: '2026-05-20T10:00:00Z',
        },
      ],
      sources: [{ id: 'source-1', code: 'llm_telemetry', name: 'LLM Telemetry', contractCount: 1 }],
      counts: { all: 1, current: 1, deprecated: 0, withWarnings: 0, withErrors: 0 },
      facets: { statuses: [], sources: [], domains: [], owners: [], validationStatuses: [] },
      pageMeta: { offset: 0, limit: 100, returned: 1, total: 1, hasMore: false },
    },
    isLoading: false,
    refetch: vi.fn(),
  })),
  useSignalContractDetail: vi.fn(() => ({
    data: {
      contract: {
        id: 'contract-1',
        code: 'llm_telemetry_event',
        status: 'active',
        currentVersionId: 'version-1',
        version: 'v1.3',
        source: { id: 'source-1', code: 'llm_telemetry', name: 'LLM Telemetry' },
      },
      fields: [
        {
          id: 'field-1',
          versionId: 'version-1',
          fieldPath: 'event_id',
          fieldName: 'event_id',
          jsonType: 'string',
          required: true,
          nullable: false,
          enumValues: [],
          description: 'Unique event id',
          sortOrder: 10,
        },
      ],
      jsonSchema: { type: 'object', required: ['event_id'], properties: { event_id: { type: 'string' } } },
      latestValidation: { id: 'run-1', status: 'passed', errorCount: 0, warningCount: 0, sampleSize: 1, results: [] },
      consumers: [
        {
          id: 'consumer-1',
          consumerType: 'metric',
          consumerCode: 'llm_quality',
          consumerName: 'LLM Quality',
          relationRole: 'uses',
          impactLevel: 'low',
          requiresUpdate: false,
        },
      ],
      impact: {
        totalConsumers: 1,
        metrics: { total: 1, requireUpdate: 0, compatible: 1 },
        profiles: { total: 0, requireUpdate: 0, compatible: 0 },
        checks: { total: 0, requireUpdate: 0, compatible: 0 },
        impactedConsumers: [],
      },
      versions: [],
      compare: null,
    },
    refetch: vi.fn(),
  })),
  useValidateSignalContractPayload: vi.fn(() => ({
    mutate: vi.fn(),
    isPending: false,
  })),
}));

describe('SignalContractsPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('рендерит каталог, инспектор и не показывает import/export действия', () => {
    render(<SignalContractsPage />);

    expect(screen.getByText('Схемы и контракты сигналов')).toBeTruthy();
    expect(screen.getAllByText('llm_telemetry_event').length).toBeGreaterThan(0);
    expect(screen.getByText('event_id')).toBeTruthy();
    expect(screen.queryByText(/импорт/i)).toBeNull();
    expect(screen.queryByText(/экспорт/i)).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Проверки' }));
    expect(screen.getByText('JSON события')).toBeTruthy();
    expect(screen.getByRole('button', { name: /проверить событие/i })).toBeTruthy();
    expect(screen.queryByText(/проверить пример/i)).toBeNull();
  });
});
