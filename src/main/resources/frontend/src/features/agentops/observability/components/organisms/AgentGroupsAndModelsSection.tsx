import React from 'react';
import { AgentGroupCostDto, AgentGroupCostTrendPointDto, ModelComparisonRowDto } from '../../types';
import { Panel } from '../molecules/Panel';
import { AgentGroupCostChart } from '../charts/AgentGroupCostChart';
import { ModelComparisonTable } from '../tables/ModelComparisonTable';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface AgentGroupsAndModelsSectionProps {
  agentGroupCost: AgentGroupCostDto[];
  agentGroupCostTrend: AgentGroupCostTrendPointDto[];
  modelComparison: ModelComparisonRowDto[];
  granularity: 'hour' | 'day' | 'week';
  onGranularityChange: (value: 'hour' | 'day' | 'week') => void;
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
}

export const AgentGroupsAndModelsSection: React.FC<AgentGroupsAndModelsSectionProps> = ({
  agentGroupCost,
  agentGroupCostTrend,
  modelComparison,
  granularity,
  onGranularityChange,
  isLoading = false,
  errorMessage,
  onRetry,
}) => {
  const [showAllModels, setShowAllModels] = React.useState(false);
  const visibleModels = showAllModels ? modelComparison : modelComparison.slice(0, 5);

  const groupAction = (
    <select
      className={styles.inlineSelect}
      value={granularity}
      onChange={(event) => onGranularityChange(event.target.value as 'hour' | 'day' | 'week')}
      aria-label="Группировка стоимости по группам"
    >
      <option value="hour">По часам</option>
      <option value="day">По дням</option>
      <option value="week">По неделям</option>
    </select>
  );

  return (
    <section className={styles.modelsGrid}>
      <Panel title="Стоимость по группам агентов" action={groupAction}>
        <div className={styles.chartContainer}>
          <AgentGroupCostChart
            points={agentGroupCost}
            trendPoints={agentGroupCostTrend}
            isLoading={isLoading}
            errorMessage={errorMessage}
            onRetry={onRetry}
          />
        </div>
      </Panel>

      <Panel title="Сравнение моделей (за период)">
        <div className={styles.tableWrap}>
          <ModelComparisonTable rows={visibleModels} isLoading={isLoading} errorMessage={errorMessage} onRetry={onRetry} />
        </div>
        <div className={styles.sectionFooter}>
          <button
            type="button"
            className={styles.linkButton}
            aria-label={showAllModels ? 'Скрыть список моделей' : 'Смотреть все модели'}
            onClick={() => setShowAllModels((prev) => !prev)}
          >
            {showAllModels ? 'Скрыть' : `Смотреть все модели (${modelComparison.length})`}
          </button>
        </div>
      </Panel>
    </section>
  );
};
