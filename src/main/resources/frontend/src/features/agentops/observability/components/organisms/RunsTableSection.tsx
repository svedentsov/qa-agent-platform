import React from 'react';
import { Button } from '@fluentui/react-components';
import { AgentRunRowDto, RunsDrillDownFilter } from '../../types';
import { Panel } from '../molecules/Panel';
import { AgentRunsTable } from '../tables/AgentRunsTable';
import { useRouter } from '../../../../../hooks/useRouter';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface RunsTableSectionProps {
  runs: AgentRunRowDto[];
  isLoading?: boolean;
  errorMessage?: string | null;
  filter?: RunsDrillDownFilter | null;
  onClearFilter?: () => void;
  onRetry?: () => void;
}

export const RunsTableSection: React.FC<RunsTableSectionProps> = ({
  runs,
  isLoading = false,
  errorMessage,
  filter,
  onClearFilter,
  onRetry,
}) => {
  const { navigate } = useRouter();
  const [showAllRuns, setShowAllRuns] = React.useState(false);
  const visibleRuns = showAllRuns ? runs : runs.slice(0, 5);

  return (
    <Panel
      title="Запуски агентов"
      action={
        <Button
          appearance="subtle"
          aria-label={showAllRuns ? 'Скрыть запуски' : 'Смотреть все запуски'}
          onClick={() => setShowAllRuns((prev) => !prev)}
        >
          {showAllRuns ? 'Скрыть' : 'Смотреть все запуски'}
        </Button>
      }
    >
      <div className={styles.tableWrap} id="runs-table">
        <AgentRunsTable
          rows={visibleRuns}
          isLoading={isLoading}
          errorMessage={errorMessage}
          filter={filter}
          onClearFilter={onClearFilter}
          onRetry={onRetry}
          onInspectRun={(run) => navigate(`/agentops/run-inspector?runId=${encodeURIComponent(run.runId)}`)}
        />
      </div>
    </Panel>
  );
};
