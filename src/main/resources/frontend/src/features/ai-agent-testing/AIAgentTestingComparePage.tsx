import React, { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button } from '@fluentui/react-components';
import { AppPageHeader } from '../../components/fluent/AppPageHeader';
import {
  Activity,
  ArrowLeft,
  ExternalLink,
  GitCompare,
  Play,
  ShieldCheck,
  TriangleAlert,
} from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import {
  getAIAgentTestingBaselineComparison,
  promoteAIAgentTestingCandidateBaseline,
  rerunAIAgentTestingRun,
} from './api';
import { getRunDetailPath, getRunDiagnosticsPath } from './testingNavigation';
import type { BaselineComparisonFreshness } from './types';
import {
  CompareRunStrip,
  ContextStrip,
  DetailsPanel,
  MetricTable,
  RecommendationRail,
  StateCard,
} from './components/ComparePageTopPanels';
import {
  AssertionsPanel,
  AuditTrailPanel,
  CaseComparisonPanel,
  CompareFooter,
  DistributionPanel,
  FailedMetricsPanel,
  FreshnessPanel,
  MetricDrillDownPanel,
  MobileSummary,
  ResponsePreview,
} from './components/ComparePageDetailPanels';
import {
  actionByCode,
  metricMatchesFilter,
  type MetricFilter,
  type MetricView,
  useCompareParams,
} from './components/comparePageState';
import styles from './AIAgentTestingComparePage.module.css';

export const AIAgentTestingComparePage: React.FC = () => {
  const { navigate, search } = useRouter();
  const params = useCompareParams(search);
  const queryClient = useQueryClient();
  const [localNotice, setLocalNotice] = useState<string | null>(null);
  const [metricFilter, setMetricFilter] = useState<MetricFilter>('all');
  const [metricView, setMetricView] = useState<MetricView>('table');
  const [selectedMetricKey, setSelectedMetricKey] = useState<string | null>(params.selectedMetric || 'overall_score');

  const comparisonQuery = useQuery({
    queryKey: ['ai-agent-testing', 'baseline-comparison', params],
    queryFn: () => getAIAgentTestingBaselineComparison(params.candidateRunId, {
      baselineRunId: params.baselineRunId,
      scenarioId: params.scenarioId,
      packageId: params.packageId,
      selectedMetric: params.selectedMetric,
      selectedAssertion: params.selectedAssertion,
    }),
    enabled: Boolean(params.candidateRunId),
  });

  const promoteMutation = useMutation({
    mutationFn: () => promoteAIAgentTestingCandidateBaseline(params.candidateRunId),
    onSuccess: () => {
      setLocalNotice('Кандидат сохранен как новый эталон.');
      void queryClient.invalidateQueries({ queryKey: ['ai-agent-testing', 'baseline-comparison'] });
      navigate(getRunDetailPath(params.candidateRunId));
    },
  });

  const rerunMutation = useMutation({
    mutationFn: (runId: string) => rerunAIAgentTestingRun(runId),
    onSuccess: (run) => {
      navigate(getRunDiagnosticsPath(run.runId));
    },
  });

  if (!params.candidateRunId) {
    return (
      <div className={styles.page} data-agent-testing-page="compare">
        <AppPageHeader
          title="Сравнение с эталоном"
          description="Выберите запуск-кандидат для сопоставления с эталоном."
          actions={(
            <Button type="button" className={styles.iconButton} onClick={() => navigate('/ai-agent-testing')} aria-label="К обзору тестирования">
              <ArrowLeft size={17} />
            </Button>
          )}
        />
        <div className={styles.content} data-agent-testing-body="true">
          <StateCard
            icon={<TriangleAlert size={22} />}
            title="Не выбран запуск-кандидат"
            message="Для сравнения нужен ID запуска-кандидата в параметре rightRunId, candidateRunId, right или runId."
            actionLabel="Открыть обзор"
            onAction={() => navigate('/ai-agent-testing')}
          />
        </div>
      </div>
    );
  }

  if (comparisonQuery.isLoading) {
    return (
      <div className={styles.page} data-agent-testing-page="compare">
        <AppPageHeader
          title="Сравнение с эталоном"
          description="Загружаем кандидата, эталон и метрики."
          actions={(
            <Button type="button" className={styles.iconButton} onClick={() => navigate('/ai-agent-testing')} aria-label="К обзору тестирования">
              <ArrowLeft size={17} />
            </Button>
          )}
        />
        <div className={styles.content} data-agent-testing-body="true">
          <StateCard
            icon={<GitCompare size={22} />}
            title="Собираем сравнение"
            message="Загружаем кандидата, эталон, метрики, проверки, историю итогового балла и рекомендацию."
          />
        </div>
      </div>
    );
  }

  if (comparisonQuery.isError || !comparisonQuery.data) {
    return (
      <div className={styles.page} data-agent-testing-page="compare">
        <AppPageHeader
          title="Сравнение с эталоном"
          description="Данные сравнения временно недоступны."
          actions={(
            <Button type="button" className={styles.iconButton} onClick={() => navigate('/ai-agent-testing')} aria-label="К обзору тестирования">
              <ArrowLeft size={17} />
            </Button>
          )}
        />
        <div className={styles.content} data-agent-testing-body="true">
          <StateCard
            icon={<TriangleAlert size={22} />}
            title="Сравнение недоступно"
            message="Проверьте идентификаторы прогонов или повторите запрос."
            actionLabel="Повторить"
            onAction={() => comparisonQuery.refetch()}
          />
        </div>
      </div>
    );
  }

  const data = comparisonQuery.data;
  const candidate = data.runs.candidate;
  const baseline = data.runs.baseline;
  const promoteAction = actionByCode(data.actions, 'promote');
  const inspectorAction = actionByCode(data.actions, 'open_inspector');
  const diagnosticsAction = actionByCode(data.actions, 'open_diagnostics');
  const noBaseline = !data.pageState.baselineFound;
  const baselinePrimaryEnabled = noBaseline
    ? data.recommendation.primaryActionEnabled
    : Boolean(promoteAction?.enabled && data.recommendation.primaryActionEnabled);
  const metricDrillDown = data.metricDrillDown ?? [];
  const caseComparisons = data.caseComparisons ?? [];
  const baselineFreshness: BaselineComparisonFreshness = data.baselineFreshness ?? {
    status: noBaseline ? 'missing' : 'review_required',
    label: noBaseline ? 'Эталон не задан' : 'Требует пересмотра',
    message: noBaseline
      ? 'Для сценария нет активного эталона.'
      : 'Backend не вернул данные о свежести эталона.',
    ageDays: 0,
    promptChanged: false,
    modelChanged: false,
    datasetChanged: false,
    reasons: ['Данные свежести отсутствуют в ответе API'],
  };
  const auditTrail = data.auditTrail ?? [];
  const responseDiffSegments = data.responsePreview.diffSegments ?? [];
  const filteredMetrics = data.metrics.filter((row) => metricMatchesFilter(row, metricFilter));
  const activeMetricKey = selectedMetricKey
    || metricDrillDown[0]?.metricKey
    || data.metrics[0]?.key
    || null;
  const selectedDrillDown = metricDrillDown.find((item) => item.metricKey === activeMetricKey)
    || metricDrillDown[0]
    || null;

  const contextItems = [
    { label: 'Сценарий', value: data.context.scenarioName },
    { label: 'Агент', value: data.context.agentTitle || data.context.agentName },
    { label: 'Модель', value: data.context.modelName },
    { label: 'Версия промпта', value: data.context.promptVersion },
    { label: 'Набор данных', value: data.context.datasetName },
    { label: 'Окружение', value: data.context.environment },
    { label: 'Владелец', value: data.context.ownerName },
    { label: 'Команда', value: data.context.teamName },
  ];

  return (
    <div className={styles.page} data-agent-testing-page="compare">
      <AppPageHeader
        title="Сравнение с эталоном"
        description="Сопоставление результата прогона с действующим эталоном и диагностическими данными."
        actions={(
          <Button type="button" className={styles.iconButton} onClick={() => navigate('/ai-agent-testing')} aria-label="К обзору тестирования">
            <ArrowLeft size={17} />
          </Button>
        )}
      />
      <div className={styles.content} data-agent-testing-body="true">
        <div className={styles.commandBar} data-agent-testing-toolbar="true">
          <div className={styles.headerActions}>
            <Button
              type="button"
              className={styles.secondaryButton}
              disabled={!inspectorAction?.path}
              onClick={() => inspectorAction?.path && navigate(inspectorAction.path)}
            >
              <ExternalLink size={16} />
              Открыть инспектор
            </Button>
            <Button
              type="button"
              className={styles.secondaryButton}
              disabled={!diagnosticsAction?.path}
              onClick={() => diagnosticsAction?.path && navigate(diagnosticsAction.path)}
            >
              <Activity size={16} />
              Открыть диагностику
            </Button>
            <Button
              type="button"
              className={styles.primaryButton}
              disabled={rerunMutation.isPending}
              onClick={() => rerunMutation.mutate(candidate.runId)}
            >
              <Play size={16} />
              {rerunMutation.isPending ? 'Запускаем' : 'Запустить повторно'}
            </Button>
          </div>
        </div>

        <div className={styles.tabs} role="tablist" aria-label="Разделы сравнения">
          {data.tabs.map((tab) => (
            <Button key={tab.key} type="button" className={tab.active ? styles.tabActive : ''} disabled={!tab.enabled}>
              {tab.label}
            </Button>
          ))}
        </div>

        <ContextStrip items={contextItems} />
        <CompareRunStrip
          candidate={candidate}
          baseline={baseline}
          noBaseline={noBaseline}
          details={data.details}
          firstMetric={data.metrics[0]}
        />

        {(localNotice || data.pageState.warnings.length > 0) && (
          <div className={localNotice ? styles.successNotice : styles.warningNotice}>
            {localNotice || data.pageState.warnings.join(' · ')}
          </div>
        )}

        {noBaseline && !localNotice ? (
          <div className={`${styles.warningNotice} ${styles.baselineNotice}`}>
            <span>Для этого сценария еще нет эталона. Если кандидат корректен, завершите маршрут принятием первого эталона.</span>
            <Button
              type="button"
              className={styles.primaryButton}
              disabled={!baselinePrimaryEnabled || promoteMutation.isPending}
              onClick={() => promoteMutation.mutate()}
            >
              <ShieldCheck size={16} />
              {promoteMutation.isPending ? 'Сохраняем' : 'Принять как первый эталон'}
            </Button>
          </div>
        ) : null}

        <section className={styles.mainGrid}>
          <div className={styles.leftColumn}>
            <MetricTable
              rows={filteredMetrics}
              filter={metricFilter}
              view={metricView}
              selectedMetricKey={activeMetricKey}
              onFilterChange={setMetricFilter}
              onViewChange={setMetricView}
              onSelectMetric={setSelectedMetricKey}
            />
            <MetricDrillDownPanel drillDown={selectedDrillDown} />
            <CaseComparisonPanel cases={caseComparisons} />
          </div>
          <aside className={styles.rightRail}>
            <RecommendationRail
              tone={data.recommendation.tone}
              title={data.recommendation.title}
              message={data.recommendation.message}
              reasons={data.recommendation.reasons}
              confidenceLevel={data.recommendation.confidenceLevel}
              confidenceScore={data.recommendation.confidenceScore}
              primaryLabel={data.recommendation.primaryActionLabel}
              primaryEnabled={baselinePrimaryEnabled}
              promotePending={promoteMutation.isPending}
              onPromote={() => promoteMutation.mutate()}
              onReject={() => setLocalNotice('Кандидат отклонен в текущей сессии сравнения.')}
              onRerun={() => rerunMutation.mutate(candidate.runId)}
            />
            <DetailsPanel details={data.details} />
            <FreshnessPanel freshness={baselineFreshness} />
            <AuditTrailPanel events={auditTrail} />
          </aside>
        </section>

        <section className={styles.lowerGrid}>
          <ResponsePreview
            candidateAnswer={data.responsePreview.candidateAnswer}
            baselineAnswer={data.responsePreview.baselineAnswer}
            requestId={data.responsePreview.requestId}
            differenceCount={data.responsePreview.differenceCount}
            diffSegments={responseDiffSegments}
          />
          <AssertionsPanel assertions={data.assertions} />
          <div className={styles.rightLowerStack}>
            <FailedMetricsPanel failedMetrics={data.failedMetrics} />
            <section className={styles.panel}>
              <DistributionPanel candidate={data.scoreDistribution.candidate} baseline={data.scoreDistribution.baseline} />
            </section>
          </div>
        </section>

        <CompareFooter data={data} />
        <MobileSummary candidate={candidate} />
      </div>
    </div>
  );
};
