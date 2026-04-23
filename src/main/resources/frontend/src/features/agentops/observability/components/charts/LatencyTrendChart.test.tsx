import { render, screen } from '@testing-library/react';
import { ReactNode } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { LatencyTrendChart } from './LatencyTrendChart';

vi.mock('recharts', () => ({
  ResponsiveContainer: ({ children }: { children: ReactNode }) => <div data-testid="responsive">{children}</div>,
  LineChart: ({ children }: { children: ReactNode }) => <div data-testid="line-chart">{children}</div>,
  CartesianGrid: () => null,
  XAxis: () => null,
  YAxis: () => null,
  Tooltip: () => null,
  Legend: () => null,
  Line: ({ type, dataKey }: { type?: string; dataKey?: string }) => (
    <div data-testid={`line-${String(dataKey)}`} data-type={type} />
  ),
}));

describe('LatencyTrendChart', () => {
  it('renders segmented lines for avg and p95 latency series', () => {
    render(
      <LatencyTrendChart
        points={[
          { timestamp: '2026-04-22T00:00:00.000Z', value: 120, secondaryValue: 180 },
          { timestamp: '2026-04-23T00:00:00.000Z', value: 110, secondaryValue: 170 },
        ]}
      />
    );

    expect(screen.getByTestId('line-value').getAttribute('data-type')).toBe('linear');
    expect(screen.getByTestId('line-secondaryValue').getAttribute('data-type')).toBe('linear');
  });
});
