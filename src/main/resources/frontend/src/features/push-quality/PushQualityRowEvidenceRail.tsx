import React from 'react';
import { ChevronRight } from 'lucide-react';
import {
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import { formatPushScore } from './pushQualityFormatting';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  pushMachineValueLabel,
} from './pushQualityLabels';
import {
  formatV2Date,
  type V2EvaluatorResult,
  type V2VerdictPresentation,
} from './pushQualityRowV2Presentation';
import type { PushEvaluatorRow, PushRowDetail } from './types';
import styles from './PushQualityRowNextPage.module.css';

const EVALUATOR_INPUT_PRESENTATION = [
  ['TITLE', PUSH_QUALITY_COLUMN_LABELS.pushTitle],
  ['DESCRIPTION', PUSH_QUALITY_COLUMN_LABELS.pushText],
  ['INSIGHT_TITLE', PUSH_QUALITY_COLUMN_LABELS.insightTitle],
  ['INSIGHT_DESCRIPTION', PUSH_QUALITY_COLUMN_LABELS.insightDescription],
  ['CAMPAIGN_CONTEXT', 'Контекст кампании'],
  ['PROJECT_REFERENCE', 'Справочник проекта'],
] as const;

type DecisionRailOverflow = {
  hasOverflow: boolean;
  atEnd: boolean;
};

type SubjectRedundancy = {
  candidateCount: number;
  effectiveVariantCount: number | null;
  findingCodes: string[];
};

export type PushQualityRowEvidenceRailProps = {
  detail?: PushRowDetail;
  verdict: V2VerdictPresentation | null;
  activeEvaluatorRow: PushEvaluatorRow | null;
  activeEvaluatorRowWithoutEvaluation: boolean;
  selectedResult: V2EvaluatorResult | null;
  subjectRedundancy: SubjectRedundancy;
  evaluatorInputDeclarationLoading: boolean;
  evaluatorInputDeclarationUnavailable: boolean;
  declaredEvaluatorInputs: ReadonlySet<string>;
  detailLoadError: boolean;
  railRef: React.Ref<HTMLElement>;
  overflow: DecisionRailOverflow;
  onOverflowChange: () => void;
};

export const PushQualityRowEvidenceRail: React.FC<
  PushQualityRowEvidenceRailProps
> = ({
  detail,
  verdict,
  activeEvaluatorRow,
  activeEvaluatorRowWithoutEvaluation,
  selectedResult,
  subjectRedundancy,
  evaluatorInputDeclarationLoading,
  evaluatorInputDeclarationUnavailable,
  declaredEvaluatorInputs,
  detailLoadError,
  railRef,
  overflow,
  onOverflowChange,
}) => (
  <div
    className={styles.decisionRailViewport}
    data-has-overflow={overflow.hasOverflow ? 'true' : 'false'}
    data-at-end={overflow.atEnd ? 'true' : 'false'}
    data-push-row-decision-rail-viewport="true"
  >
    {detail && verdict ? (
      <aside
        ref={railRef}
        className={styles.decisionRail}
        aria-label="Итог и сообщение"
        data-push-row-decision-rail="true"
        onScroll={onOverflowChange}
        tabIndex={overflow.hasOverflow ? 0 : undefined}
      >
        <section
          className={styles.verdictPanel}
          data-compact={verdict.tone === 'compliant' ? 'true' : 'false'}
          data-push-row-rail-section="score"
          data-tone={verdict.tone}
        >
          <div className={styles.verdictScore}>
            <span>Балл качества</span>
            <strong>
              {formatPushScore(detail.qualityScore)}<small>/100</small>
            </strong>
          </div>
          <h2>{verdict.title}</h2>
          <p>{verdict.summary}</p>
          {verdict.tone !== 'compliant' && (
            <strong className={styles.nextStep}>{verdict.nextStep}</strong>
          )}
        </section>

        <section
          className={styles.sourcePane}
          id="push-row-next-source"
          aria-labelledby="push-row-next-source-title"
          data-push-row-rail-section="message"
        >
          <div className={styles.paneHeading}>
            <h2 id="push-row-next-source-title">Сообщение</h2>
            <span>Строка {detail.rowNumber}</span>
          </div>
          {detail.content ? (
            <div className={styles.messageContent}>
              <section className={styles.messageBlock}>
                <span>Что проверяем</span>
                <strong>{detail.content.title || 'Без заголовка'}</strong>
                <p>{detail.content.description || 'Без текста'}</p>
              </section>
              <section className={styles.messageBlock}>
                <span>На основании чего</span>
                {detail.content.insightTitle
                  || detail.content.insightDescription ? (
                    <>
                      <strong>{detail.content.insightTitle || 'Без заголовка insight'}</strong>
                      <p>{detail.content.insightDescription || 'Без описания insight'}</p>
                    </>
                  ) : (
                    <p className={styles.emptyCopy}>
                      Insight недоступен. Зависимые проверки не вызывают LLM.
                    </p>
                  )}
              </section>
              {subjectRedundancy.candidateCount > 1 && (
                <section className={styles.messageBlock}>
                  <span>Вариативность для пользователя</span>
                  <strong>
                    {subjectRedundancy.candidateCount} в файле · {' '}
                    {subjectRedundancy.effectiveVariantCount == null
                      ? 'расчёт выполняется'
                      : `${subjectRedundancy.effectiveVariantCount
                        .toLocaleString('ru-RU', {
                          maximumFractionDigits: 2,
                        })} эффективных`}
                  </strong>
                  {subjectRedundancy.findingCodes.length > 0 ? (
                    <ul className={styles.subjectFindingList}>
                      {subjectRedundancy.findingCodes.map(code => (
                        <li key={code}>
                          {code === 'USER_PUSH_NEAR_DUPLICATE'
                            ? 'Есть семантически близкие варианты.'
                            : code === 'USER_EFFECTIVE_VARIANT_COUNT_LOW'
                              ? 'Эффективных вариантов меньше минимума профиля.'
                              : pushMachineValueLabel(code)}
                        </li>
                      ))}
                    </ul>
                  ) : (
                    <p>Семантическая избыточность не обнаружена.</p>
                  )}
                </section>
              )}
            </div>
          ) : (
            <p className={styles.emptyCopy}>Содержимое недоступно.</p>
          )}
          <details
            className={styles.sourceFactsDisclosure}
            onToggle={onOverflowChange}
          >
            <summary aria-label="Метаданные, 3 параметра">
              <span>
                Метаданные <small aria-hidden="true">· 3</small>
              </span>
              <ChevronRight aria-hidden="true" size={16} strokeWidth={1.75} />
            </summary>
            <dl className={styles.sourceFacts}>
              <div><dt>Пользователь</dt><dd>{detail.id || 'Не указан'}</dd></div>
              <div><dt>Версия строки</dt><dd>{detail.rowVersion}</dd></div>
              <div><dt>Проверено</dt><dd>{formatV2Date(detail.lineage.evaluatedAt)}</dd></div>
            </dl>
          </details>
          {selectedResult && (
            <section
              className={`${styles.inputDisclosure} ${styles.inputDisclosureRail}`}
              aria-label="Использованные входы"
              data-push-row-rail-section="inputs"
            >
              <div className={styles.inputDisclosureHeading}>
                <strong>Использованные входы</strong>
                <span>
                  Точная декларация проверки · v
                  {selectedResult.evaluatorVersion}
                </span>
              </div>
              {evaluatorInputDeclarationLoading ? (
                <PushSpinner size="tiny" label="Загружаем декларацию входов" />
              ) : evaluatorInputDeclarationUnavailable ? (
                <PushFeedbackBanner intent="warning">
                  <PushFeedbackBody>
                    Точная декларация входов этой версии недоступна.
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              ) : (
                <ul className={styles.inputDisclosureList}>
                  {EVALUATOR_INPUT_PRESENTATION.map(([source, label]) => {
                    const used = declaredEvaluatorInputs.has(source);
                    return (
                      <li key={source} data-used={used}>
                        <span aria-hidden="true">{used ? '✓' : '—'}</span>
                        <span>{label}</span>
                        <small>{used ? 'используется' : 'не используется'}</small>
                      </li>
                    );
                  })}
                </ul>
              )}
              <p className={styles.identityExclusion}>
                <span aria-hidden="true">—</span>
                ID пользователя и внутренний идентификатор группы не передаются в модель.
              </p>
            </section>
          )}
        </section>
      </aside>
    ) : activeEvaluatorRowWithoutEvaluation && activeEvaluatorRow ? (
      <aside
        ref={railRef}
        className={styles.decisionRail}
        aria-label="Сообщение и статус проверки"
        data-push-row-decision-rail="true"
        onScroll={onOverflowChange}
        tabIndex={overflow.hasOverflow ? 0 : undefined}
      >
        <section
          className={styles.sourcePane}
          id="push-row-next-source"
          aria-labelledby="push-row-next-source-title"
          data-push-row-rail-section="message"
        >
          <div className={styles.paneHeading}>
            <h2 id="push-row-next-source-title">Проверка не выполнена</h2>
            <span>Строка {activeEvaluatorRow.rowNumber}</span>
          </div>
          <PushFeedbackBanner intent="info">
            <PushFeedbackBody>
              Для этой строки ещё нет результата выбранной проверки.
            </PushFeedbackBody>
          </PushFeedbackBanner>
          {activeEvaluatorRow.content ? (
            <div className={styles.messageContent}>
              <section className={styles.messageBlock}>
                <span>Что проверяем</span>
                <strong>
                  {activeEvaluatorRow.content.title || 'Без заголовка'}
                </strong>
                <p>
                  {activeEvaluatorRow.content.description || 'Без текста'}
                </p>
              </section>
              <section className={styles.messageBlock}>
                <span>На основании чего</span>
                {activeEvaluatorRow.content.insightTitle
                  || activeEvaluatorRow.content.insightDescription ? (
                    <>
                      <strong>
                        {activeEvaluatorRow.content.insightTitle
                          || 'Без заголовка insight'}
                      </strong>
                      <p>
                        {activeEvaluatorRow.content.insightDescription
                          || 'Без описания insight'}
                      </p>
                    </>
                  ) : (
                    <p className={styles.emptyCopy}>Insight недоступен.</p>
                  )}
              </section>
            </div>
          ) : (
            <p className={styles.emptyCopy}>Содержимое недоступно.</p>
          )}
        </section>
      </aside>
    ) : activeEvaluatorRow ? (
      <aside
        ref={railRef}
        className={styles.decisionRail}
        aria-label="Загрузка информации о проверке"
        data-push-row-decision-rail="true"
      >
        <section
          className={styles.sourcePane}
          id="push-row-next-source"
          aria-labelledby="push-row-next-source-title"
          data-push-row-rail-section="message"
        >
          <div className={styles.paneHeading}>
            <h2 id="push-row-next-source-title">
              {detailLoadError
                ? 'Не удалось загрузить проверку'
                : 'Загружаем проверку'}
            </h2>
            <span>Строка {activeEvaluatorRow.rowNumber}</span>
          </div>
          {!detailLoadError && (
            <PushSpinner size="large" label="Загружаем проверку" />
          )}
        </section>
      </aside>
    ) : null}
    <div
      className={styles.decisionRailFade}
      data-push-row-decision-rail-fade="true"
      aria-hidden="true"
    />
  </div>
);
