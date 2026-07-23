import React, { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, MessageBar, MessageBarActions, MessageBarBody } from '@fluentui/react-components';
import { ArrowClockwise20Regular, BookOpen20Regular } from '@fluentui/react-icons';
import { AppPageHeader } from '../../components/fluent';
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
  const { search, navigate, replace } = useRouter();
  const [selectedAgentName, setSelectedAgentName] = useState(() => (
    new URLSearchParams(window.location.search).get('agent') ?? getStoredAgentName()
  ));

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

  useEffect(() => {
    const requested = new URLSearchParams(search).get('agent') ?? '';
    if (requested && requested !== selectedAgentName) setSelectedAgentName(requested);
  }, [search, selectedAgentName]);

  const selectAgent = (agentName: string) => {
    setSelectedAgentName(agentName);
    const params = new URLSearchParams(search);
    if (agentName) params.set('agent', agentName);
    else params.delete('agent');
    replace(`/ai-agent-testing${params.toString() ? `?${params.toString()}` : ''}`);
  };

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
    <div className={styles.page} data-agent-testing-page="overview">
      <div className={styles.content}>
        <AppPageHeader
          title="Тестирование ИИ-агентов"
          description="Единый маршрут от выбора агента до результата прогона и решения по эталону."
          actions={(
            <>
              <Button
                appearance="secondary"
                icon={<ArrowClockwise20Regular className={overviewQuery.isFetching ? styles.spinIcon : undefined} />}
                onClick={() => overviewQuery.refetch()}
                disabled={overviewQuery.isFetching}
              >
                Обновить
              </Button>
              <Button appearance="secondary" icon={<BookOpen20Regular />} onClick={openDocumentation}>
                Документация
              </Button>
            </>
          )}
        />

        <div className={styles.pageBody} data-agent-testing-body>
          {overviewQuery.isError && (
            <MessageBar intent="error">
              <MessageBarBody>Данные раздела временно недоступны.</MessageBarBody>
              <MessageBarActions>
                <Button appearance="transparent" onClick={() => overviewQuery.refetch()}>Повторить</Button>
              </MessageBarActions>
            </MessageBar>
          )}

          <KpiStrip analytics={analytics} trend={trend} />

          <section className={styles.workspace}>
            <div className={styles.leftColumn}>
              <AgentSelector
                agents={agents}
                selectedAgentName={selectedAgentName}
                isLoading={isLoading}
                onSelect={selectAgent}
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
      </div>
    </div>
  );
};
