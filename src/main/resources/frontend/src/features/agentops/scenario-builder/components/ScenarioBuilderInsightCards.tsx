import type {
  ScenarioBuilderQualityGateExplanation,
  ScenarioBuilderRunHistoryItem,
  ScenarioBuilderSimulationResponse,
} from '../types';
import styles from '../styles/ScenarioBuilderPage.module.css';

const PreviewRow = ({ label, value }: { label: string; value: string }) => (
  <div className={styles.previewRow}>
    <span>{label}</span>
    <strong>{value}</strong>
  </div>
);

export const ScenarioBuilderQualityGateCard = ({
  qualityGate,
  statusLabel,
  attention,
}: {
  qualityGate?: ScenarioBuilderQualityGateExplanation | null;
  statusLabel: (status?: string | null) => string;
  attention: boolean;
}) => (
  <div className={`${styles.card} ${styles.railCard}`}>
    <div className={styles.railHeader}>
      <h2>{qualityGate?.title ?? 'Контроль качества'}</h2>
      <span className={attention ? styles.statusPending : styles.statusReady}>
        {statusLabel(qualityGate?.status)}
      </span>
    </div>
    <p className={styles.emptyRailText}>{qualityGate?.summary ?? 'Контроль качества будет рассчитан после первого прогона.'}</p>
    {qualityGate?.reasons?.length ? (
      <ul className={styles.compactList}>
        {qualityGate.reasons.slice(0, 3).map((item) => <li key={item}>{item}</li>)}
      </ul>
    ) : null}
    {qualityGate?.nextActions?.length ? (
      <div className={styles.previewRows}>
        <PreviewRow label="Следующее действие" value={qualityGate.nextActions[0]} />
      </div>
    ) : null}
  </div>
);

export const ScenarioBuilderSimulationCard = ({
  simulation,
}: {
  simulation?: ScenarioBuilderSimulationResponse;
}) => {
  const blockers = simulation?.blockingReasons ?? [];
  const warnings = simulation?.warnings ?? [];
  return (
    <div className={`${styles.card} ${styles.railCard}`}>
      <div className={styles.railHeader}>
        <h2>Симуляция запуска</h2>
        <span className={simulation?.launchReady ? styles.statusReady : styles.statusPending}>
          {simulation?.launchReady ? 'Готово' : 'Есть блокеры'}
        </span>
      </div>
      <div className={styles.previewRows}>
        <PreviewRow label="План шагов" value={`${simulation?.plannedSteps?.length ?? 0}`} />
        <PreviewRow label="Блокеры" value={`${blockers.length}`} />
        <PreviewRow label="Предупреждения" value={`${warnings.length}`} />
      </div>
      {blockers.length > 0 ? (
        <ul className={styles.compactList}>
          {blockers.slice(0, 3).map((item) => <li key={item}>{item}</li>)}
        </ul>
      ) : (
        <p className={styles.emptyRailText}>Предварительная проверка не нашла блокирующих условий.</p>
      )}
    </div>
  );
};

export const ScenarioBuilderRunHistoryCard = ({
  history,
  formatNumber,
  statusLabel,
}: {
  history: ScenarioBuilderRunHistoryItem[];
  formatNumber: (value?: number | null, digits?: number) => string;
  statusLabel: (status?: string | null) => string;
}) => (
  <div className={`${styles.card} ${styles.railCard}`}>
    <div className={styles.railHeader}>
      <h2>История прогонов</h2>
      <span className={styles.muted}>{history.length}</span>
    </div>
    {history.length > 0 ? (
      <div className={styles.previewRows}>
        {history.slice(0, 4).map((run) => (
          <PreviewRow
            key={run.runId}
            label={run.label ?? run.runId.slice(0, 8)}
            value={`${formatNumber(run.score, 2)} · ${statusLabel(run.status)}`}
          />
        ))}
      </div>
    ) : (
      <p className={styles.emptyRailText}>История появится после первых запусков сценария.</p>
    )}
  </div>
);
