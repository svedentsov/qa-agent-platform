import React from 'react';
import { BudgetDto } from '../../types';
import { formatCurrency, formatNumber } from '../../utils/formatters';
import { ProgressBar } from '../atoms/ProgressBar';
import { Panel } from '../molecules/Panel';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface BudgetCardProps {
  budget: BudgetDto;
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
}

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
            <button type="button" className={styles.secondaryButton} onClick={onRetry}>
              Повторить
            </button>
          )}
        </div>
      </Panel>
    );
  }

  return (
    <Panel
      title="Бюджеты"
      action={
        <button
          type="button"
          className={styles.linkButton}
          aria-label={showDetails ? 'Скрыть настройки бюджетов' : 'Настроить бюджеты'}
          onClick={() => setShowDetails((prev) => !prev)}
        >
          {showDetails ? 'Скрыть' : 'Настроить'}
        </button>
      }
    >
      <div className={styles.stack}>
        <div>
          <div className={styles.metricLabel}>Общий бюджет (месяц)</div>
          <div className={styles.metricRow}>
            <span>{formatCurrency(budget.usedBudgetUsd)}</span>
            <span>{formatCurrency(budget.monthlyBudgetUsd)}</span>
          </div>
          <ProgressBar percent={budget.usagePercent} tone={budget.usagePercent > 85 ? 'warning' : 'success'} />
        </div>

        <div>
          <div className={styles.metricLabel}>Бюджет токенов (месяц)</div>
          <div className={styles.metricRow}>
            <span>{formatNumber(budget.usedTokens)}</span>
            <span>{formatNumber(budget.monthlyTokenBudget)}</span>
          </div>
          <ProgressBar percent={budget.tokenUsagePercent} tone={budget.tokenUsagePercent > 85 ? 'warning' : 'success'} />
        </div>

        {showDetails ? (
          <div className={styles.metricHint}>
            <span>Порог предупреждения: 85%</span>
            <span>Порог критичности: 95%</span>
          </div>
        ) : null}
      </div>
    </Panel>
  );
};
