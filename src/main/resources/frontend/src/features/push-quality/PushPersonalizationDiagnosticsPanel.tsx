import { Button } from '@fluentui/react-components';
import React from 'react';
import { PushAsyncState, type PushAsyncResource } from './PushAsyncState';
import {
  banditReadinessViewModel,
  incrementalLiftViewModel,
  shuffleTestViewModel,
  type PushPersonalizationDiagnosticViewModel,
} from './pushPersonalizationDiagnosticsViewModel';
import { pushMachineValueLabel, pushReasonLabel } from './pushQualityLabels';
import type {
  PushBanditReadiness,
  PushIncrementalLiftReport,
  PushOfflinePolicyEvaluationReport,
  PushShuffleTestReport,
} from './types';
import styles from './PushQualityPage.module.css';

type Props = {
  experimentId: string;
  incrementalLift: PushAsyncResource<PushIncrementalLiftReport>;
  offlineEnabled: boolean;
  offlinePending: boolean;
  offlineReport: PushOfflinePolicyEvaluationReport | null;
  onEvaluateOffline: () => void;
  readiness: PushAsyncResource<PushBanditReadiness>;
  shuffleTest: PushAsyncResource<PushShuffleTestReport>;
};

const DiagnosticValue: React.FC<{
  value: PushPersonalizationDiagnosticViewModel;
}> = ({ value }) => (
  <>
    <span>{value.title}</span>
    <strong>{value.status}</strong>
    <small>{value.detail}</small>
  </>
);

export const PushPersonalizationDiagnosticsPanel: React.FC<Props> = ({
  experimentId,
  incrementalLift,
  offlineEnabled,
  offlinePending,
  offlineReport,
  onEvaluateOffline,
  readiness,
  shuffleTest,
}) => (
  <section
    aria-labelledby="push-personalization-diagnostics-title"
    className={`${styles.card} ${styles.workflowWide}`}
  >
    <div className={styles.sectionHeading}>
      <div>
        <h2 id="push-personalization-diagnostics-title">
          5. Причинные метрики и проверка политики
        </h2>
        <p>
          Семидневное окно созревания не позволяет принять отсутствие свежего
          результата за ноль. Бандит остаётся неготовым до выполнения всех
          ограничений безопасности.
        </p>
      </div>
    </div>
    {!experimentId && <p>Выберите эксперимент.</p>}
    {experimentId && (
      <>
        <div className={styles.formGrid}>
          <PushAsyncState
            className={styles.field}
            label="готовность контекстного бандита"
            resource={readiness}
          >
            {(data) => (
              <DiagnosticValue value={banditReadinessViewModel(data)} />
            )}
          </PushAsyncState>
          <PushAsyncState
            className={styles.field}
            label="перестановочный тест"
            resource={shuffleTest}
          >
            {(data) => (
              <DiagnosticValue value={shuffleTestViewModel(data)} />
            )}
          </PushAsyncState>
          <PushAsyncState
            className={styles.field}
            label="инкрементальный эффект"
            resource={incrementalLift}
          >
            {(data) => (
              <DiagnosticValue value={incrementalLiftViewModel(data)} />
            )}
          </PushAsyncState>
        </div>
        <div className={styles.actions}>
          <Button
            appearance="secondary"
            disabled={offlinePending || !offlineEnabled}
            onClick={onEvaluateOffline}
          >
            Рассчитать IPS/SNIPS
          </Button>
        </div>
        {offlineReport && (
          <section aria-label="Результат офлайн-оценки политики">
            <h3>Результат офлайн-оценки политики</h3>
            <dl className={styles.metricSnapshotMeta}>
              <div>
                <dt>Статус</dt>
                <dd>{pushMachineValueLabel(offlineReport.status)}</dd>
              </div>
              <div>
                <dt>Зрелые решения</dt>
                <dd>{offlineReport.sampleSize}</dd>
              </div>
              <div>
                <dt>Поддерживаемая выборка</dt>
                <dd>{offlineReport.supportedSampleSize}</dd>
              </div>
              <div>
                <dt>Наблюдаемые результаты</dt>
                <dd>{offlineReport.matchedSampleSize}</dd>
              </div>
              <div>
                <dt>Покрытие политикой</dt>
                <dd>
                  {(offlineReport.supportCoverage * 100).toLocaleString(
                    'ru-RU',
                    { maximumFractionDigits: 2 },
                  )}%
                </dd>
              </div>
              <div>
                <dt>Покрытие результатами</dt>
                <dd>
                  {(offlineReport.outcomeCoverage * 100).toLocaleString(
                    'ru-RU',
                    { maximumFractionDigits: 2 },
                  )}%
                </dd>
              </div>
              <div>
                <dt>Оценка IPS</dt>
                <dd>{offlineReport.ipsEstimate ?? 'Нет данных'}</dd>
              </div>
              <div>
                <dt>Оценка SNIPS</dt>
                <dd>{offlineReport.snipsEstimate ?? 'Нет данных'}</dd>
              </div>
            </dl>
            {offlineReport.reasonCodes.length > 0 && (
              <ul>
                {offlineReport.reasonCodes.map((code) => (
                  <li key={code}>
                    {pushReasonLabel(code)} <code>{code}</code>
                  </li>
                ))}
              </ul>
            )}
          </section>
        )}
      </>
    )}
  </section>
);
