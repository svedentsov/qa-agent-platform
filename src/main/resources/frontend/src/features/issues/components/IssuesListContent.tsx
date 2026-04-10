import React, { useEffect, useState, useCallback, useMemo } from 'react';
import { useIssuesStore } from '../store/useIssuesStore';
import { IssuesTableNew } from './IssuesTable';
import { IssueFilterPanel } from './IssueFilterPanel';
import { Pagination } from './Pagination';
import { Loader2, Plus, Copy, Trash2, GitBranch, User } from 'lucide-react';
import { Heading, SectionHeader, Button } from '../../../components';
import {
  BulkActionButton,
  DataTableToolbar,
  SearchInput,
  FilterButton,
  FilterDropdown,
  FilterConfig
} from '../../../components/table-toolbar';
import { useTableSelection } from '../../../components/table';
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
  const issues = useIssuesStore(state => state.issues);
  const loading = useIssuesStore(state => state.loading);
  const searchFilters = useIssuesStore(state => state.searchFilters);
  const totalElements = useIssuesStore(state => state.totalElements);
  const searchIssues = useIssuesStore(state => state.searchIssues);
  const fetchIssuesByProject = useIssuesStore(state => state.fetchIssuesByProject);
  const deleteIssue = useIssuesStore(state => state.deleteIssue);
  const cloneIssue = useIssuesStore(state => state.cloneIssue);

  const [searchQuery, setSearchQuery] = useState('');
  const [showFilters, setShowFilters] = useState(false);

  // Множественный выбор
  const issueIds = issues?.map(issue => issue.id) || [];
  const {
    selectedIds, clearSelection, isAllSelected, isIndeterminate,
    selectAll, selectRow, setSelectedIds,
  } = useTableSelection(issueIds);

  const selectedCount = selectedIds.size;


  // Массовые операции
  const bulkCloneIssues = useIssuesStore(state => state.bulkCloneIssues);

  const handleCloneSelected = useCallback(async () => {
    if (selectedCount === 0) return;
    if (!confirm(`Клонировать ${selectedCount} выбранных задач?`)) {
      return;
    }
    try {
      await bulkCloneIssues(Array.from(selectedIds));
      clearSelection();
    } catch (err) {
      console.error('Ошибка массового клонирования:', err);
    }
  }, [selectedCount, selectedIds, bulkCloneIssues, clearSelection]);

  const bulkDeleteIssues = useIssuesStore(state => state.bulkDeleteIssues);
  const bulkUpdateStatus = useIssuesStore(state => state.bulkUpdateStatus);
  const bulkUpdateAssignee = useIssuesStore(state => state.bulkUpdateAssignee);

  const handleDeleteSelected = useCallback(async () => {
    if (selectedCount === 0) return;
    if (!confirm(`Удалить ${selectedCount} выбранных задач?`)) {
      return;
    }
    try {
      await bulkDeleteIssues(Array.from(selectedIds));
      clearSelection();
    } catch (err) {
      console.error('Ошибка массового удаления:', err);
    }
  }, [selectedCount, selectedIds, bulkDeleteIssues, clearSelection]);

  const handleChangeStatusSelected = useCallback(async () => {
    if (selectedCount === 0) return;
    const newStatus = prompt('Введите новый статус (OPEN, IN_PROGRESS, IN_REVIEW, RESOLVED, CLOSED):');
    if (!newStatus) return;
    try {
      await bulkUpdateStatus(Array.from(selectedIds), newStatus);
      clearSelection();
    } catch (err) {
      console.error('Ошибка изменения статуса:', err);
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
      console.error('Ошибка назначения исполнителя:', err);
    }
  }, [selectedCount, selectedIds, bulkUpdateAssignee, clearSelection]);

  // Обработчики для таблицы
  const handleEditIssue = useCallback((issue: any) => {
    onEditIssue(issue.id);
  }, [onEditIssue]);

  const handleCloneIssue = useCallback(async (issue: any) => {
    try {
      await cloneIssue(issue.id);
    } catch (err) {
      console.error('Ошибка клонирования:', err);
    }
  }, [cloneIssue]);

  const handleDeleteIssue = useCallback(async (issue: any) => {
    if (!confirm(`Удалить задачу "${issue.title}"?`)) {
      return;
    }
    try {
      await deleteIssue(issue.id);
    } catch (err) {
      console.error('Ошибка удаления:', err);
    }
  }, [deleteIssue]);

  const handleBulkClone = useCallback((issues: any[]) => {
    // TODO: Реализовать массовое клонирование из контекстного меню
  }, []);

  const handleBulkDelete = useCallback(async (issues: any[]) => {
    if ((issues?.length ?? 0) === 0) return;
    if (!confirm(`Удалить ${issues?.length ?? 0} выбранных задач?`)) {
      return;
    }
    try {
      await bulkDeleteIssues(issues?.map(i => i.id) || []);
    } catch (err) {
      console.error('Ошибка массового удаления:', err);
    }
  }, [bulkDeleteIssues]);

  useEffect(() => {
    if (projectId) {
      fetchIssuesByProject(projectId);
    }
  }, [projectId, fetchIssuesByProject]);

  useEffect(() => {
    const timer = setTimeout(() => {
      if (projectId) {
        searchIssues({
          ...searchFilters,
          projectId,
          searchText: searchQuery || undefined
        });
      }
    }, 300);
    return () => clearTimeout(timer);
  }, [searchQuery, projectId]);

  const handleSearch = (query: string) => {
    if (!projectId) {
      return;
    }

    searchIssues({
      ...searchFilters,
      projectId,
      searchText: query
    });
  };

  if (loading && (issues?.length ?? 0) === 0) {
    return (
      <div className={styles.loadingContainer}>
        <Loader2 className={styles.spinner} size={32} />
        <span>Загрузка задач...</span>
      </div>
    );
  }

  const totalIssues = issues?.length ?? 0;

  return (
    <div className={styles.container}>
      {/* Page Header */}
      <SectionHeader
        isPageHeader
        title={<><Heading level={2} className={styles.pageTitle}>Задачи</Heading></>}
        actions={
          <Button
            variant="primary"
            icon={<Plus size={16} />}
            onClick={onCreateIssue}
          >
            Создать задачу
          </Button>
        }
      />

      {/* DataTable Toolbar */}
      <DataTableToolbar
        visible={totalIssues > 0}
        left={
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
        }
        right={
          <>
            <SearchInput
              placeholder="Поиск задач..."
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
            />
            <FilterButton
              tooltip="Фильтры"
              active={showFilters}
              onClick={() => setShowFilters(!showFilters)}
            />
          </>
        }
      />

      {showFilters && (
        <IssueFilterPanel
          filters={searchFilters}
          onFiltersChange={(newFilters) => {
            if (!projectId) {
              return;
            }

            searchIssues({
              ...searchFilters,
              ...newFilters,
              projectId,
              page: 0
            });
          }}
          onClear={() => {
            if (!projectId) {
              return;
            }

            searchIssues({
              projectId,
              page: 0,
              size: searchFilters.size
            });
          }}
        />
      )}

        <div className={styles.content}>
          {!projectId ? (
            <div className={styles.emptyState}>
              <h3>Проект не выбран</h3>
              <p>Откройте `/issues/projects/{projectId}` или передайте `projectId` в параметрах запроса перед загрузкой или созданием задач.</p>
            </div>
          ) : (issues?.length ?? 0) === 0 ? (
            <div className={styles.emptyState}>
              <h3>В этом проекте нет задач</h3>
              <p>Создайте первую задачу, чтобы начать работу.</p>
              <button
                className={styles.createButton}
                onClick={onCreateIssue}
              >
                <Plus size={16} />
                Создать задачу
              </button>
            </div>
          ) : (
            <div className={styles.tableWrapper}>
              <IssuesTableNew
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
            </div>
          )}

        {projectId && totalElements > 0 && (
          <Pagination
            currentPage={searchFilters.page || 0}
            totalPages={Math.ceil(totalElements / (searchFilters.size || 20))}
            totalElements={totalElements}
            pageSize={searchFilters.size || 20}
            onPageChange={(page) => searchIssues({
              ...searchFilters,
              projectId,
              page
            })}
          />
        )}
      </div>
    </div>
  );
};
