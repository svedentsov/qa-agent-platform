import {
  Button,
  MessageBar,
  MessageBarBody,
} from '@fluentui/react-components';
import React, {
  useEffect,
  useMemo,
  useReducer,
  useRef,
  useState,
} from 'react';
import type { ColumnDef } from '../../components/table';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { PushDataTable } from './PushDataTable';
import type { PushDecisionAction } from './types';
import {
  emptyPushPersonalizationBinding,
  pushPersonalizationBindingReducer,
} from './pushPersonalizationBinding';
import {
  pushBooleanLabel,
  pushMachineValueLabel,
} from './pushQualityLabels';
import { resolvePushQualityProjectId } from './pushQualityQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { PushPersonalizationDiagnosticsPanel } from './PushPersonalizationDiagnosticsPanel';
import styles from './PushQualityPage.module.css';
import {
  createPushActionDraft,
  createPushExperimentDraft,
  createPushUserContextDraft,
} from './pushPersonalizationDrafts';
import { usePushPersonalizationCommands } from './usePushPersonalizationCommands';
import { usePushPersonalizationResources } from './usePushPersonalizationResources';

const shortHash = (value: string): string => `${value.slice(0, 12)}…`;

const DECISION_ACTION_COLUMNS: ColumnDef<PushDecisionAction>[] = [
  {
    key: 'armCode',
    label: 'Вариант',
    width: 'minmax(140px, 0.7fr)',
    sortable: true,
    visible: true,
    order: 0,
  },
  {
    key: 'actionRef',
    label: 'Действие',
    width: 'minmax(240px, 1.3fr)',
    sortable: true,
    visible: true,
    order: 1,
    render: item => (
      <span className={styles.tableCellLine} title={item.actionRef}>
        {item.actionRef}
      </span>
    ),
  },
  {
    key: 'eligible',
    label: 'Допустимо',
    width: 'minmax(130px, 0.7fr)',
    sortable: true,
    visible: true,
    order: 2,
    render: item => pushBooleanLabel(item.eligible),
  },
  {
    key: 'relevanceStatus',
    label: 'Статус релевантности',
    width: '184px',
    sortable: false,
    visible: true,
    order: 3,
    render: item => pushMachineValueLabel(item.relevance.status),
  },
  {
    key: 'relevanceScore',
    label: 'Оценка релевантности',
    width: '176px',
    sortable: false,
    visible: true,
    order: 4,
    align: 'right',
    render: item => item.relevance.score.toLocaleString('ru-RU'),
  },
  {
    key: 'selectionPropensity',
    label: 'Вероятность выбора',
    width: 'minmax(180px, 0.9fr)',
    sortable: true,
    visible: true,
    order: 5,
    align: 'right',
  },
];

export const PushPersonalizationLabWorkspace: React.FC = () => {
  const { navigate, replace, search } = useRouter();
  const storedProjectId = useTestCasesStore(
    (state) => state.selectedProjectId,
  );
  const setStoredProjectId = useTestCasesStore(
    (state) => state.setSelectedProjectId,
  );
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [binding, dispatchBinding] = useReducer(
    pushPersonalizationBindingReducer,
    requestedProjectId || storedProjectId || '',
    emptyPushPersonalizationBinding,
  );
  const {
    projectId,
    contextId,
    experimentId,
    decision,
    sendEventId,
    outcomeRecorded,
    offlineReport,
  } = binding;
  const [subjectHash, setSubjectHash] = useState('');
  const [contextJson, setContextJson] = useState(
    JSON.stringify(createPushUserContextDraft(), null, 2),
  );
  const [actionRef, setActionRef] = useState('');
  const [rowEvaluationId, setRowEvaluationId] = useState('');
  const [actionJson, setActionJson] = useState(
    JSON.stringify(createPushActionDraft(), null, 2),
  );
  const [experimentJson, setExperimentJson] = useState(
    JSON.stringify(createPushExperimentDraft(), null, 2),
  );
  const [localError, setLocalError] = useState<string | null>(null);
  const activeProjectId = useRef(projectId);
  const draftProjectId = useRef(projectId);
  activeProjectId.current = projectId;
  useEffect(() => {
    if (draftProjectId.current === projectId) return;
    draftProjectId.current = projectId;
    setSubjectHash('');
    setContextJson(JSON.stringify(createPushUserContextDraft(), null, 2));
    setActionRef('');
    setRowEvaluationId('');
    setActionJson(JSON.stringify(createPushActionDraft(), null, 2));
    setExperimentJson(JSON.stringify(createPushExperimentDraft(), null, 2));
    setLocalError(null);
  }, [projectId]);

  const {
    actions,
    contexts,
    experiments,
    lift,
    projects,
    readiness,
    selectedExperiment,
    selectedExperimentDetails,
    shuffle,
  } = usePushPersonalizationResources(projectId, experimentId);

  useEffect(() => {
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) {
      activeProjectId.current = next;
      dispatchBinding({ type: 'PROJECT_CHANGED', projectId: next });
    }
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== requestedProjectId) {
      replace(
        `/ai-agent-testing/push-quality/personalization?projectId=${
          encodeURIComponent(next)
        }`,
      );
    }
  }, [
    projectId,
    projects.data,
    replace,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
  ]);

  useEffect(() => {
    if (!contexts.isSuccess) return;
    dispatchBinding({
      type: 'CONTEXTS_RECONCILED',
      projectId,
      contextIds: (contexts.data ?? []).map((context) => context.id),
    });
  }, [contexts.data, contexts.isSuccess, projectId]);

  useEffect(() => {
    if (!experiments.isSuccess) return;
    dispatchBinding({
      type: 'EXPERIMENTS_RECONCILED',
      projectId,
      experimentIds: (experiments.data ?? []).map(
        (experiment) => experiment.id,
      ),
    });
  }, [experiments.data, experiments.isSuccess, projectId]);

  const {
    decide,
    offline,
    outcome,
    publishContext,
    publishExperiment,
    registerAction,
    send,
  } = usePushPersonalizationCommands({
    activeProjectId,
    binding,
    dispatchBinding,
    drafts: {
      actionJson,
      actionRef,
      contextJson,
      experimentJson,
      rowEvaluationId,
      subjectHash,
    },
    selectedExperiment,
    selectedExperimentDetails: selectedExperimentDetails.data,
    setExperimentJson,
    setLocalError,
  });
  const switchProject = (value: string) => {
    activeProjectId.current = value;
    dispatchBinding({ type: 'PROJECT_CHANGED', projectId: value });
    setStoredProjectId(value || null);
    navigate(`/ai-agent-testing/push-quality/personalization${
      value ? `?projectId=${encodeURIComponent(value)}` : ''
    }`);
  };

  return (
    <PushQualitySectionShell
      activeSection="personalization"
      title="Персонализация push и онлайн-оценка"
      projectId={projectId}
      onProjectChange={switchProject}
    >
      <div className={styles.page} data-push-personalization-lab>
        <div className={styles.content}>
        <div className={`${styles.body} ${styles.workflowGrid}`}>
          {localError && (
            <section className={`${styles.card} ${styles.workflowToolbar}`}>
              <MessageBar intent="error">
                <MessageBarBody>{localError}</MessageBarBody>
              </MessageBar>
            </section>
          )}

          <section className={`${styles.card} ${styles.workflowCard}`}>
            <div className={styles.sectionHeading}>
              <div>
                <h2>1. Безопасный снимок контекста пользователя</h2>
                <p>
                  Только проектные SHA-256/HMAC и ограниченные признаки;
                  сырой идентификатор пользователя не принимается.
                </p>
              </div>
            </div>
            <div className={styles.formGrid}>
              <label className={`${styles.field} ${styles.fullWidth}`}>
                <span>
                  Хеш ключа получателя (64 шестнадцатеричных символа)
                </span>
                <input
                  value={subjectHash}
                  maxLength={64}
                  onChange={(event) => setSubjectHash(event.target.value)}
                />
              </label>
              <label className={`${styles.field} ${styles.fullWidth}`}>
                <span>Контекст пользователя (JSON)</span>
                <textarea
                  rows={12}
                  spellCheck={false}
                  value={contextJson}
                  onChange={(event) => setContextJson(event.target.value)}
                />
              </label>
            </div>
            <div className={styles.actions}>
              <Button
                appearance="primary"
                disabled={
                  !projectId
                  || subjectHash.trim().length !== 64
                  || publishContext.isPending
                }
                onClick={() => {
                  setLocalError(null);
                  publishContext.mutate();
                }}
              >
                Опубликовать снимок контекста
              </Button>
            </div>
          </section>

          <section className={`${styles.card} ${styles.workflowCard}`}>
            <div className={styles.sectionHeading}>
              <div>
                <h2>2. Действие из проверенной версии push</h2>
                <p>
                  Сервер принимает только доступную завершённую оценку
                  строки с вердиктом «Пройдено» и фиксирует хеш содержимого.
                </p>
              </div>
            </div>
            <div className={styles.formGrid}>
              <label className={styles.field}>
                <span>Идентификатор действия (actionRef)</span>
                <input
                  value={actionRef}
                  onChange={(event) => setActionRef(event.target.value)}
                />
              </label>
              <label className={styles.field}>
                <span>UUID оценки строки</span>
                <input
                  value={rowEvaluationId}
                  onChange={(event) => setRowEvaluationId(event.target.value)}
                />
              </label>
              <label className={`${styles.field} ${styles.fullWidth}`}>
                <span>Метаданные действия (JSON)</span>
                <textarea
                  rows={10}
                  spellCheck={false}
                  value={actionJson}
                  onChange={(event) => setActionJson(event.target.value)}
                />
              </label>
            </div>
            <div className={styles.actions}>
              <Button
                appearance="primary"
                disabled={
                  !projectId
                  || !actionRef.trim()
                  || !rowEvaluationId.trim()
                  || registerAction.isPending
                }
                onClick={() => {
                  setLocalError(null);
                  registerAction.mutate();
                }}
              >
                Зарегистрировать неизменяемое действие
              </Button>
              <Button
                appearance="secondary"
                disabled={!actions.data?.length}
                onClick={() => setExperimentJson(JSON.stringify(
                  createPushExperimentDraft(actions.data?.[0]?.id),
                  null,
                  2,
                ))}
              >
                Создать шаблон A/B-теста с контрольной группой
              </Button>
            </div>
          </section>

          <section className={`${styles.card} ${styles.workflowCard}`}>
            <div className={styles.sectionHeading}>
              <div>
                <h2>3. Неизменяемый эксперимент</h2>
                <p>
                  Распределение должно составлять ровно 10 000 базисных
                  пунктов и содержать один вариант без отправки
                  <code>NO_SEND</code>.
                </p>
              </div>
            </div>
            <label className={`${styles.field} ${styles.fullWidth}`}>
              <span>Эксперимент (JSON)</span>
              <textarea
                rows={18}
                spellCheck={false}
                value={experimentJson}
                onChange={(event) => setExperimentJson(event.target.value)}
              />
            </label>
            <div className={styles.actions}>
              <Button
                appearance="primary"
                disabled={!projectId || publishExperiment.isPending}
                onClick={() => {
                  setLocalError(null);
                  publishExperiment.mutate();
                }}
              >
                Опубликовать эксперимент
              </Button>
            </div>
          </section>

          <section className={`${styles.card} ${styles.workflowCard}`}>
            <div className={styles.sectionHeading}>
              <div>
                <h2>4. Связь решения, отправки и результата</h2>
                <p>
                  Решение регистрирует все варианты, их допустимость,
                  релевантность и точную вероятность выбора. Семантический
                  агент содержимого здесь ничего не выбирает.
                </p>
              </div>
            </div>
            <div className={styles.formGrid}>
              <label className={styles.field}>
                <span>Снимок контекста</span>
                <select
                  value={contextId}
                  onChange={(event) => {
                    dispatchBinding({
                      type: 'CONTEXT_SELECTED',
                      contextId: event.target.value,
                    });
                  }}
                >
                  <option value="">Выберите снимок</option>
                  {(contexts.data ?? []).map((item) => (
                    <option key={item.id} value={item.id}>
                      v{item.version} · {shortHash(item.subjectKeyHash)}
                    </option>
                  ))}
                </select>
              </label>
              <label className={styles.field}>
                <span>Эксперимент</span>
                <select
                  value={experimentId}
                  onChange={(event) => {
                    dispatchBinding({
                      type: 'EXPERIMENT_SELECTED',
                      experimentId: event.target.value,
                    });
                  }}
                >
                  <option value="">Выберите эксперимент</option>
                  {(experiments.data ?? []).map((item) => (
                    <option key={item.id} value={item.id}>
                      {item.experimentCode} · v{item.version}
                    </option>
                  ))}
                </select>
              </label>
            </div>
            <div className={styles.actions}>
              <Button
                appearance="primary"
                disabled={
                  !contextId || !experimentId || decide.isPending
                }
                onClick={() => {
                  setLocalError(null);
                  decide.mutate();
                }}
              >
                Получить решение
              </Button>
              {decision && !decision.noSend && (
                <Button
                  appearance="secondary"
                  disabled={send.isPending || Boolean(sendEventId)}
                  onClick={() => send.mutate()}
                >
                  Зафиксировать передачу провайдеру
                </Button>
              )}
              {decision && (
                <Button
                  appearance="secondary"
                  disabled={
                    outcome.isPending
                    || outcomeRecorded
                    || (!decision.noSend && !sendEventId)
                  }
                  onClick={() => outcome.mutate()}
                >
                  Зафиксировать основной результат
                </Button>
              )}
            </div>
            {decision && (
              <>
                <p>
                  Выбрано: <strong>{decision.selectedActionRef}</strong>
                  {' · '}
                  {pushMachineValueLabel(decision.policyKind)}
                  {' · вероятность='}
                  {decision.selectionPropensity}
                </p>
                <PushDataTable<PushDecisionAction>
                  tableId="push-quality-personalization-decision-actions-v2"
                  ariaLabel="Варианты решения персонализации"
                  data={decision.actions}
                  defaultColumns={DECISION_ACTION_COLUMNS}
                  getItemId={item => item.armCode}
                  pagination={false}
                />
              </>
            )}
          </section>

          <PushPersonalizationDiagnosticsPanel
            experimentId={experimentId}
            incrementalLift={lift}
            offlineEnabled={Boolean(selectedExperimentDetails.data)}
            offlinePending={offline.isPending}
            offlineReport={offlineReport}
            onEvaluateOffline={() => offline.mutate()}
            readiness={readiness}
            shuffleTest={shuffle}
          />
        </div>
      </div>
      </div>
    </PushQualitySectionShell>
  );
};
