import {
  Archive,
  ExternalLink,
  PanelRight,
  Pencil,
  Plus,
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
import type { ContextMenuItem } from '../../components/menu';
import { confirmAction } from '../../components/confirmation';
import {
  orderTableData,
  type SortState,
  useTableSelection,
} from '../../components/table';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore } from '../../state/useUserStore';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { listPushEvaluationProjects } from './api';
import {
  archiveGlobalPushEvaluator,
  createGlobalPushEvaluator,
  createGlobalPushEvaluatorIdempotencyKey,
  deleteGlobalPushEvaluator,
  getGlobalPushEvaluator,
  type PushGlobalEvaluatorDefinitionSummaryV1,
} from './pushGlobalEvaluatorApi';
import {
  EMPTY_PUSH_EVALUATOR_CREATE_DRAFT,
  findPushEvaluatorCatalogSelection,
  findPushEvaluatorCatalogSelectionIndex,
  normalizePushEvaluatorCode,
  projectPushEvaluatorCatalog,
  pushEvaluatorFamilyOptions,
  pushEvaluatorSortValue,
  type PushEvaluatorCreateDraft,
} from './pushEvaluatorCatalogModel';
import { pushEvaluatorCatalogQuery } from './pushEvaluatorCatalogQuery';
import { pushErrorText } from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import {
  buildPushEvaluatorCatalogHref,
  buildPushEvaluatorDetailHref,
  parsePushEvaluatorCatalogContext,
  type PushEvaluatorCatalogContext,
} from './pushEvaluatorRoutes';

export const usePushEvaluatorCatalog = ({
  canManageGlobalCatalog,
}: {
  canManageGlobalCatalog: boolean;
}) => {
  const user = useUserStore(state => state.user);
  const { navigate, replace, search, registerNavigationBlocker } = useRouter();
  const queryClient = useQueryClient();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(
    state => state.setSelectedProjectId,
  );
  const parameters = useMemo(() => new URLSearchParams(search), [search]);
  const requestedProjectId = parameters.get('projectId') ?? '';
  const selectedCode = parameters.get('peek') ?? '';
  const selectedVersionId = parameters.get('evaluatorVersionId') ?? '';
  const catalogContext = useMemo(
    () => parsePushEvaluatorCatalogContext(parameters),
    [parameters],
  );
  const selectedHref = useCallback((
    nextProjectId: string,
    evaluatorCode = '',
    evaluatorVersionId = '',
  ) => buildPushEvaluatorCatalogHref({
    projectId: nextProjectId,
    evaluatorCode,
    evaluatorVersionId,
    catalogContext,
  }), [catalogContext]);
  const [projectId, setProjectId] = useState(
    requestedProjectId || storedProjectId || '',
  );
  const [showFilters, setShowFilters] = useState(
    Boolean(catalogContext.lifecycle || catalogContext.family),
  );
  const sortState = useMemo<SortState>(() => ({
    field: catalogContext.sortField,
    desc: catalogContext.sortDesc,
  }), [catalogContext.sortField, catalogContext.sortDesc]);
  const updateCatalogContext = useCallback((
    update: Partial<PushEvaluatorCatalogContext>,
  ) => replace(buildPushEvaluatorCatalogHref({
    projectId,
    evaluatorCode: selectedCode,
    evaluatorVersionId: selectedVersionId,
    catalogContext: { ...catalogContext, ...update },
  })), [catalogContext, projectId, replace, selectedCode, selectedVersionId]);
  const [showCreate, setShowCreate] = useState(false);
  const [createDraft, setCreateDraft] = useState<PushEvaluatorCreateDraft>(
    EMPTY_PUSH_EVALUATOR_CREATE_DRAFT,
  );
  const [createBusy, setCreateBusy] = useState(false);
  const [createError, setCreateError] = useState('');
  const [processingEvaluatorCode, setProcessingEvaluatorCode] = useState('');
  const [catalogActionError, setCatalogActionError] = useState('');
  const [catalogActionNotice, setCatalogActionNotice] = useState('');
  const detailDirtyRef = useRef(false);
  const setDetailDirty = useCallback((dirty: boolean) => {
    detailDirtyRef.current = dirty;
  }, []);
  const lastSelectedCodeRef = useRef(selectedCode);
  const leaveConfirmationRef = useRef<Promise<boolean> | null>(null);

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });
  const catalog = useQuery({
    ...pushIdentityQuery,
    ...pushEvaluatorCatalogQuery(user, projectId, canManageGlobalCatalog),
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
    selectedHref,
    selectedVersionId,
    setStoredProjectId,
    storedProjectId,
  ]);

  const query = catalogContext.query;
  const lifecycleFilter = catalogContext.lifecycle;
  const familyFilter = catalogContext.family;
  const filteredItems = useMemo(
    () => projectPushEvaluatorCatalog(
      catalog.data?.evaluators ?? [],
      { query, lifecycle: lifecycleFilter, family: familyFilter },
    ),
    [catalog.data?.evaluators, familyFilter, lifecycleFilter, query],
  );
  const items = useMemo(() => orderTableData({
    data: filteredItems,
    sortStates: [sortState],
    getSortValue: pushEvaluatorSortValue,
  }), [filteredItems, sortState]);
  const itemIds = useMemo(() => items.map(item => item.evaluatorCode), [items]);
  const tableSelection = useTableSelection(itemIds);
  const { setSelectedIds } = tableSelection;
  const handleSort = useCallback((field: string) => {
    updateCatalogContext({
      sortField: field,
      sortDesc: sortState.field === field ? !sortState.desc : false,
    });
  }, [sortState, updateCatalogContext]);
  const familyOptions = useMemo(
    () => pushEvaluatorFamilyOptions(catalog.data?.evaluators ?? []),
    [catalog.data?.evaluators],
  );
  const activeFilters = Number(Boolean(lifecycleFilter))
    + Number(Boolean(familyFilter));
  const selected = findPushEvaluatorCatalogSelection(
    catalog.data?.evaluators ?? [],
    selectedCode,
  );
  const selectedIndex = findPushEvaluatorCatalogSelectionIndex(items, selectedCode);

  useEffect(() => {
    if (selectedCode) lastSelectedCodeRef.current = selectedCode;
  }, [selectedCode]);

  const canLeaveDetail = useCallback(async (): Promise<boolean> => {
    if (!detailDirtyRef.current) return true;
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
    const accepted = await leaveConfirmationRef.current;
    if (accepted) setDetailDirty(false);
    return accepted;
  }, [setDetailDirty]);

  useEffect(() => registerNavigationBlocker(request => {
    const target = new URL(request.target, window.location.origin);
    const sameEditor = target.pathname === '/ai-agent-testing/push-quality/evaluators'
      && (target.searchParams.get('projectId') ?? '') === projectId
      && (target.searchParams.get('peek') ?? '') === selectedCode
      && (target.searchParams.get('evaluatorVersionId') ?? '') === selectedVersionId;
    return sameEditor || canLeaveDetail();
  }), [canLeaveDetail, projectId, registerNavigationBlocker, selectedCode, selectedVersionId]);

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
  }, [canLeaveDetail, projectId, replace, selectedCode, selectedHref]);

  const selectByIndex = useCallback((index: number) => {
    const item = items[index];
    if (item) void select(item);
  }, [items, select]);

  const closeDetail = useCallback(async () => {
    if (!await canLeaveDetail()) return false;
    setDetailDirty(false);
    replace(selectedHref(projectId));
    return true;
  }, [canLeaveDetail, projectId, replace, selectedHref]);

  const openPage = useCallback(async (href: string) => {
    if (!await canLeaveDetail()) return;
    setDetailDirty(false);
    navigate(href);
  }, [canLeaveDetail, navigate]);

  const getPageHref = useCallback((
    item: PushGlobalEvaluatorDefinitionSummaryV1,
  ) => buildPushEvaluatorDetailHref({
    projectId,
    evaluatorCode: item.evaluatorCode,
    evaluatorVersionId: item.evaluatorCode === selectedCode
      ? selectedVersionId || item.currentVersionId || ''
      : item.currentVersionId || '',
    tab: 'definition',
    catalogContext,
  }), [catalogContext, projectId, selectedCode, selectedVersionId]);

  const changeEvaluatorVersion = useCallback((versionId: string) => {
    if (selected && versionId !== selectedVersionId) {
      replace(selectedHref(
        projectId,
        selected.evaluatorCode,
        versionId,
      ));
    }
  }, [projectId, replace, selected, selectedHref, selectedVersionId]);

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
      setCreateDraft(EMPTY_PUSH_EVALUATOR_CREATE_DRAFT);
      setCreateError('');
      setCatalogActionError('');
      setCatalogActionNotice('');
      setShowCreate(true);
    });
  }, [canLeaveDetail, setDetailDirty]);

  const updateCreateDraft = useCallback((
    field: keyof PushEvaluatorCreateDraft,
    value: string,
  ) => setCreateDraft(draft => ({ ...draft, [field]: value })), []);

  const create = async () => {
    setCreateBusy(true);
    setCreateError('');
    try {
      const evaluatorCode = normalizePushEvaluatorCode(createDraft.evaluatorCode);
      await createGlobalPushEvaluator(
        {
          evaluatorCode,
          familyCode: normalizePushEvaluatorCode(createDraft.familyCode),
          label: createDraft.label.trim(),
          description: createDraft.description.trim(),
        },
        createGlobalPushEvaluatorIdempotencyKey('create-global-evaluator'),
      );
      await queryClient.invalidateQueries({
        queryKey: ['push-quality', 'global-evaluator-catalog'],
      });
      setShowCreate(false);
      setCreateDraft(EMPTY_PUSH_EVALUATOR_CREATE_DRAFT);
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
    selectedHref,
    setSelectedIds,
    setDetailDirty,
  ]);

  const archiveEvaluator = useCallback(async (
    item: PushGlobalEvaluatorDefinitionSummaryV1,
  ) => {
    if (!canManageGlobalCatalog || item.lifecycleState !== 'ACTIVE'
      || processingEvaluatorCode) return;
    const accepted = await confirmAction({
      title: `Архивировать проверку «${item.label}»?`,
      message: 'Проверка больше не будет доступна для новых профилей. '
        + 'Опубликованные версии и результаты завершённых аудитов сохранятся.',
      confirmLabel: 'Архивировать',
      tone: 'danger',
    });
    if (!accepted) return;

    setProcessingEvaluatorCode(item.evaluatorCode);
    setCatalogActionError('');
    setCatalogActionNotice('');
    try {
      const detail = await getGlobalPushEvaluator(item.evaluatorCode);
      await archiveGlobalPushEvaluator(item.evaluatorCode, detail.etag);
      if (selectedCode === item.evaluatorCode) {
        setDetailDirty(false);
        replace(selectedHref(projectId));
      }
      await queryClient.invalidateQueries({
        queryKey: ['push-quality', 'global-evaluator-catalog'],
      });
      setCatalogActionNotice(`Проверка «${item.label}» архивирована.`);
    } catch (caught) {
      setCatalogActionError(pushErrorText(
        caught,
        'Не удалось архивировать проверку.',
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
    selectedHref,
    setDetailDirty,
  ]);

  const getContextMenuItems = useCallback((
    item: PushGlobalEvaluatorDefinitionSummaryV1,
  ): ContextMenuItem[] => {
    const actions: ContextMenuItem[] = [{
      key: 'open-evaluator',
      label: 'Быстрый просмотр',
      icon: React.createElement(PanelRight, { size: 16 }),
      onClick: () => { void select(item); },
    }, {
      key: 'open-evaluator-page',
      label: 'Открыть страницу проверки',
      icon: React.createElement(ExternalLink, { size: 16 }),
      onClick: () => { void openPage(getPageHref(item)); },
    }];
    if (!canManageGlobalCatalog) return actions;
    const canDelete = item.lifecycleState === 'DRAFT'
      && !item.currentVersionId
      && !item.productionVersionId;
    return [...actions, {
      key: 'edit-evaluator',
      label: 'Редактировать',
      icon: React.createElement(Pencil, { size: 16 }),
      onClick: () => { void select(item); },
    }, {
      key: 'create-evaluator',
      label: 'Новая проверка',
      icon: React.createElement(Plus, { size: 16 }),
      onClick: openCreatePanel,
    }, {
      key: 'archive-evaluator',
      label: 'Архивировать',
      icon: React.createElement(Archive, { size: 16 }),
      onClick: () => { void archiveEvaluator(item); },
      disabled: item.lifecycleState !== 'ACTIVE' || Boolean(processingEvaluatorCode),
    }, {
      key: 'delete-evaluator',
      label: 'Удалить',
      icon: React.createElement(Trash2, { size: 16 }),
      onClick: () => { void deleteEvaluator(item); },
      variant: 'danger',
      disabled: !canDelete || Boolean(processingEvaluatorCode),
    }];
  }, [
    archiveEvaluator,
    canManageGlobalCatalog,
    deleteEvaluator,
    getPageHref,
    openCreatePanel,
    openPage,
    processingEvaluatorCode,
    select,
  ]);

  return {
    projectId,
    changeProject,
    selectedCode,
    selectedVersionId,
    catalogContext,
    query,
    lifecycleFilter,
    familyFilter,
    familyOptions,
    showFilters,
    setShowFilters,
    toggleFilters: () => setShowFilters(value => !value),
    activeFilters,
    sortState,
    handleSort,
    updateCatalogContext,
    items,
    tableSelection,
    selected,
    selectedIndex,
    selectByIndex,
    catalog,
    processingEvaluatorCode,
    catalogActionError,
    catalogActionNotice,
    getPageHref,
    openPage,
    select,
    getContextMenuItems,
    showCreate,
    toggleCreatePanel: () => setShowCreate(value => !value),
    closeCreatePanel: () => setShowCreate(false),
    createDraft,
    updateCreateDraft,
    createBusy,
    createError,
    create,
    openCreatePanel,
    setDetailDirty,
    closeDetail,
    changeEvaluatorVersion,
    handleEvaluatorChanged,
    restoreSelectedRowFocus,
  };
};
