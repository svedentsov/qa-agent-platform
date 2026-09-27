import { useState, type ReactNode } from 'react';
import { Filter, RefreshCw, RotateCcw } from 'lucide-react';
import { Button, DetailsDrawer } from '../../../../components';
import styles from './MetricsPlatform.module.css';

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
        <Button appearance="secondary" icon={<Filter size={16} />} onClick={() => setAdvancedOpen(true)}>
          Дополнительные фильтры
        </Button>
      ) : null}
      {onReset && showReset ? (
        <Button appearance="subtle" icon={<RotateCcw size={16} />} onClick={onReset}>
          Сбросить
        </Button>
      ) : null}
      {onRefresh ? (
        <Button
          appearance="subtle"
          icon={<RefreshCw size={16} />}
          loading={isRefreshing}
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
      <section className={styles.filterBar} aria-label={label}>
        <header className={styles.filterBarHeader}>
          <div className={styles.filterSummary}>
            <strong>{label}</strong>
            {resultCount !== undefined ? <span>{resultCount.toLocaleString('ru-RU')} {resultLabel}</span> : null}
          </div>
          {controls}
        </header>
        <div className={styles.filterFields}>{children}</div>
        {appliedFilters ? <div className={styles.appliedFilters}>{appliedFilters}</div> : null}
      </section>
      {advancedFilters ? (
        <DetailsDrawer
          open={advancedOpen}
          onOpenChange={setAdvancedOpen}
          modalType="modal"
          title="Дополнительные фильтры"
          width="420px"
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
        </DetailsDrawer>
      ) : null}
    </>
  );
};
