import React from 'react';
import { formatPercent } from '../../utils/formatters';
import { MetricDelta } from '../../../metrics/components';

interface DeltaBadgeProps {
  value?: number;
  direction?: string;
}

export const DeltaBadge: React.FC<DeltaBadgeProps> = ({ value, direction }) => {
  return (
    <MetricDelta
      value={value}
      direction={direction}
      formattedValue={value == null ? undefined : formatPercent(value)}
    />
  );
};

