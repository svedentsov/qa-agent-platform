import React from 'react';
import { MetricStatusBadge } from '../../../metrics/components';

interface ScoreBadgeProps {
  value: string;
}

export const ScoreBadge: React.FC<ScoreBadgeProps> = ({ value }) => (
  <MetricStatusBadge status={value} />
);
