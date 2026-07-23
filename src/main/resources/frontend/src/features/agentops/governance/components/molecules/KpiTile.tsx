import React from 'react';
import { MetricCard } from '../../../metrics/components';

interface KpiTileProps {
  title: string;
  value: string;
  meta?: string;
  active?: boolean;
  history?: number[];
  ariaLabel?: string;
  onClick?: () => void;
}

export const KpiTile: React.FC<KpiTileProps> = ({ title, value, meta, active = false, history = [], ariaLabel, onClick }) => {
  return (
    <MetricCard
      title={title}
      value={value}
      meta={meta}
      active={active}
      ariaLabel={ariaLabel}
      onClick={onClick}
      definition={history.length > 1 ? `История содержит ${history.length} значений` : undefined}
    />
  );
};
