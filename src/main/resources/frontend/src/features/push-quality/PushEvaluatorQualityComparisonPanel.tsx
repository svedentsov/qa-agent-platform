import React from 'react';
import type {
  PushEvaluatorQualityBaselineModeV1,
  PushEvaluatorQualityComparisonPurposeV1,
  PushEvaluatorQualityDetailV1,
  PushEvaluatorQualityPreflightV1,
} from './pushEvaluatorQualityApiContract.generated';
import {
  PushButton,
  PushFeedbackBanner,
  PushField,
  PushSelect,
  PushStatusBadge,
} from './PushQualityPlatformUi';
import styles from './PushEvaluatorQualityComparisonPanel.module.css';
import {
  pushEvaluatorQualityEvidenceSourceLabel,
  pushEvaluatorQualityOracleAuthorityLabel,
  pushEvaluatorQualityReasonLabel,
} from './pushEvaluatorQualityPresentation';

export interface PushEvaluatorQualityComparisonPanelProps {
  detail: PushEvaluatorQualityDetailV1;
  baselineMode: PushEvaluatorQualityBaselineModeV1;
  baselineSelectorId: string;
  purpose: PushEvaluatorQualityComparisonPurposeV1;
  candidateVersionId: string;
  policyVersionId: string;
  preflight: PushEvaluatorQualityPreflightV1 | null;
  preflightPending: boolean;
  preflightError: string;
  createPending: boolean;
  createError: string;
  onBaselineChange: (
    mode: PushEvaluatorQualityBaselineModeV1,
    selectorId: string,
  ) => void;
  onCandidateVersionChange: (value: string) => void;
  onPurposeChange: (value: PushEvaluatorQualityComparisonPurposeV1) => void;
  onPolicyVersionChange: (value: string) => void;
  onPreflight: () => void;
  onCreate: () => void;
}

const compactId = (value: string): string => value.slice(0, 8);

export const PushEvaluatorQualityComparisonPanel: React.FC<
PushEvaluatorQualityComparisonPanelProps
> = ({
  baselineMode,
  baselineSelectorId,
  candidateVersionId,
  createError,
  createPending,
  detail,
  onBaselineChange,
  onCandidateVersionChange,
  onCreate,
  onPolicyVersionChange,
  onPurposeChange,
  onPreflight,
  policyVersionId,
  preflight,
  preflightError,
  preflightPending,
  purpose,
}) => {
  const selectedBaseline = detail.baselineOptions.find(option => (
    option.mode === baselineMode && option.selectorId === baselineSelectorId
  )) ?? detail.baselineOptions.find(option => option.mode === baselineMode);
  const savedVersionBaseline = selectedBaseline?.mode === 'SAVED_VERSION';
  return (
  <aside className={styles.panel} aria-labelledby="comparison-builder-title">
    <header>
      <h2 id="comparison-builder-title">Новое сравнение</h2>
      <p>
        Сначала проверьте точные версии, обе версии доказательств и ожидаемые
        ресурсы. Запуск начинается только по отдельной команде.
      </p>
    </header>
    <div className={styles.form}>
      <PushField label="Назначение">
        <PushSelect
          value={purpose}
          onChange={(_, data) => onPurposeChange(
            data.value as PushEvaluatorQualityComparisonPurposeV1,
          )}
        >
          <option value="APPROVAL">Сравнение для решения о выпуске</option>
          <option value="EXPLORATORY">Исследовательская гипотеза</option>
        </PushSelect>
      </PushField>
      <PushField label="Базовая версия">
        <PushSelect
          value={selectedBaseline
            ? `${selectedBaseline.mode}:${selectedBaseline.selectorId}` : ''}
          onChange={(_, data) => {
            const option = detail.baselineOptions.find(candidate => (
              `${candidate.mode}:${candidate.selectorId}` === data.value
            ));
            if (option) onBaselineChange(option.mode, option.selectorId);
          }}
        >
          {detail.baselineOptions.map(option => (
            <option
              key={`${option.mode}:${option.selectorId}`}
              value={`${option.mode}:${option.selectorId}`}
            >
              {option.label}
              {option.replayRequired ? ' · нужен повтор запуска' : ''}
            </option>
          ))}
        </PushSelect>
      </PushField>
      {selectedBaseline?.replayRequired && (
        <PushFeedbackBanner
          intent="warning"
          title={savedVersionBaseline
            ? purpose === 'APPROVAL'
              ? 'Сохранённая версия — только для исследования'
              : 'Обе версии будут запущены на общих данных'
            : purpose === 'APPROVAL'
              ? 'Нужен повтор запуска для решения о выпуске'
              : 'Ручной запуск — только гипотеза'}
        >
          {savedVersionBaseline
            ? purpose === 'APPROVAL'
              ? 'Выберите «Исследовательская гипотеза». Произвольная сохранённая версия не становится одобренной базовой версией.'
              : 'Базовая и проверяемая версии выполняются заново на одних эталонных и рабочих данных. Результат не меняет одобренную базовую версию.'
            : purpose === 'APPROVAL'
              ? 'Предварительная проверка подготовит повтор базовой и проверяемой версий на одних эталонных и рабочих данных. Исходный операционный запуск не станет доказательством для выпуска.'
              : 'Исследовательское сравнение не меняет одобренную базовую версию. Для принятия решения выберите назначение «Сравнение для решения о выпуске» и выполните предварительную проверку.'}
        </PushFeedbackBanner>
      )}
      <PushField label="Кандидат">
        <PushSelect
          value={candidateVersionId}
          onChange={(_, data) => onCandidateVersionChange(data.value)}
        >
          {detail.candidateOptions.map(option => (
            <option key={option.versionId} value={option.versionId}>
              {option.label}
            </option>
          ))}
        </PushSelect>
      </PushField>
      <PushField label="Политика">
        <PushSelect
          value={policyVersionId}
          onChange={(_, data) => onPolicyVersionChange(data.value)}
        >
          {detail.policyOptions.map(option => (
            <option key={option.policyVersionId} value={option.policyVersionId}>
              {option.label}
            </option>
          ))}
        </PushSelect>
      </PushField>
      <PushButton
        appearance="secondary"
        disabled={preflightPending || !candidateVersionId || !policyVersionId}
        onClick={onPreflight}
      >
        {preflightPending ? 'Проверяем…' : 'Выполнить предварительную проверку'}
      </PushButton>
    </div>

    {preflightError && (
      <PushFeedbackBanner intent="error" title="Предварительная проверка не выполнена">
        {preflightError}
      </PushFeedbackBanner>
    )}

    {preflight && (
      <section className={styles.preflight} aria-labelledby="preflight-result-title">
        <div className={styles.preflightHeading}>
          <h3 id="preflight-result-title">Результат предварительной проверки</h3>
          <PushStatusBadge tone={preflight.eligible ? 'success' : 'danger'}>
            {preflight.eligible ? 'Можно запускать' : 'Запуск заблокирован'}
          </PushStatusBadge>
        </div>
        <dl className={styles.lineage}>
          <div>
            <dt>Базовая версия</dt>
            <dd>{preflight.baseline?.label ?? 'Отсутствует'}</dd>
          </div>
          <div>
            <dt>Кандидат</dt>
            <dd>{preflight.candidate.label}</dd>
          </div>
          <div>
            <dt>Политика</dt>
            <dd>{preflight.policy.label}</dd>
          </div>
          {preflight.evidence.map(evidence => (
            <div key={evidence.source}>
              <dt>{pushEvaluatorQualityEvidenceSourceLabel(evidence.source)} · версия</dt>
              <dd>
                <code>{compactId(evidence.revisionId)}</code>
                {' · '}{evidence.labeledCount}/{evidence.targetCount} размечено
                {' · '}{pushEvaluatorQualityOracleAuthorityLabel(
                  evidence.oracleAuthorityModel,
                )}
              </dd>
            </div>
          ))}
          <div>
            <dt>Ожидаемые запуски</dt>
            <dd>{preflight.estimatedRuns}</dd>
          </div>
          <div>
            <dt>Ожидаемые токены</dt>
            <dd>{new Intl.NumberFormat('ru-RU').format(preflight.estimatedTokens)}</dd>
          </div>
        </dl>
        {preflight.reasonCodes.length > 0 && (
          <ul className={styles.reasons} aria-label="Причины результата предварительной проверки">
            {preflight.reasonCodes.map(reason => (
              <li key={reason} title={reason}>{pushEvaluatorQualityReasonLabel(reason)}</li>
            ))}
          </ul>
        )}
        {createError && (
          <PushFeedbackBanner intent="error" title="Сравнение не создано">
            {createError}
          </PushFeedbackBanner>
        )}
        <PushButton
          appearance="primary"
          disabled={!preflight.eligible || createPending}
          onClick={onCreate}
        >
          {createPending ? 'Создаём сравнение…' : 'Создать сравнение'}
        </PushButton>
        <p className={styles.mutationNote}>
          Изменение URL, кнопки «Назад» и «Вперёд» и обновление страницы не запускают работу.
        </p>
      </section>
    )}
  </aside>
  );
};

export default PushEvaluatorQualityComparisonPanel;
