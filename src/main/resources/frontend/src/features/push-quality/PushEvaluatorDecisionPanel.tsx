import React, { useEffect, useState } from 'react';
import type {
  PushEvaluatorQualityDecisionV1,
  PushEvaluatorQualityHumanVerdictV1,
  PushEvaluatorQualityRecommendationV1,
} from './pushEvaluatorQualityApiContract.generated';
import {
  formatPushEvaluatorQualityDateTime,
  pushEvaluatorQualityHumanVerdictLabel,
  pushEvaluatorQualityRecommendationLabel,
  pushEvaluatorQualityRecommendationTone,
} from './pushEvaluatorQualityPresentation';
import {
  PushButton,
  PushFeedbackBanner,
  PushField,
  PushSelect,
  PushStatusBadge,
  PushTextarea,
} from './PushQualityPlatformUi';
import styles from './PushEvaluatorDecisionPanel.module.css';

export interface PushEvaluatorDecisionPanelProps {
  recommendation: PushEvaluatorQualityRecommendationV1;
  canDecide: boolean;
  canOverride: boolean;
  pending: boolean;
  error: string;
  committedMessage: string;
  existingDecision?: PushEvaluatorQualityDecisionV1 | null;
  onSubmit: (
    verdict: PushEvaluatorQualityHumanVerdictV1,
    rationale: string,
  ) => void;
}

export const PushEvaluatorDecisionPanel: React.FC<
PushEvaluatorDecisionPanelProps
> = ({
  canDecide,
  canOverride,
  committedMessage,
  error,
  existingDecision = null,
  onSubmit,
  pending,
  recommendation,
}) => {
  const existingApproval = existingDecision?.verdict === 'APPROVE'
    || existingDecision?.verdict === 'OVERRIDE_APPROVE';
  const [verdict, setVerdict] = useState<PushEvaluatorQualityHumanVerdictV1>(
    existingApproval ? 'REVOKE' : 'NEEDS_MORE_EVIDENCE',
  );
  const [rationale, setRationale] = useState('');
  const approvalBlocked = [
    'INCOMPARABLE',
    'LABEL_QUALITY_BLOCKED',
    'TECHNICAL_BLOCKED',
    'INSUFFICIENT_EVIDENCE',
  ].includes(recommendation);
  const actionAvailable = !existingDecision || existingApproval;
  const valid = rationale.trim().length >= 8;

  useEffect(() => {
    setVerdict(existingApproval ? 'REVOKE' : 'NEEDS_MORE_EVIDENCE');
    setRationale('');
  }, [existingApproval, existingDecision?.eventId]);

  return (
    <section className={styles.panel} aria-labelledby="human-decision-title">
      <div className={styles.heading}>
        <div>
          <h2 id="human-decision-title">Решение проверяющего</h2>
          <p>
            Рекомендация системы не становится вердиктом автоматически.
            Решение фиксируется отдельным immutable event.
          </p>
        </div>
        <div className={styles.recommendation}>
          <span>Рекомендация системы</span>
          <PushStatusBadge tone={pushEvaluatorQualityRecommendationTone(recommendation)}>
            {pushEvaluatorQualityRecommendationLabel(recommendation)}
          </PushStatusBadge>
        </div>
      </div>
      {committedMessage && (
        <PushFeedbackBanner intent="success" title="Решение записано">
          {committedMessage}
        </PushFeedbackBanner>
      )}
      {error && (
        <PushFeedbackBanner intent="error" title="Вердикт не сохранён">
          {error} Введённое обоснование сохранено в форме.
        </PushFeedbackBanner>
      )}
      {existingDecision && (
        <dl className={styles.existingDecision} aria-label="Зафиксированный human verdict">
          <div>
            <dt>Вердикт</dt>
            <dd>{pushEvaluatorQualityHumanVerdictLabel(existingDecision.verdict)}</dd>
          </div>
          <div><dt>Actor</dt><dd>{existingDecision.actor}</dd></div>
          <div>
            <dt>Время</dt>
            <dd>{formatPushEvaluatorQualityDateTime(existingDecision.decidedAt)}</dd>
          </div>
          <div className={styles.existingRationale}>
            <dt>Обоснование</dt>
            <dd>{existingDecision.rationale}</dd>
          </div>
        </dl>
      )}
      {approvalBlocked && !existingDecision && (
        <PushFeedbackBanner intent="warning" title="Одобрение недоступно">
          Hard-block recommendation исключает APPROVE и override APPROVE.
          Можно отклонить comparison или запросить дополнительные evidence.
        </PushFeedbackBanner>
      )}
      {actionAvailable ? <div className={styles.form}>
        <PushField label="Вердикт">
          <PushSelect
            value={verdict}
            disabled={!canDecide || pending}
            onChange={(_, data) => setVerdict(
              data.value as PushEvaluatorQualityHumanVerdictV1,
            )}
          >
            {existingApproval ? (
              <option value="REVOKE">Отозвать одобрение</option>
            ) : (
              <>
                {!approvalBlocked && <option value="APPROVE">Одобрить</option>}
                <option value="REJECT">Отклонить</option>
                <option value="NEEDS_MORE_EVIDENCE">Нужно больше данных</option>
                {canOverride && (
                  <>
                    {!approvalBlocked && (
                      <option value="OVERRIDE_APPROVE">Одобрить с override</option>
                    )}
                    <option value="OVERRIDE_REJECT">Отклонить с override</option>
                  </>
                )}
              </>
            )}
          </PushSelect>
        </PushField>
        <PushField
          label="Обоснование"
          required
          hint="Минимум 8 символов. Укажите доказательства и причину решения."
        >
          <PushTextarea
            rows={4}
            resize="vertical"
            value={rationale}
            disabled={!canDecide || pending}
            onChange={(_, data) => setRationale(data.value)}
          />
        </PushField>
        <PushButton
          appearance="primary"
          disabled={!canDecide || pending || !valid}
          onClick={() => onSubmit(verdict, rationale.trim())}
        >
          {pending ? 'Фиксируем решение…' : 'Зафиксировать вердикт'}
        </PushButton>
      </div> : (
        <p className={styles.closedDecision}>
          Вердикт уже зафиксирован immutable event; доступных действий для него нет.
        </p>
      )}
    </section>
  );
};

export default PushEvaluatorDecisionPanel;
