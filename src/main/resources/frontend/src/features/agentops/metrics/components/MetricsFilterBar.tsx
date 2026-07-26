import { useState, type ReactNode } from 'react';
import { Button } from '@fluentui/react-components';
import {
  ArrowReset20Regular,
  ArrowClockwise20Regular,
  Filter20Regular,
} from '@fluentui/react-icons';
import { AppDetailsDrawer } from '../../../../components/fluent/AppDetailsDrawer';
import { AppFilterBar } from '../../../../components/fluent/AppFilterBar';
import styles from './MetricsFluent.module.css';

interface MetricsFilterBarProps {
  children: ReactNode;
  advancedFilters?: ReactNode;
  appliedFilters?: ReactNode;
  resultCount?: number;
  isRefreshing?: boolean;
  applyDisabled?: boolean;
  onApply?: () => void;
  onReset?: () => void;
  onRefresh?: () => void;
  label?: string;
  resultLabel?: string;
  showReset?: boolean;
}

export const MetricsFilterBar = ({
  children,
  advancedFilters,
  appliedFilters,
  resultCount,
  isRefreshing = false,
  applyDisabled = false,
  onApply,
  onReset,
  onRefresh,
  label = 'Фильтры метрик',
  resultLabel = 'метрик',
  showReset = true,
}: MetricsFilterBarProps) => {
  const [advancedOpen, setAdvancedOpen] = useState(false);
  const controls = (
    <div className={styles.filterActions}>
      {advancedFilters ? (
        <Button appearance="secondary" icon={<Filter20Regular />} onClick={() => setAdvancedOpen(true)}>
          Дополнительные фильтры
        </Button>
      ) : null}
      {onReset && showReset ? (
        <Button appearance="subtle" icon={<ArrowReset20Regular />} onClick={onReset}>
          Сбросить
        </Button>
      ) : null}
      {onRefresh ? (
        <Button
          appearance="subtle"
          icon={<ArrowClockwise20Regular />}
          disabled={isRefreshing}
          aria-label={isRefreshing ? 'Обновление данных' : 'Обновить данные'}
          onClick={onRefresh}
        >
          {isRefreshing ? 'Обновляем…' : 'Обновить'}
        </Button>
      ) : null}
      {onApply ? (
        <Button appearance="primary" disabled={applyDisabled} onClick={onApply}>
          Применить
        </Button>
      ) : null}
    </div>
  );

  return (
    <>
      <AppFilterBar
        label={label}
        resultCount={resultCount}
        resultLabel={resultLabel}
        appliedFilters={appliedFilters}
        actions={controls}
      >
        <div className={styles.filterFields}>{children}</div>
      </AppFilterBar>
      {advancedFilters ? (
        <AppDetailsDrawer
          open={advancedOpen}
          onOpenChange={setAdvancedOpen}
          title="Дополнительные фильтры"
          ariaLabel="Дополнительные фильтры метрик"
          size="small"
          actions={(
            <div className={styles.filterActions}>
              {onReset && showReset ? <Button appearance="secondary" onClick={onReset}>Сбросить</Button> : null}
              <Button
                appearance="primary"
                disabled={applyDisabled}
                onClick={() => {
                  onApply?.();
                  if (!applyDisabled) setAdvancedOpen(false);
                }}
              >
                Применить
              </Button>
            </div>
          )}
        >
          <div className={styles.drawerFields}>{advancedFilters}</div>
        </AppDetailsDrawer>
      ) : null}
    </>
  );
};
