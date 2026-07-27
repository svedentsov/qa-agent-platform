import React, { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button } from '@fluentui/react-components';
import toast from 'react-hot-toast';
import { AppPageHeader } from '../../components/fluent/AppPageHeader';
import {
  Activity,
  ArrowLeft,
  ClipboardCheck,
  GitCompare,
  History,
  RotateCcw,
  ShieldCheck,
} from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import {
  approveAIAgentTestingBaseline,
  getAIAgentTestingRunDetail,
  rerunAIAgentTestingRun,
} from './api';
import {
  getComparePath,
  getRunDetailPath,
  getRunDiagnosticsPath,
  getScenarioDetailPath,
} from './testingNavigation';
import {
  BreakdownPanel,
  ChecksPanel,
  ErrorState,
  InputPayloadPanel,
  LoadingState,
  Panel,
  RecommendationPanel,
  ResponsePanel,
  RiskPanel,
  ScorecardPanel,
  SummaryBand,
  TraceList,
} from './components/RunDetailPanels';
import {
  DecisionRecommendationsPanel,
  ResultDecisionPanel,
} from './components/RunDetailDecisionPanels';
import {
  baselineApprovalBlocker,
  buildDecisionRecommendations,
} from './components/runDetailDecision';
import {
  formatDate,
  formatDuration,
  riskLabel,
  statusLabel,
  statusTone,
} from './components/runDetailFormatters';
import styles from './AIAgentTestingRunAnalysis.module.css';

interface Props {
  runId: string;
}

export const AIAgentTestingRunDetailPage: React.FC<Props> = ({ runId }) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const [showWeights, setShowWeights] = useState(false);
  const detailQuery = useQuery({
    queryKey: ['ai-agent-testing', 'run-detail', runId],
    queryFn: () => getAIAgentTestingRunDetail(runId),
    enabled: Boolean(runId),
  });

  const rerunMutation = useMutation({
    mutationFn: () => rerunAIAgentTestingRun(runId),
    onSuccess: (run) => {
      toast.success('Повторный прогон поставлен в очередь');
      queryClient.invalidateQueries({ queryKey: ['ai-agent-testing'] });
      if (run.runId) {
        navigate(getRunDetailPath(run.runId));
      }
    },
    onError: () => toast.error('Не удалось повторить прогон'),
  });

  const baselineMutation = useMutation({
    mutationFn: () => approveAIAgentTestingBaseline(runId),
    onSuccess: () => {
      toast.success('Эталонный прогон утвержден');
      queryClient.invalidateQueries({ queryKey: ['ai-agent-testing', 'run-detail', runId] });
    },
    onError: () => toast.error('Эталонный прогон недоступен для этого прогона'),
  });

  const detail = detailQuery.data;
  const comparePath = useMemo(() => {
    return getComparePath(detail?.baseline?.runId, detail?.run.id);
  }, [detail]);
  const baselineBlocker = detail ? baselineApprovalBlocker(detail) : '';
  const decisionRecommendations = useMemo(
    () => detail ? buildDecisionRecommendations(detail, comparePath, baselineBlocker) : [],
    [baselineBlocker, comparePath, detail],
  );

  if (detailQuery.isLoading) {
    return (
      <div className={styles.page} data-agent-testing-page="run-detail">
        <AppPageHeader
          title="Детали прогона"
          description={`Загружаем данные запуска ${runId}`}
          actions={(
            <Button type="button" className={styles.backButton} onClick={() => navigate('/ai-agent-testing')}>
              <ArrowLeft size={15} />
              Обзор
            </Button>
          )}
        />
        <div className={styles.content}>
          <div className={styles.pageBody} data-agent-testing-body>
            <LoadingState />
          </div>
        </div>
      </div>
    );
  }

  if (detailQuery.isError || !detail) {
    return (
      <div className={styles.page} data-agent-testing-page="run-detail">
        <AppPageHeader
          title="Детали прогона"
          description={`Запуск ${runId}`}
          actions={(
            <Button type="button" className={styles.backButton} onClick={() => navigate('/ai-agent-testing')}>
              <ArrowLeft size={15} />
              Обзор
            </Button>
          )}
        />
        <div className={styles.content}>
          <div className={styles.pageBody} data-agent-testing-body>
            <ErrorState onBack={() => navigate('/ai-agent-testing')} onRetry={() => detailQuery.refetch()} />
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className={styles.page} data-agent-testing-page="run-detail">
      <div className={styles.content}>
        <AppPageHeader
          title={`Детали прогона: ${detail.scenario?.title || detail.agent.title}`}
          description={`${detail.agent.name} · ${detail.agent.level || 'уровень не задан'} · ${detail.scenario?.packageTitle || 'пакет не задан'} · ${formatDate(detail.run.startedAt)} · ${formatDuration(detail.run.durationMs)}`}
          actions={(
            <Button type="button" className={styles.backButton} onClick={() => navigate('/ai-agent-testing')}>
              <ArrowLeft size={15} />
              Обзор
            </Button>
          )}
        />

        <div className={styles.pageBody} data-agent-testing-body>
          <div className={styles.runCommandBar} data-agent-testing-toolbar="true">
            <div className={styles.eyebrow}>
              <span className={`${styles.badge} ${statusTone(detail.run.status)}`}>{statusLabel(detail.run.status)}</span>
              <span className={`${styles.badge} ${statusTone(detail.risk.level)}`}>Риск: {riskLabel(detail.risk.level)}</span>
            </div>
            <div className={styles.headerActions}>
            {detail.scenario?.id ? (
              <Button type="button" className={styles.actionButton} onClick={() => navigate(getScenarioDetailPath(detail.scenario?.id || ''))}>
                <ClipboardCheck size={16} />
                Сценарий
              </Button>
            ) : null}
            <Button type="button" className={styles.actionButton} disabled={!comparePath} onClick={() => comparePath && navigate(comparePath)}>
              <GitCompare size={16} />
              Сравнить
            </Button>
            <Button type="button" className={styles.actionButton} onClick={() => navigate(getRunDiagnosticsPath(detail.run.id))}>
              <Activity size={16} />
              Диагностика
            </Button>
            <Button
              type="button"
              className={styles.actionButton}
              onClick={() => baselineMutation.mutate()}
              disabled={baselineMutation.isPending || Boolean(baselineBlocker)}
              title={baselineBlocker || 'Утвердить этот прогон как эталонный'}
            >
              <ShieldCheck size={16} />
              {detail.baseline?.runId ? 'Утвердить эталон' : 'Первый эталон'}
            </Button>
            <Button type="button" className={styles.primaryButton} onClick={() => rerunMutation.mutate()} disabled={rerunMutation.isPending}>
              <RotateCcw size={16} />
              Повторить прогон
            </Button>
            {baselineBlocker && (
              <span className={styles.baselineGuard} role="status">
                {baselineBlocker}
              </span>
            )}
            </div>
          </div>
          <SummaryBand detail={detail} />

          <ResultDecisionPanel
            detail={detail}
            comparePath={comparePath}
            baselineBlocker={baselineBlocker}
            baselinePending={baselineMutation.isPending}
            rerunPending={rerunMutation.isPending}
            onApproveBaseline={() => baselineMutation.mutate()}
            onRerun={() => rerunMutation.mutate()}
            onNavigate={navigate}
          />

          <DecisionRecommendationsPanel
            recommendations={decisionRecommendations}
            baselinePending={baselineMutation.isPending}
            rerunPending={rerunMutation.isPending}
            onApproveBaseline={() => baselineMutation.mutate()}
            onRerun={() => rerunMutation.mutate()}
            onNavigate={navigate}
          />

          <section className={styles.workbench}>
            <InputPayloadPanel detail={detail} />
            <ResponsePanel detail={detail} />
            <aside className={styles.rightStack}>
              <ScorecardPanel detail={detail} showWeights={showWeights} onToggleWeights={() => setShowWeights((value) => !value)} />
              <RiskPanel risk={detail.risk} />
              <ChecksPanel checks={detail.qualityChecks} runId={detail.run.id} onNavigate={navigate} />
              <RecommendationPanel recommendation={detail.recommendation} />
            </aside>
          </section>

          <BreakdownPanel detail={detail} />

          <Panel title="Трасса выполнения" icon={<History size={16} />} className={styles.bottomPanel}>
            <TraceList trace={detail.trace} />
          </Panel>
        </div>
      </div>
    </div>
  );
};
