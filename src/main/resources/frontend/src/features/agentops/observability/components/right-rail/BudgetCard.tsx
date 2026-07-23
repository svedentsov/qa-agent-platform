import React from 'react';
import { BudgetDto } from '../../types';
import { formatCurrency, formatNumber } from '../../utils/formatters';
import { ProgressBar } from '../atoms/ProgressBar';
import { Panel } from '../molecules/Panel';
import styles from '../../styles/ObservabilityDashboard.module.css';
import { Button } from '@fluentui/react-components';

type ProgressTone = 'default' | 'success' | 'warning' | 'danger';

interface BudgetCardProps {
  budget?: BudgetDto | null;
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
}

const formatLimit = (value: number, formatter: (value: number) => string): string =>
  value > 0 ? formatter(value) : 'Не настроен';

const formatThreshold = (value: number): string => `${Number.isInteger(value) ? value.toFixed(0) : value.toFixed(1)}%`;

const getUsageTone = (
  usagePercent: number,
  warningThreshold: number,
  criticalThreshold: number,
  isConfigured: boolean
): ProgressTone => {
  if (!isConfigured) {
    return 'default';
  }
  if (usagePercent >= criticalThreshold) {
    return 'danger';
  }
  if (usagePercent >= warningThreshold) {
    return 'warning';
  }
  return 'success';
};

export const BudgetCard: React.FC<BudgetCardProps> = ({ budget, isLoading = false, errorMessage, onRetry }) => {
  const [showDetails, setShowDetails] = React.useState(false);

  if (isLoading) {
    return (
      <Panel title="Бюджеты">
        <div className={styles.loadingState}>Загрузка бюджетов...</div>
      </Panel>
    );
  }

  if (errorMessage) {
    return (
      <Panel title="Бюджеты">
        <div className={styles.errorState}>
          <div>Ошибка загрузки бюджетов: {errorMessage}</div>
          {onRetry && (
            <Button type="button" className={styles.secondaryButton} onClick={onRetry}>
              Повторить
            </Button>
          )}
        </div>
      </Panel>
    );
  }

  if (!budget) {
    return (
      <Panel title="Бюджеты">
        <div className={styles.emptyState}>Данные бюджета пока не получены.</div>
      </Panel>
    );
  }

  const warningThreshold = budget.warningThresholdPercent;
  const criticalThreshold = budget.criticalThresholdPercent;
  const isUsdBudgetConfigured = budget.monthlyBudgetUsd > 0;
  const isTokenBudgetConfigured = budget.monthlyTokenBudget > 0;
  const sourceLabel = budget.budgetSource === 'configured' ? 'конфигурация' : 'лимит не задан';

  return (
    <Panel
      title="Бюджеты"
      action={
        <Button
          type="button"
          className={styles.linkButton}
          aria-label={showDetails ? 'Скрыть настройки бюджетов' : 'Показать настройки бюджетов'}
          onClick={() => setShowDetails((prev) => !prev)}
        >
          {showDetails ? 'Скрыть' : 'Подробнее'}
        </Button>
      }
    >
      <div className={styles.stack}>
        <div>
          <div className={styles.metricLabel}>Общий бюджет за месяц</div>
          <div className={styles.metricRow}>
            <span>{formatCurrency(budget.usedBudgetUsd)}</span>
            <span>{formatLimit(budget.monthlyBudgetUsd, formatCurrency)}</span>
          </div>
          <ProgressBar
            percent={budget.usagePercent}
            tone={getUsageTone(budget.usagePercent, warningThreshold, criticalThreshold, isUsdBudgetConfigured)}
          />
        </div>

        <div>
          <div className={styles.metricLabel}>Бюджет токенов за месяц</div>
          <div className={styles.metricRow}>
            <span>{formatNumber(budget.usedTokens)}</span>
            <span>{formatLimit(budget.monthlyTokenBudget, formatNumber)}</span>
          </div>
          <ProgressBar
            percent={budget.tokenUsagePercent}
            tone={getUsageTone(budget.tokenUsagePercent, warningThreshold, criticalThreshold, isTokenBudgetConfigured)}
          />
        </div>

        {showDetails ? (
          <div className={styles.metricHint}>
            <span>Источник бюджета: {sourceLabel}</span>
            <span>Порог предупреждения: {formatThreshold(warningThreshold)}</span>
            <span>Порог критичности: {formatThreshold(criticalThreshold)}</span>
          </div>
        ) : null}
      </div>
    </Panel>
  );
};
