import {
  PushField,
  PushInput,
  PushSelect,
  PushStatusBadge,
  PushText,
} from './PushQualityPlatformUi';
import type {
  PushProfileForm,
  PushRowVerdictBand,
  PushScoreDecisionPolicy,
  PushScoreFormulaDefinition,
} from './pushProfileApi';
import {
  defaultPushScoreDecisionPolicy,
  PUSH_SCORE_BATCH_ACTION_LABELS,
  PUSH_SCORE_BATCH_ACTIONS,
} from './pushProfileDecisionPolicy';
import { PushScoreZoneActions } from './PushScoreZoneActions';
import { pushScoreTopLevelWeightTotal } from './pushProfileScoreFormula';
import styles from './PushScoreCalculationSettings.module.css';
import tableStyles from './PushScoreSettingsTable.module.css';

type FormUpdater = (update: (current: PushProfileForm) => PushProfileForm) => void;

const scoreLabel = (score: number): string => score.toLocaleString('ru-RU', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 4,
});

const verdictLabel = (verdict: PushRowVerdictBand['verdict']): string => ({
  REVIEW: 'Требует проверки',
  WARN: 'Предупреждение',
  PASS: 'Пройдено',
}[verdict]);

const batchActionTone = (
  action: PushScoreDecisionPolicy['batchPolicy']['partialFailureAction'],
) => ({
  WARN: 'warning',
  REVIEW: 'informative',
  BLOCK: 'danger',
} as const)[action];

const displayBandLabel = (code: string): string => (
  code === 'LOW' ? 'Красная зона' : code === 'MEDIUM' ? 'Жёлтая зона' : code === 'HIGH' ? 'Зелёная зона' : code
);

const updateFormula = (
  update: FormUpdater,
  change: (current: PushScoreFormulaDefinition) => PushScoreFormulaDefinition,
) => update(current => ({
  ...current,
  scoreFormula: change(current.scoreFormula!),
}));

const updatePolicy = (
  update: FormUpdater,
  change: (current: PushScoreDecisionPolicy) => PushScoreDecisionPolicy,
) => update(current => ({
  ...current,
  decisionPolicy: change(current.decisionPolicy ?? defaultPushScoreDecisionPolicy({
    scoreFormula: current.scoreFormula,
    evaluatorBindings: current.evaluatorBindings,
  })),
}));

export const PushScoreCalculationSettings = ({
  form,
  update,
  readOnly = false,
}: {
  form: PushProfileForm;
  update: FormUpdater;
  readOnly?: boolean;
}) => {
  const formula = form.scoreFormula;
  if (!formula) return null;

  const policy = form.decisionPolicy;
  const topLevelWeight = pushScoreTopLevelWeightTotal(formula);

  return (
    <section className={styles.settings} aria-labelledby="profile-score-calculation-settings-title">
      <div className={styles.heading}>
        <h4 id="profile-score-calculation-settings-title">Параметры расчёта</h4>
        {topLevelWeight === 100 ? (
          <span className={styles.summaryMeta}>Верхний уровень: {topLevelWeight}%</span>
        ) : (
          <PushStatusBadge className={styles.summaryBadge} tone="warning">
            Верхний уровень: {topLevelWeight}%
          </PushStatusBadge>
        )}
        <p>
          {readOnly
            ? 'Параметры сохранены в опубликованной версии и применяются серверным расчётом. Настройки групп и проверок показаны в таблицах выше.'
            : 'Измените поля ниже: они сохраняются в черновике и применяются серверным расчётом. Настройки групп и проверок изменяются непосредственно в таблицах выше.'}
        </p>
      </div>

      <div className={styles.globalFields}>
        <PushField label="Если часть проверок не вернула результат">
          <PushSelect
            aria-label="Как учитывать проверки без результата"
            value={formula.missingResultPolicy}
            onChange={event => updateFormula(update, current => ({
              ...current,
              missingResultPolicy: event.target.value as PushScoreFormulaDefinition['missingResultPolicy'],
            }))}
          >
            <option value="EXCLUDE_WITH_COVERAGE">Рассчитать по имеющимся</option>
            <option value="NO_SCORE_IF_INCOMPLETE">Не рассчитывать итоговую оценку</option>
          </PushSelect>
        </PushField>
        <PushField
          label="Минимальное покрытие (от 0 до 1)"
          hint="Покрытие — доля проверок с результатом. Ошибка проверки уменьшает покрытие, но не считается нулевой оценкой."
        >
          <PushInput
            aria-label="Минимальное покрытие расчёта оценки"
            type="number"
            min={0.01}
            max={1}
            step={0.01}
            value={String(formula.minimumCoverage)}
            onChange={(_, data) => updateFormula(update, current => ({
              ...current,
              minimumCoverage: Number(data.value),
            }))}
          />
        </PushField>
      </div>

      <div className={styles.sections} data-score-calculation-settings={readOnly ? 'readonly' : 'editable'}>
        {policy && <PushScoreZoneActions policy={policy} onChange={readOnly ? undefined : change => updatePolicy(update, change)} />}
        <section className={tableStyles.section} aria-labelledby="profile-score-display-bands-title">
          <div className={tableStyles.heading}>
            <h5 id="profile-score-display-bands-title">Диапазоны итоговой оценки</h5>
            <p>Названия и границы визуальной шкалы качества. Нижняя граница включена, верхняя — нет; конечное значение 1 включено.</p>
          </div>
          <div className={tableStyles.viewport}>
            <table className={`${tableStyles.table} ${styles.bandTable}`} aria-label="Диапазоны итоговой оценки">
              <thead>
                <tr>
                  <th scope="col">Диапазон</th>
                  <th scope="col">Название</th>
                  <th scope="col">От</th>
                  <th scope="col">До</th>
                </tr>
              </thead>
              <tbody>
                {formula.displayBands.map((band, index) => (
                  <tr key={band.bandCode}>
                    <th scope="row">{displayBandLabel(band.bandCode)}</th>
                    <td className={styles.nameCell}>
                      <PushInput
                        aria-label={`Название диапазона ${band.bandCode}`}
                        value={band.label}
                        readOnly={readOnly}
                        onChange={(_, data) => updateFormula(update, current => ({
                          ...current,
                          displayBands: current.displayBands.map(candidate => candidate.bandCode === band.bandCode
                            ? { ...candidate, label: data.value }
                            : candidate),
                        }))}
                      />
                    </td>
                    <td className={styles.numberCell}>{scoreLabel(band.lowerInclusive)}</td>
                    <td className={styles.numberCell}>
                      <PushInput
                        aria-label={`Верхняя граница диапазона ${band.bandCode}`}
                        type="number"
                        min={band.lowerInclusive + 0.01}
                        max={1}
                        step={0.01}
                        value={String(band.upperExclusive)}
                        readOnly={readOnly || index === formula.displayBands.length - 1}
                        title={index === formula.displayBands.length - 1 ? 'Конечная граница 1 включена и не изменяется' : 'До значения, не включая. Следующий диапазон начинается с этого значения'}
                        onChange={(_, data) => {
                          const boundary = Number(data.value);
                          updateFormula(update, current => ({
                            ...current,
                            displayBands: current.displayBands.map((candidate, candidateIndex) => {
                              if (candidateIndex === index) return { ...candidate, upperExclusive: boundary };
                              if (candidateIndex === index + 1) return { ...candidate, lowerInclusive: boundary };
                              return candidate;
                            }),
                          }));
                        }}
                      />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>

        {policy ? (
          <>
            <section className={tableStyles.section} aria-labelledby="profile-score-verdict-bands-title">
              <div className={tableStyles.heading}>
                <h5 id="profile-score-verdict-bands-title">Диапазоны решений по строкам</h5>
                <p>Границы состояний «Требует проверки», «Предупреждение» и «Пройдено». Нижняя граница включена, верхняя — нет; конечное значение 1 включено.</p>
              </div>
              <div className={tableStyles.viewport}>
                <table className={`${tableStyles.table} ${styles.verdictTable}`} aria-label="Диапазоны решений по строкам">
                  <thead>
                    <tr>
                      <th scope="col">Решение</th>
                      <th scope="col">От</th>
                      <th scope="col">До</th>
                    </tr>
                  </thead>
                  <tbody>
                    {policy.rowVerdictBands.map((band, index) => {
                      const terminal = index === policy.rowVerdictBands.length - 1;
                      const upper = band.maxExclusive ?? band.maxInclusive ?? 1;
                      return (
                        <tr key={band.verdict}>
                          <th scope="row">
                            {verdictLabel(band.verdict)}
                          </th>
                          <td className={styles.numberCell}>{scoreLabel(band.minInclusive)}</td>
                          <td className={styles.numberCell}>
                            <PushInput
                              aria-label={`Верхняя граница решения ${band.verdict}`}
                              type="number"
                              min={band.minInclusive + 0.01}
                              max={1}
                              step={0.01}
                              value={String(upper)}
                              readOnly={readOnly || terminal}
                              title={terminal ? 'Конечная граница 1 включена и не изменяется' : 'До значения, не включая. Следующее решение начинается с этого значения'}
                              onChange={(_, data) => {
                                if (terminal) return;
                                const boundary = Number(data.value);
                                updatePolicy(update, current => ({
                                  ...current,
                                  rowVerdictBands: current.rowVerdictBands.map((candidate, candidateIndex) => {
                                    if (candidateIndex === index) {
                                      return { ...candidate, maxExclusive: boundary, maxInclusive: undefined };
                                    }
                                    if (candidateIndex === index + 1) {
                                      return { ...candidate, minInclusive: boundary };
                                    }
                                    return candidate;
                                  }),
                                }));
                              }}
                            />
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            </section>

            <section className={tableStyles.section} aria-labelledby="profile-score-batch-policy-title">
              <div className={tableStyles.heading}>
                <h5 id="profile-score-batch-policy-title">Пакетная политика</h5>
              </div>
              <div className={tableStyles.viewport}>
                <table className={`${tableStyles.table} ${styles.batchTable}`} aria-label="Пакетная политика">
                  <thead>
                    <tr><th scope="col">Параметр</th><th scope="col">Значение</th></tr>
                  </thead>
                  <tbody>
                    <tr>
                      <th scope="row">Минимальная оценка пакета (0–1)</th>
                      <td>
                        <PushInput
                          className={styles.batchMinimum}
                          aria-label="Минимальная оценка пакета"
                          type="number"
                          min={0}
                          max={1}
                          step={0.01}
                          value={String(policy.batchPolicy.minimumScore)}
                          readOnly={readOnly}
                          onChange={(_, data) => updatePolicy(update, current => ({
                            ...current,
                            batchPolicy: { ...current.batchPolicy, minimumScore: Number(data.value) },
                          }))}
                        />
                      </td>
                    </tr>
                    <tr><th scope="row">Худшее решение по строке</th><td>Всегда наследуется</td></tr>
                    <tr>
                      <th scope="row">Частичный сбой</th>
                      <td>
                        {readOnly ? (
                          <PushStatusBadge tone={batchActionTone(policy.batchPolicy.partialFailureAction)}>
                            {PUSH_SCORE_BATCH_ACTION_LABELS[policy.batchPolicy.partialFailureAction]}
                          </PushStatusBadge>
                        ) : (
                          <PushSelect
                            aria-label="Действие при частичном сбое пакета"
                            value={policy.batchPolicy.partialFailureAction}
                            onChange={event => updatePolicy(update, current => ({
                              ...current,
                              batchPolicy: {
                                ...current.batchPolicy,
                                partialFailureAction: event.target.value as PushScoreDecisionPolicy['batchPolicy']['partialFailureAction'],
                              },
                            }))}
                          >
                            {PUSH_SCORE_BATCH_ACTIONS.map(action => (
                              <option key={action} value={action}>
                                {PUSH_SCORE_BATCH_ACTION_LABELS[action]}
                              </option>
                            ))}
                          </PushSelect>
                        )}
                      </td>
                    </tr>
                    <tr>
                      <th scope="row">Незавершённый аудит</th>
                      <td>
                        {readOnly ? (
                          <PushStatusBadge tone={batchActionTone(policy.batchPolicy.incompleteAuditAction)}>
                            {PUSH_SCORE_BATCH_ACTION_LABELS[policy.batchPolicy.incompleteAuditAction]}
                          </PushStatusBadge>
                        ) : (
                          <PushSelect
                            aria-label="Действие при незавершённом аудите"
                            value={policy.batchPolicy.incompleteAuditAction}
                            onChange={event => updatePolicy(update, current => ({
                              ...current,
                              batchPolicy: {
                                ...current.batchPolicy,
                                incompleteAuditAction: event.target.value as PushScoreDecisionPolicy['batchPolicy']['incompleteAuditAction'],
                              },
                            }))}
                          >
                            {PUSH_SCORE_BATCH_ACTIONS.map(action => (
                              <option key={action} value={action}>
                                {PUSH_SCORE_BATCH_ACTION_LABELS[action]}
                              </option>
                            ))}
                          </PushSelect>
                        )}
                      </td>
                    </tr>
                    <tr>
                      <th scope="row">Ниже минимума пакета</th>
                      <td>
                        {readOnly ? (
                          <PushStatusBadge tone={batchActionTone(policy.batchPolicy.belowMinimumAction)}>
                            {PUSH_SCORE_BATCH_ACTION_LABELS[policy.batchPolicy.belowMinimumAction]}
                          </PushStatusBadge>
                        ) : (
                          <PushSelect
                            aria-label="Действие при оценке пакета ниже минимума"
                            value={policy.batchPolicy.belowMinimumAction}
                            onChange={event => updatePolicy(update, current => ({
                              ...current,
                              batchPolicy: {
                                ...current.batchPolicy,
                                belowMinimumAction: event.target.value as PushScoreDecisionPolicy['batchPolicy']['belowMinimumAction'],
                              },
                            }))}
                          >
                            {PUSH_SCORE_BATCH_ACTIONS.map(action => (
                              <option key={action} value={action}>
                                {PUSH_SCORE_BATCH_ACTION_LABELS[action]}
                              </option>
                            ))}
                          </PushSelect>
                        )}
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
              <p className={tableStyles.note} data-score-calculation-system-rules="true">
                Худшее решение по строке наследуется всегда. Остальные действия
                применяются поверх него и могут только ужесточить итог.
              </p>
            </section>
          </>
        ) : (
          <div className={styles.policyEmpty} role="status">
            <strong>Правила решения ещё не настроены</strong>
            <PushText size={200}>
              После создания политики здесь появятся диапазоны решений и пакетная политика.
            </PushText>
          </div>
        )}
      </div>

    </section>
  );
};
