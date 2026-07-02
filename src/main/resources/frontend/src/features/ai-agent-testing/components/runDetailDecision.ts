import {
  getFailureDiagnosticsPath,
  getRunDiagnosticsPath,
  getRunEvidencePath,
  getRunInspectorPath,
  getRunLineagePath,
  getRunMonitoringPath,
} from '../testingNavigation';
import type { AIAgentTestingRunDetail } from '../types';
import { isCompletedStatus, isFailedVerdict, isSuccessfulVerdict } from './runDetailFormatters';

export interface DecisionAction {
  label: string;
  path?: string;
  intent?: 'navigate' | 'approve' | 'rerun';
  primary?: boolean;
  disabled?: boolean;
}

export interface DecisionRecommendation {
  code: string;
  title: string;
  message: string;
  tone: 'success' | 'warning' | 'danger' | 'neutral';
  actions: DecisionAction[];
}

export const baselineApprovalBlocker = (detail: AIAgentTestingRunDetail): string => {
  if ((detail.metrics.blockingFailures ?? 0) > 0) {
    return 'Эталонный прогон нельзя утвердить: есть непройденные блокирующие проверки.';
  }
  if (!isCompletedStatus(detail.run.status)) {
    return 'Эталонный прогон можно утвердить только после завершения прогона.';
  }
  if (!isSuccessfulVerdict(detail.run.verdict || detail.scorecard.verdict)) {
    return 'Эталонный прогон можно утвердить только для успешного прогона.';
  }
  return '';
};

export const buildDecisionRecommendations = (
  detail: AIAgentTestingRunDetail,
  comparePath: string,
  baselineBlocker: string,
): DecisionRecommendation[] => {
  const recommendations: DecisionRecommendation[] = [];
  const failed = isFailedVerdict(detail.run.verdict || detail.scorecard.verdict) || (detail.metrics.blockingFailures ?? 0) > 0;
  const hasBaseline = Boolean(detail.baseline?.runId);
  const highRisk = detail.risk.level?.toUpperCase() === 'HIGH' || detail.risk.majorIssues > 0;
  const failedChecks = detail.qualityChecks.filter((check) => {
    const status = check.status?.toUpperCase();
    return status === 'FAIL' || status === 'FAILED' || status === 'WARNING' || status === 'WARN';
  });

  if (failed) {
    recommendations.push({
      code: 'failure-diagnostics',
      title: 'Разобрать причину падения',
      message: 'Есть проваленный вердикт или блокирующие проверки. Начните с диагностики, затем повторите прогон.',
      tone: 'danger',
      actions: [
        { label: 'Причина падения', path: getFailureDiagnosticsPath(detail.run.id), primary: true },
        { label: 'Повторить прогон', intent: 'rerun' },
      ],
    });
  }

  if (!hasBaseline && !baselineBlocker) {
    recommendations.push({
      code: 'first-baseline',
      title: 'Зафиксировать первый эталон',
      message: 'У сценария пока нет эталона. Утверждение текущего успешного прогона сделает следующие проверки сравнимыми.',
      tone: 'success',
      actions: [
        { label: 'Утвердить эталон', intent: 'approve', primary: true },
      ],
    });
  }

  if (hasBaseline && comparePath) {
    recommendations.push({
      code: 'baseline-compare',
      title: 'Сравнить с эталоном',
      message: 'Откройте сравнение, чтобы увидеть деградации по метрикам, критериям и доказательствам.',
      tone: 'neutral',
      actions: [
        { label: 'Открыть сравнение', path: comparePath, primary: true },
      ],
    });
  }

  if (highRisk) {
    recommendations.push({
      code: 'risk-review',
      title: 'Проверить риски перед релизом',
      message: 'Риск прогона повышен. Стоит открыть инспектор и evidence, чтобы понять, какие факторы дали вклад.',
      tone: 'warning',
      actions: [
        { label: 'Инспектор', path: getRunInspectorPath(detail.run.id), primary: true },
        { label: 'Доказательства', path: getRunEvidencePath(detail.run.id) },
      ],
    });
  }

  if ((detail.metrics.traceEvents ?? 0) === 0 || detail.trace.length === 0) {
    recommendations.push({
      code: 'trace-gap',
      title: 'Восстановить трассировку',
      message: 'В прогоне нет трассы выполнения. Без нее сложнее объяснять ошибки и подтверждать итоговое решение.',
      tone: 'warning',
      actions: [
        { label: 'Диагностика', path: getRunDiagnosticsPath(detail.run.id), primary: true },
      ],
    });
  }

  if (failedChecks.length > 0 && !failed) {
    recommendations.push({
      code: 'quality-checks',
      title: 'Разобрать спорные проверки',
      message: 'Есть проверки со статусом внимания. Откройте диагностику и уточните критерии, если результат спорный.',
      tone: 'warning',
      actions: [
        { label: 'Диагностика', path: getRunDiagnosticsPath(detail.run.id), primary: true },
      ],
    });
  }

  if (recommendations.length === 0) {
    recommendations.push({
      code: 'ready',
      title: 'Результат готов к использованию',
      message: 'Критичных проблем не найдено. Можно перейти к мониторингу, связям запусков или повторить прогон для контроля стабильности.',
      tone: 'success',
      actions: [
        { label: 'Мониторинг', path: getRunMonitoringPath(detail.run.id), primary: true },
        { label: 'Связи запусков', path: getRunLineagePath(detail.run.id) },
      ],
    });
  }

  return recommendations.slice(0, 4);
};
