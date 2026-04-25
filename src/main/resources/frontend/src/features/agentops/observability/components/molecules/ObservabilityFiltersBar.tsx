import React from 'react';
import { SlidersHorizontal } from 'lucide-react';
import { ObservabilityGranularity } from '../../types';
import { buildRangeByPreset, CompareMode, isValidProjectId, PeriodPreset } from '../../hooks/useObservabilityFilters';
import styles from '../../styles/ObservabilityDashboard.module.css';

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
  const [showAdvanced, setShowAdvanced] = React.useState(false);
  const isProjectIdValid = isValidProjectId(projectId);

  const formatRange = React.useCallback((start: Date, end: Date): string => {
    const startLabel = start.toLocaleDateString('ru-RU', { day: 'numeric', month: 'short' });
    const endLabel = end.toLocaleDateString('ru-RU', { day: 'numeric', month: 'short' });
    return `${startLabel} - ${endLabel}`;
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
    <div className={styles.stack}>
      <div className={styles.filtersBar}>
        <label className={styles.filterControl}>
          <select
            value={periodPreset}
            onChange={(e) => onPeriodPresetChange(e.target.value as PeriodPreset)}
            aria-label="Период"
          >
            {periodOptions.map((opt) => (
              <option key={opt.value} value={opt.value}>
                {opt.label}
              </option>
            ))}
          </select>
        </label>

        {periodPreset === 'custom' ? (
          <div className={styles.dateRangeRow}>
            <label className={styles.filterControl}>
              <input
                className={styles.inlineInput}
                type="date"
                value={customStartDate}
                onChange={(event) => onCustomStartDateChange(event.target.value)}
                aria-label="Дата начала"
              />
            </label>
            <label className={styles.filterControl}>
              <input
                className={styles.inlineInput}
                type="date"
                value={customEndDate}
                onChange={(event) => onCustomEndDateChange(event.target.value)}
                aria-label="Дата окончания"
              />
            </label>
          </div>
        ) : null}

        <label className={styles.filterControl}>
          <select value={compareMode} onChange={(e) => onCompareModeChange(e.target.value as CompareMode)}>
            <option value="prevPeriod">Пред. период</option>
            <option value="none">Без сравнения</option>
          </select>
        </label>

        <label className={styles.filterControl}>
          <select value={granularity} onChange={(e) => onGranularityChange(e.target.value as ObservabilityGranularity)}>
            <option value="hour">Час</option>
            <option value="day">День</option>
            <option value="week">Неделя</option>
          </select>
        </label>

        <div className={styles.filtersActionWrap}>
          <button
            type="button"
            className={styles.secondaryButton}
            aria-label="Дополнительные фильтры"
            onClick={() => setShowAdvanced((prev) => !prev)}
          >
            <SlidersHorizontal size={14} />
            Фильтры
          </button>
        </div>
      </div>

      {showAdvanced ? (
        <div className={styles.filtersBar}>
          <label className={styles.filterControl}>
            UUID проекта
            <input
              className={`${styles.inlineInput} ${isProjectIdValid ? '' : styles.inputInvalid}`}
              value={projectId}
              onChange={(event) => onProjectIdChange(event.target.value)}
              placeholder="UUID проекта"
              aria-invalid={!isProjectIdValid}
            />
            {!isProjectIdValid ? <span className={styles.fieldHintError}>Введите корректный UUID проекта</span> : null}
          </label>
          <label className={styles.filterControl}>
            Группа агента
            <input
              className={styles.inlineInput}
              value={agentGroup}
              onChange={(event) => onAgentGroupChange(event.target.value)}
              placeholder="Например, L4"
            />
          </label>
          <label className={styles.filterControl}>
            Модель
            <input
              className={styles.inlineInput}
              value={model}
              onChange={(event) => onModelChange(event.target.value)}
              placeholder="Например, gpt-4o"
            />
          </label>
        </div>
      ) : null}
    </div>
  );
};
