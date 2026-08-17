import {
  Button,
  Field,
  Input,
  Spinner,
  Text,
  Textarea,
} from '@fluentui/react-components';
import {
  Add20Regular,
  ArrowClockwise20Regular,
  ArrowDown20Regular,
  ArrowUp20Regular,
  FullScreenMaximize20Regular,
  FullScreenMinimize20Regular,
  Open20Regular,
} from '@fluentui/react-icons';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import {
  CHECKBOX_COLUMN_WIDTH,
  type ColumnDef,
  DateCell,
  useTableSelection,
} from '../../components/table';
import type { ContextMenuItem } from '../../components/menu';
import {
  FilterButton,
  FilterControlsPanel,
  FilterField,
  FilterSelect,
  SearchInput,
  TableToolbarButton,
} from '../../components/table-toolbar';
import {
  AppDetailsDrawer,
  AppStatusBadge,
  type AppStatusTone,
} from '../../components/fluent';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { listPushEvaluationProjects } from './api';
import {
  createGlobalPushEvaluator,
  createGlobalPushEvaluatorIdempotencyKey,
  listGlobalPushEvaluators,
  type PushGlobalEvaluatorDefinitionSummaryV1,
} from './pushGlobalEvaluatorApi';
import { PushGlobalEvaluatorEditor } from './PushGlobalEvaluatorCatalogPage';
import { PushDataTable } from './PushDataTable';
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
  evaluatorVersionId = '',
): string => {
  const parameters = new URLSearchParams();
  if (projectId) parameters.set('projectId', projectId);
  if (evaluatorCode) parameters.set('peek', evaluatorCode);
  if (evaluatorVersionId) {
    parameters.set('evaluatorVersionId', evaluatorVersionId);
  }
  const query = parameters.toString();
  return `/ai-agent-testing/push-quality/evaluators${query ? `?${query}` : ''}`;
};

const matches = (
  item: PushGlobalEvaluatorDefinitionSummaryV1,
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

const lifecycleLabel = (state: string): string => ({
  ACTIVE: 'Активна',
  ARCHIVED: 'В архиве',
  DRAFT: 'Черновик',
}[state] ?? state);

const lifecycleTone = (state: string): AppStatusTone => ({
  ACTIVE: 'success',
  ARCHIVED: 'neutral',
  DRAFT: 'warning',
}[state] as AppStatusTone | undefined) ?? 'neutral';

const evaluatorColumns: ColumnDef<PushGlobalEvaluatorDefinitionSummaryV1>[] = [
  {
    key: 'checkbox',
    label: '',
    width: CHECKBOX_COLUMN_WIDTH,
    sortable: false,
    visible: true,
    order: 0,
    hideable: false,
  },
  {
    key: 'label',
    label: 'Название',
    width: 'minmax(200px, 1.1fr)',
    sortable: true,
    visible: true,
    order: 1,
    render: item => (
      <strong className={styles.evaluatorCellText} title={item.label}>
        {item.label}
      </strong>
    ),
  },
  {
    key: 'description',
    label: 'Описание',
    width: 'minmax(300px, 1.7fr)',
    sortable: true,
    visible: true,
    order: 2,
    render: item => (
      <span className={styles.evaluatorCellText} title={item.description}>
        {item.description}
      </span>
    ),
  },
  {
    key: 'evaluatorCode',
    label: 'Код',
    width: 'minmax(180px, 1fr)',
    sortable: true,
    visible: true,
    order: 3,
    render: item => <code>{item.evaluatorCode}</code>,
  },
  {
    key: 'familyCode',
    label: 'Группа',
    width: 'minmax(130px, .7fr)',
    sortable: true,
    visible: true,
    order: 4,
    render: item => <code>{item.familyCode}</code>,
  },
  {
    key: 'lifecycleState',
    label: 'Состояние',
    width: '112px',
    sortable: true,
    visible: true,
    order: 5,
    render: item => (
      <AppStatusBadge tone={lifecycleTone(item.lifecycleState)}>
        {lifecycleLabel(item.lifecycleState)}
      </AppStatusBadge>
    ),
  },
  {
    key: 'definitionRevision',
    label: 'Ревизия',
    width: '84px',
    align: 'right',
    sortable: true,
    visible: true,
    order: 6,
  },
  {
    key: 'currentVersionId',
    label: 'Текущая версия',
    width: 'minmax(150px, .85fr)',
    sortable: true,
    visible: true,
    order: 7,
    render: item => item.currentVersionId
      ? <code title={item.currentVersionId}>{item.currentVersionId}</code>
      : <span>—</span>,
  },
  {
    key: 'productionVersionId',
    label: 'Продакшен',
    width: 'minmax(150px, .85fr)',
    sortable: true,
    visible: true,
    order: 8,
    render: item => item.productionVersionId
      ? <code title={item.productionVersionId}>{item.productionVersionId}</code>
      : <span>—</span>,
  },
  {
    key: 'updatedAt',
    label: 'Обновлено',
    width: '152px',
    sortable: true,
    visible: true,
    order: 9,
    sortValue: item => Date.parse(item.updatedAt),
    render: item => <DateCell date={item.updatedAt} includeTime />,
  },
];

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
  const selectedVersionId = parameters.get('evaluatorVersionId') ?? '';
  const [projectId, setProjectId] = useState(
    requestedProjectId || storedProjectId || '',
  );
  const [query, setQuery] = useState('');
  const [showFilters, setShowFilters] = useState(false);
  const [lifecycleFilter, setLifecycleFilter] = useState('');
  const [familyFilter, setFamilyFilter] = useState('');
  const [showCreate, setShowCreate] = useState(false);
  const [peekExpanded, setPeekExpanded] = useState(false);
  const [createDraft, setCreateDraft] = useState<CreateDraft>(
    EMPTY_CREATE_DRAFT,
  );
  const [createBusy, setCreateBusy] = useState(false);
  const [createError, setCreateError] = useState('');
  const lastSelectedCodeRef = useRef(selectedCode);

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });
  const catalog = useQuery({
    queryKey: ['push-quality', 'global-evaluator-catalog'],
    queryFn: listGlobalPushEvaluators,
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
    () => (catalog.data?.evaluators ?? [])
      .filter(item => matches(item, query))
      .filter(item => !lifecycleFilter
        || item.lifecycleState === lifecycleFilter)
      .filter(item => !familyFilter || item.familyCode === familyFilter)
      .sort((left, right) => left.label.localeCompare(
        right.label,
        'ru-RU',
      )),
    [catalog.data?.evaluators, familyFilter, lifecycleFilter, query],
  );
  const familyOptions = useMemo(
    () => Array.from(new Set(
      (catalog.data?.evaluators ?? []).map(item => item.familyCode),
    )).sort((left, right) => left.localeCompare(right, 'ru-RU')),
    [catalog.data?.evaluators],
  );
  const itemIds = useMemo(
    () => items.map(item => item.evaluatorCode),
    [items],
  );
  const {
    selectedIds,
    isAllSelected,
    isIndeterminate,
    selectAll,
    selectRow,
    setSelectedIds,
  } = useTableSelection(itemIds);
  const activeFilters = Number(Boolean(lifecycleFilter))
    + Number(Boolean(familyFilter));
  const selected = (catalog.data?.evaluators ?? []).find(
    item => item.evaluatorCode === selectedCode,
  ) ?? null;
  const selectedIndex = items.findIndex(
    item => item.evaluatorCode === selectedCode,
  );

  useEffect(() => {
    if (selectedCode) lastSelectedCodeRef.current = selectedCode;
  }, [selectedCode]);

  const changeProject = (next: string) => {
    setProjectId(next);
    setStoredProjectId(next || null);
    navigate(selectedHref(next, selectedCode, selectedVersionId));
  };

  const select = useCallback((
    item: PushGlobalEvaluatorDefinitionSummaryV1,
  ) => {
    lastSelectedCodeRef.current = item.evaluatorCode;
    replace(selectedHref(
      projectId,
      item.evaluatorCode,
      item.currentVersionId ?? '',
    ));
  }, [projectId, replace]);

  const getEvaluatorContextMenuItems = useCallback((
    item: PushGlobalEvaluatorDefinitionSummaryV1,
  ): ContextMenuItem[] => [{
    key: 'open-evaluator',
    label: 'Открыть проверку',
    icon: <Open20Regular />,
    onClick: () => select(item),
  }], [select]);

  const selectByIndex = useCallback((index: number) => {
    const item = items[index];
    if (item) select(item);
  }, [items, select]);

  const closeDetail = useCallback(() => {
    setPeekExpanded(false);
    replace(selectedHref(projectId));
  }, [projectId, replace]);

  const restoreSelectedRowFocus = useCallback(() => {
    const selectedRow = Array.from(
      document.querySelectorAll<HTMLElement>('[data-table-row="true"]'),
    ).find(row => row.dataset.rowId === lastSelectedCodeRef.current);
    return selectedRow?.querySelector<HTMLElement>('[tabindex="0"]')
      ?? selectedRow
      ?? null;
  }, []);

  useEffect(() => {
    if (!selectedCode) return undefined;
    const navigatePeek = (event: KeyboardEvent) => {
      const target = event.target;
      if (target instanceof HTMLElement && (
        target.matches('input, textarea, select, [contenteditable="true"]')
        || target.closest('input, textarea, select, [contenteditable="true"]')
      )) return;
      const key = event.key.toLocaleLowerCase();
      if ((key === 'k' || event.key === 'ArrowUp') && selectedIndex > 0) {
        event.preventDefault();
        selectByIndex(selectedIndex - 1);
      }
      if ((key === 'j' || event.key === 'ArrowDown')
        && selectedIndex >= 0 && selectedIndex < items.length - 1) {
        event.preventDefault();
        selectByIndex(selectedIndex + 1);
      }
    };
    document.addEventListener('keydown', navigatePeek);
    return () => document.removeEventListener('keydown', navigatePeek);
  }, [items.length, selectByIndex, selectedCode, selectedIndex]);

  const create = async () => {
    setCreateBusy(true);
    setCreateError('');
    try {
      const evaluatorCode = normalizedCode(createDraft.evaluatorCode);
      await createGlobalPushEvaluator(
        {
          evaluatorCode,
          familyCode: normalizedCode(createDraft.familyCode),
          label: createDraft.label.trim(),
          description: createDraft.description.trim(),
        },
        createGlobalPushEvaluatorIdempotencyKey('create-global-evaluator'),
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
      <div className={styles.workspace}>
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
          <section
            className={styles.globalCatalogList}
            aria-label="Список проверок"
            data-evaluator-library-area="catalog"
          >
            {catalog.isError && (
              <p className={styles.globalError}>
                {pushErrorText(catalog.error, 'Не удалось загрузить каталог.')}
              </p>
            )}
            <PushDataTable
              ariaLabel="Глобальный каталог проверок"
              tableId="push-global-evaluator-catalog"
              className={styles.globalCatalogTable}
              data={items}
              defaultColumns={evaluatorColumns}
              configurable
              getItemId={item => item.evaluatorCode}
              selectedIds={selectedIds}
              onSelectRow={selectRow}
              onSelectAll={selectAll}
              onSelectIds={setSelectedIds}
              isAllSelected={isAllSelected}
              isIndeterminate={isIndeterminate}
              onRowClick={select}
              getAdditionalContextMenuItems={getEvaluatorContextMenuItems}
              detailingIds={selectedCode ? new Set([selectedCode]) : undefined}
              isLoading={catalog.isLoading}
              emptyMessage={query || activeFilters > 0
                ? 'Проверки по заданным параметрам не найдены.'
                : 'Глобальный каталог пока пуст.'}
              pagination={{ initialPageSize: 'all' }}
              toolbar={{
                className: styles.toolbar,
                left: (
                  <>
                    <SearchInput
                      aria-label="Поиск проверок"
                      placeholder="Поиск на текущей странице..."
                      value={query}
                      onChange={event => setQuery(event.target.value)}
                    />
                    <FilterButton
                      tooltip={activeFilters > 0
                        ? `Фильтры текущей страницы: ${activeFilters}`
                        : 'Фильтры текущей страницы'}
                      active={showFilters || activeFilters > 0}
                      count={activeFilters}
                      aria-expanded={showFilters}
                      onClearFilters={() => {
                        setLifecycleFilter('');
                        setFamilyFilter('');
                      }}
                      onClick={() => setShowFilters(value => !value)}
                    />
                  </>
                ),
                right: (
                  <TableToolbarButton
                    type="button"
                    icon={catalog.isFetching
                      ? <Spinner size="tiny" />
                      : <ArrowClockwise20Regular />}
                    tooltip="Обновить"
                    aria-label="Обновить каталог проверок"
                    disabled={catalog.isFetching}
                    onClick={() => void catalog.refetch()}
                  />
                ),
                below: showFilters ? (
                  <FilterControlsPanel
                    role="region"
                    aria-label="Фильтры каталога проверок"
                  >
                    <FilterField label="Состояние">
                      <FilterSelect
                        aria-label="Состояние проверки"
                        value={lifecycleFilter}
                        onChange={event => setLifecycleFilter(event.target.value)}
                      >
                        <option value="">Все состояния</option>
                        <option value="ACTIVE">Активные</option>
                        <option value="DRAFT">Черновики</option>
                        <option value="ARCHIVED">Архивные</option>
                      </FilterSelect>
                    </FilterField>
                    <FilterField label="Группа">
                      <FilterSelect
                        aria-label="Группа проверки"
                        value={familyFilter}
                        onChange={event => setFamilyFilter(event.target.value)}
                      >
                        <option value="">Все группы</option>
                        {familyOptions.map(familyCode => (
                          <option key={familyCode} value={familyCode}>
                            {familyCode}
                          </option>
                        ))}
                      </FilterSelect>
                    </FilterField>
                  </FilterControlsPanel>
                ) : undefined,
              }}
            />
          </section>

          <AppDetailsDrawer
            open={Boolean(selectedCode)}
            onOpenChange={open => { if (!open) closeDetail(); }}
            title={(
              <div className={styles.evaluatorDrawerTitle}>
                <Text
                  className={styles.peekTitle}
                  title={selected?.label ?? selectedCode}
                  weight="semibold"
                >
                  {selected?.label ?? selectedCode}
                </Text>
                {selected && (
                  <dl
                    className={styles.evaluatorHeaderParameters}
                    aria-label="Параметры проверки"
                  >
                    <dt>Код</dt>
                    <dd>{selected.evaluatorCode}</dd>
                    <dt>Состояние</dt>
                    <dd>{lifecycleLabel(selected.lifecycleState)}</dd>
                  </dl>
                )}
              </div>
            )}
            ariaLabel={selected?.label || selectedCode || 'Описание проверки'}
            size="large"
            modalType="non-modal"
            restoreFocusTarget={restoreSelectedRowFocus}
            suppressRestoreFocusRingOnEscape
            variant="peek"
            headerClassName={styles.evaluatorDrawerHeader}
            drawerClassName={styles.evaluatorWorkspaceDrawer}
            expanded={peekExpanded}
            headerActions={(
              <>
                <Button
                  appearance="subtle"
                  icon={<ArrowUp20Regular />}
                  aria-label="Предыдущая проверка (K)"
                  title="Предыдущая проверка (K)"
                  disabled={selectedIndex <= 0}
                  onClick={() => selectByIndex(selectedIndex - 1)}
                />
                <Button
                  appearance="subtle"
                  icon={<ArrowDown20Regular />}
                  aria-label="Следующая проверка (J)"
                  title="Следующая проверка (J)"
                  disabled={selectedIndex < 0 || selectedIndex >= items.length - 1}
                  onClick={() => selectByIndex(selectedIndex + 1)}
                />
                <Button
                  appearance="subtle"
                  icon={peekExpanded
                    ? <FullScreenMinimize20Regular />
                    : <FullScreenMaximize20Regular />}
                  aria-label={peekExpanded ? 'Свернуть панель' : 'Развернуть панель'}
                  title={peekExpanded ? 'Свернуть панель' : 'Развернуть панель'}
                  onClick={() => setPeekExpanded(value => !value)}
                />
              </>
            )}
          >
            <section
              className={styles.drawerContent}
              aria-label="Редактор выбранной проверки"
              data-evaluator-library-area="editor"
            >
              {catalog.isLoading && <Spinner label="Загружаем проверку…" />}
              {selected && canManageGlobalCatalog && (
                <PushGlobalEvaluatorEditor
                  evaluatorCode={selected.evaluatorCode}
                  evaluatorVersionId={selectedVersionId}
                  onEvaluatorVersionChange={versionId => {
                    if (versionId !== selectedVersionId) {
                      replace(selectedHref(
                        projectId,
                        selected.evaluatorCode,
                        versionId,
                      ));
                    }
                  }}
                  onEvaluatorChanged={() => {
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
              {!catalog.isLoading && selectedCode && !selected && (
                <p className={styles.globalError} role="alert">
                  Выбранная проверка не найдена в глобальном каталоге.
                </p>
              )}
            </section>
          </AppDetailsDrawer>
        </div>
      </div>
    </PushQualitySectionShell>
  );
};

export default PushEvaluatorLibraryWorkspace;
