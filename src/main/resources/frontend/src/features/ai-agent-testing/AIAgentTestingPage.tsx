import React, { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  BookOpen,
  RefreshCw,
  TriangleAlert,
} from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import { getAIAgentTestingOverview } from './api';
import type { AIAgentTestingRun } from './types';
import {
  getRunDetailPath,
  getRunDiagnosticsPath,
  getScenarioBuilderPath,
  getScenariosPath,
} from './testingNavigation';
import styles from './AIAgentTestingPage.module.css';
import {
  AgentSelector,
  KpiStrip,
  WorkflowPanel,
} from './components/OverviewWorkflowPanels';
import {
  DecisionRail,
  RecentRunsPanel,
} from './components/OverviewDecisionPanels';
import {
  SELECTED_AGENT_STORAGE_KEY,
  fallbackAnalytics,
  getStoredAgentName,
} from './components/overviewPageState';

export const AIAgentTestingPage: React.FC = () => {
  const { navigate } = useRouter();
  const [selectedAgentName, setSelectedAgentName] = useState(getStoredAgentName);

  const overviewQuery = useQuery({
    queryKey: ['ai-agent-testing-overview'],
    queryFn: () => getAIAgentTestingOverview(20),
  });

  const agents = overviewQuery.data?.agents ?? [];
  const recentRuns = overviewQuery.data?.recentRuns ?? [];
  const analytics = overviewQuery.data?.analytics ?? fallbackAnalytics;
  const trend = overviewQuery.data?.successTrend ?? [];
  const isLoading = overviewQuery.isLoading;

  useEffect(() => {
    if (!selectedAgentName && agents.length > 0) {
      setSelectedAgentName(agents[0].name);
      return;
    }
    if (selectedAgentName && agents.length > 0 && !agents.some((agent) => agent.name === selectedAgentName)) {
      setSelectedAgentName(agents[0]?.name ?? '');
    }
  }, [agents, selectedAgentName]);

  useEffect(() => {
    if (typeof window === 'undefined') {
      return;
    }
    if (selectedAgentName) {
      window.localStorage.setItem(SELECTED_AGENT_STORAGE_KEY, selectedAgentName);
    } else {
      window.localStorage.removeItem(SELECTED_AGENT_STORAGE_KEY);
    }
  }, [selectedAgentName]);

  const selectedAgent = useMemo(
    () => agents.find((agent) => agent.name === selectedAgentName) ?? null,
    [agents, selectedAgentName]
  );

  const latestRun = useMemo(() => (
    selectedAgent ? recentRuns.find((run) => run.agentName === selectedAgent.name) ?? null : null
  ), [recentRuns, selectedAgent]);

  const openAgentCatalog = () => navigate('/agents');
  const openDocumentation = () => navigate('/docs');
  const openHistory = () => navigate('/agent-history');
  const openScenarios = () => navigate(getScenariosPath(selectedAgent?.name));
  const openCreateScenario = () => navigate(getScenarioBuilderPath(selectedAgent?.name));
  const openRun = (run: AIAgentTestingRun) => {
    if (run.id) {
      navigate(getRunDetailPath(run.id));
      return;
    }
    openHistory();
  };
  const openLatestRun = () => {
    if (latestRun) {
      openRun(latestRun);
    }
  };
  const openDiagnostics = () => {
    if (latestRun?.id) {
      navigate(getRunDiagnosticsPath(latestRun.id));
    }
  };
  const openBaseline = () => {
    if (latestRun?.id) {
      navigate(getRunDetailPath(latestRun.id));
      return;
    }
    navigate('/agentops/metrics-hub');
  };

  return (
    <main className={styles.page}>
      <div className={styles.content}>
        <header className={styles.header}>
          <div className={styles.titleBlock}>
            <span className={styles.eyebrow}>Тестирование ИИ-агентов</span>
            <h1>Тестирование ИИ-агентов</h1>
            <p>Единый маршрут от выбора агента до результата прогона и решения по эталону.</p>
          </div>
          <div className={styles.headerActions}>
            <button type="button" className={styles.secondaryButton} onClick={() => overviewQuery.refetch()} disabled={overviewQuery.isFetching}>
              <RefreshCw size={16} className={overviewQuery.isFetching ? styles.spinIcon : undefined} />
              Обновить
            </button>
            <button type="button" className={styles.secondaryButton} onClick={openDocumentation}>
              <BookOpen size={16} />
              Документация
            </button>
          </div>
        </header>

        {overviewQuery.isError && (
          <div className={styles.errorBanner}>
            <TriangleAlert size={18} />
            <span>Данные раздела временно недоступны.</span>
            <button type="button" onClick={() => overviewQuery.refetch()}>
              Повторить
            </button>
          </div>
        )}

        <KpiStrip analytics={analytics} trend={trend} />

        <section className={styles.workspace}>
          <div className={styles.leftColumn}>
            <AgentSelector
              agents={agents}
              selectedAgentName={selectedAgentName}
              isLoading={isLoading}
              onSelect={setSelectedAgentName}
              onOpenCatalog={openAgentCatalog}
            />
          </div>
          <div className={styles.centerColumn}>
            <WorkflowPanel
              agent={selectedAgent}
              latestRun={latestRun}
              onOpenScenarios={openScenarios}
              onCreateScenario={openCreateScenario}
              onOpenResult={openLatestRun}
            />
          </div>
          <DecisionRail
            agent={selectedAgent}
            latestRun={latestRun}
            onOpenScenarios={openScenarios}
            onOpenResult={openLatestRun}
            onOpenDiagnostics={openDiagnostics}
            onOpenCompare={openBaseline}
            onNavigatePath={navigate}
          />
        </section>

        <RecentRunsPanel
          runs={recentRuns}
          selectedAgentName={selectedAgentName}
          onOpenRun={openRun}
          onOpenHistory={openHistory}
        />
      </div>
    </main>
  );
};
