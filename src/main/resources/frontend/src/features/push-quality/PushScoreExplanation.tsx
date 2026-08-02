import {
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import { useQuery } from '@tanstack/react-query';
import React from 'react';
import { getPushScoreExplanation } from './api';
import { PushSourceRowsTable } from './PushSourceRowsTable';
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
  sourceState: string;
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
  remediation: 'Рекомендации',
};

const numberText = (
  value: number | null,
  maximumFractionDigits = 3,
): string => value == null
  ? 'Нет данных'
  : value.toLocaleString('ru-RU', { maximumFractionDigits });

const contributionText = (
  dimension: PushScoreDimensionBreakdown,
): string => dimension.averageContribution == null
  ? 'Нет данных'
  : `${numberText(dimension.averageContribution)} из ${
    numberText(dimension.weightPercent, 0)
  } баллов`;

export const PushScoreExplanation: React.FC<Props> = ({
  runId,
  sourceState,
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
            <p>
              Это результат всего загруженного файла. Он считается как
              среднее арифметическое оценок отдельных строк.
            </p>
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
              className={styles.scoreReadingGuide}
              aria-label="Как перейти от общей оценки к промптам"
            >
              <article>
                <span>1</span>
                <div>
                  <strong>Общая оценка</strong>
                  <p>Результат всего аудита показан в формуле ниже.</p>
                </div>
              </article>
              <article>
                <span>2</span>
                <div>
                  <strong>Оценка отдельной строки</strong>
                  <p>
                    Нажмите на число в колонке «Оценка строки» в таблице.
                  </p>
                </div>
              </article>
              <article>
                <span>3</span>
                <div>
                  <strong>Промпты и ответы LLM</strong>
                  <p>
                    В карточке строки выберите конкретный LLM-вызов.
                  </p>
                </div>
              </article>
            </div>

            <div
              className={styles.scoreFormula}
              aria-label="Формула общей оценки аудита"
            >
              <div className={styles.scoreFormulaResult}>
                <span>Общая оценка аудита</span>
                <strong>{numberText(explanation.totalScore, 3)}</strong>
                <small>из 100</small>
              </div>
              <span className={styles.scoreFormulaEquals}>=</span>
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

            <div className={styles.summaryGrid}>
              <article className={styles.metricCard}>
                <span>Учтено строк</span>
                <strong>
                  {explanation.includedRowCount.toLocaleString('ru-RU')}
                  {' / '}
                  {explanation.totalRowCount.toLocaleString('ru-RU')}
                </strong>
              </article>
              <article className={styles.metricCard}>
                <span>Диапазон оценок</span>
                <strong>
                  {numberText(explanation.minimumRowScore, 1)} —{' '}
                  {numberText(explanation.maximumRowScore, 1)}
                </strong>
              </article>
              <article className={styles.metricCard}>
                <span>Вердикт</span>
                <strong>{pushMachineValueLabel(explanation.verdict)}</strong>
              </article>
              <article className={styles.metricCard}>
                <span>LLM-вызовы</span>
                <strong>
                  {explanation.semanticUsage.completedAttemptCount}
                  {' / '}{explanation.semanticUsage.attemptCount}
                </strong>
              </article>
            </div>

            <div className={styles.scoreColumns}>
              <section aria-labelledby="push-score-dimensions-title">
                <h3 id="push-score-dimensions-title">
                  Вклад измерений в общую оценку
                </h3>
                <div className={styles.scoreDimensionList}>
                  {explanation.dimensions.map((dimension) => (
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

            <MessageBar intent={explanation.semanticUsage.attemptCount === 0
              ? 'info'
              : explanation.llmTraceAccess ? 'info' : 'warning'}>
              <MessageBarBody>
                {explanation.semanticUsage.attemptCount === 0
                  ? 'В этом аудите LLM не запускалась: промптов и ответов нет. Оценка рассчитана без вызова модели.'
                  : explanation.llmTraceAccess
                    ? `В этом аудите было ${
                      explanation.semanticUsage.attemptCount
                    } LLM-вызовов. Нажмите оценку отдельной строки ниже, затем выберите нужный вызов — откроются полный промпт и принятый ответ.`
                    : 'В этом аудите LLM запускалась. Состав оценки доступен, но для просмотра полных промптов и ответов требуется отдельное право на чувствительную трассировку.'}
              </MessageBarBody>
            </MessageBar>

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
              </dl>
            </details>
          </>
        )}
      </section>

      {explanation && (
        <PushSourceRowsTable
          runId={runId}
          live={false}
          sourceState={sourceState}
          scoreExplanationMode
        />
      )}
    </div>
  );
};
