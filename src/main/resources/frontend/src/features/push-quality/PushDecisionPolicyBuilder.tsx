import { useQueries, useQuery } from '@tanstack/react-query';
import { Lock } from 'lucide-react';
import { useMemo } from 'react';
import { Button } from '../../components/elements';
import {
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
  PushStatusBadge,
  PushText,
} from './PushQualityPlatformUi';
import {
  listPushEvaluators,
} from './pushEvaluatorApi';
import type {
  PushProfileForm,
} from './pushProfileApi';
import { previewPushProfileDecisionScenario } from './pushProfileApi';
import {
  buildPushServerDecisionScenarios,
  type PushDecisionScenarioPreview,
} from './pushProfileDecisionPreview';
import {
  buildPushDecisionBoundaryPreview,
  buildPushDecisionScenarioPreview,
  comparePushDecisionPolicyToMigratedBaseline,
  defaultPushScoreDecisionPolicy,
  pushScoreThresholdOperatorSymbol,
  pushDecisionPolicyErrors,
  PUSH_SCORE_QUALITY_ZONE_LABELS,
  PUSH_SCORE_ZONE_ACTION_LABELS,
  PUSH_SCORE_ZONE_SCOPE_LABELS,
} from './pushProfileDecisionPolicy';
import { pushScoreFormulaErrors } from './pushProfileModel';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { pushMachineValueLabel } from './pushQualityLabels';
import styles from './PushDecisionPolicyBuilder.module.css';

type FormUpdater = (update: (current: PushProfileForm) => PushProfileForm) => void;

const verdictTone = (verdict: 'REVIEW' | 'WARN' | 'PASS' | 'BLOCK') => ({
  REVIEW: 'informative',
  WARN: 'warning',
  PASS: 'success',
  BLOCK: 'danger',
} as const)[verdict];

const scoreLabel = (score: number | null): string => (
  score === null
    ? '—'
    : score.toLocaleString('ru-RU', { minimumFractionDigits: 2, maximumFractionDigits: 4 })
);

const percentageLabel = (value: number): string => (
  `${(value * 100).toLocaleString('ru-RU', { maximumFractionDigits: 1 })}%`
);

const serverFloorLabel = (preview: PushDecisionScenarioPreview): string => {
  const floors = preview.decisionPolicyOutcome.firedFloors;
  if (floors.length === 0) return 'Не сработали';
  return floors.map(floor => (
    `${pushMachineValueLabel(floor.scope)}: ${floor.target} · ${pushMachineValueLabel(floor.state)} · ${scoreLabel(floor.observedScore ?? null)} ${pushScoreThresholdOperatorSymbol(floor.operator)} ${scoreLabel(floor.minimumScore)}`
  )).join(' · ');
};

const serverContributionLabel = (preview: PushDecisionScenarioPreview): string => {
  const contributions = preview.evaluators.filter(evaluator => (
    evaluator.weightedContribution !== null
  )).map(evaluator => (
    `${evaluator.evaluatorCode}: ${scoreLabel(evaluator.weightedContribution)}`
  ));
  if (contributions.length === 0) return 'Нет вкладов в итоговую оценку';
  const visible = contributions.slice(0, 4);
  return `${visible.join(' · ')}${contributions.length > visible.length
    ? ` · ещё ${contributions.length - visible.length}`
    : ''}`;
};

export const PushDecisionPolicyBuilder = ({ projectId, form, update }: {
  projectId: string;
  form: PushProfileForm;
  update: FormUpdater;
}) => {
  const formula = form.scoreFormula;
  const policy = form.decisionPolicy;
  const evaluators = useQuery({
    queryKey: pushQualityKeys.evaluatorCatalog(projectId, { limit: 100, lifecycle: 'ACTIVE' }),
    queryFn: () => listPushEvaluators(projectId, { limit: 100, lifecycle: 'ACTIVE' }),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const semanticEvaluatorCodes = useMemo(() => new Set(
    (evaluators.data?.items ?? []).filter(evaluator => (
      evaluator.mechanisms.some(mechanism => mechanism === 'SEMANTIC')
    )).map(evaluator => evaluator.evaluatorCode),
  ), [evaluators.data?.items]);
  const formulaValidationErrors = pushScoreFormulaErrors(formula, form.evaluatorBindings);
  const policyValidationErrors = pushDecisionPolicyErrors(policy, {
    scoreFormula: formula,
    evaluatorBindings: form.evaluatorBindings,
  });
  const serverPreviewValidationErrors = Array.from(new Set([
    ...formulaValidationErrors,
    ...policyValidationErrors,
  ]));
  const serverPreviewInputValid = Boolean(formula && policy)
    && serverPreviewValidationErrors.length === 0;
  const serverScenarioDefinitions = useMemo(
    () => serverPreviewInputValid
      ? buildPushServerDecisionScenarios(
        formula!,
        policy!,
        semanticEvaluatorCodes,
        form.evaluatorBindings,
      )
      : [],
    [form.evaluatorBindings, formula, policy, semanticEvaluatorCodes, serverPreviewInputValid],
  );
  const serverScenarioQueries = useQueries({
    queries: serverScenarioDefinitions.map(definition => ({
      queryKey: [
        'push-profile-decision-policy-scenario-preview',
        projectId,
        formula,
        policy,
        definition.id,
        definition.request,
      ],
      queryFn: () => previewPushProfileDecisionScenario(projectId, {
        formula: formula!,
        decisionPolicy: policy!,
        scenario: definition.request,
      }),
      enabled: Boolean(projectId) && serverPreviewInputValid && !evaluators.isLoading,
      retry: false,
      staleTime: 0,
    })),
  });

  if (!formula) return null;
  if (!policy) {
    return (
      <section className={styles.policySetup} aria-labelledby="decision-policy-setup-title">
        <div>
          <h4 id="decision-policy-setup-title">Политика решения</h4>
          <p>
            Формула рассчитывает оценку, но не должна сама решать, можно ли автоматически
            пропустить строку. Добавьте неизменяемые правила для решения по строке,
            нижним порогам и пакету.
          </p>
        </div>
        <Button
          onClick={() => update((current) => ({
            ...current,
            decisionPolicy: defaultPushScoreDecisionPolicy({
              scoreFormula: current.scoreFormula,
              evaluatorBindings: current.evaluatorBindings,
            }),
          }))}
        >
          Добавить политику решения
        </Button>
      </section>
    );
  }

  const boundaryPreview = serverPreviewInputValid
    ? buildPushDecisionBoundaryPreview(policy, formula)
    : [];
  const scenarioPreview = serverPreviewInputValid
    ? buildPushDecisionScenarioPreview(policy, formula)
    : [];
  const firstServerPreview = serverScenarioQueries.find(query => query.data)?.data;
  const serverPreviewLoading = serverScenarioQueries.some(query => query.isFetching);
  const serverPreviewErrors = serverScenarioQueries.flatMap(query => (
    query.error ? [query.error] : []
  ));
  const baselineComparison = comparePushDecisionPolicyToMigratedBaseline(policy, {
    scoreFormula: formula,
    evaluatorBindings: form.evaluatorBindings,
  });
  const candidateBoundaries = policy.rowVerdictBands.map((band) => (
    band.maxExclusive ?? band.maxInclusive ?? Number.NaN
  ));
  const coverageChanged = !baselineComparison.coverageMatches;

  return (
    <section className={styles.policyBuilder} aria-labelledby="decision-policy-title">
      <div className={styles.policyHeading}>
        <div>
          <h4 id="decision-policy-title">Политика решения</h4>
          <p>
            Оценка, визуальный диапазон и итоговое решение — разные результаты.
            Итог определяют диапазоны решений, действия по цветовым зонам и
            правила «Блокирующая». При нескольких причинах действует самое строгое решение.
          </p>
        </div>
      </div>

      <section className={styles.policySection} aria-labelledby="policy-candidate-comparison-title">
        <div className={styles.sectionHeading}>
          <div>
            <h5 id="policy-candidate-comparison-title">Проверка изменений правил</h5>
            <p>
              Сравнение показывает, отличаются ли правила черновика от исходного профиля.
              Новые значения не меняют уже завершённые аудиты.
            </p>
          </div>
          <PushStatusBadge tone={baselineComparison.matches ? 'informative' : 'warning'}>
            {baselineComparison.matches
              ? 'Совпадает с исходным профилем'
              : 'Нужна проверка на исторических аудитах'}
          </PushStatusBadge>
        </div>
        {!baselineComparison.matches && (
          <PushFeedbackBanner
            intent="warning"
            title="Что означает проверка на исторических аудитах"
            data-shadow-calibration-explanation="true"
          >
            <PushFeedbackBody>
              Теневая калибровка — это параллельный расчёт уже завершённых аудитов
              по исходным и новым правилам. Он не изменяет сохранённые результаты и
              помогает выявить неожиданное изменение решений до публикации профиля.
            </PushFeedbackBody>
          </PushFeedbackBanner>
        )}
        <dl className={styles.policyFacts}>
          <div>
            <dt>Границы решений по строкам</dt>
            <dd>
              исходные 0.65 / 0.80 → новые {candidateBoundaries
                .slice(0, 2)
                .map(value => scoreLabel(value))
                .join(' / ')}
              {' '}
              <PushStatusBadge tone={baselineComparison.rowBandSetMatches
                ? 'informative'
                : 'warning'}>
                {baselineComparison.rowBandSetMatches ? 'Без изменений' : 'Изменено'}
              </PushStatusBadge>
            </dd>
          </div>
          <div>
            <dt>Действия по цветовым зонам</dt>
            <dd>
              {policy.zoneRules?.length ? policy.zoneRules.map(rule => (
                `${PUSH_SCORE_ZONE_SCOPE_LABELS[rule.scope]} · ${PUSH_SCORE_QUALITY_ZONE_LABELS[rule.zone]} → ${PUSH_SCORE_ZONE_ACTION_LABELS[rule.action]}`
              )).join('; ') : 'Нет дополнительных действий'}
            </dd>
          </div>
          <div>
            <dt>Пороговые условия ключевых проверок</dt>
            <dd>
              исходный 0.75 → {policy.floorRules.length > 0
                ? policy.floorRules.map(rule => (
                  `${pushScoreThresholdOperatorSymbol(rule.operator)} ${scoreLabel(rule.minimumScore)}`
                )).join(' / ')
                : 'новые настройки без порога'}{' '}
              <PushStatusBadge tone={baselineComparison.floorSetMatches ? 'informative' : 'warning'}>
                {baselineComparison.floorSetMatches ? 'Без изменений' : 'Изменено'}
              </PushStatusBadge>
            </dd>
          </div>
          <div>
            <dt>Минимальное покрытие</dt>
            <dd>
              исходное 0.90 → новое {scoreLabel(formula.minimumCoverage)}{' '}
              <PushStatusBadge tone={baselineComparison.coverageMatches ? 'informative' : 'warning'}>
                {baselineComparison.coverageMatches ? 'Без изменений' : 'Изменено'}
              </PushStatusBadge>
            </dd>
          </div>
          <div>
            <dt>Пакетная политика</dt>
            <dd>
              наследовать худшее решение: {policy.batchPolicy.inheritWorstRowVerdict ? 'да' : 'нет'}
              {' '}· частичный сбой: {pushMachineValueLabel(policy.batchPolicy.partialFailureAction)}
              {' '}· незавершённый аудит: {pushMachineValueLabel(policy.batchPolicy.incompleteAuditAction)}
              {' '}· минимум: {scoreLabel(policy.batchPolicy.minimumScore)}
              {' '}· ниже минимума: {pushMachineValueLabel(policy.batchPolicy.belowMinimumAction)}{' '}
              <PushStatusBadge tone={baselineComparison.batchPolicyMatches ? 'informative' : 'warning'}>
                {baselineComparison.batchPolicyMatches ? 'Без изменений' : 'Изменено'}
              </PushStatusBadge>
            </dd>
          </div>
          <div>
            <dt>Действие при неполном результате</dt>
            <dd>
              {pushMachineValueLabel(policy.incompleteResultAction)}{' '}
              <PushStatusBadge tone={baselineComparison.incompleteActionMatches ? 'informative' : 'warning'}>
                {baselineComparison.incompleteActionMatches ? 'Без изменений' : 'Изменено'}
              </PushStatusBadge>
            </dd>
          </div>
          <div>
            <dt>Контрольная сумма новых правил</dt>
            <dd>Ожидает авторитетного серверного расчёта; локальный JSON не считается источником истины</dd>
          </div>
        </dl>
      </section>

      <section className={styles.policySection} aria-labelledby="incomplete-policy-title">
        <div className={styles.sectionHeading}>
          <div>
            <h5 id="incomplete-policy-title">Покрытие и неполный результат</h5>
            <p>Показ предварительной оценки задают правила отсутствующих результатов формулы, а итог — правила решения.</p>
          </div>
        </div>
        <dl className={styles.policyFacts}>
          <div>
            <dt>Минимальное покрытие</dt>
            <dd>
              {percentageLabel(formula.minimumCoverage)} · настраивается в блоке «Параметры расчёта»
              <PushStatusBadge tone={coverageChanged ? 'warning' : 'informative'}>
                {coverageChanged
                  ? 'Изменено · нужна проверка на исторических аудитах'
                  : 'Исходное значение 0,90'}
              </PushStatusBadge>
            </dd>
          </div>
          <div>
            <dt>Незавершённый или недоступный результат</dt>
            <dd><PushStatusBadge tone="informative">{pushMachineValueLabel(policy.incompleteResultAction)}</PushStatusBadge></dd>
          </div>
          <div>
            <dt>Автоматическое прохождение</dt>
            <dd>Запрещено, пока выполнение не завершено</dd>
          </div>
        </dl>
      </section>

      <section className={styles.hardGatePolicy} aria-labelledby="platform-hard-gates-title">
        <Lock aria-hidden="true" />
        <div>
          <h5 id="platform-hard-gates-title">Обязательные системные ограничения · только чтение</h5>
          <p>
            Обязательные детерминированные правила проверяют неразрешённые подстановки,
            подтверждённые персональные данные (PII), открытые секреты и некорректный Unicode.
            Их нельзя отключить профилем.
          </p>
        </div>
        <PushStatusBadge tone="informative">Включены платформой</PushStatusBadge>
      </section>

      <section
        className={styles.policyPreview}
        aria-labelledby="server-decision-preview-title"
        data-policy-preview-authority="server"
      >
        <div className={styles.sectionHeading}>
          <div>
            <h5 id="server-decision-preview-title">Авторитетный серверный расчёт сценариев</h5>
            <p>
              Эти строки рассчитывают рабочая формула и серверные правила решения. Решение,
              нижние пороги, покрытие и причины приходят с сервера, а не вычисляются интерфейсом.
            </p>
          </div>
          {serverPreviewLoading && <PushSpinner size="tiny" label="Сервер рассчитывает сценарии…" />}
        </div>
        {!serverPreviewInputValid && (
          <PushText role="status">
            Серверный расчёт приостановлен: {serverPreviewValidationErrors[0]
              ?? 'добавьте корректные формулу и правила решения.'}
          </PushText>
        )}
        {serverPreviewErrors.length > 0 && (
          <PushFeedbackBanner intent="error" title="Часть серверного расчёта недоступна">
            <PushFeedbackBody>
              Сервер отклонил {serverPreviewErrors.length} сценариев. Исправьте правила или формулу
              либо повторите после обновления серверного контракта расчёта.
            </PushFeedbackBody>
          </PushFeedbackBanner>
        )}
        {firstServerPreview && (
          <dl className={styles.policyFacts} data-server-policy-digests="true">
            <div>
              <dt>Контрольная сумма формулы</dt>
              <dd><code>{firstServerPreview.formulaDigest}</code></dd>
            </div>
            <div>
              <dt>Контрольная сумма правил решения</dt>
              <dd><code>{firstServerPreview.decisionPolicyDigest}</code></dd>
            </div>
            <div>
              <dt>Контракт серверного расчёта / схема правил</dt>
              <dd>Подтверждён сервером</dd>
            </div>
            <div>
              <dt>Неизменяемый снимок правил</dt>
              <dd>
                <PushStatusBadge tone="informative">Снимок подтверждён сервером</PushStatusBadge>
              </dd>
            </div>
          </dl>
        )}
        <div className={styles.previewTableWrap}>
          <table>
            <caption>Сценарии §7.3 · авторитетный результат сервера</caption>
            <thead>
              <tr>
                <th>Сценарий</th><th>Оценка / покрытие</th><th>Состояние</th>
                <th>Диапазон</th><th>Решение</th><th>Сработавшие пороги</th>
                <th>Фактические вклады</th><th>Причины</th>
              </tr>
            </thead>
            <tbody>
              {serverScenarioDefinitions.map((definition, index) => {
                const result = serverScenarioQueries[index]?.data;
                const band = result?.bandCode
                  ? formula.displayBands.find(candidate => candidate.bandCode === result.bandCode)
                  : null;
                return (
                  <tr key={definition.id} data-server-policy-scenario={definition.id}>
                    <th scope="row">{definition.title}</th>
                    {result ? (
                      <>
                        <td>
                          <code>{scoreLabel(result.score)}</code>
                          <small>{result.coverage === null
                            ? 'покрытие —'
                            : `покрытие ${percentageLabel(result.coverage)}`}</small>
                        </td>
                        <td>{pushMachineValueLabel(result.scoreState)}</td>
                        <td>{result.bandCode
                          ? `${band?.label ?? result.bandCode} (${result.bandCode})`
                          : 'Нет визуального диапазона'}</td>
                        <td>
                          <PushStatusBadge tone={verdictTone(result.finalVerdict)}>
                            {pushMachineValueLabel(result.finalVerdict)}
                          </PushStatusBadge>
                        </td>
                        <td>{serverFloorLabel(result)}</td>
                        <td>{serverContributionLabel(result)}</td>
                        <td>
                          {(result.decisionPolicyOutcome.zoneEvaluations ?? []).map(zone => (
                            <span key={`${zone.scope}:${zone.target}`}>
                              {PUSH_SCORE_ZONE_SCOPE_LABELS[zone.scope]}{zone.scope === 'ROW' ? ''
                                : ` «${formula.groups.find(group => group.groupId === zone.target)?.label ?? zone.target}»`}
                              {' · '}{PUSH_SCORE_QUALITY_ZONE_LABELS[zone.zone]} → {PUSH_SCORE_ZONE_ACTION_LABELS[zone.action]}
                            </span>
                          ))}
                          <code>{result.reasonCodes.join(' · ')}</code>
                          <span>{result.decisionPolicyOutcome.decisionSources.join(' · ')}</span>
                        </td>
                      </>
                    ) : (
                      <td colSpan={7}>
                        {serverScenarioQueries[index]?.isError
                          ? 'Сценарий отклонён сервером'
                          : 'Ожидает серверного расчёта'}
                      </td>
                    )}
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </section>

      {!(policy.zoneRules?.length) && <section
        className={styles.policyPreview}
        aria-labelledby="decision-preview-title"
        data-policy-preview-authority="illustrative"
      >
        <div className={styles.sectionHeading}>
          <div>
            <h5 id="decision-preview-title">Объяснимый предварительный расчёт · локальная иллюстрация</h5>
            <p>
              Это локальные приблизительные примеры. Авторитетные оценка, покрытие, решение,
              нижние пороги и контрольные суммы находятся только в серверной таблице выше.
            </p>
          </div>
        </div>
        <div className={styles.previewTableWrap}>
          <table>
            <caption>Проверка включённых и невключённых границ решений по строкам</caption>
            <thead>
              <tr><th>Оценка</th><th>Диапазон</th><th>Решение</th><th>Почему</th></tr>
            </thead>
            <tbody>
              {boundaryPreview.map((probe) => (
                <tr key={probe.id}>
                  <td><code>{scoreLabel(probe.score)}</code></td>
                  <td>{probe.displayBand}</td>
                  <td><PushStatusBadge tone={verdictTone(probe.verdict)}>{pushMachineValueLabel(probe.verdict)}</PushStatusBadge></td>
                  <td>{probe.explanation}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <div className={styles.previewTableWrap}>
          <table>
            <caption>Сценарии отсутствующих и частичных результатов, нижних порогов и системных ограничений</caption>
            <thead>
              <tr>
                <th>Сценарий</th><th>Оценка / покрытие</th><th>Состояние</th>
                <th>Диапазон</th><th>Решение</th><th>Нижние пороги</th>
                <th>Фактические вклады</th><th>Источник и объяснение</th>
              </tr>
            </thead>
            <tbody>
              {scenarioPreview.map((scenario) => (
                <tr key={scenario.id}>
                  <th scope="row">{scenario.title}</th>
                  <td>
                    <code>{scoreLabel(scenario.score)}</code>
                    <small>покрытие {percentageLabel(scenario.coverage)}</small>
                  </td>
                  <td>{pushMachineValueLabel(scenario.state)}</td>
                  <td>{scenario.displayBand}</td>
                  <td><PushStatusBadge tone={verdictTone(scenario.verdict)}>{pushMachineValueLabel(scenario.verdict)}</PushStatusBadge></td>
                  <td>{scenario.floors}</td>
                  <td>{scenario.effectiveContributions}</td>
                  <td>
                    <code>{pushMachineValueLabel(scenario.source)}</code>
                    <span>{scenario.explanation}</span>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>}

    </section>
  );
};
