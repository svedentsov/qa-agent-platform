import React from 'react';
import { MetricRelationsResponse } from '../../types';
import { formatDateTime } from '../../utils';
import { KpiTile } from '../molecules/KpiTile';
import { MetricRelationDetailsPanel } from '../molecules/MetricRelationDetailsPanel';
import { MetricRelationsGraph } from '../molecules/MetricRelationsGraph';
import { MetricRelationsMatrix } from '../molecules/MetricRelationsMatrix';
import { SectionPanel } from '../molecules/SectionPanel';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface MetricRelationsDashboardProps {
  dashboard?: MetricRelationsResponse;
  isLoading?: boolean;
  errorMessage?: string | null;
  onSelectRelation: (sourceMetricCode: string, targetMetricCode: string) => void;
}

export const MetricRelationsDashboard: React.FC<MetricRelationsDashboardProps> = ({
  dashboard,
  isLoading = false,
  errorMessage,
  onSelectRelation,
}) => {
  if (isLoading && !dashboard) {
    return <div className={styles.loadingState}>Загружаю граф связей метрик...</div>;
  }

  if (errorMessage) {
    return <div className={styles.errorState}>Не удалось загрузить связи метрик: {errorMessage}</div>;
  }

  if (!dashboard) {
    return <div className={styles.emptyState}>Данные по связям метрик пока недоступны.</div>;
  }

  const nodes = dashboard.nodes ?? [];
  const edges = dashboard.edges ?? [];
  const matrix = dashboard.matrix ?? [];
  const rules = dashboard.rules ?? [];
  const activeRules = rules.filter((rule) => rule.active);
  const selectedRelation = dashboard.selectedRelation ?? null;
  const selectedRelationId = selectedRelation?.relationId ?? null;
  const criticalCount = edges.filter((edge) => edge.critical).length;
  const highRiskCount = edges.filter((edge) => edge.conflictRisk === 'high').length;

  return (
    <div className={styles.layout}>
      <div className={styles.mainColumn}>
        <div className={styles.kpiGrid}>
          <KpiTile
            title="Связи"
            value={String(edges.length)}
            meta={`${nodes.length} метрик в графе`}
          />
          <KpiTile
            title="Критичные"
            value={String(criticalCount)}
            meta="для критичного режима"
          />
          <KpiTile
            title="Высокий риск"
            value={String(highRiskCount)}
            meta="сигналы риска конфликтов"
          />
          <KpiTile
            title="Активные правила"
            value={String(activeRules.length)}
            meta={dashboard.headerMeta?.generatedAt ? `обновлено ${formatDateTime(dashboard.headerMeta.generatedAt)}` : 'только связи'}
          />
        </div>

        <SectionPanel
          title="Граф зависимостей метрик"
          subtitle="Узлы показывают текущие значения метрик; связи - согласованную силу влияния и риск."
        >
          <MetricRelationsGraph
            nodes={nodes}
            edges={edges}
            selectedRelationId={selectedRelationId}
            onSelectRelation={onSelectRelation}
          />
        </SectionPanel>

        <SectionPanel
          title="Матрица связей"
          subtitle="Табличный вид зависимостей источник-цель, общих сигналов и агрегированного влияния."
        >
          <MetricRelationsMatrix
            rows={matrix}
            selectedRelationId={selectedRelationId}
            onSelectRelation={onSelectRelation}
          />
        </SectionPanel>
      </div>

      <aside className={styles.sideColumn}>
        <MetricRelationDetailsPanel
          relation={selectedRelation}
          rules={rules}
          recommendations={dashboard.recommendations ?? []}
        />
      </aside>
    </div>
  );
};
