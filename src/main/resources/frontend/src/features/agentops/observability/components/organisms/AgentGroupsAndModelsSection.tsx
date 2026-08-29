import React from 'react';
import { Button, Select } from '../../../../../components';
import {
  AgentGroupCostDto,
  AgentGroupCostTrendPointDto,
  ModelComparisonRowDto,
  ObservabilityGranularity,
} from '../../types';
import { Panel } from '../molecules/Panel';
import { AgentGroupCostChart } from '../charts/AgentGroupCostChart';
import { ModelComparisonTable } from '../tables/ModelComparisonTable';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface AgentGroupsAndModelsSectionProps {
  agentGroupCost: AgentGroupCostDto[];
  agentGroupCostTrend: AgentGroupCostTrendPointDto[];
  modelComparison: ModelComparisonRowDto[];
  granularity: ObservabilityGranularity;
  onGranularityChange: (value: ObservabilityGranularity) => void;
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
    <Select
      value={granularity}
      options={[
        { value: 'hour', label: 'По часам' },
        { value: 'day', label: 'По дням' },
        { value: 'week', label: 'По неделям' },
      ]}
      onChange={(event) => onGranularityChange(event.currentTarget.value as ObservabilityGranularity)}
      aria-label="Группировка стоимости по группам"
    />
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
          <Button
            appearance="subtle"
            aria-label={showAllModels ? 'Скрыть список моделей' : 'Смотреть все модели'}
            onClick={() => setShowAllModels((prev) => !prev)}
          >
            {showAllModels ? 'Скрыть' : `Смотреть все модели (${modelComparison.length})`}
          </Button>
        </div>
      </Panel>
    </section>
  );
};
