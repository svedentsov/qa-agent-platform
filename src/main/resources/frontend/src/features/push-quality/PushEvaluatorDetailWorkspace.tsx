import {
  Button,
  Field,
  Input,
  Text,
  Textarea,
} from '@fluentui/react-components';
import { ArrowLeft20Regular, Open20Regular } from '@fluentui/react-icons';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { AppPageState, AppStatusBadge } from '../../components/fluent';
import { type ColumnDef } from '../../components/table';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushEvaluator,
  getPushEvaluatorCapabilities,
  getPushEvaluatorDefinition,
  getPushEvaluatorExecution,
  getPushEvaluatorUsages,
  listPushEvaluatorExecutions,
  createPushEvaluatorIdempotencyKey,
  updatePushEvaluatorDefinition,
  type PushEvaluatorExecutionSummaryV1,
  type PushEvaluatorUsageRowV1,
} from './pushEvaluatorApi';
import { PushDataTable } from './PushDataTable';
import { PushEvaluatorPromptEditor } from './PushEvaluatorPromptEditor';
import { pushErrorText } from './pushQualityLabels';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import styles from './PushEvaluatorDetailWorkspace.module.css';

interface PushEvaluatorDetailWorkspaceProps {
  evaluatorCode: string;
}

type EvaluatorDetailSection = 'overview' | 'configuration' | 'runs';

const evaluatorSectionId = (section: EvaluatorDetailSection): string => (
  `push-evaluator-detail-section-${section}`
);

const evaluatorSectionFromLocation = (): EvaluatorDetailSection => {
  const section = decodeURIComponent(window.location.hash.replace(/^#/, ''))
    .replace(/^push-evaluator-detail-section-/, '');
  return section === 'configuration' || section === 'runs' ? section : 'overview';
};

const operationAllowed = (
  operations: Array<{ code: string; allowed: boolean }> | undefined,
  code: string,
): boolean => operations?.some(
  operation => operation.code === code && operation.allowed,
) ?? false;

const valueText = (value: unknown): string => (
  typeof value === 'string' ? value : JSON.stringify(value, null, 2)
);

const Payload = ({ title, value }: { title: string; value: unknown }) => (
  <div className={styles.payload}>
    <strong>{title}</strong>
    <pre>{valueText(value)}</pre>
  </div>
);

const formatDate = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  dateStyle: 'medium',
  timeStyle: 'short',
}).format(new Date(value));

const evaluatorValueLabel = (value: string | undefined | null): string => {
  if (!value) return '—';
  return ({
  ADDRESS_STYLE: 'Обращение и стиль',
  PROMO: 'Промо',
  BRAND_WORDS: 'Бренд и лексика',
  EMOJI: 'Эмодзи',
  LEGAL_SENSITIVE: 'Правовые и чувствительные темы',
  LENGTH: 'Длина',
  FORMAT: 'Формат',
  DETERMINISTIC: 'Детерминированная',
  SEMANTIC: 'Семантическая',
  HYBRID: 'Гибридная',
  REFERENCE_CONTEXT: 'По источнику истины',
  DECISION_ELIGIBLE: 'Влияет на решение',
  ADVISORY_ONLY: 'Только рекомендация',
  DEFERRED: 'Отложено',
  ALWAYS: 'Всегда',
  NO_CONTEXT_REQUIRED: 'Дополнительный контекст не требуется',
  REVIEW: 'Нужна ручная проверка',
  REVIEW_FACT_CHECK: 'Нужна проверка фактов',
  LOW: 'Низкая',
  MEDIUM: 'Средняя',
  HIGH: 'Высокая',
  ACTIVE_DRAFT: 'Активный черновик',
  PUBLISHED: 'Опубликован',
  HISTORICAL: 'Историческая версия',
  PACKAGED: 'Системная',
  PROJECT: 'Проектная',
  RULE_MAPPED: 'Связано с правилом',
  SOURCE_GAP: 'Пробел источника',
  CONFLICT: 'Конфликт источников',
  EDITORIAL_POLICY_OWNER: 'Владелец редакционной политики',
  BRAND_VOICE_OWNER: 'Владелец голоса бренда',
  EDITORIAL_LEXICON_OWNER: 'Владелец редакционного словаря',
  SOURCE_CURATION_OWNER: 'Владелец источников истины',
  NO_VIOLATIONS: 'Без нарушений',
  VIOLATIONS_FOUND: 'Есть нарушения',
  INCOMPLETE: 'Неполный запуск',
  FAILED: 'Ошибка',
  CANCELLED: 'Отменён',
  COMPLETED: 'Завершён',
  BINARY_DETERMINISTIC_100_0: 'Бинарная оценка: 100 или 0',
  ADVISORY_NO_SCORE: 'Рекомендация без влияния на балл',
  DEFERRED_NO_SCORE: 'Отложено без влияния на балл',
  CATEGORICAL: 'Категориальный результат',
  ADVISORY: 'Рекомендация',
  HIGHER_IS_BETTER: 'Чем выше, тем лучше',
  NEUTRAL: 'Без направления',
  }[value] ?? value.replaceAll('_', ' ').toLocaleLowerCase('ru-RU'));
};

const DetailList = ({ title, values }: { title: string; values: string[] }) => (
  <section className={styles.informationBlock}>
    <Text as="h4" weight="semibold">{title}</Text>
    {values.length > 0
      ? <ul>{values.map(value => <li key={value}>{evaluatorValueLabel(value)}</li>)}</ul>
      : <Text className={styles.meta}>Не требуется</Text>}
  </section>
);

export const PushEvaluatorDetailWorkspace: React.FC<
PushEvaluatorDetailWorkspaceProps
> = ({ evaluatorCode }) => {
  const { navigate, search } = useRouter();
  const queryClient = useQueryClient();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const projectId = useMemo(() => (
    new URLSearchParams(search).get('projectId') ?? storedProjectId ?? ''
  ), [search, storedProjectId]);
  const [selectedRunId, setSelectedRunId] = useState('');
  const [promptDirty, setPromptDirty] = useState(false);
  const [definitionLabel, setDefinitionLabel] = useState('');
  const [definitionDescription, setDefinitionDescription] = useState('');
  const [definitionBusy, setDefinitionBusy] = useState(false);
  const [definitionError, setDefinitionError] = useState('');
  const [selectedSection, setSelectedSection] = useState<EvaluatorDetailSection>(
    evaluatorSectionFromLocation,
  );

  const detail = useQuery({
    queryKey: pushQualityKeys.evaluatorDetail(projectId, evaluatorCode, 'current'),
    queryFn: () => getPushEvaluator(projectId, evaluatorCode),
    enabled: Boolean(projectId && evaluatorCode),
    ...pushIdentityQuery,
  });
  const capabilities = useQuery({
    queryKey: pushQualityKeys.evaluatorCapabilities(projectId),
    queryFn: () => getPushEvaluatorCapabilities(projectId),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const definition = useQuery({
    queryKey: pushQualityKeys.evaluatorDefinition(projectId, evaluatorCode),
    queryFn: () => getPushEvaluatorDefinition(projectId, evaluatorCode),
    enabled: Boolean(projectId && evaluatorCode),
    ...pushIdentityQuery,
  });
  const usage = useQuery({
    queryKey: pushQualityKeys.evaluatorUsage(projectId, evaluatorCode),
    queryFn: () => getPushEvaluatorUsages(projectId, evaluatorCode),
    enabled: Boolean(projectId && evaluatorCode),
    ...pushIdentityQuery,
  });
  const executions = useQuery({
    queryKey: pushQualityKeys.evaluatorExecutions(projectId, evaluatorCode, { limit: 100 }),
    queryFn: () => listPushEvaluatorExecutions(projectId, evaluatorCode, { limit: 100 }),
    enabled: Boolean(projectId && evaluatorCode),
    ...pushIdentityQuery,
  });
  const executionDetail = useQuery({
    queryKey: pushQualityKeys.evaluatorExecution(projectId, evaluatorCode, selectedRunId),
    queryFn: () => getPushEvaluatorExecution(projectId, evaluatorCode, selectedRunId),
    enabled: Boolean(projectId && evaluatorCode && selectedRunId),
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!definition.data) return;
    setDefinitionLabel(definition.data.resource.label);
    setDefinitionDescription(definition.data.resource.description);
    setDefinitionError('');
  }, [definition.data]);

  const canEditDefinition = Boolean(
    !capabilities.data?.readOnly
    && operationAllowed(capabilities.data?.operations, 'EDIT_EVALUATOR')
    && definition.data?.resource.actions.some(action => (
      action.code === 'EDIT_METADATA' && action.allowed
    )),
  );
  const definitionDirty = Boolean(definition.data) && (
    definitionLabel !== definition.data.resource.label
    || definitionDescription !== definition.data.resource.description
  );

  const cancelDefinitionChanges = useCallback(() => {
    if (!definition.data) return;
    setDefinitionLabel(definition.data.resource.label);
    setDefinitionDescription(definition.data.resource.description);
    setDefinitionError('');
  }, [definition.data]);

  const saveDefinitionChanges = useCallback(async () => {
    const current = definition.data;
    if (!current || !projectId || !canEditDefinition
      || !definitionLabel.trim() || !definitionDescription.trim()) return;
    setDefinitionBusy(true);
    setDefinitionError('');
    try {
      await updatePushEvaluatorDefinition(
        projectId,
        evaluatorCode,
        current.etag,
        createPushEvaluatorIdempotencyKey('detail-update-definition'),
        {
          label: definitionLabel.trim(),
          description: definitionDescription.trim(),
        },
      );
      await Promise.all([
        queryClient.invalidateQueries({
          queryKey: pushQualityKeys.evaluatorDefinition(projectId, evaluatorCode),
        }),
        queryClient.invalidateQueries({
          queryKey: pushQualityKeys.evaluatorDetail(projectId, evaluatorCode),
        }),
        queryClient.invalidateQueries({ queryKey: ['push-evaluator-catalog', projectId] }),
      ]);
    } catch (error) {
      setDefinitionError(pushErrorText(
        error,
        'Не удалось сохранить настройки проверки',
      ));
    } finally {
      setDefinitionBusy(false);
    }
  }, [
    canEditDefinition,
    definition.data,
    definitionDescription,
    definitionLabel,
    evaluatorCode,
    projectId,
    queryClient,
  ]);

  const libraryHref = `/ai-agent-testing/push-quality/evaluators?${new URLSearchParams({
    projectId,
  }).toString()}`;
  const exchanges = executionDetail.data?.llmExchanges ?? [];
  const selectedRun = executions.data?.items.find(run => run.runId === selectedRunId);
  const usageColumns = useMemo<ColumnDef<PushEvaluatorUsageRowV1>[]>(() => ([
    {
      key: 'profileName',
      label: 'Профиль',
      width: 'minmax(260px, 2fr)',
      sortable: true,
      visible: true,
      order: 1,
      render: row => <a href={row.href}>{row.profileName}</a>,
    },
    {
      key: 'kind',
      label: 'Состояние',
      width: 'minmax(150px, 1fr)',
      sortable: true,
      visible: true,
      order: 2,
      render: row => evaluatorValueLabel(row.kind),
    },
    {
      key: 'version',
      label: 'Версия',
      width: '100px',
      sortable: true,
      visible: true,
      order: 3,
      render: row => row.version ?? '—',
    },
    {
      key: 'resolutionMode',
      label: 'Подключение',
      width: 'minmax(180px, 1fr)',
      sortable: true,
      visible: true,
      order: 4,
      render: row => row.resolutionMode === 'EXPLICIT' ? 'Явное' : 'Через группу',
    },
  ]), []);
  const executionColumns = useMemo<ColumnDef<PushEvaluatorExecutionSummaryV1>[]>(() => ([
    {
      key: 'profileName',
      label: 'Профиль',
      width: 'minmax(260px, 2fr)',
      sortable: true,
      visible: true,
      order: 1,
      render: run => run.profileName,
    },
    {
      key: 'evaluatorVersion',
      label: 'Версия проверки',
      width: '140px',
      sortable: true,
      visible: true,
      order: 2,
      render: run => run.evaluatorVersion,
    },
    {
      key: 'familyCode',
      label: 'Категория',
      width: 'minmax(170px, 1fr)',
      sortable: true,
      visible: true,
      order: 3,
      render: run => <code>{run.familyCode}</code>,
    },
    {
      key: 'outcomeState',
      label: 'Результат',
      width: 'minmax(160px, 1fr)',
      sortable: true,
      visible: true,
      order: 3,
      render: run => (
        <AppStatusBadge tone={run.outcomeState === 'NO_VIOLATIONS'
          ? 'success' : run.outcomeState === 'VIOLATIONS_FOUND'
            ? 'warning' : 'neutral'}>
          {evaluatorValueLabel(run.outcomeState)}
        </AppStatusBadge>
      ),
    },
    {
      key: 'processedRows',
      label: 'Строки',
      width: '120px',
      sortable: true,
      visible: true,
      order: 4,
      render: run => `${run.processedRows} из ${run.totalRows}`,
    },
    {
      key: 'semanticAttemptCount',
      label: 'Вызовы LLM',
      width: '120px',
      sortable: true,
      visible: true,
      order: 5,
      render: run => run.semanticAttemptCount,
    },
    {
      key: 'startedAt',
      label: 'Запущено',
      width: 'minmax(180px, 1fr)',
      sortable: true,
      visible: true,
      order: 6,
      render: run => formatDate(run.startedAt),
    },
    {
      key: 'actions',
      label: 'Детали',
      width: '130px',
      sortable: false,
      visible: true,
      order: 7,
      align: 'center',
    },
  ]), []);
  const detailSections = useMemo(() => ([
    { id: 'overview', label: 'Обзор', panelId: evaluatorSectionId('overview') },
    {
      id: 'configuration',
      label: 'Настройка и версии',
      panelId: evaluatorSectionId('configuration'),
    },
    { id: 'runs', label: 'История вызовов', panelId: evaluatorSectionId('runs') },
  ] satisfies Array<{
    id: EvaluatorDetailSection;
    label: string;
    panelId: string;
  }>), []);

  const selectDetailSection = useCallback((nextSection: EvaluatorDetailSection) => {
    setSelectedSection(nextSection);
    const parameters = new URLSearchParams(window.location.search);
    const query = parameters.toString();
    navigate(`/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(
      evaluatorCode,
    )}${query ? `?${query}` : ''}#${evaluatorSectionId(nextSection)}`);
    window.requestAnimationFrame(() => {
      document.getElementById(evaluatorSectionId(nextSection))?.scrollIntoView?.({
        behavior: 'smooth',
        block: 'start',
      });
    });
  }, [evaluatorCode, navigate]);

  useEffect(() => {
    const syncHashNavigation = () => {
      const nextSection = evaluatorSectionFromLocation();
      setSelectedSection(nextSection);
      window.requestAnimationFrame(() => {
        document.getElementById(evaluatorSectionId(nextSection))?.scrollIntoView?.({
          behavior: 'smooth',
          block: 'start',
        });
      });
    };
    window.addEventListener('hashchange', syncHashNavigation);
    return () => window.removeEventListener('hashchange', syncHashNavigation);
  }, []);

  return (
    <PushQualitySectionShell
      activeSection="evaluators"
      projectId={projectId}
      title={detail.data?.summary.label ?? 'Настройка проверки'}
      breadcrumbFileName="Проверки"
      breadcrumbFileHref={`/ai-agent-testing/push-quality/evaluators?projectId=${encodeURIComponent(projectId)}`}
      onProjectChange={(nextProjectId) => {
        setStoredProjectId(nextProjectId);
        navigate(`/ai-agent-testing/push-quality/evaluators?projectId=${encodeURIComponent(nextProjectId)}`);
      }}
      navigationActions={(
        <Button
          appearance="subtle"
          icon={<ArrowLeft20Regular />}
          onClick={() => navigate(libraryHref)}
        >
          В библиотеку
        </Button>
      )}
      contextNavigation={{
        ariaLabel: 'Разделы проверки',
        selectedValue: selectedSection,
        items: detailSections,
        onSelect: id => selectDetailSection(id as EvaluatorDetailSection),
      }}
    >
      {!projectId ? (
        <AppPageState kind="empty" title="Выберите проект" />
      ) : detail.isLoading ? (
        <AppPageState kind="loading" title="Загружаем проверку…" />
      ) : detail.isError || !detail.data ? (
        <AppPageState
          kind="error"
          title="Не удалось загрузить проверку"
          description={pushErrorText(detail.error, 'Повторите загрузку страницы.')}
          actionLabel="Повторить"
          onAction={() => { void detail.refetch(); }}
        />
      ) : (
        <main className={styles.workspace}>
          <section
            className={styles.overview}
            id={evaluatorSectionId('overview')}
            aria-labelledby="evaluator-overview-title"
          >
            <header className={styles.heading}>
              <div className={styles.headingText}>
                <Text as="h2" id="evaluator-overview-title" size={700} weight="semibold">
                  {detail.data.summary.label}
                </Text>
                <Text className={styles.code}>{detail.data.summary.evaluatorCode}</Text>
              </div>
              <AppStatusBadge tone={detail.data.summary.lifecycleState === 'ACTIVE'
                ? 'success' : 'neutral'}>
                {detail.data.summary.lifecycleState === 'ACTIVE' ? 'Активна' : 'В архиве'}
              </AppStatusBadge>
            </header>

            <div className={styles.definitionForm}>
              <Field label="Название" required>
                <Input
                  aria-label="Название проверки"
                  value={definition.data ? definitionLabel : detail.data.summary.label}
                  readOnly={!canEditDefinition}
                  disabled={definitionBusy}
                  onChange={(_, data) => setDefinitionLabel(data.value)}
                />
              </Field>
              <Field label="Описание" required>
                <Textarea
                  aria-label="Описание проверки"
                  value={definition.data
                    ? definitionDescription
                    : detail.data.summary.description}
                  readOnly={!canEditDefinition}
                  disabled={definitionBusy}
                  resize="vertical"
                  onChange={(_, data) => setDefinitionDescription(data.value)}
                />
              </Field>
              {definitionError && <Text role="alert" className={styles.error}>{definitionError}</Text>}
              {definitionDirty && (
                <div className={styles.formActions}>
                  <Button
                    appearance="secondary"
                    disabled={definitionBusy}
                    onClick={cancelDefinitionChanges}
                  >
                    Отменить
                  </Button>
                  <Button
                    appearance="primary"
                    disabled={definitionBusy
                      || !definitionLabel.trim()
                      || !definitionDescription.trim()}
                    onClick={() => { void saveDefinitionChanges(); }}
                  >
                    {definitionBusy ? 'Сохраняем…' : 'Сохранить изменения'}
                  </Button>
                </div>
              )}
            </div>

            <dl className={styles.parameters} aria-label="Параметры проверки">
              <div><dt>Категория</dt><dd><code>{detail.data.summary.familyCode}</code></dd></div>
              <div><dt>Применимость</dt><dd>{evaluatorValueLabel(detail.data.summary.applicability)}</dd></div>
              <div><dt>Критичность</dt><dd>{evaluatorValueLabel(detail.data.summary.severity)}</dd></div>
              <div><dt>Версия политики</dt><dd>{detail.data.summary.versionRef.policyVersion}</dd></div>
              <div><dt>Ответственный</dt><dd>{evaluatorValueLabel(detail.data.summary.maintainer)}</dd></div>
              <div><dt>Владение</dt><dd>{evaluatorValueLabel(detail.data.summary.definitionOwnership)}</dd></div>
              <div><dt>Ревизия определения</dt><dd>{detail.data.summary.definitionRevision}</dd></div>
              <div><dt>Механизм</dt><dd>{detail.data.implementation.mechanisms.map(evaluatorValueLabel).join(', ')}</dd></div>
              <div><dt>Роль результата</dt><dd>{evaluatorValueLabel(detail.data.summary.authority)}</dd></div>
              <div><dt>Источник</dt><dd>{evaluatorValueLabel(detail.data.summary.sourceStatus)}</dd></div>
            </dl>
          </section>

          <section
            className={styles.section}
            id={evaluatorSectionId('configuration')}
            aria-labelledby="evaluator-configuration-title"
          >
            <Text as="h3" id="evaluator-configuration-title" size={600} weight="semibold">
              Настройка и версии
            </Text>
            <PushEvaluatorPromptEditor
              projectId={projectId}
              detail={detail.data}
              editing
              canEditPrompt={operationAllowed(
                capabilities.data?.operations,
                'VIEW_RAW_EVALUATOR_PROMPT',
              )}
              historicalDefinition={false}
              onDirtyChange={setPromptDirty}
            />
            {promptDirty && (
              <Text className={styles.meta}>Есть несохранённые изменения промпта.</Text>
            )}
            <div className={styles.informationGrid}>
              <DetailList
                title="Механизм"
                values={detail.data.implementation.mechanisms}
              />
              <DetailList
                title="Требования к контексту"
                values={detail.data.contextRequirements}
              />
              <DetailList
                title="Версионированные источники"
                values={detail.data.referenceRequirements}
              />
            </div>
            {detail.data.implementation.rulePromptCard && (
              <section className={styles.contentSection}>
                <Text as="h4" weight="semibold">Карта semantic-проверки</Text>
                <Text>{detail.data.implementation.rulePromptCard.objective}</Text>
                <Text className={styles.meta}>
                  Версия {detail.data.implementation.rulePromptCard.cardVersion};
                  {' '}примеров для проверки настройки: {
                    detail.data.implementation.rulePromptCard.developmentExampleCount
                  }.
                </Text>
                <div className={styles.informationGrid}>
                  <DetailList
                    title="Что считается нарушением"
                    values={detail.data.implementation.rulePromptCard.violationCriteria}
                  />
                  <DetailList
                    title="Что считается соответствием"
                    values={detail.data.implementation.rulePromptCard.compliantCriteria}
                  />
                  <DetailList
                    title="Исключения"
                    values={detail.data.implementation.rulePromptCard.exceptions}
                  />
                  <DetailList
                    title="Контекст для корректной оценки"
                    values={detail.data.implementation.rulePromptCard.requiredContext}
                  />
                </div>
              </section>
            )}
            <section className={styles.contentSection}>
              <Text as="h4" weight="semibold">Контракт результата</Text>
              <dl className={styles.parameters} aria-label="Контракт результата">
                <div><dt>Формат</dt><dd>{evaluatorValueLabel(detail.data.summary.resultContract.valueKind)}</dd></div>
                <div><dt>Направление оценки</dt><dd>{evaluatorValueLabel(detail.data.summary.resultContract.direction)}</dd></div>
                <div><dt>Правило результата</dt><dd>{evaluatorValueLabel(detail.data.summary.resultContract.outcomeMapping)}</dd></div>
                <div><dt>Доказательства</dt><dd>{detail.data.summary.resultContract.evidenceRequired ? 'Обязательны' : 'Не обязательны'}</dd></div>
              </dl>
            </section>
            <section className={styles.contentSection}>
              <div className={styles.sectionHeading}>
                <div>
                  <Text as="h4" weight="semibold">Использование в профилях</Text>
                  {usage.data?.summary.available && (
                    <Text className={styles.meta}>
                      Опубликовано: {usage.data.summary.publishedProfileCount};
                      {' '}активных черновиков: {usage.data.summary.activeDraftCount};
                      {' '}исторических версий: {usage.data.summary.historicalPublishedProfileCount}.
                    </Text>
                  )}
                </div>
              </div>
              {usage.isLoading ? (
                <AppPageState kind="loading" title="Загружаем использование…" />
              ) : usage.isError ? (
                <AppPageState
                  kind="error"
                  title="Не удалось загрузить использование"
                  description={pushErrorText(usage.error, 'Повторите запрос.')}
                  actionLabel="Повторить"
                  onAction={() => { void usage.refetch(); }}
                />
              ) : usage.data?.rows.length ? (
                <PushDataTable<PushEvaluatorUsageRowV1>
                  ariaLabel="Профили, использующие проверку"
                  tableId={`push-evaluator-detail-usage-${evaluatorCode}`}
                  data={usage.data.rows}
                  defaultColumns={usageColumns}
                  configurable={false}
                  pagination={{ initialPageSize: 20, pageSizeOptions: [20, 50] }}
                  getItemId={row => `${row.kind}-${row.draftId ?? row.profileId}`}
                  emptyMessage="Проверка пока не используется в профилях."
                />
              ) : (
                <AppPageState kind="empty" title="Проверка пока не используется в профилях" />
              )}
            </section>
          </section>

          <section
            className={styles.section}
            id={evaluatorSectionId('runs')}
            aria-labelledby="evaluator-runs-title"
          >
            <Text as="h3" id="evaluator-runs-title" size={600} weight="semibold">
              История вызовов
            </Text>
            <Text className={styles.meta}>
              Для LLM-проверок здесь отображаются фактически отправленный запрос и
              полученный ответ. Для детерминированных проверок LLM не используется.
            </Text>
            {executions.isLoading ? (
              <AppPageState kind="loading" title="Загружаем историю…" />
            ) : executions.isError ? (
              <AppPageState
                kind="error"
                title="Не удалось загрузить историю"
                description={pushErrorText(executions.error, 'Повторите запрос.')}
                actionLabel="Повторить"
                onAction={() => { void executions.refetch(); }}
              />
            ) : executions.data?.items.length === 0 ? (
              <AppPageState kind="empty" title="Запусков пока нет" />
            ) : (
              <>
                <PushDataTable<PushEvaluatorExecutionSummaryV1>
                  ariaLabel="История вызовов проверки"
                  tableId={`push-evaluator-detail-runs-${evaluatorCode}`}
                  data={executions.data?.items ?? []}
                  defaultColumns={executionColumns}
                  configurable={false}
                  pagination={{ initialPageSize: 20, pageSizeOptions: [20, 50, 100] }}
                  getItemId={run => run.runId}
                  onRowClick={run => setSelectedRunId(current => (
                    current === run.runId ? '' : run.runId
                  ))}
                  renderActions={run => (
                    <Button
                      appearance={selectedRunId === run.runId ? 'primary' : 'subtle'}
                      size="small"
                      onClick={() => setSelectedRunId(current => (
                        current === run.runId ? '' : run.runId
                      ))}
                    >
                      {selectedRunId === run.runId ? 'Скрыть' : 'Посмотреть'}
                    </Button>
                  )}
                  detailingIds={selectedRunId ? new Set([selectedRunId]) : undefined}
                  emptyMessage="Запусков пока нет."
                />
                {selectedRun && (
                  <div className={styles.detail} aria-label="Детали выбранного запуска">
                    <div className={styles.sectionHeading}>
                      <div>
                        <Text as="h4" weight="semibold">{selectedRun.profileName}</Text>
                        <Text className={styles.meta}>
                          Запуск {selectedRun.runId} · версия проверки {selectedRun.evaluatorVersion}
                        </Text>
                      </div>
                      <Button
                        appearance="subtle"
                        icon={<Open20Regular />}
                        onClick={() => navigate(selectedRun.runHref)}
                      >
                        Открыть весь аудит
                      </Button>
                    </div>
                    {executionDetail.isLoading ? (
                      <AppPageState kind="loading" title="Загружаем обращение…" />
                    ) : executionDetail.isError ? (
                      <AppPageState
                        kind="error"
                        title="Не удалось загрузить обращение"
                        description={pushErrorText(executionDetail.error, 'Повторите запрос.')}
                        actionLabel="Повторить"
                        onAction={() => { void executionDetail.refetch(); }}
                      />
                    ) : (
                      <>
                        {exchanges.map(exchange => (
                          <article className={styles.exchange} key={exchange.attemptId}>
                            <Text as="h4" weight="semibold">
                              Обращение {exchange.attemptId}
                            </Text>
                            <Text className={styles.meta}>
                              {exchange.taskType} · {exchange.model} · prompt {exchange.promptVersion}
                              {' · '}{exchange.inputTokens}/{exchange.outputTokens} токенов
                              {' · '}{exchange.latencyMillis} мс
                            </Text>
                            {exchange.llmRequestText !== null
                              ? <Payload title="Запрос в LLM" value={exchange.llmRequestText} />
                              : <Text>Запрос недоступен: {exchange.unavailableReason ?? 'нет данных'}.</Text>}
                            {exchange.llmResponseText !== null
                              ? <Payload title="Ответ LLM" value={exchange.llmResponseText} />
                              : <Text>Ответ недоступен: {exchange.unavailableReason ?? 'нет данных'}.</Text>}
                          </article>
                        ))}
                        {exchanges.length === 0
                          && detail.data.implementation.mechanisms.every(
                            mechanism => mechanism === 'DETERMINISTIC',
                          ) && <Text>Эта проверка выполняется без обращения к LLM.</Text>}
                        {exchanges.length === 0
                          && detail.data.implementation.mechanisms.some(
                            mechanism => mechanism === 'SEMANTIC' || mechanism === 'HYBRID',
                          ) && <Text>Для этого запуска точный обмен с LLM не сохранён.</Text>}
                        {executionDetail.data?.rows.map(row => (
                          <article className={styles.row} key={row.rowId}>
                            <Text weight="semibold">Строка {row.rowNumber}</Text>
                            <div className={styles.columns}>
                              <Payload title="Отправлено на проверку" value={row.inputValues} />
                              <Payload title="Получено от проверки" value={row.result} />
                            </div>
                          </article>
                        ))}
                      </>
                    )}
                  </div>
                )}
              </>
            )}
          </section>
        </main>
      )}
    </PushQualitySectionShell>
  );
};

export default PushEvaluatorDetailWorkspace;
