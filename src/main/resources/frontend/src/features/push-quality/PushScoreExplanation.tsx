import {
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import { useQuery } from '@tanstack/react-query';
import React from 'react';
import {
  AppStatusBadge,
  type AppStatusTone,
} from '../../components/fluent';
import { getPushScoreExplanation } from './api';
import type {
  PushScoreDimensionBreakdown,
} from './pushQualityApiContract.generated';
import {
  pushErrorText,
  pushMachineValueLabel,
} from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
} from './pushQualityQueryKeys';
import styles from './PushQualityPage.module.css';

type Props = {
  runId: string;
};

const dimensionLabels: Record<string, string> = {
  clarity: 'Ясность',
  brevity: 'Краткость',
  title_body_consistency: 'Согласованность заголовка и текста',
  title_body_complementarity: 'Взаимодополнение заголовка и текста',
  language_style: 'Язык и стиль',
  claims: 'Факты и обещания',
  language: 'Ясность и язык',
  tone: 'Давление и срочность',
  verification: 'Подтверждение замечаний',
};

const numberText = (
  value: number | null,
  maximumFractionDigits = 3,
): string => value == null
  ? 'Нет данных'
  : value.toLocaleString('ru-RU', { maximumFractionDigits });

const percentageText = (value: number | null): string => value == null
  ? 'Нет данных'
  : `${numberText(value * 100, 1)}%`;

const contributionText = (
  dimension: PushScoreDimensionBreakdown,
): string => dimension.averageContribution == null
  ? 'Нет данных'
  : `${numberText(dimension.averageContribution)} из ${
    numberText(dimension.weightPercent, 0)
  } баллов`;

const verdictTone = (verdict: string): AppStatusTone => {
  if (verdict === 'READY' || verdict === 'PASS') return 'success';
  if (verdict === 'REVIEW') return 'warning';
  if (verdict === 'BLOCK' || verdict === 'FAIL') return 'danger';
  return 'neutral';
};

export const PushScoreExplanation: React.FC<Props> = ({
  runId,
}) => {
  const explanationQuery = useQuery({
    queryKey: pushQualityKeys.scoreExplanation(runId),
    queryFn: () => getPushScoreExplanation(runId),
    retry: false,
    ...pushIdentityQuery,
  });
  const explanation = explanationQuery.data;
  return (
    <div className={styles.scoreExplanation} data-score-explanation>
      <section
        className={styles.card}
        aria-labelledby="push-score-explanation-title"
      >
        <div className={styles.sectionHeading}>
          <div>
            <h2 id="push-score-explanation-title">
              Общая оценка всего аудита
            </h2>
          </div>
          {explanationQuery.isFetching && (
            <Spinner size="small" label="Обновляем расчёт" />
          )}
        </div>

        {explanationQuery.isLoading && (
          <Spinner label="Загружаем составляющие оценки…" />
        )}
        {explanationQuery.isError && (
          <MessageBar intent="error">
            <MessageBarBody>
              {pushErrorText(
                explanationQuery.error,
                'Не удалось загрузить объяснение оценки',
              )}
            </MessageBarBody>
          </MessageBar>
        )}

        {explanation && (
          <>
            {!explanation.totalsMatch && (
              <MessageBar intent="error">
                <MessageBarBody>
                  Сохранённый итог не совпал с повторным расчётом. Значение
                  нельзя считать объяснённым до устранения расхождения.
                </MessageBarBody>
              </MessageBar>
            )}
            {!explanation.versionsConsistent && (
              <MessageBar intent="warning">
                <MessageBarBody>
                  У строк обнаружены разные или неполные версии правил.
                  Значения показаны, но версия расчёта требует проверки.
                </MessageBarBody>
              </MessageBar>
            )}

            <div
              className={styles.scoreFormula}
              aria-label="Формула общей оценки аудита"
            >
              <div className={styles.scoreFormulaResult}>
                <span>Общая оценка аудита</span>
                <div className={styles.scoreFormulaValue}>
                  <strong>{numberText(explanation.totalScore, 3)}</strong>
                  <small>из 100</small>
                </div>
                <div
                  className={styles.scoreFormulaMeter}
                  role="meter"
                  aria-label="Общая оценка аудита"
                  aria-valuemin={0}
                  aria-valuemax={100}
                  aria-valuenow={explanation.totalScore ?? undefined}
                >
                  <i style={{
                    width: `${Math.max(0, Math.min(100, explanation.totalScore ?? 0))}%`,
                  }} />
                </div>
                <AppStatusBadge tone={verdictTone(explanation.verdict)}>
                  {explanation.numericScore?.bandCode
                    ? pushMachineValueLabel(explanation.numericScore.bandCode)
                    : pushMachineValueLabel(explanation.verdict)}
                </AppStatusBadge>
              </div>
              {explanation.numericScore ? (
                <div className={styles.scoreFormulaEquation}>
                  <div>
                    <strong>{percentageText(explanation.numericScore.coverage)}</strong>
                    <span>покрытие</span>
                  </div>
                  <span className={styles.scoreFormulaEquals}>·</span>
                  <div>
                    <strong>{explanation.numericScore.scoredRowCount}</strong>
                    <span>строк с оценкой</span>
                  </div>
                  <span className={styles.scoreFormulaEquals}>=</span>
                  <div>
                    <strong>{numberText(explanation.numericScore.displayScore, 3)}</strong>
                    <span>{pushMachineValueLabel(explanation.numericScore.scoreState)}</span>
                  </div>
                </div>
              ) : (
                <div className={styles.scoreFormulaEquation}>
                <div>
                  <strong>{numberText(explanation.scoreSum, 3)}</strong>
                  <span>сумма оценок строк</span>
                </div>
                <span className={styles.scoreFormulaEquals}>÷</span>
                <div>
                  <strong>
                    {explanation.includedRowCount.toLocaleString('ru-RU')}
                  </strong>
                  <span>учтённых строк</span>
                </div>
                <span className={styles.scoreFormulaEquals}>=</span>
                <div>
                  <strong>
                    {numberText(explanation.recomputedTotalScore, 3)}
                  </strong>
                  <span>контрольный пересчёт</span>
                </div>
                </div>
              )}
            </div>

            {explanation.numericScore
              && explanation.numericScore.scoreState !== 'COMPLETE' && (
              <MessageBar intent="warning">
                <MessageBarBody>
                  Итог неполный: технически не завершённые проверки снижают
                  покрытие, но не подменяются оценкой 0. Минимум профиля —{' '}
                  {(explanation.numericScore.minimumCoverage * 100)
                    .toLocaleString('ru-RU')}%.
                </MessageBarBody>
              </MessageBar>
            )}

            <div className={styles.scoreColumns}>
              <section aria-labelledby="push-score-dimensions-title">
                <h3 id="push-score-dimensions-title">
                  {explanation.numericScore
                    ? 'Вклад групп в общую оценку'
                    : 'Вклад измерений в общую оценку'}
                </h3>
                <div className={styles.scoreDimensionList}>
                  {explanation.numericScore
                    ? explanation.numericScore.groups.map((group) => (
                      <article key={group.groupId}>
                        <div>
                          <strong>{group.label}</strong>
                          <span>
                            Вес {group.configuredWeightPercent}% · coverage{' '}
                            {percentageText(group.coverage)}
                          </span>
                        </div>
                        <div>
                          <strong>{group.displayScore == null
                            ? 'Нет данных'
                            : `${numberText(group.displayScore, 1)} / 100`}</strong>
                          <span>
                            Вклад {numberText(
                              group.weightedContribution == null
                                ? null
                                : group.weightedContribution * 100,
                              2,
                            )}
                          </span>
                        </div>
                        <progress
                          max={100}
                          value={group.displayScore ?? 0}
                          aria-label={`${group.label}: ${numberText(group.displayScore, 1)} из 100`}
                        />
                      </article>
                    ))
                    : explanation.dimensions.map((dimension) => (
                    <article key={dimension.code}>
                      <div>
                        <strong>
                          {dimensionLabels[dimension.code] ?? dimension.code}
                        </strong>
                        <span>
                          Вес {numberText(dimension.weightPercent, 0)}%
                        </span>
                      </div>
                      <div>
                        <strong>
                          {numberText(dimension.averageScore, 1)} / 100
                        </strong>
                        <span>{contributionText(dimension)}</span>
                      </div>
                      <progress
                        max={100}
                        value={dimension.averageScore ?? 0}
                        aria-label={`${
                          dimensionLabels[dimension.code] ?? dimension.code
                        }: ${numberText(dimension.averageScore, 1)} из 100`}
                      />
                    </article>
                    ))}
                </div>
              </section>

              <section aria-labelledby="push-score-verdicts-title">
                <h3 id="push-score-verdicts-title">Строки по вердиктам</h3>
                <dl className={styles.scoreVerdicts}>
                  {explanation.verdicts.map((item) => (
                    <div key={item.verdict}>
                      <dt>{pushMachineValueLabel(item.verdict)}</dt>
                      <dd>{item.rowCount.toLocaleString('ru-RU')}</dd>
                    </div>
                  ))}
                </dl>
                <h3>Использование LLM</h3>
                <dl className={styles.scoreVerdicts}>
                  <div>
                    <dt>Входные токены</dt>
                    <dd>
                      {explanation.semanticUsage.inputTokens
                        .toLocaleString('ru-RU')}
                    </dd>
                  </div>
                  <div>
                    <dt>Выходные токены</dt>
                    <dd>
                      {explanation.semanticUsage.outputTokens
                        .toLocaleString('ru-RU')}
                    </dd>
                  </div>
                </dl>
              </section>
            </div>

            {(explanation.semanticUsage.attemptCount === 0
              || !explanation.llmTraceAccess) && (
              <MessageBar intent={explanation.semanticUsage.attemptCount === 0
                ? 'info'
                : 'warning'}>
                <MessageBarBody>
                  {explanation.semanticUsage.attemptCount === 0
                    ? 'Оценка рассчитана без вызовов LLM.'
                    : 'Для просмотра полных промптов и ответов требуется право на чувствительную трассировку.'}
                </MessageBarBody>
              </MessageBar>
            )}

            <details className={styles.runTechnical}>
              <summary>Версии и правило округления</summary>
              <dl className={styles.scoreVersions}>
                <div>
                  <dt>Определение оценки</dt>
                  <dd><code>{explanation.scoreDefinitionVersion}</code></dd>
                </div>
                <div>
                  <dt>Пороги</dt>
                  <dd><code>{explanation.thresholdVersion}</code></dd>
                </div>
                <div>
                  <dt>Блокирующие правила</dt>
                  <dd><code>{explanation.hardGatePolicyVersion}</code></dd>
                </div>
                <div>
                  <dt>Округление</dt>
                  <dd>
                    {explanation.roundingScale} знака,{' '}
                    <code>{explanation.roundingMode}</code>
                  </dd>
                </div>
                {explanation.numericScore && (
                  <>
                    <div>
                      <dt>Движок формулы</dt>
                      <dd><code>{explanation.numericScore.engineVersion}</code></dd>
                    </div>
                    <div>
                      <dt>Digest формулы</dt>
                      <dd><code>{explanation.numericScore.formulaDigest}</code></dd>
                    </div>
                    <div>
                      <dt>Неполные данные</dt>
                      <dd><code>{explanation.numericScore.missingResultPolicy}</code></dd>
                    </div>
                  </>
                )}
              </dl>
            </details>
          </>
        )}
      </section>

    </div>
  );
};
