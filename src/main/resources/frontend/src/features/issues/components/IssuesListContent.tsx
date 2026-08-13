import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Loader2, Plus, GitBranch, User } from 'lucide-react';
import {
  TableColumnSettings,
  TablePagination,
  useTableSelection,
  useTableSettings,
} from '../../../components/table';
import {
  DataTableToolbar,
  SearchInput,
  FilterButton,
  TableToolbarButton,
  ViewModeToggle,
} from '../../../components/table-toolbar';
import type { ContextMenuItem } from '../../../components/menu';
import { confirmAction } from '@/components/confirmation/confirmAction';
import { IssueFilterPanel } from './IssueFilterPanel';
import { AssigneeChangeModal } from './AssigneeChangeModal';
import { ISSUE_DEFAULT_COLUMNS, IssuesTableNew } from './IssuesTable/IssuesTableNew';
import { KanbanBoard } from './Kanban';
import { StatusChangeModal } from './StatusChangeModal';
import { IssueResponse, IssueSearchRequest, IssueStatus } from '../types';
import { useIssuesStore } from '../store/useIssuesStore';
import { getActiveIssueFilterCount } from '../utils/filterCount';
import styles from './IssuesListContent.module.css';

interface IssuesListContentProps {
  projectId?: string | null;
  onCreateIssue: () => void;
  onEditIssue: (issueId: string) => void;
}

export const IssuesListContent: React.FC<IssuesListContentProps> = ({
  projectId,
  onCreateIssue,
  onEditIssue
}) => {
  const VIEW_MODE_STORAGE_KEY = 'issues:view-mode';
  const issues = useIssuesStore(state => state.issues);
  const loading = useIssuesStore(state => state.loading);
  const searchFilters = useIssuesStore(state => state.searchFilters);
  const totalElements = useIssuesStore(state => state.totalElements);
  const searchIssues = useIssuesStore(state => state.searchIssues);
  const setSearchFilters = useIssuesStore(state => state.setSearchFilters);
  const deleteIssue = useIssuesStore(state => state.deleteIssue);
  const cloneIssue = useIssuesStore(state => state.cloneIssue);
  const bulkCloneIssues = useIssuesStore(state => state.bulkCloneIssues);
  const bulkDeleteIssues = useIssuesStore(state => state.bulkDeleteIssues);
  const bulkUpdateStatus = useIssuesStore(state => state.bulkUpdateStatus);
  const bulkUpdateAssignee = useIssuesStore(state => state.bulkUpdateAssignee);

  const [searchQuery, setSearchQuery] = useState('');
  const [showFilters, setShowFilters] = useState(false);
  const [statusActionIssues, setStatusActionIssues] = useState<IssueResponse[]>([]);
  const [assigneeActionIssues, setAssigneeActionIssues] = useState<IssueResponse[]>([]);
  const [viewMode, setViewMode] = useState<'table' | 'kanban'>(() => {
    if (typeof window === 'undefined') {
      return 'table';
    }
    const savedValue = window.localStorage.getItem(VIEW_MODE_STORAGE_KEY);
    return savedValue === 'kanban' ? 'kanban' : 'table';
  });

  const handleViewModeChange = useCallback((mode: 'list' | 'grid') => {
    const nextMode = mode === 'list' ? 'table' : 'kanban';
    setViewMode(nextMode);
    window.localStorage.setItem(VIEW_MODE_STORAGE_KEY, nextMode);
  }, []);

  const issueIds = issues?.map(issue => issue.id) || [];
  const {
    selectedIds,
    clearSelection,
    isAllSelected,
    isIndeterminate,
    selectAll,
    selectRow,
    setSelectedIds,
  } = useTableSelection(issueIds);
  const {
    columns: tableColumns,
    isLoaded: areColumnSettingsLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<IssueResponse>('issues-table', ISSUE_DEFAULT_COLUMNS);
  const configurableColumns = useMemo(
    () => tableColumns.filter(column => column.key !== 'checkbox' && column.key !== 'actions'),
    [tableColumns]
  );
  const visibleConfigurableColumnsCount = useMemo(
    () => configurableColumns.filter(column => column.visible).length,
    [configurableColumns]
  );

  const hasLoadedOnceRef = useRef(false);
  const prevProjectIdRef = useRef<string | null>(null);

  const searchRequest = useMemo((): IssueSearchRequest | null => {
    if (!projectId) {
      return null;
    }

    const request: IssueSearchRequest = {
      projectId,
      page: searchFilters.page ?? 0,
      size: searchFilters.size ?? 50,
      sort: searchFilters.sort ?? 'updatedAt',
      sortDir: searchFilters.sortDir ?? 'DESC'
    };
    const searchText = searchQuery.trim();

    if (searchFilters.status?.length) request.status = searchFilters.status;
    if (searchFilters.priority?.length) request.priority = searchFilters.priority;
    if (searchFilters.type?.length) request.type = searchFilters.type;
    if (searchFilters.severity?.length) request.severity = searchFilters.severity;
    if (searchFilters.assigneeId) request.assigneeId = searchFilters.assigneeId;
    if (searchFilters.assigneeType) request.assigneeType = searchFilters.assigneeType;
    if (searchFilters.reporterId) request.reporterId = searchFilters.reporterId;
    if (searchText) request.searchText = searchText;

    return request;
  }, [projectId, searchFilters, searchQuery]);

  const handleChangeStatus = useCallback((actionIssues: IssueResponse[]) => {
    if (actionIssues.length === 0) return;
    setStatusActionIssues(actionIssues);
  }, []);

  const handleChangeAssignee = useCallback((actionIssues: IssueResponse[]) => {
    if (actionIssues.length === 0) return;
    setAssigneeActionIssues(actionIssues);
  }, []);

  const handleStatusSubmit = useCallback(async (status: IssueStatus) => {
    await bulkUpdateStatus(statusActionIssues.map(issue => issue.id), status);
    clearSelection();
  }, [bulkUpdateStatus, clearSelection, statusActionIssues]);

  const handleAssigneeSubmit = useCallback(async (assigneeId: string | null) => {
    await bulkUpdateAssignee(assigneeActionIssues.map(issue => issue.id), assigneeId);
    clearSelection();
  }, [assigneeActionIssues, bulkUpdateAssignee, clearSelection]);

  const commonStatus = statusActionIssues.length > 0
    && statusActionIssues.every(issue => issue.status === statusActionIssues[0].status)
    ? statusActionIssues[0].status
    : null;
  const commonAssigneeId = assigneeActionIssues.length > 0
    && assigneeActionIssues.every(issue => issue.assigneeId === assigneeActionIssues[0].assigneeId)
    ? assigneeActionIssues[0].assigneeId
    : null;

  const handleEditIssue = useCallback((issue: IssueResponse) => {
    onEditIssue(issue.id);
  }, [onEditIssue]);

  const handleCloneIssue = useCallback(async (issue: IssueResponse) => {
    try {
      await cloneIssue(issue.id);
    } catch (err) {
      console.error('Не удалось клонировать задачу:', err);
    }
  }, [cloneIssue]);

  const handleDeleteIssue = useCallback(async (issue: IssueResponse) => {
    if (!await confirmAction(`Удалить задачу "${issue.title}"?`)) return;
    try {
      await deleteIssue(issue.id);
    } catch (err) {
      console.error('Не удалось удалить задачу:', err);
    }
  }, [deleteIssue]);

  const handleBulkClone = useCallback(async (bulkIssues: IssueResponse[]) => {
    if ((bulkIssues?.length ?? 0) === 0) return;
    try {
      await bulkCloneIssues(bulkIssues.map(issue => issue.id));
      clearSelection();
    } catch (err) {
      console.error('Не удалось массово клонировать задачи:', err);
    }
  }, [bulkCloneIssues, clearSelection]);

  const handleBulkDelete = useCallback(async (bulkIssues: IssueResponse[]) => {
    if ((bulkIssues?.length ?? 0) === 0) return;
    if (!await confirmAction(`Удалить ${bulkIssues.length} выбранных задач?`)) return;
    try {
      await bulkDeleteIssues(bulkIssues.map(i => i.id));
      clearSelection();
    } catch (err) {
      console.error('Не удалось массово удалить задачи:', err);
    }
  }, [bulkDeleteIssues, clearSelection]);

  const getAdditionalContextMenuItems = useCallback((
    _issue: IssueResponse,
    actionIssues: IssueResponse[],
  ): ContextMenuItem[] => {
    const countSuffix = actionIssues.length > 1 ? ` (${actionIssues.length})` : '';

    return [
      {
        key: 'issue-actions-divider',
        label: 'Действия с задачами',
        type: 'divider',
      },
      {
        key: 'change-status',
        label: `Изменить статус${countSuffix}`,
        icon: <GitBranch size={14} />,
        onClick: () => handleChangeStatus(actionIssues),
      },
      {
        key: 'change-assignee',
        label: `Назначить исполнителя${countSuffix}`,
        icon: <User size={14} />,
        onClick: () => handleChangeAssignee(actionIssues),
      },
    ];
  }, [handleChangeAssignee, handleChangeStatus]);

  useEffect(() => {
    if (!projectId || !searchRequest) return;

    const isProjectChange = prevProjectIdRef.current !== projectId;
    prevProjectIdRef.current = projectId;
    if (isProjectChange) {
      hasLoadedOnceRef.current = false;
      setSearchFilters({ projectId, page: 0 });
      return;
    }

    const doFetch = async () => {
      try {
        await searchIssues(searchRequest);
        hasLoadedOnceRef.current = true;
      } catch (err) {
        console.error('Не удалось загрузить задачи:', err);
      }
    };

    const timer = setTimeout(doFetch, searchQuery.trim() ? 300 : 0);
    return () => clearTimeout(timer);
  }, [projectId, searchQuery, searchRequest, searchIssues, setSearchFilters]);

  const totalIssues = issues?.length ?? 0;
  const hasData = totalIssues > 0;
  const showLoader = loading && !hasLoadedOnceRef.current && !hasData;
  const showEmptyState = !showLoader && !hasData;
  const activeIssueFilterCount = useMemo(
    () => getActiveIssueFilterCount(searchFilters),
    [searchFilters]
  );
  const hasActiveSearchFilters = Boolean(
    activeIssueFilterCount > 0 ||
    searchQuery.trim()
  );
  const toolbarVisible = hasData || showFilters || hasActiveSearchFilters;
  const handleClearConfiguredFilters = useCallback(() => {
    if (!projectId) return;
    setSearchFilters({
      projectId,
      page: 0,
      size: searchFilters.size,
      sort: 'updatedAt',
      sortDir: 'DESC',
      status: undefined,
      priority: undefined,
      type: undefined,
      severity: undefined,
      assigneeId: undefined,
      assigneeType: undefined,
      reporterId: undefined,
      searchText: undefined
    });
  }, [projectId, searchFilters.size, setSearchFilters]);

  return (
    <div className={styles.container}>
      <div className={styles.contentLayout}>
        <div className={styles.content}>
          <DataTableToolbar
            visible={toolbarVisible}
            left={(
              <>
                <SearchInput
                  placeholder="Поиск задач..."
                  value={searchQuery}
                  onChange={(e) => {
                    setSearchQuery(e.target.value);
                    setSearchFilters({ projectId: projectId ?? undefined, page: 0 });
                  }}
                />
                <FilterButton
                  tooltip={activeIssueFilterCount > 0 ? `Фильтры: ${activeIssueFilterCount}` : 'Фильтры'}
                  active={showFilters || activeIssueFilterCount > 0}
                  count={activeIssueFilterCount}
                  onClearFilters={handleClearConfiguredFilters}
                  onClick={() => setShowFilters(!showFilters)}
                />
              </>
            )}
            right={(
              <>
                {viewMode === 'table' && areColumnSettingsLoaded && (
                  <TableColumnSettings
                    columns={tableColumns}
                    onToggleVisibility={toggleColumnVisibility}
                    onMoveColumn={moveColumn}
                    onReset={resetSettings}
                    trigger={(
                      <TableToolbarButton
                        type="button"
                        iconOnly={false}
                        tooltip="Настройка колонок"
                        aria-label={`Настройка колонок: ${visibleConfigurableColumnsCount} из ${configurableColumns.length}`}
                      >
                        Колонки {visibleConfigurableColumnsCount}/{configurableColumns.length}
                      </TableToolbarButton>
                    )}
                  />
                )}
                <ViewModeToggle
                  value={viewMode === 'table' ? 'list' : 'grid'}
                  onChange={handleViewModeChange}
                  gridLabel="канбан"
                  gridActionLabel="канбан"
                />
              </>
            )}
          />

          {showFilters && (
            <IssueFilterPanel
              filters={searchFilters}
              onFiltersChange={(newFilters) => {
                if (!projectId) return;
                setSearchFilters({
                  ...newFilters,
                  projectId,
                  page: 0
                });
              }}
            />
          )}

          {showLoader ? (
            <div className={styles.loadingContainer}>
              <Loader2 className={styles.spinner} size={32} />
              <span>Загрузка задач...</span>
            </div>
          ) : !projectId ? (
            <div className={styles.emptyState}>
              <h3>Проект не выбран</h3>
              <p>Выберите проект из бокового меню.</p>
            </div>
          ) : showEmptyState ? (
            <div className={styles.emptyState}>
              <h3>В этом проекте нет задач</h3>
              <p>Создайте первую задачу, чтобы начать работу.</p>
              <button className={styles.createButton} onClick={onCreateIssue}>
                <Plus size={16} />
                Создать задачу
              </button>
            </div>
          ) : viewMode === 'kanban' ? (
            <KanbanBoard
              onEditIssue={onEditIssue}
              onCloneIssue={(issueId) => {
                const issue = (issues || []).find(i => i.id === issueId);
                if (issue) handleCloneIssue(issue);
              }}
              onDeleteIssue={(issueId) => {
                const issue = (issues || []).find(i => i.id === issueId);
                if (issue) handleDeleteIssue(issue);
              }}
              className={styles.kanbanContainer}
            />
          ) : (
            <IssuesTableNew
              className={styles.tableWrapper}
              issues={issues || []}
              onEdit={handleEditIssue}
              onClone={handleCloneIssue}
              onDelete={handleDeleteIssue}
              onBulkClone={handleBulkClone}
              onBulkDelete={handleBulkDelete}
              getAdditionalContextMenuItems={getAdditionalContextMenuItems}
              selectedIds={selectedIds}
              onSelectRow={selectRow}
              onSelectAll={selectAll}
              onSelectIds={setSelectedIds}
              isAllSelected={isAllSelected}
              isIndeterminate={isIndeterminate}
              allColumns={tableColumns}
              areColumnSettingsLoaded={areColumnSettingsLoaded}
              onToggleColumnVisibility={toggleColumnVisibility}
              onMoveColumn={moveColumn}
              onResetSettings={resetSettings}
            />
          )}

          {projectId && totalElements > 0 && (
            <TablePagination
              currentPage={(searchFilters.page || 0) + 1}
              totalPages={Math.max(1, Math.ceil(totalElements / (searchFilters.size || 50)))}
              pageSize={searchFilters.size || 50}
              selectedRowCount={selectedIds.size}
              selectedCurrentPageRowCount={selectedIds.size}
              currentPageRowCount={issueIds.length}
              totalRowCount={totalElements}
              onPageChange={(page) => setSearchFilters({
                projectId,
                page: page - 1,
              })}
              onPageSizeChange={(size) => setSearchFilters({
                projectId,
                page: 0,
                size,
              })}
              onSelectCurrentPage={() => setSelectedIds(new Set(issueIds))}
              onSelectAllRows={totalElements <= issueIds.length
                ? () => setSelectedIds(new Set(issueIds))
                : undefined}
              onClearSelection={clearSelection}
            />
          )}
        </div>

      </div>

      <StatusChangeModal
        isOpen={statusActionIssues.length > 0}
        onClose={() => setStatusActionIssues([])}
        issueCount={statusActionIssues.length}
        currentStatus={commonStatus}
        onSubmit={handleStatusSubmit}
      />
      <AssigneeChangeModal
        isOpen={assigneeActionIssues.length > 0}
        onClose={() => setAssigneeActionIssues([])}
        issueCount={assigneeActionIssues.length}
        currentAssigneeId={commonAssigneeId}
        onSubmit={handleAssigneeSubmit}
      />
    </div>
  );
};
