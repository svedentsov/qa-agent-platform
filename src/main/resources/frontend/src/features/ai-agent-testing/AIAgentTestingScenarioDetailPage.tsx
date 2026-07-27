import React, { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button } from '@fluentui/react-components';
import { AppPageHeader } from '../../components/fluent/AppPageHeader';
import toast from 'react-hot-toast';
import {
  ArrowLeft,
  BarChart3,
  ChevronDown,
  Database,
  Link2,
  MoreHorizontal,
  Play,
  RefreshCw,
  Star,
  TriangleAlert,
} from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import {
  getAIAgentTestingScenarioDetail,
  launchAIAgentTestingScenario,
  updateAIAgentTestingScenarioChecklistItem,
} from './api';
import type { AIAgentTestingScenarioDetail } from './types';
import {
  ArtifactPreviewPanel,
  BulletPanel,
  DescriptionPanel,
  ExpectedResultPanel,
  JsonPanel,
  ScoreHistoryPanel,
  SkeletonPage,
  VersionHistoryPanel,
} from './components/ScenarioDetailPanels';
import {
  ActionsCard,
  AdditionalCard,
  ArtifactsCard,
  AssertionsCard,
  ChecklistCard,
  LatestRunCard,
  LiveRunCard,
  ScoreHistoryCard,
  SmartReviewCard,
  TagsCard,
} from './components/ScenarioDetailSideCards';
import {
  formatDateTime,
  scenarioDetailTabs,
  statusClass,
  toRussianLabel,
} from './components/scenarioDetailFormatters';
import styles from './AIAgentTestingScenarioDetailPage.module.css';

type Props = {
  scenarioId: string;
};

export const AIAgentTestingScenarioDetailPage: React.FC<Props> = ({ scenarioId }) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const [activeTab, setActiveTab] = useState('Сценарий');
  const [pendingChecklistCode, setPendingChecklistCode] = useState<string | null>(null);

  const detailQuery = useQuery({
    queryKey: ['ai-agent-testing', 'scenario-detail', scenarioId],
    queryFn: () => getAIAgentTestingScenarioDetail(scenarioId),
    refetchInterval: (query) => query.state.data?.liveRun?.running ? 2500 : false,
  });

  const launchMutation = useMutation({
    mutationFn: () => launchAIAgentTestingScenario(scenarioId),
    onSuccess: (run) => {
      toast.success('Сценарий поставлен в очередь');
      queryClient.invalidateQueries({ queryKey: ['ai-agent-testing'] });
      queryClient.invalidateQueries({ queryKey: ['ai-agent-testing', 'scenario-detail', scenarioId] });
      queryClient.invalidateQueries({ queryKey: ['ai-agent-testing', 'run-detail', run.runId] });
      navigate(run.runDetailPath || `/ai-agent-testing/runs/${encodeURIComponent(run.runId)}`);
    },
    onError: () => toast.error('Не удалось запустить сценарий'),
  });

  const checklistMutation = useMutation({
    mutationFn: ({ itemCode, checked }: { itemCode: string; checked: boolean }) => (
      updateAIAgentTestingScenarioChecklistItem(scenarioId, itemCode, checked)
    ),
    onMutate: ({ itemCode }) => setPendingChecklistCode(itemCode),
    onSuccess: (checklist) => {
      queryClient.setQueryData<AIAgentTestingScenarioDetail>(
        ['ai-agent-testing', 'scenario-detail', scenarioId],
        (current) => current ? { ...current, approvalChecklist: checklist } : current
      );
    },
    onError: () => toast.error('Не удалось обновить чек-лист'),
    onSettled: () => setPendingChecklistCode(null),
  });

  const detail = detailQuery.data;
  const baselineRunId = detail?.meta.baseline?.runId;
  const latestRunId = detail?.latestRun?.runId;
  const comparePath = baselineRunId && latestRunId
    ? `/ai-agent-testing/compare?leftRunId=${baselineRunId}&rightRunId=${latestRunId}`
    : null;

  const activeActions = useMemo(() => {
    if (!detail) return [];
    return detail.actions.map((action) => action.code === 'compare' && comparePath
      ? { ...action, enabled: true, path: comparePath }
      : action);
  }, [comparePath, detail]);

  const mainTabContent = useMemo(() => {
    if (!detail) return null;
    if (activeTab === 'Оценка') {
      return (
        <>
          <ExpectedResultPanel expected={detail.expectedResult} />
          <BulletPanel title="Критерии успешности" items={detail.expectedResult.successCriteria} />
          <BulletPanel title="Проверки, требующие внимания" items={detail.failedAssertions.map((assertion) => `${assertion.title}: ${assertion.message || assertion.code}`)} />
        </>
      );
    }
    if (activeTab === 'Прогоны') {
      return (
        <>
          <ScoreHistoryPanel points={detail.scoreTrend} />
          <VersionHistoryPanel versions={detail.versions} diff={detail.versionDiff} />
        </>
      );
    }
    if (activeTab === 'Покрытие') {
      return (
        <>
          <BulletPanel title="Негативные кейсы" items={detail.expectedResult.negativeCases} />
          <BulletPanel title="Пограничные случаи" items={detail.expectedResult.boundaryCases} />
          <BulletPanel title="Требования к трассировке" items={detail.expectedResult.traceabilityRequirements} />
        </>
      );
    }
    if (activeTab === 'Аудит') {
      return (
        <>
          <ArtifactPreviewPanel previews={detail.artifactPreviews} />
          <VersionHistoryPanel versions={detail.versions} diff={detail.versionDiff} />
        </>
      );
    }
    return (
      <>
        <DescriptionPanel detail={detail} />
        <JsonPanel title="Входные данные сценария" value={detail.payload.value} emptyText="Входные данные не заданы" />
        <ExpectedResultPanel expected={detail.expectedResult} />
      </>
    );
  }, [activeTab, detail]);

  if (detailQuery.isLoading) {
    return (
      <div className={styles.page} data-agent-testing-page="scenario-detail">
        <AppPageHeader
          title="Сценарий"
          description={`Загружаем сценарий ${scenarioId}`}
          actions={(
            <Button type="button" className={styles.backButton} onClick={() => navigate('/ai-agent-testing/scenarios')}>
              <ArrowLeft size={16} />
              Сценарии
            </Button>
          )}
        />
        <div className={styles.content} data-agent-testing-body="true">
          <SkeletonPage />
        </div>
      </div>
    );
  }

  if (detailQuery.isError || !detail) {
    return (
      <div className={styles.page} data-agent-testing-page="scenario-detail">
        <AppPageHeader
          title="Сценарий"
          description={`Сценарий ${scenarioId}`}
          actions={(
            <Button type="button" className={styles.backButton} onClick={() => navigate('/ai-agent-testing/scenarios')}>
              <ArrowLeft size={16} />
              Сценарии
            </Button>
          )}
        />
        <div className={styles.content} data-agent-testing-body="true">
          <section className={styles.errorState}>
            <TriangleAlert size={24} />
            <h1>Сценарий недоступен</h1>
            <p>Повторите запрос или вернитесь к списку сценариев.</p>
            <div className={styles.errorActions}>
              <Button type="button" className={styles.secondaryButton} onClick={() => detailQuery.refetch()}>Повторить</Button>
              <Button type="button" className={styles.primaryButton} onClick={() => navigate('/ai-agent-testing/scenarios')}>К списку сценариев</Button>
            </div>
          </section>
        </div>
      </div>
    );
  }

  return (
    <div className={styles.page} data-agent-testing-page="scenario-detail">
      <AppPageHeader
        title={`Сценарий: ${detail.header.title}`}
        description={`ID: ${detail.header.code} · ${detail.header.ownerName || 'владелец не задан'} · версия ${detail.header.version || 'не задана'}`}
        actions={(
          <>
            <Button type="button" className={styles.backButton} onClick={() => navigate('/ai-agent-testing/scenarios')}>
              <ArrowLeft size={16} />
              Сценарии
            </Button>
            <Button type="button" className={styles.favoriteButton} aria-label="Добавить в избранное">
              <Star size={17} />
            </Button>
          </>
        )}
      />
      <div className={styles.content} data-agent-testing-body="true">
        <div className={styles.commandBar} data-agent-testing-toolbar="true">
          <div className={styles.headerActions}>
            <Button type="button" className={styles.iconButtonLarge} aria-label="Дополнительные действия">
              <MoreHorizontal size={17} />
            </Button>
            <Button
              type="button"
              className={styles.secondaryButton}
              disabled={!comparePath}
              onClick={() => comparePath && navigate(comparePath)}
            >
              <BarChart3 size={16} />
              Сравнить с базовым
            </Button>
            <Button
              type="button"
              className={styles.primaryButton}
              disabled={launchMutation.isPending}
              onClick={() => launchMutation.mutate()}
            >
              {launchMutation.isPending ? <RefreshCw size={16} className={styles.spinIcon} /> : <Play size={16} />}
              {launchMutation.isPending ? 'Запускаем...' : 'Запустить сценарий'}
            </Button>
            <Button type="button" className={styles.primarySplit} aria-label="Профили запуска">
              <ChevronDown size={16} />
            </Button>
          </div>
        </div>

        <section className={styles.metaStrip}>
          <div className={styles.metaTop}>
            <div className={styles.metaCell}>
              <span>Статус</span>
              <strong className={`${styles.badge} ${statusClass(detail.header.status)}`}>{detail.header.statusLabel}</strong>
              <small>ID: {detail.header.code}</small>
            </div>
            <div className={styles.metaCell}>
              <span>Владелец</span>
              <strong>{detail.header.ownerName || '-'}</strong>
              <small>{toRussianLabel(detail.header.ownerRole)}</small>
            </div>
            <div className={styles.metaCell}>
              <span>Версия</span>
              <strong>{detail.header.version || '-'}</strong>
              <Button type="button">История версий</Button>
            </div>
            <div className={styles.metaCell}>
              <span>Агент</span>
              <strong>{toRussianLabel(detail.header.agentTitle)}</strong>
              <small>{detail.header.agentVersion || detail.header.agentName}</small>
            </div>
            <div className={styles.metaCell}>
              <span>Версия промпта</span>
              <strong>{detail.header.promptVersion || '-'}</strong>
              <Button type="button">Сравнить</Button>
            </div>
            <div className={styles.metaCell}>
              <span>Модель</span>
              <strong>{detail.header.model || '-'}</strong>
              <small>Температура: {detail.header.temperature ?? '-'}</small>
            </div>
          </div>
          <div className={styles.metaBottom}>
            <div className={styles.metaCell}>
              <span>Набор данных</span>
              <strong><Database size={15} /> {detail.meta.dataset?.title || '-'}</strong>
              <small>{detail.meta.dataset?.recordCount ?? 0} записей</small>
            </div>
            <div className={styles.metaCell}>
              <span>Источник знаний</span>
              <strong><Link2 size={15} /> {detail.meta.knowledgeSource?.title || '-'}</strong>
              <small>Обновлено {formatDateTime(detail.meta.knowledgeSource?.updatedAt)}</small>
            </div>
            <div className={styles.metaCell}>
              <span>Базовый результат</span>
              <strong>{detail.meta.baseline?.version ? toRussianLabel(detail.meta.baseline.version) : 'Эталон не задан'}</strong>
              <small>{detail.meta.baseline?.metricName || 'Композитная оценка'}</small>
            </div>
          </div>
        </section>

        <div className={styles.tabs} role="tablist" aria-label="Разделы сценария">
          {scenarioDetailTabs.map((tab) => (
            <Button
              key={tab}
              type="button"
              className={tab === activeTab ? styles.activeTab : ''}
              onClick={() => setActiveTab(tab)}
            >
              {tab}
            </Button>
          ))}
        </div>

        <div className={styles.detailGrid}>
          <section className={styles.mainColumn}>
            {mainTabContent}
          </section>

          <section className={styles.sideRail}>
            <LiveRunCard liveRun={detail.liveRun} onOpenRun={(runId) => navigate(`/ai-agent-testing/runs/${runId}`)} />
            <SmartReviewCard readiness={detail.reviewReadiness} />
            <ScoreHistoryCard points={detail.scoreTrend} />
            <LatestRunCard latestRun={detail.latestRun} onOpenRun={(runId) => navigate(`/ai-agent-testing/runs/${runId}`)} />
            <AssertionsCard assertions={detail.failedAssertions} />
            <ArtifactsCard detail={detail} />
            <ChecklistCard
              checklist={detail.approvalChecklist}
              pendingCode={pendingChecklistCode}
              onToggle={(itemCode, checked) => checklistMutation.mutate({ itemCode, checked })}
            />
            <ActionsCard
              actions={activeActions}
              running={launchMutation.isPending}
              onRun={() => launchMutation.mutate()}
              onNavigate={navigate}
            />
            <TagsCard tags={detail.tags} />
            <AdditionalCard detail={detail} />
          </section>
        </div>
      </div>
    </div>
  );
};
