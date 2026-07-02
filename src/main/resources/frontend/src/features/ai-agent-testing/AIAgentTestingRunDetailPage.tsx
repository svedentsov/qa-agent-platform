import React, { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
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
    return <main className={styles.page}><div className={styles.content}><LoadingState /></div></main>;
  }

  if (detailQuery.isError || !detail) {
    return (
      <main className={styles.page}>
        <div className={styles.content}>
          <ErrorState onBack={() => navigate('/ai-agent-testing')} onRetry={() => detailQuery.refetch()} />
        </div>
      </main>
    );
  }

  return (
    <main className={styles.page}>
      <div className={styles.content}>
        <header className={styles.header}>
          <div className={styles.titleStack}>
            <div className={styles.eyebrow}>
              <button type="button" className={styles.backButton} onClick={() => navigate('/ai-agent-testing')}>
                <ArrowLeft size={15} />
                Обзор
              </button>
              <span className={`${styles.badge} ${statusTone(detail.run.status)}`}>{statusLabel(detail.run.status)}</span>
              <span className={`${styles.badge} ${statusTone(detail.risk.level)}`}>Риск: {riskLabel(detail.risk.level)}</span>
            </div>
            <h1>Детали прогона: {detail.scenario?.title || detail.agent.title}</h1>
            <div className={styles.subtitle}>
              <span>{detail.agent.name}</span>
              <span>·</span>
              <span>{detail.agent.level || 'уровень не задан'}</span>
              <span>·</span>
              <span>{detail.scenario?.packageTitle || 'пакет не задан'}</span>
              <span>·</span>
              <span>{formatDate(detail.run.startedAt)}</span>
              <span>·</span>
              <span>{formatDuration(detail.run.durationMs)}</span>
            </div>
          </div>
          <div className={styles.headerActions}>
            {detail.scenario?.id ? (
              <button type="button" className={styles.actionButton} onClick={() => navigate(getScenarioDetailPath(detail.scenario?.id || ''))}>
                <ClipboardCheck size={16} />
                Сценарий
              </button>
            ) : null}
            <button type="button" className={styles.actionButton} disabled={!comparePath} onClick={() => comparePath && navigate(comparePath)}>
              <GitCompare size={16} />
              Сравнить
            </button>
            <button type="button" className={styles.actionButton} onClick={() => navigate(getRunDiagnosticsPath(detail.run.id))}>
              <Activity size={16} />
              Диагностика
            </button>
            <button
              type="button"
              className={styles.actionButton}
              onClick={() => baselineMutation.mutate()}
              disabled={baselineMutation.isPending || Boolean(baselineBlocker)}
              title={baselineBlocker || 'Утвердить этот прогон как эталонный'}
            >
              <ShieldCheck size={16} />
              {detail.baseline?.runId ? 'Утвердить эталон' : 'Первый эталон'}
            </button>
            <button type="button" className={styles.primaryButton} onClick={() => rerunMutation.mutate()} disabled={rerunMutation.isPending}>
              <RotateCcw size={16} />
              Повторить прогон
            </button>
            {baselineBlocker && (
              <span className={styles.baselineGuard} role="status">
                {baselineBlocker}
              </span>
            )}
          </div>
        </header>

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
    </main>
  );
};
