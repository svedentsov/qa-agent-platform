import {
  Button,
  Field,
  Input,
  Spinner,
  Textarea,
} from '@fluentui/react-components';
import { Add20Regular } from '@fluentui/react-icons';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import React, { useEffect, useMemo, useState } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { listPushEvaluationProjects } from './api';
import {
  createPushEvaluatorTemplate,
  createPushEvaluatorTemplateIdempotencyKey,
  listPushEvaluatorTemplates,
  type PushEvaluatorTemplateDefinitionSummaryV1,
} from './pushEvaluatorTemplateApi';
import { PushEvaluatorTemplateEditor } from './PushEvaluatorTemplatesPage';
import { pushErrorText } from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import styles from './PushEvaluatorLibraryWorkspace.module.css';

type CreateDraft = {
  evaluatorCode: string;
  familyCode: string;
  label: string;
  description: string;
};

const EMPTY_CREATE_DRAFT: CreateDraft = {
  evaluatorCode: 'CUSTOM_',
  familyCode: 'GENERAL',
  label: '',
  description: '',
};

const normalizedCode = (value: string): string => value
  .trim()
  .toUpperCase()
  .replace(/[^A-Z0-9_]/g, '_');

const selectedHref = (
  projectId: string,
  evaluatorCode = '',
  templateVersionId = '',
): string => {
  const parameters = new URLSearchParams();
  if (projectId) parameters.set('projectId', projectId);
  if (evaluatorCode) parameters.set('peek', evaluatorCode);
  if (templateVersionId) {
    parameters.set('templateVersionId', templateVersionId);
  }
  const query = parameters.toString();
  return `/ai-agent-testing/push-quality/evaluators${query ? `?${query}` : ''}`;
};

const matches = (
  item: PushEvaluatorTemplateDefinitionSummaryV1,
  query: string,
): boolean => {
  const needle = query.trim().toLocaleLowerCase('ru-RU');
  if (!needle) return true;
  return [
    item.evaluatorCode,
    item.label,
    item.description,
    item.familyCode,
  ].some(value => value.toLocaleLowerCase('ru-RU').includes(needle));
};

export const PushEvaluatorLibraryWorkspace: React.FC<{
  canManageGlobalCatalog?: boolean;
}> = ({ canManageGlobalCatalog = false }) => {
  const { navigate, replace, search } = useRouter();
  const queryClient = useQueryClient();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(
    state => state.setSelectedProjectId,
  );
  const parameters = useMemo(() => new URLSearchParams(search), [search]);
  const requestedProjectId = parameters.get('projectId') ?? '';
  const selectedCode = parameters.get('peek') ?? '';
  const selectedVersionId = parameters.get('templateVersionId') ?? '';
  const [projectId, setProjectId] = useState(
    requestedProjectId || storedProjectId || '',
  );
  const [query, setQuery] = useState('');
  const [showCreate, setShowCreate] = useState(false);
  const [createDraft, setCreateDraft] = useState<CreateDraft>(
    EMPTY_CREATE_DRAFT,
  );
  const [createBusy, setCreateBusy] = useState(false);
  const [createError, setCreateError] = useState('');

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });
  const catalog = useQuery({
    queryKey: ['push-quality', 'global-evaluator-catalog'],
    queryFn: listPushEvaluatorTemplates,
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) setProjectId(next);
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== requestedProjectId) {
      replace(selectedHref(next, selectedCode, selectedVersionId));
    }
  }, [
    projectId,
    projects.data,
    replace,
    requestedProjectId,
    selectedCode,
    selectedVersionId,
    setStoredProjectId,
    storedProjectId,
  ]);

  const items = useMemo(
    () => (catalog.data?.templates ?? [])
      .filter(item => matches(item, query))
      .sort((left, right) => left.label.localeCompare(
        right.label,
        'ru-RU',
      )),
    [catalog.data?.templates, query],
  );
  const selected = (catalog.data?.templates ?? []).find(
    item => item.evaluatorCode === selectedCode,
  ) ?? null;

  const changeProject = (next: string) => {
    setProjectId(next);
    setStoredProjectId(next || null);
    navigate(selectedHref(next, selectedCode, selectedVersionId));
  };

  const select = (item: PushEvaluatorTemplateDefinitionSummaryV1) => {
    navigate(selectedHref(
      projectId,
      item.evaluatorCode,
      item.currentVersionId ?? '',
    ));
  };

  const create = async () => {
    setCreateBusy(true);
    setCreateError('');
    try {
      const evaluatorCode = normalizedCode(createDraft.evaluatorCode);
      await createPushEvaluatorTemplate(
        {
          evaluatorCode,
          familyCode: normalizedCode(createDraft.familyCode),
          label: createDraft.label.trim(),
          description: createDraft.description.trim(),
        },
        createPushEvaluatorTemplateIdempotencyKey('create-global-evaluator'),
      );
      await queryClient.invalidateQueries({
        queryKey: ['push-quality', 'global-evaluator-catalog'],
      });
      setShowCreate(false);
      setCreateDraft(EMPTY_CREATE_DRAFT);
      navigate(selectedHref(projectId, evaluatorCode));
    } catch (caught) {
      setCreateError(pushErrorText(
        caught,
        'Не удалось создать глобальную проверку.',
      ));
    } finally {
      setCreateBusy(false);
    }
  };

  return (
    <PushQualitySectionShell
      activeSection="evaluators"
      layout="detail-first"
      projectId={projectId}
      onProjectChange={changeProject}
      actions={canManageGlobalCatalog ? (
        <Button
          appearance="primary"
          icon={<Add20Regular />}
          onClick={() => setShowCreate(value => !value)}
        >
          Новая проверка
        </Button>
      ) : undefined}
    >
      {showCreate && (
        <section className={styles.globalCreatePanel}>
          <h2>Новая глобальная проверка</h2>
          <p>
            Definition и все её версии создаются один раз для всей системы.
            В проектах настраиваются только привязки профиля и справочники.
          </p>
          <div className={styles.globalCreateGrid}>
            <Field label="Код">
              <Input
                value={createDraft.evaluatorCode}
                onChange={(_, data) => setCreateDraft(value => ({
                  ...value,
                  evaluatorCode: data.value,
                }))}
              />
            </Field>
            <Field label="Группа каталога">
              <Input
                value={createDraft.familyCode}
                onChange={(_, data) => setCreateDraft(value => ({
                  ...value,
                  familyCode: data.value,
                }))}
              />
            </Field>
            <Field label="Название">
              <Input
                value={createDraft.label}
                onChange={(_, data) => setCreateDraft(value => ({
                  ...value,
                  label: data.value,
                }))}
              />
            </Field>
            <Field label="Описание">
              <Textarea
                value={createDraft.description}
                onChange={(_, data) => setCreateDraft(value => ({
                  ...value,
                  description: data.value,
                }))}
              />
            </Field>
          </div>
          {createError && <p className={styles.globalError}>{createError}</p>}
          <div className={styles.globalCreateActions}>
            <Button onClick={() => setShowCreate(false)}>Отмена</Button>
            <Button
              appearance="primary"
              disabled={createBusy
                || !createDraft.label.trim()
                || !createDraft.description.trim()}
              onClick={() => void create()}
            >
              {createBusy ? 'Создаём…' : 'Создать'}
            </Button>
          </div>
        </section>
      )}

      <div className={styles.globalCatalogLayout}>
        <aside className={styles.globalCatalogList}>
          <div className={styles.globalCatalogToolbar}>
            <Input
              aria-label="Поиск проверок"
              placeholder="Поиск по каталогу"
              value={query}
              onChange={(_, data) => setQuery(data.value)}
            />
            <span>{items.length} из {catalog.data?.templates.length ?? 0}</span>
          </div>
          {catalog.isLoading && <Spinner label="Загружаем каталог…" />}
          {catalog.isError && (
            <p className={styles.globalError}>
              {pushErrorText(catalog.error, 'Не удалось загрузить каталог.')}
            </p>
          )}
          <div className={styles.globalCatalogItems}>
            {items.map(item => (
              <button
                type="button"
                key={item.evaluatorCode}
                className={item.evaluatorCode === selectedCode
                  ? styles.globalCatalogItemSelected
                  : styles.globalCatalogItem}
                onClick={() => select(item)}
              >
                <strong>{item.label}</strong>
                <code>{item.evaluatorCode}</code>
                <span>{item.familyCode} · {item.lifecycleState}</span>
              </button>
            ))}
          </div>
        </aside>

        <main className={styles.globalCatalogEditor}>
          {!selected && (
            <div className={styles.globalCatalogEmpty}>
              <h2>Единый глобальный каталог</h2>
              <p>
                Выберите проверку слева. Промпт, шкала, входы, примеры и
                immutable-версии настраиваются здесь в одном месте.
              </p>
            </div>
          )}
          {selected && canManageGlobalCatalog && (
            <PushEvaluatorTemplateEditor
              evaluatorCode={selected.evaluatorCode}
              templateVersionId={selectedVersionId}
              onTemplateVersionChange={versionId => {
                if (versionId !== selectedVersionId) {
                  replace(selectedHref(
                    projectId,
                    selected.evaluatorCode,
                    versionId,
                  ));
                }
              }}
              onTemplateChanged={() => {
                void queryClient.invalidateQueries({
                  queryKey: ['push-quality', 'global-evaluator-catalog'],
                });
              }}
            />
          )}
          {selected && !canManageGlobalCatalog && (
            <section className={styles.globalCatalogReadOnly}>
              <h2>{selected.label}</h2>
              <code>{selected.evaluatorCode}</code>
              <p>{selected.description}</p>
              <dl>
                <div><dt>Группа</dt><dd>{selected.familyCode}</dd></div>
                <div><dt>Состояние</dt><dd>{selected.lifecycleState}</dd></div>
                <div><dt>Ревизия</dt><dd>{selected.definitionRevision}</dd></div>
              </dl>
              <p>
                Редактирование глобального каталога доступно только
                администратору. В профиле проекта можно выбрать точную версию,
                группу оценки, вес, формулу и справочники.
              </p>
            </section>
          )}
        </main>
      </div>
    </PushQualitySectionShell>
  );
};

export default PushEvaluatorLibraryWorkspace;
