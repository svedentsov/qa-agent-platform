import React, { useEffect, useMemo, useState } from 'react';
import {
  Activity,
  BarChart3,
  FileText,
  GitBranch,
  RefreshCw,
  Workflow,
} from 'lucide-react';
import { useRouter } from '../../../../hooks/useRouter';
import { useAgentEvaluationPanel, useAgentMetricsDashboard, useCreateAgentOpsRecommendation } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  AgentCatalogItem,
  buildSearch,
  compactDate,
  compactNumber,
  displayValue,
  headerSubtitle,
  panelStatusValue,
  normalize,
  overallScoreValue,
  PanelData,
  preview,
  resolvedAgentLevel,
  statusLabel,
  toneClass,
} from './AgentEvaluationPanelPage.utils';
import {
  AgentRail,
  ArtifactsPanel,
  BaselineTable,
  DataTabs,
  FailedAssertionsPanel,
  KpiStrip,
  MetricProfile,
  QualityChecks,
  RelatedEntitiesPanel,
  RunHistoryPanel,
  ScenarioCoveragePanel,
  SecondaryStrip,
  TracePanel,
  TrendPanel,
  VerdictRail,
} from './AgentEvaluationPanelPage.sections';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button } from '../components/GovernanceControls';

const panelTitle = 'Универсальная панель оценки';

const runDate = (data: PanelData) =>
  data.header.calculatedAt ?? data.header.startedAt ?? data.context.periodEnd ?? data.context.periodStart;

const RunCommandBar: React.FC<{
  data: PanelData;
  refreshing: boolean;
  onRefresh: () => void;
  onOpenInspector: () => void;
  onOpenLineage: () => void;
  onOpenEvidence: () => void;
}> = ({ data, refreshing, onRefresh, onOpenInspector, onOpenLineage, onOpenEvidence }) => {
  const runId = data.header.runId;
  const score = overallScoreValue(data);
  const status = panelStatusValue(data);
  const chips = [
    ['Запуск', runId ? runId.slice(0, 8) : '—'],
    ['Уровень', displayValue(resolvedAgentLevel(data), 'не указан')],
    ['Модель', displayValue(data.header.modelName, 'не указана')],
    ['Окружение', displayValue(data.header.environment, 'не указано')],
    ['Расчет', compactDate(runDate(data))],
  ];

  return (
    <header className={styles.evaluationTopbar}>
      <div className={styles.evaluationBrand}>
        <Workflow size={26} />
        <div className={styles.evaluationBrandCopy}>
          <strong>{displayValue(data.header.agentName, 'Агент не указан')}</strong>
          <span>{panelTitle}</span>
        </div>
      </div>

      <div className={styles.evaluationRunChips} aria-label="Контекст прогона">
        {chips.map(([label, value]) => (
          <span key={label} className={styles.evaluationRunChip}>
            {label}
            <b>{value}</b>
          </span>
        ))}
      </div>

      <div className={styles.evaluationTopbarActions}>
        <strong className={`${styles.evaluationTopbarScore} ${toneClass(status)}`}>
          {compactNumber(score)}
          <small>/100</small>
        </strong>
        <span className={`${styles.evaluationStatusPill} ${toneClass(status)}`}>{statusLabel(status)}</span>
        <Button type="button" onClick={onRefresh} disabled={refreshing}>
          <RefreshCw size={15} />
          <span>{refreshing ? 'Обновляем' : 'Обновить'}</span>
        </Button>
        <Button type="button" onClick={onOpenInspector}>
          <BarChart3 size={15} />
          <span>Инспектор</span>
        </Button>
        <Button type="button" onClick={onOpenLineage}>
          <GitBranch size={15} />
          <span>Трасса</span>
        </Button>
        <Button type="button" onClick={onOpenEvidence}>
          <FileText size={15} />
          <span>Доказательства</span>
        </Button>
      </div>
    </header>
  );
};

export const AgentEvaluationPanelPage: React.FC = () => {
  const { search, navigate } = useRouter();
  const params = useMemo(() => new URLSearchParams(search), [search]);
  const runId = params.get('runId') ?? undefined;
  const query = useMemo(() => ({
    projectId: params.get('projectId') ?? undefined,
    modelVersionId: params.get('modelVersionId') ?? undefined,
    agentName: params.get('agentName') ?? undefined,
    selectedSignalCode: params.get('selectedSignalCode') ?? undefined,
    selectedMetricCode: params.get('selectedMetricCode') ?? undefined,
    start: params.get('start') ?? undefined,
    end: params.get('end') ?? undefined,
    compareStart: params.get('compareStart') ?? undefined,
    compareEnd: params.get('compareEnd') ?? undefined,
    includeTracePayload: params.get('includeTracePayload') === 'true',
  }), [params]);
  const latestRunQuery = useAgentMetricsDashboard({
    projectId: query.projectId,
    modelVersionId: query.modelVersionId,
    start: query.start,
    end: query.end,
    compareStart: query.compareStart,
    compareEnd: query.compareEnd,
    agentName: query.agentName,
    sortBy: 'lastRunAt',
    sortDirection: 'desc',
    limit: 1,
  });
  const panel = useAgentEvaluationPanel(runId, query);
  const createRecommendation = useCreateAgentOpsRecommendation();
  const [selectedAssertionCodeDraft, setSelectedAssertionCode] = useState<string>();
  const latestRun = latestRunQuery.data?.agents.find((agent) => agent.lastRunId);
  const latestRunMatchesRequestedAgent = !query.agentName || normalize(latestRun?.agentName) === normalize(query.agentName);

  useEffect(() => {
    if (runId || !latestRun?.lastRunId || !latestRunMatchesRequestedAgent) {
      return;
    }
    navigate(`/agentops/evaluation-panel${buildSearch({
      ...Object.fromEntries(params.entries()),
      runId: latestRun.lastRunId,
      projectId: latestRun.projectId ?? query.projectId,
    })}`);
  }, [latestRun?.lastRunId, latestRun?.projectId, latestRunMatchesRequestedAgent, navigate, params, query.projectId, runId]);

  if (!runId) {
    if (latestRunQuery.isLoading) {
      return (
        <AgentOpsGovernanceTemplate title={panelTitle} subtitle="Ищем последний реальный прогон">
          <div className={styles.loadingState}>Загружаем последний AgentOps run...</div>
        </AgentOpsGovernanceTemplate>
      );
    }

    if (latestRunQuery.isError) {
      return (
        <AgentOpsGovernanceTemplate title={panelTitle} subtitle="Не удалось найти прогон">
          <div className={styles.errorState}>Не удалось загрузить список реальных AgentOps прогонов.</div>
        </AgentOpsGovernanceTemplate>
      );
    }

    if (latestRun?.lastRunId && latestRunMatchesRequestedAgent) {
      return (
        <AgentOpsGovernanceTemplate title={panelTitle} subtitle="Открываем последний прогон">
          <div className={styles.loadingState}>Открываем run `{latestRun.lastRunId}`...</div>
        </AgentOpsGovernanceTemplate>
      );
    }

    return (
      <AgentOpsGovernanceTemplate title={panelTitle} subtitle="Нет реальных прогонов">
        <div className={styles.emptyState}>
          {query.agentName
            ? `Для агента ${query.agentName} реальные AgentOps прогоны пока не найдены. Запустите оценку на странице метрик агентов или выберите агента с доступным run.`
            : 'Реальные AgentOps прогоны пока не найдены. Запустите оценку на странице метрик агентов или откройте панель с конкретным `runId`.'}
        </div>
      </AgentOpsGovernanceTemplate>
    );
  }

  if (panel.isLoading) {
    return (
      <AgentOpsGovernanceTemplate title={panelTitle} subtitle="Загрузка агрегированных данных">
        <div className={styles.loadingState}>Загрузка панели оценки...</div>
      </AgentOpsGovernanceTemplate>
    );
  }

  if (panel.isError || !panel.data) {
    return (
      <AgentOpsGovernanceTemplate title={panelTitle} subtitle="Не удалось загрузить данные">
        <div className={styles.errorState}>Панель оценки недоступна для runId `{runId}`.</div>
      </AgentOpsGovernanceTemplate>
    );
  }

  const data = panel.data;
  const selectedAssertionCode = selectedAssertionCodeDraft ?? data.failedAssertions[0]?.code;
  const selectedAssertion = data.failedAssertions.find((assertion) => assertion.code === selectedAssertionCode);
  const paramsSnapshot = Object.fromEntries(params.entries());
  const openInspector = () => navigate(`/agentops/run-inspector${buildSearch({ runId })}`);
  const openLineage = () => navigate(`/agentops/run-lineage${buildSearch({ runId })}`);
  const openEvidence = () => navigate(`/agentops/evidence-trace${buildSearch({ runId, selectedMetricCode: query.selectedMetricCode })}`);
  const updatePanelSelection = (updates: Record<string, string | undefined>) => {
    navigate(`/agentops/evaluation-panel${buildSearch({ ...paramsSnapshot, ...updates })}`);
  };
  const selectAgent = (agent: AgentCatalogItem) => {
    if (agent.selected) {
      return;
    }
    if (!agent.lastRunId) {
      navigate(`/agentops/evaluation-panel${buildSearch({
        ...paramsSnapshot,
        runId: undefined,
        agentName: agent.name,
        projectId: query.projectId,
        modelVersionId: query.modelVersionId,
        selectedSignalCode: undefined,
        selectedMetricCode: undefined,
      })}`);
      return;
    }
    navigate(`/agentops/evaluation-panel${buildSearch({
      ...paramsSnapshot,
      runId: agent.lastRunId,
      agentName: undefined,
      projectId: query.projectId,
      modelVersionId: query.modelVersionId,
      selectedSignalCode: undefined,
      selectedMetricCode: undefined,
    })}`);
  };
  const createRecommendationFromAssertion = () => {
    if (!selectedAssertion) {
      return;
    }
    createRecommendation.mutate({
      projectId: data.header.projectId,
      agentName: data.header.agentName,
      scorecardId: data.header.scorecardId,
      priority: normalize(selectedAssertion.severity).includes('critical') || normalize(selectedAssertion.severity).includes('high') ? 'high' : 'medium',
      title: `Исправить: ${selectedAssertion.title}`,
      description: [
        selectedAssertion.title,
        selectedAssertion.metricCode ? `Метрика: ${selectedAssertion.metricCode}` : null,
        selectedAssertion.signalCode ? `Сигнал: ${selectedAssertion.signalCode}` : null,
        selectedAssertion.scenarioCode ? `Сценарий: ${selectedAssertion.scenarioCode}` : null,
        `Ожидалось: ${preview(selectedAssertion.expectedValue)}`,
        `Фактически: ${preview(selectedAssertion.actualValue)}`,
      ].filter(Boolean).join('\n'),
      expectedImpact: {
        source: 'agent_evaluation_panel',
        assertionCode: selectedAssertion.code,
        metricCode: selectedAssertion.metricCode,
        signalCode: selectedAssertion.signalCode,
        scenarioCode: selectedAssertion.scenarioCode,
        runId: data.header.runId,
      },
      status: 'open',
    });
  };

  return (
    <AgentOpsGovernanceTemplate title={panelTitle} subtitle={headerSubtitle(data)} hideHeader>
      <div className={styles.evaluationPanelShell}>
        <RunCommandBar
          data={data}
          refreshing={panel.isRefetching ?? false}
          onRefresh={() => panel.refetch()}
          onOpenInspector={openInspector}
          onOpenLineage={openLineage}
          onOpenEvidence={openEvidence}
        />

        <div className={styles.evaluationPanelLayout}>
          <AgentRail data={data} onSelectAgent={selectAgent} />
          <div className={styles.evaluationMainColumn}>
            <KpiStrip data={data} />
            <SecondaryStrip data={data} />

            <div className={styles.evaluationTopGrid}>
              <BaselineTable data={data} />
              <MetricProfile data={data} />
              <TrendPanel data={data} />
              <QualityChecks data={data} selectedAssertion={selectedAssertion} />
            </div>

            <div className={styles.evaluationExecutionGrid}>
              <TracePanel data={data} selectedAssertion={selectedAssertion} />
              <DataTabs
                data={data}
                selectedSignalCode={query.selectedSignalCode}
                selectedMetricCode={query.selectedMetricCode}
                onSelectSignal={(selectedSignalCode) => updatePanelSelection({ selectedSignalCode })}
                onSelectMetric={(selectedMetricCode) => updatePanelSelection({ selectedMetricCode })}
              />
              <ArtifactsPanel data={data} />
            </div>

            <div className={styles.evaluationBottomGrid}>
              <RunHistoryPanel data={data} />
              <FailedAssertionsPanel
                data={data}
                selectedAssertionCode={selectedAssertionCode}
                creatingRecommendation={createRecommendation.isPending}
                onSelectAssertion={setSelectedAssertionCode}
                onCreateRecommendation={createRecommendationFromAssertion}
              />
              <ScenarioCoveragePanel data={data} />
              <RelatedEntitiesPanel data={data} />
            </div>
          </div>
          <VerdictRail data={data} />
        </div>

        <footer className={styles.evaluationFooterActions}>
          <Button type="button" onClick={() => panel.refetch()}>
            <Activity size={15} />
            <span>Обновить панель</span>
          </Button>
          <Button type="button" onClick={openInspector}>
            <BarChart3 size={15} />
            <span>Инспектор</span>
          </Button>
          <Button type="button" onClick={openLineage}>
            <GitBranch size={15} />
            <span>Трассировка</span>
          </Button>
        </footer>
      </div>
    </AgentOpsGovernanceTemplate>
  );
};
