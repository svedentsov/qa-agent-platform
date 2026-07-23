import React from 'react';
import { MetricsFilterBar } from '../../../metrics/components';

interface FilterBarProps {
  children: React.ReactNode;
  isRefreshing?: boolean;
  onRefresh?: () => void;
}

export const FilterBar: React.FC<FilterBarProps> = ({ children, isRefreshing = false, onRefresh }) => (
  <MetricsFilterBar
    isRefreshing={isRefreshing}
    onRefresh={onRefresh}
    label="Фильтры метрик"
  >
    {children}
  </MetricsFilterBar>
);

