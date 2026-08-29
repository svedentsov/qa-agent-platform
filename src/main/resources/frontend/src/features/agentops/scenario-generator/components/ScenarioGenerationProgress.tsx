import { Loader2, RadioTower } from 'lucide-react';
import { cspClassName } from '../../../../security/cspDynamicStyles';
import { ScenarioGenerationProgress as Progress } from '../types';
import styles from '../styles/ScenarioGeneratorPage.module.css';

interface ScenarioGenerationProgressProps {
  progress?: Progress;
  streamStatus: 'idle' | 'live' | 'fallback' | 'reconnect';
  onCancel?: () => void;
  onRetry?: () => void;
  cancelling?: boolean;
  retrying?: boolean;
}

export function ScenarioGenerationProgress({
  progress,
  streamStatus,
  onCancel,
  onRetry,
  cancelling,
  retrying,
}: ScenarioGenerationProgressProps) {
  if (!progress || progress.status === 'completed') {
    return null;
  }

  const value = Math.max(0, Math.min(100, progress.progressPercent ?? 0));
  const terminal = ['failed', 'cancelled', 'dry_run'].includes(progress.status);
  const running = !terminal;

  return (
    <aside className={styles.progressBanner} aria-live="polite">
      <div className={styles.progressHeader}>
        <span>
          <Loader2 size={16} className={running ? styles.spin : undefined} />
          {progress.currentStep ?? 'Генерация сценариев'}
        </span>
        <span className={styles.liveState}>
          <RadioTower size={14} />
          {running ? (streamStatus === 'live' ? 'Онлайн' : 'Опрос') : statusLabel(progress.status)}
        </span>
      </div>
      <div className={styles.progressTrack}>
        <i className={cspClassName({ width: `${value}%` })} />
      </div>
      <div className={styles.progressMeta}>
        <span>{value}%</span>
        <span>{progress.createdScenarioCount} из {progress.estimatedTotalScenarioCount}</span>
        {typeof progress.estimatedCostUsd === 'number' && <span>≈ ${progress.estimatedCostUsd.toFixed(2)}</span>}
        <span>{progress.message}</span>
      </div>
      <div className={styles.progressActions}>
        {running && onCancel && (
          <button type="button" onClick={onCancel} disabled={cancelling}>
            {cancelling ? 'Отмена...' : 'Отменить'}
          </button>
        )}
        {terminal && progress.status !== 'dry_run' && onRetry && (
          <button type="button" onClick={onRetry} disabled={retrying}>
            {retrying ? 'Повтор...' : 'Повторить'}
          </button>
        )}
      </div>
    </aside>
  );
}

function statusLabel(status: string) {
  const labels: Record<string, string> = {
    failed: 'Ошибка',
    cancelled: 'Отменено',
    dry_run: 'Пробная проверка',
  };
  return labels[status] ?? status;
}
