import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Loader2, Plus, Copy, Trash2, GitBranch, User, Table, LayoutGrid } from 'lucide-react';
import { Heading, SectionHeader, Button, ToggleGroup, ToggleOption } from '../../../components';
import { useTableSelection } from '../../../components/table';
import {
  BulkActionButton,
  DataTableToolbar,
  SearchInput,
  FilterButton
} from '../../../components/table-toolbar';
import { IssueFilterPanel } from './IssueFilterPanel';
import { IssuesTableNew } from './IssuesTable';
import { Pagination } from './Pagination';
import { KanbanBoard } from './Kanban';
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
  const [viewMode, setViewMode] = useState<'table' | 'kanban'>(() => {
    if (typeof window === 'undefined') {
      return 'table';
    }
    const savedValue = window.localStorage.getItem(VIEW_MODE_STORAGE_KEY);
    return savedValue === 'kanban' ? 'kanban' : 'table';
  });

  const viewModeOptions = useMemo<ToggleOption[]>(() => ([
    { id: 'table', label: 'Таблица', icon: <Table size={16} />, iconOnly: true },
    { id: 'kanban', label: 'Канбан', icon: <LayoutGrid size={16} />, iconOnly: true }
  ]), []);

  const handleViewModeChange = useCallback((mode: string) => {
    if (mode === 'table' || mode === 'kanban') {
      setViewMode(mode);
    }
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
  const selectedCount = selectedIds.size;

  const hasLoadedOnceRef = useRef(false);
  const prevProjectIdRef = useRef<string | null>(null);

  const searchRequest = useMemo((): IssueSearchRequest | null => {
    if (!projectId) {
      return null;
    }

    const request: IssueSearchRequest = {
      projectId,
      page: searchFilters.page ?? 0,
      size: searchFilters.size ?? 20,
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

  const handleCloneSelected = useCallback(async () => {
    if (selectedCount === 0) return;
    try {
      await bulkCloneIssues(Array.from(selectedIds));
      clearSelection();
    } catch (err) {
      console.error('Не удалось клонировать выбранные задачи:', err);
    }
  }, [selectedCount, selectedIds, bulkCloneIssues, clearSelection]);

  const handleDeleteSelected = useCallback(async () => {
    if (selectedCount === 0) return;
    if (!confirm(`Удалить ${selectedCount} выбранных задач?`)) return;
    try {
      await bulkDeleteIssues(Array.from(selectedIds));
      clearSelection();
    } catch (err) {
      console.error('Не удалось удалить выбранные задачи:', err);
    }
  }, [selectedCount, selectedIds, bulkDeleteIssues, clearSelection]);

  const handleChangeStatusSelected = useCallback(async () => {
    if (selectedCount === 0) return;
    const newStatus = prompt('Введите новый статус (OPEN, IN_PROGRESS, IN_REVIEW, RESOLVED, CLOSED):');
    if (!newStatus) return;
    if (!Object.values(IssueStatus).includes(newStatus as IssueStatus)) {
      return;
    }
    try {
      await bulkUpdateStatus(Array.from(selectedIds), newStatus as IssueStatus);
      clearSelection();
    } catch (err) {
      console.error('Не удалось обновить статус:', err);
    }
  }, [selectedCount, selectedIds, bulkUpdateStatus, clearSelection]);

  const handleChangeAssigneeSelected = useCallback(async () => {
    if (selectedCount === 0) return;
    const assigneeId = prompt('Введите UUID исполнителя (или пусто для снятия назначения):');
    if (assigneeId === null) return;
    try {
      await bulkUpdateAssignee(Array.from(selectedIds), assigneeId || null);
      clearSelection();
    } catch (err) {
      console.error('Не удалось обновить исполнителя:', err);
    }
  }, [selectedCount, selectedIds, bulkUpdateAssignee, clearSelection]);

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
    if (!confirm(`Удалить задачу "${issue.title}"?`)) return;
    try {
      await deleteIssue(issue.id);
    } catch (err) {
      console.error('Не удалось удалить задачу:', err);
    }
  }, [deleteIssue]);

  const handleBulkClone = useCallback((_issues: IssueResponse[]) => {
    // TODO: bulk clone from context menu
  }, []);

  const handleBulkDelete = useCallback(async (bulkIssues: IssueResponse[]) => {
    if ((bulkIssues?.length ?? 0) === 0) return;
    if (!confirm(`Удалить ${bulkIssues.length} выбранных задач?`)) return;
    try {
      await bulkDeleteIssues(bulkIssues.map(i => i.id));
    } catch (err) {
      console.error('Не удалось массово удалить задачи:', err);
    }
  }, [bulkDeleteIssues]);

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
      <SectionHeader
        isPageHeader
        title={<><Heading level={2} className={styles.pageTitle}>Задачи</Heading></>}
        actions={(
          <Button variant="primary" icon={<Plus size={16} />} onClick={onCreateIssue}>
            Создать задачу
          </Button>
        )}
      />

      <div className={styles.contentLayout}>
        <div className={styles.content}>
          <DataTableToolbar
            visible={toolbarVisible}
            left={(
              <>
                <BulkActionButton
                  icon={<Copy size={18} />}
                  selectedCount={selectedCount}
                  tooltipWithSelection="Клонировать {count} выбранных"
                  tooltipWithoutSelection="Выберите задачи для клонирования"
                  onClick={handleCloneSelected}
                />
                <BulkActionButton
                  icon={<Trash2 size={18} />}
                  variant="danger"
                  selectedCount={selectedCount}
                  tooltipWithSelection="Удалить {count} выбранных"
                  tooltipWithoutSelection="Выберите задачи для удаления"
                  onClick={handleDeleteSelected}
                />
                <BulkActionButton
                  icon={<GitBranch size={18} />}
                  selectedCount={selectedCount}
                  tooltipWithSelection="Изменить статус для {count} выбранных"
                  tooltipWithoutSelection="Выберите задачи для изменения статуса"
                  onClick={handleChangeStatusSelected}
                />
                <BulkActionButton
                  icon={<User size={18} />}
                  selectedCount={selectedCount}
                  tooltipWithSelection="Назначить исполнителя для {count} выбранных"
                  tooltipWithoutSelection="Выберите задачи для назначения исполнителя"
                  onClick={handleChangeAssigneeSelected}
                />
              </>
            )}
            right={(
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
                <ToggleGroup
                  options={viewModeOptions}
                  activeOption={viewMode}
                  onChange={handleViewModeChange}
                  persistenceKey={VIEW_MODE_STORAGE_KEY}
                  toggleOnActiveClick
                  size="md"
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
              selectedIds={selectedIds}
              onSelectRow={selectRow}
              onSelectAll={selectAll}
              onSelectIds={setSelectedIds}
              isAllSelected={isAllSelected}
              isIndeterminate={isIndeterminate}
            />
          )}

          {projectId && totalElements > 0 && (
            <Pagination
              currentPage={searchFilters.page || 0}
              totalPages={Math.ceil(totalElements / (searchFilters.size || 20))}
              totalElements={totalElements}
              pageSize={searchFilters.size || 20}
              onPageChange={(page) => setSearchFilters({
                projectId,
                page
              })}
            />
          )}
        </div>

      </div>
    </div>
  );
};
