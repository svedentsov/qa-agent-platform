import {
  Button,
  Field,
  Input,
  Select,
  Text,
  Textarea,
} from '@fluentui/react-components';
import {
  Add20Regular,
  ArrowClockwise20Regular,
  Checkmark20Regular,
  Delete20Regular,
  Eye20Regular,
  Save20Regular,
} from '@fluentui/react-icons';
import React, { useEffect, useMemo, useState } from 'react';
import { diffLines } from 'diff';
import { AppPageState, AppStatusBadge } from '../../components/fluent';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  activatePushEvaluatorTemplate,
  createPushEvaluatorTemplateIdempotencyKey,
  createPushEvaluatorTemplateVersion,
  getPushEvaluatorTemplate,
  getPushEvaluatorTemplateVersion,
  listPushEvaluatorTemplates,
  movePushEvaluatorTemplateLabel,
  previewPushEvaluatorTemplate,
  type PushEvaluatorTemplateCatalogV1,
  type PushEvaluatorTemplateContentV1,
  type PushEvaluatorTemplateDetailV1,
  type PushEvaluatorTemplateEnvelope,
  type PushEvaluatorTemplateExampleV1,
  type PushEvaluatorTemplatePreviewV1,
  type PushEvaluatorTemplateRendererConfigurationV1,
  type PushEvaluatorTemplateVersionV1,
} from './pushEvaluatorTemplateApi';
import { pushErrorText } from './pushQualityLabels';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import styles from './PushEvaluatorTemplatesPage.module.css';

type TemplateDraft = {
  objective: string;
  applicability: string;
  violationCriteria: string;
  compliantCriteria: string;
  exclusions: string;
  exceptions: string;
  requiredContext: string;
  missingContextOutcome: PushEvaluatorTemplateContentV1['missingContextOutcome'];
  examples: PushEvaluatorTemplateExampleV1[];
  rendererConfiguration: PushEvaluatorTemplateRendererConfigurationV1 | null;
};

type TemplateExampleKind = PushEvaluatorTemplateExampleV1['kind'];
type TemplateExampleOutcome = PushEvaluatorTemplateExampleV1['expectedOutcome'];
type TemplateReasonCode = PushEvaluatorTemplateExampleV1['expectedReasonCodes'][number];
type TemplateEvidence = PushEvaluatorTemplateExampleV1['expectedEvidence'][number];

const lines = (values: string[]): string => values.join('\n');

const parseLines = (value: string): string[] => Array.from(new Set(
  value.split(/\r?\n/u).map(item => item.trim()).filter(Boolean),
));

const draftFrom = (content: PushEvaluatorTemplateContentV1): TemplateDraft => ({
  objective: content.objective,
  applicability: lines(content.applicability),
  violationCriteria: lines(content.violationCriteria),
  compliantCriteria: lines(content.compliantCriteria),
  exclusions: lines(content.exclusions),
  exceptions: lines(content.exceptions),
  requiredContext: lines(content.requiredContext),
  missingContextOutcome: content.missingContextOutcome,
  examples: content.examples.map(example => ({
    ...example,
    context: { ...example.context },
    expectedReasonCodes: [...example.expectedReasonCodes],
    expectedEvidence: example.expectedEvidence.map(evidence => ({ ...evidence })),
  })),
  rendererConfiguration: content.rendererConfiguration
    ? {
      ...content.rendererConfiguration,
      missingContextDecisions: {
        ...content.rendererConfiguration.missingContextDecisions,
      },
    }
    : null,
});

const contentFrom = (draft: TemplateDraft): PushEvaluatorTemplateContentV1 => {
  if (!draft.rendererConfiguration) {
    throw new Error('У исторической версии нет управляемой конфигурации renderer.');
  }
  return {
    contentVersion: 'push-evaluator-template-content-v2',
    objective: draft.objective.trim(),
    applicability: parseLines(draft.applicability),
    violationCriteria: parseLines(draft.violationCriteria),
    compliantCriteria: parseLines(draft.compliantCriteria),
    exclusions: parseLines(draft.exclusions),
    exceptions: parseLines(draft.exceptions),
    requiredContext: parseLines(draft.requiredContext),
    missingContextOutcome: draft.missingContextOutcome,
    examples: draft.examples.map(example => ({
      ...example,
      title: example.title.trim(),
      description: example.description.trim(),
      context: { ...example.context },
      expectedReasonCodes: [...example.expectedReasonCodes],
      expectedEvidence: example.expectedEvidence.map(evidence => ({
        ...evidence,
        exactExcerpt: evidence.exactExcerpt.trim(),
      })),
    })),
    rendererConfiguration: {
      ...draft.rendererConfiguration,
      promptTemplate: draft.rendererConfiguration.promptTemplate.trim(),
      listItemTemplate: draft.rendererConfiguration.listItemTemplate.trim(),
      emptyListText: draft.rendererConfiguration.emptyListText.trim(),
      exampleTemplate: draft.rendererConfiguration.exampleTemplate.trim(),
      contextEntryTemplate: draft.rendererConfiguration.contextEntryTemplate.trim(),
      evidenceTemplate: draft.rendererConfiguration.evidenceTemplate.trim(),
      missingContextDecisions: {
        ...draft.rendererConfiguration.missingContextDecisions,
      },
    },
  };
};

const emptyDraft: TemplateDraft = {
  objective: '',
  applicability: '',
  violationCriteria: '',
  compliantCriteria: '',
  exclusions: '',
  exceptions: '',
  requiredContext: '',
  missingContextOutcome: 'NO_CONTEXT_REQUIRED',
  examples: [],
  rendererConfiguration: null,
};

const EXAMPLE_KIND_OPTIONS: Array<{ value: TemplateExampleKind; label: string }> = [
  { value: 'COMPLIANT', label: 'Соответствие' },
  { value: 'VIOLATION', label: 'Нарушение' },
  { value: 'NEAR_MISS', label: 'Пограничный случай' },
  { value: 'EXCEPTION', label: 'Исключение' },
  { value: 'MISSING_CONTEXT', label: 'Нет контекста' },
];

const OUTCOME_OPTIONS: Array<{ value: TemplateExampleOutcome; label: string }> = [
  { value: 'COMPLIANT', label: 'Соответствие' },
  { value: 'MINOR_DEVIATION', label: 'Небольшое отклонение' },
  { value: 'MAJOR_DEVIATION', label: 'Существенное отклонение' },
  { value: 'VIOLATION', label: 'Нарушение' },
  { value: 'REVIEW', label: 'Ручная проверка' },
  { value: 'ABSTAIN', label: 'Недостаточно данных' },
];

const REASON_CODE_OPTIONS: Array<{ value: TemplateReasonCode; label: string }> = [
  { value: 'RULE_COMPLIANT', label: 'Правило соблюдено' },
  { value: 'MINOR_DEVIATION_OBSERVED', label: 'Небольшое отклонение' },
  { value: 'MAJOR_DEVIATION_OBSERVED', label: 'Существенное отклонение' },
  { value: 'RULE_VIOLATION_OBSERVED', label: 'Нарушение правила' },
  { value: 'MANUAL_REVIEW_REQUIRED', label: 'Нужна ручная проверка' },
];

const newExample = (): PushEvaluatorTemplateExampleV1 => ({
  kind: 'COMPLIANT',
  title: '',
  description: '',
  context: {},
  expectedOutcome: 'COMPLIANT',
  expectedReasonCodes: ['RULE_COMPLIANT'],
  expectedEvidence: [],
});

const versionLabel = (version: PushEvaluatorTemplateDetailV1['versions'][number]): string => {
  const labels = [
    version.current ? 'текущая' : '',
    version.production ? 'production' : '',
  ].filter(Boolean).join(', ');
  return `v${version.version}${labels ? ` · ${labels}` : ''}`;
};

export const PushEvaluatorTemplatesPage: React.FC = () => {
  const { navigate, search } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const projectId = useMemo(() => (
    new URLSearchParams(search).get('projectId') ?? storedProjectId ?? ''
  ), [search, storedProjectId]);
  const [catalog, setCatalog] = useState<PushEvaluatorTemplateCatalogV1 | null>(null);
  const [selectedCode, setSelectedCode] = useState('');
  const [detail, setDetail] = useState<PushEvaluatorTemplateEnvelope<PushEvaluatorTemplateDetailV1> | null>(null);
  const [selectedVersionId, setSelectedVersionId] = useState('');
  const [version, setVersion] = useState<PushEvaluatorTemplateEnvelope<PushEvaluatorTemplateVersionV1> | null>(null);
  const [draft, setDraft] = useState<TemplateDraft>(emptyDraft);
  const [preview, setPreview] = useState<PushEvaluatorTemplatePreviewV1 | null>(null);
  const [query, setQuery] = useState('');
  const [loadingCatalog, setLoadingCatalog] = useState(true);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');

  const loadCatalog = async () => {
    setLoadingCatalog(true);
    try {
      const loaded = await listPushEvaluatorTemplates();
      setCatalog(loaded);
      setSelectedCode(current => current || loaded.templates[0]?.evaluatorCode || '');
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось загрузить шаблоны проверок.'));
    } finally {
      setLoadingCatalog(false);
    }
  };

  useEffect(() => {
    void loadCatalog();
  }, []);

  useEffect(() => {
    if (!selectedCode) {
      setDetail(null);
      setVersion(null);
      return;
    }
    let active = true;
    setLoadingDetail(true);
    setError('');
    setNotice('');
    setPreview(null);
    void getPushEvaluatorTemplate(selectedCode).then(loaded => {
      if (!active) return;
      setDetail(loaded);
      const nextVersionId = loaded.resource.definition.currentVersionId
        ?? loaded.resource.versions[0]?.versionId
        ?? '';
      setSelectedVersionId(nextVersionId);
    }).catch(caught => {
      if (active) setError(pushErrorText(caught, 'Не удалось открыть шаблон.'));
    }).finally(() => {
      if (active) setLoadingDetail(false);
    });
    return () => {
      active = false;
    };
  }, [selectedCode]);

  useEffect(() => {
    const selectedVersionBelongsToDetail = Boolean(
      selectedCode
        && selectedVersionId
        && detail?.resource.definition.evaluatorCode === selectedCode
        && detail.resource.versions.some(item => item.versionId === selectedVersionId),
    );
    if (!selectedVersionBelongsToDetail) {
      setVersion(null);
      return;
    }
    let active = true;
    setLoadingDetail(true);
    setPreview(null);
    void getPushEvaluatorTemplateVersion(selectedCode, selectedVersionId).then(loaded => {
      if (!active) return;
      setVersion(loaded);
      setDraft(draftFrom(loaded.resource.content));
    }).catch(caught => {
      if (active) setError(pushErrorText(caught, 'Не удалось загрузить версию шаблона.'));
    }).finally(() => {
      if (active) setLoadingDetail(false);
    });
    return () => {
      active = false;
    };
  }, [detail, selectedCode, selectedVersionId]);

  const filteredTemplates = useMemo(() => {
    const normalized = query.trim().toLocaleLowerCase('ru-RU');
    return (catalog?.templates ?? []).filter(template => !normalized
      || template.label.toLocaleLowerCase('ru-RU').includes(normalized)
      || template.evaluatorCode.toLocaleLowerCase('ru-RU').includes(normalized)
      || template.familyCode.toLocaleLowerCase('ru-RU').includes(normalized));
  }, [catalog, query]);
  const compiledPromptDiff = useMemo(() => (
    preview && version
      ? diffLines(version.resource.compiledPrompt, preview.compiledPrompt)
      : []
  ), [preview, version]);

  const currentVersionId = detail?.resource.definition.currentVersionId ?? null;
  const isCurrent = Boolean(version && version.resource.versionId === currentVersionId);
  const isProduction = Boolean(version?.resource.production);
  const canActivate = Boolean(
    detail?.resource.definition.lifecycleState === 'DRAFT'
      && version?.resource.current
      && version.resource.production,
  );

  const refreshDetail = async (
    code: string,
    nextVersionId = selectedVersionId,
  ) => {
    const loaded = await getPushEvaluatorTemplate(code);
    setDetail(loaded);
    setCatalog(await listPushEvaluatorTemplates());
    const target = nextVersionId || loaded.resource.definition.currentVersionId || '';
    setSelectedVersionId(target);
    if (target) {
      const loadedVersion = await getPushEvaluatorTemplateVersion(code, target);
      setVersion(loadedVersion);
      setDraft(draftFrom(loadedVersion.resource.content));
    }
  };

  const buildContent = (): PushEvaluatorTemplateContentV1 => {
    const content = contentFrom(draft);
    if (!content.objective || content.violationCriteria.length === 0
      || content.compliantCriteria.length === 0) {
      throw new Error('Заполните цель, критерии нарушения и критерии соответствия.');
    }
    return content;
  };

  const runPreview = async () => {
    if (!selectedCode || busy) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      const loaded = await previewPushEvaluatorTemplate(selectedCode, {
        content: buildContent(),
      });
      setPreview(loaded);
      setNotice(loaded.lintIssues.length === 0
        ? 'Preview построен, ошибок lint нет.'
        : `Preview построен: замечаний lint — ${loaded.lintIssues.length}.`);
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось построить preview.'));
    } finally {
      setBusy(false);
    }
  };

  const saveVersion = async () => {
    if (!selectedCode || !detail || !version || !isCurrent || busy) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      const created = await createPushEvaluatorTemplateVersion(
        selectedCode,
        detail.etag,
        createPushEvaluatorTemplateIdempotencyKey(`${selectedCode.toLowerCase()}-version`),
        {
          baseVersionId: currentVersionId,
          content: buildContent(),
          modelConfiguration: version.resource.modelConfiguration,
          runtimeConfiguration: version.resource.runtimeConfiguration,
        },
      );
      setSelectedVersionId(created.resource.versionId);
      setVersion(created);
      setDraft(draftFrom(created.resource.content));
      await refreshDetail(selectedCode, created.resource.versionId);
      setPreview(null);
      setNotice(`Создана неизменяемая версия v${created.resource.version}.`);
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось создать версию шаблона.'));
    } finally {
      setBusy(false);
    }
  };

  const publishVersion = async () => {
    if (!selectedCode || !detail || !version || !isCurrent || busy) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await movePushEvaluatorTemplateLabel(
        selectedCode,
        'PRODUCTION',
        detail.etag,
        { versionId: version.resource.versionId },
      );
      await refreshDetail(selectedCode, version.resource.versionId);
      setNotice(`Версия v${version.resource.version} назначена production.`);
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось назначить production-версию.'));
    } finally {
      setBusy(false);
    }
  };

  const activateTemplate = async () => {
    if (!selectedCode || !detail || !version || !canActivate || busy) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await activatePushEvaluatorTemplate(
        selectedCode,
        detail.etag,
        { versionId: version.resource.versionId },
      );
      await refreshDetail(selectedCode, version.resource.versionId);
      setNotice('Шаблон активирован для создания новых проектных проверок.');
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось активировать шаблон.'));
    } finally {
      setBusy(false);
    }
  };

  const updateExample = (
    index: number,
    next: PushEvaluatorTemplateExampleV1,
  ) => {
    setDraft(current => ({
      ...current,
      examples: current.examples.map((example, candidateIndex) => (
        candidateIndex === index ? next : example
      )),
    }));
  };

  const removeExample = (index: number) => {
    setDraft(current => ({
      ...current,
      examples: current.examples.filter((_, candidateIndex) => candidateIndex !== index),
    }));
  };

  return (
    <PushQualitySectionShell
      activeSection="templates"
      title="Шаблоны проверок"
      projectId={projectId}
      actions={(
        <Button
          icon={<ArrowClockwise20Regular />}
          onClick={() => { void loadCatalog(); }}
          disabled={loadingCatalog || busy}
        >
          Обновить
        </Button>
      )}
      onProjectChange={(nextProjectId) => {
        setStoredProjectId(nextProjectId || null);
        navigate(`/ai-agent-testing/push-quality/templates${nextProjectId
          ? `?projectId=${encodeURIComponent(nextProjectId)}` : ''}`);
      }}
    >
      <main className={styles.page}>
        <header className={styles.intro}>
          <div>
            <Text as="h2" size={600} weight="semibold">Бизнес-правила проверок</Text>
            <Text className={styles.subtitle}>
              Редактируйте понятные правила и примеры. Новые проекты получают точную production-версию из БД.
            </Text>
          </div>
          <Text className={styles.catalogCount}>
            {catalog ? `${catalog.templates.length} шаблонов` : 'Загрузка каталога…'}
          </Text>
        </header>

        {error && <div role="alert" className={styles.error}>{error}</div>}
        {notice && <div role="status" className={styles.notice}>{notice}</div>}

        <div className={styles.layout}>
        <aside className={styles.catalog} aria-label="Каталог шаблонов проверок">
          <Field label="Поиск">
            <Input
              value={query}
              onChange={(_, data) => setQuery(data.value)}
              placeholder="Название, код или семейство"
            />
          </Field>
          {loadingCatalog ? (
            <AppPageState kind="loading" title="Загружаем шаблоны…" />
          ) : filteredTemplates.length === 0 ? (
            <AppPageState kind="empty" title="Шаблоны не найдены" />
          ) : (
            <ul className={styles.templateList}>
              {filteredTemplates.map(template => (
                <li key={template.evaluatorCode}>
                  <button
                    type="button"
                    className={`${styles.templateButton} ${selectedCode === template.evaluatorCode ? styles.templateButtonActive : ''}`}
                    onClick={() => setSelectedCode(template.evaluatorCode)}
                  >
                    <span className={styles.templateLabel}>{template.label}</span>
                    <code>{template.evaluatorCode}</code>
                    <span className={styles.templateMeta}>
                      {template.familyCode} · {template.lifecycleState}
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </aside>

        <section className={styles.editor} aria-label="Редактор шаблона проверки">
          {!selectedCode ? (
            <AppPageState kind="empty" title="Выберите шаблон" />
          ) : loadingDetail && !version ? (
            <AppPageState kind="loading" title="Загружаем версию…" />
          ) : !detail || !version ? (
            <AppPageState kind="error" title="Версия шаблона недоступна" />
          ) : (
            <>
              <div className={styles.editorHeader}>
                <div>
                  <div className={styles.titleLine}>
                    <Text as="h2" size={700} weight="semibold">{detail.resource.definition.label}</Text>
                    <AppStatusBadge tone={detail.resource.definition.lifecycleState === 'ACTIVE' ? 'success' : 'warning'}>
                      {detail.resource.definition.lifecycleState}
                    </AppStatusBadge>
                  </div>
                  <Text>{detail.resource.definition.description}</Text>
                  <div className={styles.coordinates}>
                    <code>{selectedCode}</code>
                    <span>revision {detail.resource.definition.definitionRevision}</span>
                  </div>
                </div>
                <Field label="Версия">
                  <Select
                    value={selectedVersionId}
                    onChange={event => setSelectedVersionId(event.target.value)}
                  >
                    {detail.resource.versions.map(item => (
                      <option key={item.versionId} value={item.versionId}>{versionLabel(item)}</option>
                    ))}
                  </Select>
                </Field>
              </div>

              {!isCurrent && (
                <div className={styles.historyNotice}>
                  Открыта историческая immutable-версия. Для редактирования выберите текущую.
                </div>
              )}

              <section className={styles.formSection} aria-labelledby="template-rule-heading">
                <div className={styles.sectionHeading}>
                  <div>
                    <Text id="template-rule-heading" as="h3" size={500} weight="semibold">Логика решения</Text>
                    <Text>Опишите одно наблюдаемое правило без технических деталей вызова модели.</Text>
                  </div>
                </div>
                <div className={styles.formGrid}>
                  <Field label="Цель проверки" className={styles.fullWidth}>
                    <Textarea
                      value={draft.objective}
                      onChange={(_, data) => setDraft(current => ({ ...current, objective: data.value }))}
                      resize="vertical"
                      readOnly={!isCurrent}
                    />
                  </Field>
                  <ListField label="Когда применять" value={draft.applicability} readOnly={!isCurrent}
                    onChange={value => setDraft(current => ({ ...current, applicability: value }))} />
                  <ListField label="Критерии нарушения" value={draft.violationCriteria} readOnly={!isCurrent}
                    onChange={value => setDraft(current => ({ ...current, violationCriteria: value }))} />
                  <ListField label="Критерии соответствия" value={draft.compliantCriteria} readOnly={!isCurrent}
                    onChange={value => setDraft(current => ({ ...current, compliantCriteria: value }))} />
                </div>
              </section>

              <section className={styles.formSection} aria-labelledby="template-context-heading">
                <div className={styles.sectionHeading}>
                  <div>
                    <Text id="template-context-heading" as="h3" size={500} weight="semibold">Контекст и границы</Text>
                    <Text>Зафиксируйте исключения и поведение при отсутствии обязательных данных.</Text>
                  </div>
                </div>
                <div className={styles.formGrid}>
                  <ListField label="Исключения из проверки" value={draft.exclusions} readOnly={!isCurrent}
                    onChange={value => setDraft(current => ({ ...current, exclusions: value }))} />
                  <ListField label="Разрешённые исключения" value={draft.exceptions} readOnly={!isCurrent}
                    onChange={value => setDraft(current => ({ ...current, exceptions: value }))} />
                  <ListField label="Обязательный контекст" value={draft.requiredContext} readOnly={!isCurrent}
                    onChange={value => setDraft(current => ({ ...current, requiredContext: value }))} />
                  <Field label="Если контекста нет">
                    <Select
                      value={draft.missingContextOutcome}
                      disabled={!isCurrent}
                      onChange={event => setDraft(current => ({
                        ...current,
                        missingContextOutcome: event.target.value as TemplateDraft['missingContextOutcome'],
                      }))}
                    >
                      <option value="NO_CONTEXT_REQUIRED">Контекст не нужен</option>
                      <option value="NOT_APPLICABLE">Не применимо</option>
                      <option value="REVIEW">Ручная проверка</option>
                      <option value="REVIEW_FACT_CHECK">Проверка фактов</option>
                      <option value="DEFERRED">Отложить</option>
                    </Select>
                  </Field>
                </div>
              </section>

              <ExamplesEditor
                value={draft.examples}
                readOnly={!isCurrent}
                onAdd={() => setDraft(current => ({
                  ...current,
                  examples: [...current.examples, newExample()],
                }))}
                onChange={updateExample}
                onRemove={removeExample}
              />

              <RendererConfigurationEditor
                value={draft.rendererConfiguration}
                readOnly={!isCurrent}
                onChange={rendererConfiguration => setDraft(current => ({
                  ...current,
                  rendererConfiguration,
                }))}
              />

              <div className={styles.actions}>
                <Button icon={<Eye20Regular />} onClick={() => { void runPreview(); }} disabled={busy}>
                  Preview и lint
                </Button>
                <Button appearance="primary" icon={<Save20Regular />} onClick={() => { void saveVersion(); }} disabled={busy || !isCurrent}>
                  Создать новую версию
                </Button>
                <Button icon={<Checkmark20Regular />} onClick={() => { void publishVersion(); }} disabled={busy || !isCurrent || isProduction}>
                  Сделать production
                </Button>
                {detail.resource.definition.lifecycleState === 'DRAFT' && (
                  <Button appearance="primary" onClick={() => { void activateTemplate(); }} disabled={busy || !canActivate}>
                    Активировать шаблон
                  </Button>
                )}
              </div>

              <section className={styles.preview} aria-labelledby="compiled-prompt-heading">
                <div className={styles.previewHeading}>
                  <Text id="compiled-prompt-heading" as="h3" size={500} weight="semibold">Скомпилированный prompt</Text>
                  <span>{preview ? `digest ${preview.promptDigest.slice(0, 12)}…` : `v${version.resource.version}`}</span>
                </div>
                {(preview?.lintIssues ?? version.resource.lintIssues).length > 0 && (
                  <ul className={styles.lintList}>
                    {(preview?.lintIssues ?? version.resource.lintIssues).map((issue, index) => (
                      <li key={`${issue.code}-${issue.line}-${issue.column}-${index}`}>
                        <strong>{issue.severity}</strong> · {issue.code}: {issue.message}
                      </li>
                    ))}
                  </ul>
                )}
                <details className={styles.previewDisclosure} open={Boolean(preview)}>
                  <summary>Показать полный текст, который получит модель</summary>
                  <pre>{preview?.compiledPrompt ?? version.resource.compiledPrompt}</pre>
                </details>
                {preview && (
                  <details className={styles.previewDisclosure}>
                    <summary>Изменения относительно v{version.resource.version}</summary>
                    <pre className={styles.promptDiff}>
                      {compiledPromptDiff.map((part, index) => (
                        <span
                          key={`${part.added ? 'added' : part.removed ? 'removed' : 'same'}-${index}`}
                          className={part.added
                            ? styles.promptDiffAdded
                            : part.removed ? styles.promptDiffRemoved : undefined}
                        >
                          {part.value}
                        </span>
                      ))}
                    </pre>
                  </details>
                )}
              </section>
            </>
          )}
          </section>
        </div>
      </main>
    </PushQualitySectionShell>
  );
};

const ExamplesEditor = ({
  value,
  readOnly,
  onAdd,
  onChange,
  onRemove,
}: {
  value: PushEvaluatorTemplateExampleV1[];
  readOnly: boolean;
  onAdd: () => void;
  onChange: (index: number, value: PushEvaluatorTemplateExampleV1) => void;
  onRemove: (index: number) => void;
}) => (
  <section className={styles.formSection} aria-labelledby="template-examples-heading">
    <div className={styles.sectionHeading}>
      <div>
        <Text id="template-examples-heading" as="h3" size={500} weight="semibold">Примеры решений</Text>
        <Text>Покажите модели позитивные, негативные и пограничные случаи без ручного редактирования JSON.</Text>
      </div>
      <Button icon={<Add20Regular />} onClick={onAdd} disabled={readOnly}>
        Добавить пример
      </Button>
    </div>

    {value.length === 0 ? (
      <div className={styles.examplesEmpty}>
        Примеров пока нет. Добавьте хотя бы один позитивный и один негативный случай.
      </div>
    ) : (
      <div className={styles.exampleList}>
        {value.map((example, index) => (
          <ExampleCard
            key={`${example.kind}-${index}`}
            index={index}
            value={example}
            readOnly={readOnly}
            onChange={next => onChange(index, next)}
            onRemove={() => onRemove(index)}
          />
        ))}
      </div>
    )}
  </section>
);

const RendererConfigurationEditor = ({
  value,
  readOnly,
  onChange,
}: {
  value: PushEvaluatorTemplateRendererConfigurationV1 | null;
  readOnly: boolean;
  onChange: (value: PushEvaluatorTemplateRendererConfigurationV1) => void;
}) => {
  if (!value) {
    return (
      <section className={styles.formSection} aria-labelledby="template-renderer-heading">
        <div className={styles.sectionHeading}>
          <div>
            <Text id="template-renderer-heading" as="h3" size={500} weight="semibold">
              Структура промпта
            </Text>
            <Text>
              Эта историческая v1-версия хранит только готовый prompt. Откройте текущую v2-версию для редактирования структуры.
            </Text>
          </div>
        </div>
      </section>
    );
  }

  const patch = (next: Partial<PushEvaluatorTemplateRendererConfigurationV1>) => onChange({
    ...value,
    ...next,
  });
  const patchDecision = (
    key: keyof PushEvaluatorTemplateRendererConfigurationV1['missingContextDecisions'],
    decision: string,
  ) => patch({
    missingContextDecisions: {
      ...value.missingContextDecisions,
      [key]: decision,
    },
  });

  return (
    <section className={styles.formSection} aria-labelledby="template-renderer-heading">
      <div className={styles.sectionHeading}>
        <div>
          <Text id="template-renderer-heading" as="h3" size={500} weight="semibold">
            Структура промпта
          </Text>
          <Text>
            Это часть immutable-версии. Preview ниже показывает точный текст, который получит модель; скрытого дополнения нет.
          </Text>
        </div>
      </div>
      <Field
        label="Шаблон полного промпта"
        hint="Обязательные placeholders: evaluatorCode, objective, applicability, violationCriteria, compliantCriteria, exclusions, exceptions, requiredContext, missingContextDecision, examples."
      >
        <Textarea
          value={value.promptTemplate}
          readOnly={readOnly}
          resize="vertical"
          className={styles.promptTemplateInput}
          onChange={(_, data) => patch({ promptTemplate: data.value })}
        />
      </Field>
      <details className={styles.rendererDetails}>
        <summary>Формат списков, примеров и решений без контекста</summary>
        <div className={styles.formGrid}>
          <Field label="Пункт списка" hint="Placeholder: item">
            <Input
              value={value.listItemTemplate}
              readOnly={readOnly}
              onChange={(_, data) => patch({ listItemTemplate: data.value })}
            />
          </Field>
          <Field label="Пустой список">
            <Input
              value={value.emptyListText}
              readOnly={readOnly}
              onChange={(_, data) => patch({ emptyListText: data.value })}
            />
          </Field>
          <Field
            label="Шаблон примера"
            hint="Placeholders: kind, title, description, context, expectedOutcome, reasonCodes, evidence."
            className={styles.fullWidth}
          >
            <Textarea
              value={value.exampleTemplate}
              readOnly={readOnly}
              resize="vertical"
              onChange={(_, data) => patch({ exampleTemplate: data.value })}
            />
          </Field>
          <Field label="Строка контекста" hint="Placeholders: key, value">
            <Input
              value={value.contextEntryTemplate}
              readOnly={readOnly}
              onChange={(_, data) => patch({ contextEntryTemplate: data.value })}
            />
          </Field>
          <Field label="Строка доказательства" hint="Placeholders: field, exactExcerpt">
            <Input
              value={value.evidenceTemplate}
              readOnly={readOnly}
              onChange={(_, data) => patch({ evidenceTemplate: data.value })}
            />
          </Field>
          <Field label="Контекст не требуется">
            <Input
              value={value.missingContextDecisions.noContextRequired}
              readOnly={readOnly}
              onChange={(_, data) => patchDecision('noContextRequired', data.value)}
            />
          </Field>
          <Field label="Не применимо">
            <Input
              value={value.missingContextDecisions.notApplicable}
              readOnly={readOnly}
              onChange={(_, data) => patchDecision('notApplicable', data.value)}
            />
          </Field>
          <Field label="Ручная проверка">
            <Input
              value={value.missingContextDecisions.review}
              readOnly={readOnly}
              onChange={(_, data) => patchDecision('review', data.value)}
            />
          </Field>
          <Field label="Проверка фактов">
            <Input
              value={value.missingContextDecisions.reviewFactCheck}
              readOnly={readOnly}
              onChange={(_, data) => patchDecision('reviewFactCheck', data.value)}
            />
          </Field>
          <Field label="Отложенное решение">
            <Input
              value={value.missingContextDecisions.deferred}
              readOnly={readOnly}
              onChange={(_, data) => patchDecision('deferred', data.value)}
            />
          </Field>
        </div>
      </details>
    </section>
  );
};

const ExampleCard = ({
  index,
  value,
  readOnly,
  onChange,
  onRemove,
}: {
  index: number;
  value: PushEvaluatorTemplateExampleV1;
  readOnly: boolean;
  onChange: (value: PushEvaluatorTemplateExampleV1) => void;
  onRemove: () => void;
}) => {
  const patch = (next: Partial<PushEvaluatorTemplateExampleV1>) => onChange({
    ...value,
    ...next,
  });
  const contextEntries = Object.entries(value.context);

  const updateContext = (
    entryIndex: number,
    nextKey: string,
    nextValue: string,
  ) => {
    const entries = contextEntries.map(([key, contextValue], candidateIndex) => (
      candidateIndex === entryIndex ? [nextKey, nextValue] : [key, contextValue]
    ));
    patch({ context: Object.fromEntries(entries.filter(([key]) => key.trim())) });
  };

  const updateEvidence = (
    evidenceIndex: number,
    next: TemplateEvidence,
  ) => patch({
    expectedEvidence: value.expectedEvidence.map((evidence, candidateIndex) => (
      candidateIndex === evidenceIndex ? next : evidence
    )),
  });

  return (
    <article className={styles.exampleCard} aria-label={`Пример решения ${index + 1}`}>
      <header className={styles.exampleHeader}>
        <div className={styles.exampleTitle}>
          <span className={styles.exampleNumber}>{index + 1}</span>
          <Text weight="semibold">Пример решения</Text>
        </div>
        <Button
          appearance="subtle"
          icon={<Delete20Regular />}
          aria-label={`Удалить пример ${index + 1}`}
          onClick={onRemove}
          disabled={readOnly}
        />
      </header>

      <div className={styles.exampleGrid}>
        <Field label="Тип примера">
          <Select
            value={value.kind}
            disabled={readOnly}
            onChange={event => patch({ kind: event.target.value as TemplateExampleKind })}
          >
            {EXAMPLE_KIND_OPTIONS.map(option => (
              <option key={option.value} value={option.value}>{option.label}</option>
            ))}
          </Select>
        </Field>
        <Field label="Ожидаемый результат">
          <Select
            value={value.expectedOutcome}
            disabled={readOnly}
            onChange={event => patch({ expectedOutcome: event.target.value as TemplateExampleOutcome })}
          >
            {OUTCOME_OPTIONS.map(option => (
              <option key={option.value} value={option.value}>{option.label}</option>
            ))}
          </Select>
        </Field>
        <Field label="Причина решения">
          <Select
            value={value.expectedReasonCodes[0] ?? ''}
            disabled={readOnly}
            onChange={event => patch({
              expectedReasonCodes: event.target.value
                ? [event.target.value as TemplateReasonCode] : [],
            })}
          >
            <option value="">Без reason code</option>
            {REASON_CODE_OPTIONS.map(option => (
              <option key={option.value} value={option.value}>{option.label}</option>
            ))}
          </Select>
        </Field>
        <Field label="Заголовок" className={styles.fullWidth}>
          <Input
            value={value.title}
            readOnly={readOnly}
            onChange={(_, data) => patch({ title: data.value })}
          />
        </Field>
        <Field label="Содержимое push" className={styles.fullWidth}>
          <Textarea
            value={value.description}
            readOnly={readOnly}
            resize="vertical"
            onChange={(_, data) => patch({ description: data.value })}
          />
        </Field>
      </div>

      <fieldset className={styles.subEditor}>
        <legend>Контекст примера</legend>
        {contextEntries.length === 0 ? (
          <Text className={styles.emptySubEditor}>Контекст не задан.</Text>
        ) : contextEntries.map(([key, contextValue], entryIndex) => (
          <div className={styles.keyValueRow} key={`${key}-${entryIndex}`}>
            <Input
              aria-label={`Ключ контекста ${entryIndex + 1}`}
              value={key}
              readOnly={readOnly}
              onChange={(_, data) => updateContext(entryIndex, data.value, contextValue)}
            />
            <Input
              aria-label={`Значение контекста ${entryIndex + 1}`}
              value={contextValue}
              readOnly={readOnly}
              onChange={(_, data) => updateContext(entryIndex, key, data.value)}
            />
            <Button
              appearance="subtle"
              icon={<Delete20Regular />}
              aria-label={`Удалить контекст ${entryIndex + 1}`}
              disabled={readOnly}
              onClick={() => patch({
                context: Object.fromEntries(
                  contextEntries.filter((_, candidateIndex) => candidateIndex !== entryIndex),
                ),
              })}
            />
          </div>
        ))}
        <Button
          appearance="subtle"
          icon={<Add20Regular />}
          disabled={readOnly || contextEntries.length >= 16}
          onClick={() => {
            let suffix = contextEntries.length + 1;
            while (Object.prototype.hasOwnProperty.call(
              value.context,
              `context_${suffix}`,
            )) suffix += 1;
            patch({ context: { ...value.context, [`context_${suffix}`]: '' } });
          }}
        >
          Добавить контекст
        </Button>
      </fieldset>

      <fieldset className={styles.subEditor}>
        <legend>Точное доказательство</legend>
        {value.expectedEvidence.length === 0 ? (
          <Text className={styles.emptySubEditor}>Для этого примера evidence не требуется.</Text>
        ) : value.expectedEvidence.map((evidence, evidenceIndex) => (
          <div className={styles.evidenceRow} key={`${evidence.field}-${evidenceIndex}`}>
            <Select
              aria-label={`Поле evidence ${evidenceIndex + 1}`}
              value={evidence.field}
              disabled={readOnly}
              onChange={event => updateEvidence(evidenceIndex, {
                ...evidence,
                field: event.target.value as TemplateEvidence['field'],
              })}
            >
              <option value="title">Заголовок</option>
              <option value="description">Содержимое push</option>
            </Select>
            <Input
              aria-label={`Точный фрагмент ${evidenceIndex + 1}`}
              value={evidence.exactExcerpt}
              readOnly={readOnly}
              placeholder="Точный фрагмент из сообщения"
              onChange={(_, data) => updateEvidence(evidenceIndex, {
                ...evidence,
                exactExcerpt: data.value,
              })}
            />
            <Button
              appearance="subtle"
              icon={<Delete20Regular />}
              aria-label={`Удалить evidence ${evidenceIndex + 1}`}
              disabled={readOnly}
              onClick={() => patch({
                expectedEvidence: value.expectedEvidence.filter(
                  (_, candidateIndex) => candidateIndex !== evidenceIndex,
                ),
              })}
            />
          </div>
        ))}
        <Button
          appearance="subtle"
          icon={<Add20Regular />}
          disabled={readOnly || value.expectedEvidence.length >= 2}
          onClick={() => patch({
            expectedEvidence: [
              ...value.expectedEvidence,
              { field: 'title', exactExcerpt: '' },
            ],
          })}
        >
          Добавить evidence
        </Button>
      </fieldset>
    </article>
  );
};

const ListField = ({
  label,
  value,
  readOnly,
  onChange,
}: {
  label: string;
  value: string;
  readOnly: boolean;
  onChange: (value: string) => void;
}) => (
  <Field label={label} hint="Один пункт на строку">
    <Textarea
      value={value}
      onChange={(_, data) => onChange(data.value)}
      resize="vertical"
      readOnly={readOnly}
    />
  </Field>
);

export default PushEvaluatorTemplatesPage;
