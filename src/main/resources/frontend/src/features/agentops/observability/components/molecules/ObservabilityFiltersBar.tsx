import React from 'react';
import { Field, Input, Select } from '../../../../../components';
import { MetricsFilterBar } from '../../../metrics/components';
import { ObservabilityGranularity } from '../../types';
import { buildRangeByPreset, CompareMode, isValidProjectId, PeriodPreset } from '../../hooks/useObservabilityFilters';

interface ObservabilityFiltersBarProps {
  periodPreset: PeriodPreset;
  customStartDate: string;
  customEndDate: string;
  compareMode: CompareMode;
  granularity: ObservabilityGranularity;
  periodLabel: string;
  projectId: string;
  agentGroup: string;
  model: string;
  onPeriodPresetChange: (value: PeriodPreset) => void;
  onCustomStartDateChange: (value: string) => void;
  onCustomEndDateChange: (value: string) => void;
  onCompareModeChange: (value: CompareMode) => void;
  onGranularityChange: (value: ObservabilityGranularity) => void;
  onProjectIdChange: (value: string) => void;
  onAgentGroupChange: (value: string) => void;
  onModelChange: (value: string) => void;
}

export const ObservabilityFiltersBar: React.FC<ObservabilityFiltersBarProps> = ({
  periodPreset,
  customStartDate,
  customEndDate,
  compareMode,
  granularity,
  periodLabel,
  projectId,
  agentGroup,
  model,
  onPeriodPresetChange,
  onCustomStartDateChange,
  onCustomEndDateChange,
  onCompareModeChange,
  onGranularityChange,
  onProjectIdChange,
  onAgentGroupChange,
  onModelChange,
}) => {
  const isProjectIdValid = isValidProjectId(projectId);
  const formatRange = React.useCallback((start: Date, end: Date): string => {
    const startLabel = start.toLocaleDateString('ru-RU', { day: 'numeric', month: 'short' });
    const endLabel = end.toLocaleDateString('ru-RU', { day: 'numeric', month: 'short' });
    return `${startLabel} — ${endLabel}`;
  }, []);
  const periodOptions: { value: PeriodPreset; label: string }[] = React.useMemo(() => {
    const last7d = buildRangeByPreset('last7d');
    const last30d = buildRangeByPreset('last30d');
    const monthToDate = buildRangeByPreset('monthToDate');
    return [
      { value: 'last7d', label: `Последние 7 дней (${formatRange(last7d.start, last7d.end)})` },
      { value: 'last30d', label: `Последние 30 дней (${formatRange(last30d.start, last30d.end)})` },
      { value: 'monthToDate', label: `Текущий месяц (${formatRange(monthToDate.start, monthToDate.end)})` },
      { value: 'custom', label: `Произвольный интервал (${periodLabel})` },
    ];
  }, [formatRange, periodLabel]);

  return (
    <MetricsFilterBar label="Фильтры стоимости и скорости">
      <Field label="Период">
        <Select
          value={periodPreset}
          onChange={(event) => onPeriodPresetChange(event.target.value as PeriodPreset)}
          options={periodOptions}
        />
      </Field>

      {periodPreset === 'custom' ? (
        <>
          <Field label="Дата начала">
            <Input
              type="date"
              value={customStartDate}
              onChange={(event) => onCustomStartDateChange(event.target.value)}
            />
          </Field>
          <Field label="Дата окончания">
            <Input
              type="date"
              value={customEndDate}
              onChange={(event) => onCustomEndDateChange(event.target.value)}
            />
          </Field>
        </>
      ) : null}

      <Field label="Сравнение">
        <Select
          value={compareMode}
          onChange={(event) => onCompareModeChange(event.target.value as CompareMode)}
          options={[
            { value: 'prevPeriod', label: 'Предыдущий период' },
            { value: 'none', label: 'Без сравнения' },
          ]}
        />
      </Field>

      <Field label="Группировка">
        <Select
          value={granularity}
          onChange={(event) => onGranularityChange(event.target.value as ObservabilityGranularity)}
          options={[
            { value: 'hour', label: 'Час' },
            { value: 'day', label: 'День' },
            { value: 'week', label: 'Неделя' },
          ]}
        />
      </Field>

      <Field
        label="UUID проекта"
        error={isProjectIdValid ? undefined : 'Введите корректный UUID проекта'}
      >
        <Input
          value={projectId}
          onChange={(event) => onProjectIdChange(event.target.value)}
          placeholder="UUID проекта"
          aria-invalid={!isProjectIdValid}
        />
      </Field>

      <Field label="Группа агента">
        <Input
          value={agentGroup}
          onChange={(event) => onAgentGroupChange(event.target.value)}
          placeholder="Например, L4"
        />
      </Field>

      <Field label="Модель">
        <Input
          value={model}
          onChange={(event) => onModelChange(event.target.value)}
          placeholder="Например, gpt-4o"
        />
      </Field>
    </MetricsFilterBar>
  );
};
