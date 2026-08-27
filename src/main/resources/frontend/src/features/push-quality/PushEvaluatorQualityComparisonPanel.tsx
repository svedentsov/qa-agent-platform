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
  return (
  <aside className={styles.panel} aria-labelledby="comparison-builder-title">
    <header>
      <h2 id="comparison-builder-title">Новое сравнение</h2>
      <p>
        Сначала проверьте точные версии, обе ревизии evidence и ожидаемые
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
          <option value="APPROVAL">Approval-grade comparison</option>
          <option value="EXPLORATORY">Exploratory hypothesis</option>
        </PushSelect>
      </PushField>
      <PushField label="Baseline">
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
              {option.replayRequired ? ' · нужен replay' : ''}
            </option>
          ))}
        </PushSelect>
      </PushField>
      {selectedBaseline?.replayRequired && (
        <PushFeedbackBanner
          intent="warning"
          title={purpose === 'APPROVAL'
            ? 'Нужен approval replay'
            : 'Manual run — только гипотеза'}
        >
          {purpose === 'APPROVAL'
            ? 'Preflight подготовит replay baseline и candidate на одних Golden и Production revision. Исходный operational run не станет approval evidence.'
            : 'Exploratory comparison не меняет approved baseline. Для решения переключите назначение на Approval-grade comparison и выполните replay preflight.'}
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
      <PushField label="Policy">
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
        {preflightPending ? 'Проверяем…' : 'Выполнить preflight'}
      </PushButton>
    </div>

    {preflightError && (
      <PushFeedbackBanner intent="error" title="Preflight не выполнен">
        {preflightError}
      </PushFeedbackBanner>
    )}

    {preflight && (
      <section className={styles.preflight} aria-labelledby="preflight-result-title">
        <div className={styles.preflightHeading}>
          <h3 id="preflight-result-title">Результат preflight</h3>
          <PushStatusBadge tone={preflight.eligible ? 'success' : 'danger'}>
            {preflight.eligible ? 'Можно запускать' : 'Запуск заблокирован'}
          </PushStatusBadge>
        </div>
        <dl className={styles.lineage}>
          <div>
            <dt>Baseline</dt>
            <dd>{preflight.baseline?.label ?? 'Отсутствует'}</dd>
          </div>
          <div>
            <dt>Кандидат</dt>
            <dd>{preflight.candidate.label}</dd>
          </div>
          <div>
            <dt>Policy</dt>
            <dd>{preflight.policy.label}</dd>
          </div>
          {preflight.evidence.map(evidence => (
            <div key={evidence.source}>
              <dt>{evidence.source === 'GOLDEN' ? 'Golden revision' : 'Production revision'}</dt>
              <dd>
                <code>{compactId(evidence.revisionId)}</code>
                {' · '}{evidence.labeledCount}/{evidence.targetCount} labels
              </dd>
            </div>
          ))}
          <div>
            <dt>Ожидаемые запуски</dt>
            <dd>{preflight.estimatedRuns}</dd>
          </div>
          <div>
            <dt>Ожидаемые tokens</dt>
            <dd>{new Intl.NumberFormat('ru-RU').format(preflight.estimatedTokens)}</dd>
          </div>
        </dl>
        {preflight.reasonCodes.length > 0 && (
          <ul className={styles.reasons} aria-label="Причины preflight">
            {preflight.reasonCodes.map(reason => <li key={reason}>{reason}</li>)}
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
          {createPending ? 'Создаём comparison…' : 'Создать comparison'}
        </PushButton>
        <p className={styles.mutationNote}>
          Изменение URL, Back, Forward и refresh не запускают работу.
        </p>
      </section>
    )}
  </aside>
  );
};

export default PushEvaluatorQualityComparisonPanel;
