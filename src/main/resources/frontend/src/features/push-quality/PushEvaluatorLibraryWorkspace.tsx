import {
  PushButton,
  PushFeedbackBanner,
  PushField,
  PushInput,
  PushSpinner,
  PushStatusBadge,
  type PushStatusTone,
  PushTextarea,
} from './PushQualityPlatformUi';
import {
  ExternalLink,
  Pencil,
  Plus,
  RefreshCw,
  Trash2,
} from 'lucide-react';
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
  orderTableData,
  type SortState,
  useTableSelection,
} from '../../components/table';
import type { ContextMenuItem } from '../../components/menu';
import { confirmAction } from '../../components/confirmation';
import {
  FilterButton,
  FilterControlsPanel,
  FilterField,
  FilterSelect,
  SearchInput,
  TableToolbarButton,
} from '../../components/table-toolbar';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { listPushEvaluationProjects } from './api';
import {
  createGlobalPushEvaluator,
  createGlobalPushEvaluatorIdempotencyKey,
  deleteGlobalPushEvaluator,
  getGlobalPushEvaluator,
  listGlobalPushEvaluators,
  type PushGlobalEvaluatorDefinitionSummaryV1,
} from './pushGlobalEvaluatorApi';
import { PushDataTable } from './PushDataTable';
import { PushEvaluatorDetailsDrawer } from './PushEvaluatorDetailsDrawer';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  pushErrorText,
  pushEvaluatorLifecycleLabel,
  pushMachineValueLabel,
} from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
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

const DEFAULT_EVALUATOR_SORT_STATE: SortState = {
  field: 'label',
  desc: false,
};

const evaluatorSortValue = (
  item: PushGlobalEvaluatorDefinitionSummaryV1,
  field: string,
): string | number | null | undefined => {
  if (field === 'familyCode') return pushMachineValueLabel(item.familyCode);
  if (field === 'createdAt' || field === 'updatedAt') {
    return Date.parse(item[field]);
  }
  const value = item[field as keyof PushGlobalEvaluatorDefinitionSummaryV1];
  return typeof value === 'string' || typeof value === 'number' || value == null
    ? value
    : undefined;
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

const lifecycleTone = (state: string): PushStatusTone => ({
  ACTIVE: 'success',
  ARCHIVED: 'neutral',
  DRAFT: 'warning',
}[state] as PushStatusTone | undefined) ?? 'neutral';

const evaluatorColumns = (
  projectId: string,
  onOpen: (item: PushGlobalEvaluatorDefinitionSummaryV1) => void,
): ColumnDef<PushGlobalEvaluatorDefinitionSummaryV1>[] => [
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
    label: PUSH_QUALITY_COLUMN_LABELS.evaluatorName,
    width: 'minmax(200px, 1.1fr)',
    sortable: true,
    visible: true,
    order: 1,
    render: item => {
      const href = selectedHref(
        projectId,
        item.evaluatorCode,
        item.currentVersionId ?? '',
      );
      return (
        <PushQualityNavigationLink
          className={`${styles.evaluatorLink} ${styles.evaluatorCellText}`}
          href={href}
          title={item.label}
          onNavigate={() => onOpen(item)}
        >
          {item.label}
        </PushQualityNavigationLink>
      );
    },
  },
  {
    key: 'description',
    label: PUSH_QUALITY_COLUMN_LABELS.evaluatorDescription,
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
    width: 'minmax(180px, 1fr)',
    sortable: true,
    visible: true,
    order: 4,
    sortValue: item => pushMachineValueLabel(item.familyCode),
    render: item => {
      const label = pushMachineValueLabel(item.familyCode);
      return (
        <span className={styles.evaluatorCellText} title={label}>
          {label}
        </span>
      );
    },
  },
  {
    key: 'lifecycleState',
    label: 'Состояние',
    width: '112px',
    sortable: true,
    visible: true,
    order: 5,
    render: item => (
      <PushStatusBadge tone={lifecycleTone(item.lifecycleState)}>
        {pushEvaluatorLifecycleLabel(item.lifecycleState)}
      </PushStatusBadge>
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
    key: 'createdAt',
    label: 'Создано',
    width: '152px',
    sortable: true,
    visible: true,
    order: 9,
    sortValue: item => Date.parse(item.createdAt),
    render: item => <DateCell date={item.createdAt} includeTime />,
  },
  {
    key: 'updatedAt',
    label: 'Обновлено',
    width: '152px',
    sortable: true,
    visible: true,
    order: 10,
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
  const [sortState, setSortState] = useState<SortState>(
    DEFAULT_EVALUATOR_SORT_STATE,
  );
  const [showCreate, setShowCreate] = useState(false);
  const [createDraft, setCreateDraft] = useState<CreateDraft>(
    EMPTY_CREATE_DRAFT,
  );
  const [createBusy, setCreateBusy] = useState(false);
  const [createError, setCreateError] = useState('');
  const [processingEvaluatorCode, setProcessingEvaluatorCode] = useState('');
  const [catalogActionError, setCatalogActionError] = useState('');
  const [catalogActionNotice, setCatalogActionNotice] = useState('');
  const [detailDirty, setDetailDirty] = useState(false);
  const lastSelectedCodeRef = useRef(selectedCode);
  const leaveConfirmationRef = useRef<Promise<boolean> | null>(null);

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

  const filteredItems = useMemo(
    () => (catalog.data?.evaluators ?? [])
      .filter(item => matches(item, query))
      .filter(item => !lifecycleFilter
        || item.lifecycleState === lifecycleFilter)
      .filter(item => !familyFilter || item.familyCode === familyFilter),
    [catalog.data?.evaluators, familyFilter, lifecycleFilter, query],
  );
  const items = useMemo(() => orderTableData({
    data: filteredItems,
    sortStates: [sortState],
    getSortValue: evaluatorSortValue,
  }), [filteredItems, sortState]);
  const handleSort = useCallback((field: string) => {
    setSortState(current => ({
      field,
      desc: current.field === field ? !current.desc : false,
    }));
  }, []);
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

  const canLeaveDetail = useCallback(async (): Promise<boolean> => {
    if (!detailDirty) return true;
    if (!leaveConfirmationRef.current) {
      leaveConfirmationRef.current = confirmAction({
        title: 'Перейти без сохранения?',
        message: 'В проверке есть несохранённые изменения. Если продолжить, они будут потеряны.',
        confirmLabel: 'Продолжить без сохранения',
        cancelLabel: 'Остаться в редакторе',
        tone: 'warning',
      }).finally(() => {
        leaveConfirmationRef.current = null;
      });
    }
    return leaveConfirmationRef.current;
  }, [detailDirty]);

  const changeProject = (next: string) => {
    void canLeaveDetail().then(canLeave => {
      if (!canLeave) return;
      setDetailDirty(false);
      setProjectId(next);
      setStoredProjectId(next || null);
      navigate(selectedHref(next, selectedCode, selectedVersionId));
    });
  };

  const select = useCallback(async (
    item: PushGlobalEvaluatorDefinitionSummaryV1,
  ) => {
    if (item.evaluatorCode === selectedCode || !await canLeaveDetail()) return;
    setDetailDirty(false);
    lastSelectedCodeRef.current = item.evaluatorCode;
    replace(selectedHref(
      projectId,
      item.evaluatorCode,
      item.currentVersionId ?? '',
    ));
  }, [canLeaveDetail, projectId, replace, selectedCode]);

  const selectByIndex = useCallback((index: number) => {
    const item = items[index];
    if (item) void select(item);
  }, [items, select]);

  const closeDetail = useCallback(async () => {
    if (!await canLeaveDetail()) return false;
    setDetailDirty(false);
    replace(selectedHref(projectId));
    return true;
  }, [canLeaveDetail, projectId, replace]);

  const changeEvaluatorVersion = useCallback((versionId: string) => {
    if (selected && versionId !== selectedVersionId) {
      replace(selectedHref(
        projectId,
        selected.evaluatorCode,
        versionId,
      ));
    }
  }, [projectId, replace, selected, selectedVersionId]);

  const handleEvaluatorChanged = useCallback(() => {
    void queryClient.invalidateQueries({
      queryKey: ['push-quality', 'global-evaluator-catalog'],
    });
  }, [queryClient]);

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

  const openCreatePanel = useCallback(() => {
    void canLeaveDetail().then(canLeave => {
      if (!canLeave) return;
      setDetailDirty(false);
      setCreateDraft(EMPTY_CREATE_DRAFT);
      setCreateError('');
      setCatalogActionError('');
      setCatalogActionNotice('');
      setShowCreate(true);
    });
  }, [canLeaveDetail]);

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
      setCatalogActionError('');
      setCatalogActionNotice(`Проверка «${createDraft.label.trim()}» создана.`);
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

  const deleteEvaluator = useCallback(async (
    item: PushGlobalEvaluatorDefinitionSummaryV1,
  ) => {
    const isEmptyDraft = item.lifecycleState === 'DRAFT'
      && !item.currentVersionId
      && !item.productionVersionId;
    if (!canManageGlobalCatalog || !isEmptyDraft || processingEvaluatorCode) {
      return;
    }
    const accepted = await confirmAction({
      title: `Удалить проверку «${item.label}»?`,
      message: 'Будет удалён пустой черновик без версий. '
        + 'Это действие нельзя отменить через интерфейс.',
      confirmLabel: 'Удалить',
      tone: 'danger',
    });
    if (!accepted) return;

    setProcessingEvaluatorCode(item.evaluatorCode);
    setCatalogActionError('');
    setCatalogActionNotice('');
    try {
      const detail = await getGlobalPushEvaluator(item.evaluatorCode);
      await deleteGlobalPushEvaluator(item.evaluatorCode, detail.etag);
      if (selectedCode === item.evaluatorCode) {
        setDetailDirty(false);
        replace(selectedHref(projectId));
      }
      setSelectedIds(new Set());
      await queryClient.invalidateQueries({
        queryKey: ['push-quality', 'global-evaluator-catalog'],
      });
      setCatalogActionNotice(`Проверка «${item.label}» удалена.`);
    } catch (caught) {
      setCatalogActionError(pushErrorText(
        caught,
        'Не удалось удалить проверку.',
      ));
    } finally {
      setProcessingEvaluatorCode('');
    }
  }, [
    canManageGlobalCatalog,
    processingEvaluatorCode,
    projectId,
    queryClient,
    replace,
    selectedCode,
    setSelectedIds,
  ]);

  const getEvaluatorContextMenuItems = useCallback((
    item: PushGlobalEvaluatorDefinitionSummaryV1,
  ): ContextMenuItem[] => {
    const actions: ContextMenuItem[] = [{
      key: 'open-evaluator',
      label: 'Открыть',
      icon: <ExternalLink size={16} />,
      onClick: () => { void select(item); },
    }];
    if (!canManageGlobalCatalog) return actions;
    const canDelete = item.lifecycleState === 'DRAFT'
      && !item.currentVersionId
      && !item.productionVersionId;
    return [...actions, {
      key: 'edit-evaluator',
      label: 'Редактировать',
      icon: <Pencil size={16} />,
      onClick: () => { void select(item); },
    }, {
      key: 'create-evaluator',
      label: 'Новая проверка',
      icon: <Plus size={16} />,
      onClick: openCreatePanel,
    }, {
      key: 'delete-evaluator',
      label: 'Удалить',
      icon: <Trash2 size={16} />,
      onClick: () => { void deleteEvaluator(item); },
      variant: 'danger',
      disabled: !canDelete || Boolean(processingEvaluatorCode),
    }];
  }, [
    canManageGlobalCatalog,
    deleteEvaluator,
    openCreatePanel,
    processingEvaluatorCode,
    select,
  ]);

  return (
    <PushQualitySectionShell
      activeSection="evaluators"
      layout="detail-first"
      projectId={projectId}
      onProjectChange={changeProject}
      actions={canManageGlobalCatalog ? (
        <PushButton
          appearance="primary"
          icon={<Plus />}
          onClick={() => setShowCreate(value => !value)}
        >
          Новая проверка
        </PushButton>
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
              <PushField label="Код">
                <PushInput
                  value={createDraft.evaluatorCode}
                  onChange={(_, data) => setCreateDraft(value => ({
                    ...value,
                    evaluatorCode: data.value,
                  }))}
                />
              </PushField>
              <PushField label="Группа каталога">
                <PushInput
                  value={createDraft.familyCode}
                  onChange={(_, data) => setCreateDraft(value => ({
                    ...value,
                    familyCode: data.value,
                  }))}
                />
              </PushField>
              <PushField label="Название">
                <PushInput
                  value={createDraft.label}
                  onChange={(_, data) => setCreateDraft(value => ({
                    ...value,
                    label: data.value,
                  }))}
                />
              </PushField>
              <PushField label="Описание">
                <PushTextarea
                  value={createDraft.description}
                  onChange={(_, data) => setCreateDraft(value => ({
                    ...value,
                    description: data.value,
                  }))}
                />
              </PushField>
            </div>
            {createError && <p className={styles.globalError}>{createError}</p>}
            <div className={styles.globalCreateActions}>
              <PushButton onClick={() => setShowCreate(false)}>Отмена</PushButton>
              <PushButton
                appearance="primary"
                disabled={createBusy
                  || !createDraft.label.trim()
                  || !createDraft.description.trim()}
                onClick={() => void create()}
              >
                {createBusy ? 'Создаём…' : 'Создать'}
              </PushButton>
            </div>
          </section>
        )}

        <div className={styles.globalCatalogLayout}>
          <section
            className={styles.globalCatalogList}
            aria-label="Список проверок"
            data-evaluator-library-area="catalog"
          >
            {catalogActionError && (
              <PushFeedbackBanner intent="error" title="Действие не выполнено">
                {catalogActionError}
              </PushFeedbackBanner>
            )}
            {catalogActionNotice && (
              <PushFeedbackBanner intent="success" title="Операция завершена">
                {catalogActionNotice}
              </PushFeedbackBanner>
            )}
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
              sortState={sortState}
              onSort={handleSort}
              defaultColumns={useMemo(
                () => evaluatorColumns(projectId, item => { void select(item); }),
                [projectId, select],
              )}
              configurable
              getItemId={item => item.evaluatorCode}
              selectedIds={selectedIds}
              onSelectRow={selectRow}
              onSelectAll={selectAll}
              onSelectIds={setSelectedIds}
              isAllSelected={isAllSelected}
              isIndeterminate={isIndeterminate}
              onRowClick={item => { void select(item); }}
              getAdditionalContextMenuItems={getEvaluatorContextMenuItems}
              detailingIds={selectedCode ? new Set([selectedCode]) : undefined}
              processingIds={processingEvaluatorCode
                ? new Set([processingEvaluatorCode])
                : undefined}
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
                      onChange={setQuery}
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
                      ? <PushSpinner size="tiny" />
                      : <RefreshCw />}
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

          <PushEvaluatorDetailsDrawer
            open={Boolean(selectedCode)}
            evaluator={selected}
            evaluatorCode={selectedCode}
            evaluatorVersionId={selectedVersionId}
            canManageGlobalCatalog={canManageGlobalCatalog}
            loading={catalog.isLoading}
            restoreFocusTarget={restoreSelectedRowFocus}
            onClose={closeDetail}
            previous={{
              disabled: selectedIndex <= 0,
              onClick: () => selectByIndex(selectedIndex - 1),
            }}
            next={{
              disabled: selectedIndex < 0 || selectedIndex >= items.length - 1,
              onClick: () => selectByIndex(selectedIndex + 1),
            }}
            onEvaluatorVersionChange={changeEvaluatorVersion}
            onEvaluatorChanged={handleEvaluatorChanged}
            onDirtyChange={setDetailDirty}
          />
        </div>
      </div>
    </PushQualitySectionShell>
  );
};

export default PushEvaluatorLibraryWorkspace;
