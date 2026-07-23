import React from 'react';
import { MetricStatusBadge } from '../../../metrics/components';

interface StatusPillProps {
  value?: string | null;
}

export const StatusPill: React.FC<StatusPillProps> = ({ value }) => (
  <MetricStatusBadge status={value} label={(value ?? '').trim() ? undefined : '-'} />
);
