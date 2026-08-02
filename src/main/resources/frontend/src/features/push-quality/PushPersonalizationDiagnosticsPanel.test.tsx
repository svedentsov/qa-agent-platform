import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type { PushAsyncResource } from './PushAsyncState';
import { PushPersonalizationDiagnosticsPanel } from './PushPersonalizationDiagnosticsPanel';
import type {
  PushBanditReadiness,
  PushIncrementalLiftReport,
  PushShuffleTestReport,
} from './types';

const resource = <T,>(
  data: T | undefined,
  overrides: Partial<PushAsyncResource<T>> = {},
): PushAsyncResource<T> => ({
  data,
  error: null,
  isError: false,
  isFetching: false,
  isLoading: false,
  isPending: false,
  refetch: vi.fn(),
  ...overrides,
});

describe('PushPersonalizationDiagnosticsPanel', () => {
  it('isolates a failed readiness resource from successful diagnostics', () => {
    const shuffle: PushShuffleTestReport = {
      version: 'shuffle-v1',
      status: 'PASS',
      sampleSize: 42,
      permutations: 1_000,
      observedMean: 1,
      shuffledMean: 1,
      meanDifference: 0,
      pValue: 0.5,
      reasonCodes: [],
      generatedAt: '2026-08-02T00:00:00Z',
    };
    const lift: PushIncrementalLiftReport = {
      version: 'lift-v1',
      status: 'READY',
      experimentId: 'experiment',
      outcomeType: 'CONVERSION',
      controlArmCode: 'HOLDOUT',
      arms: [],
      reasonCodes: [],
      generatedAt: '2026-08-02T00:00:00Z',
    };

    render(
      <PushPersonalizationDiagnosticsPanel
        experimentId="experiment"
        incrementalLift={resource(lift)}
        offlineEnabled={false}
        offlinePending={false}
        offlineReport={null}
        onEvaluateOffline={vi.fn()}
        readiness={resource<PushBanditReadiness>(undefined, {
          error: new Error('readiness unavailable'),
          isError: true,
        })}
        shuffleTest={resource(shuffle)}
      />,
    );

    expect(screen.getByRole('alert').textContent).toContain(
      'readiness unavailable',
    );
    expect(screen.queryByText('Блокирующих причин нет')).toBeNull();
    expect(screen.getByText(/Размер выборки: 42/)).toBeTruthy();
    expect(screen.getByText(/Контрольный вариант: HOLDOUT/)).toBeTruthy();
  });
});
