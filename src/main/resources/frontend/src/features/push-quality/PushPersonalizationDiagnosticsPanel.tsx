import React from 'react';
import {
  PushButton,
  PushPageState,
  PushSpinner,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import { PushAsyncState, type PushAsyncResource } from './PushAsyncState';
import {
  banditReadinessViewModel,
  incrementalLiftViewModel,
  shuffleTestViewModel,
  type PushPersonalizationDiagnosticViewModel,
} from './pushPersonalizationDiagnosticsViewModel';
import { PushPersonalizationWorkflowStep } from './PushPersonalizationWorkflowStep';
import { pushMachineValueLabel, pushReasonLabel } from './pushQualityLabels';
import type {
  PushBanditReadiness,
  PushIncrementalLiftReport,
  PushOfflinePolicyEvaluationReport,
  PushShuffleTestReport,
} from './types';
import styles from './PushPersonalizationLabWorkspace.module.css';

type Props = {
  experimentId: string;
  incrementalLift: PushAsyncResource<PushIncrementalLiftReport>;
  offlineEnabled: boolean;
  offlinePending: boolean;
  offlineReport: PushOfflinePolicyEvaluationReport | null;
  onEvaluateOffline: () => void;
  readiness: PushAsyncResource<PushBanditReadiness>;
  shuffleTest: PushAsyncResource<PushShuffleTestReport>;
  status: string;
  statusTone: PushStatusTone;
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
  status,
  statusTone,
}) => (
  <PushPersonalizationWorkflowStep
    id="personalization-step-diagnostics"
    number={5}
    title="Причинные метрики и проверка политики"
    description={(
      <>
        Семидневное окно созревания не позволяет принять отсутствие свежего
        результата за ноль. Бандит остаётся неготовым, пока не выполнены все
        ограничения безопасности.
      </>
    )}
    status={status}
    statusTone={statusTone}
    wide
  >
    {!experimentId ? (
      <PushPageState
        kind="empty"
        variant="compact"
        title="Выберите эксперимент"
        description={(
          'После выбора загрузятся готовность бандита, перестановочный тест '
          + 'и инкрементальный эффект.'
        )}
      />
    ) : (
      <>
        <div className={styles.diagnosticsGrid}>
          <PushAsyncState
            className={styles.diagnosticCell}
            label="готовность контекстного бандита"
            resource={readiness}
          >
            {(data) => (
              <DiagnosticValue value={banditReadinessViewModel(data)} />
            )}
          </PushAsyncState>
          <PushAsyncState
            className={styles.diagnosticCell}
            label="перестановочный тест"
            resource={shuffleTest}
          >
            {(data) => (
              <DiagnosticValue value={shuffleTestViewModel(data)} />
            )}
          </PushAsyncState>
          <PushAsyncState
            className={styles.diagnosticCell}
            label="инкрементальный эффект"
            resource={incrementalLift}
          >
            {(data) => (
              <DiagnosticValue value={incrementalLiftViewModel(data)} />
            )}
          </PushAsyncState>
        </div>

        <footer className={styles.stepFooter}>
          <p className={styles.actionHint} id="offline-evaluation-hint">
            {offlineEnabled
              ? 'IPS/SNIPS оценивает выбранную политику только по зрелым '
                + 'решениям с известной вероятностью выбора.'
              : 'Дождитесь загрузки выбранного эксперимента.'}
          </p>
          <div className={styles.actions}>
            <PushButton
              appearance="secondary"
              aria-describedby="offline-evaluation-hint"
              disabled={offlinePending || !offlineEnabled}
              onClick={onEvaluateOffline}
            >
              {offlinePending && (
                <PushSpinner size="tiny" aria-label="Расчёт IPS и SNIPS" />
              )}
              {offlinePending ? 'Рассчитываем IPS/SNIPS…' : 'Рассчитать IPS/SNIPS'}
            </PushButton>
          </div>
        </footer>

        {offlineReport && (
          <section
            className={styles.offlineReport}
            aria-label="Результат офлайн-оценки политики"
            aria-live="polite"
          >
            <div>
              <h3>Результат офлайн-оценки политики</h3>
              <p>
                Покрытие показывает, какая доля зрелых решений пригодна для
                оценки выбранной политики.
              </p>
            </div>
            <dl className={styles.offlineFacts}>
              <div>
                <dt>Статус</dt>
                <dd>{pushMachineValueLabel(offlineReport.status)}</dd>
              </div>
              <div>
                <dt>Зрелые решения</dt>
                <dd>{offlineReport.sampleSize.toLocaleString('ru-RU')}</dd>
              </div>
              <div>
                <dt>Поддерживаемая выборка</dt>
                <dd>
                  {offlineReport.supportedSampleSize.toLocaleString('ru-RU')}
                </dd>
              </div>
              <div>
                <dt>Наблюдаемые результаты</dt>
                <dd>
                  {offlineReport.matchedSampleSize.toLocaleString('ru-RU')}
                </dd>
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
              <ul className={styles.reasonList}>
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
  </PushPersonalizationWorkflowStep>
);
