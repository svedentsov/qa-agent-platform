import React, { useMemo, useCallback, useState } from 'react';
import { Trash2, Download, Loader2, Play, FolderPlus, Edit } from 'lucide-react';
import { UnifiedItem, SortBy, SortDirection } from '../types';
import { formatShortDate } from '../utils';
import { api } from '../../../api';
import toast from 'react-hot-toast';
import {
  DataTable,
  ColumnDef,
  CHECKBOX_COLUMN_WIDTH,
  SortState,
  useTableSettings,
} from '../../../components/table';
import { RowActionsMenu, RowActionItem } from '../../../components/menu';
import { KnowledgeTitleCell } from './KnowledgeTitleCell';
import { SizeCell } from './SizeCell';
import { StatusBadge } from './StatusBadge';
import { getRequirementPriorityLabel, getRequirementTypeLabel } from '../utils/requirementMetadata';
import styles from '../../../components/table/styles/Table.module.css';

interface KnowledgeDataTableProps {
  items: UnifiedItem[];
  className?: string;
  selectedIds: Set<string>;
  sortBy: SortBy;
  sortDirection: SortDirection;
  isLoading: boolean;
  searchTerm: string;
  onSort: (column: SortBy) => void;
  onSelectAll: () => void;
  onSelectIds: (ids: Set<string>) => void;
  onSelectRow: (id: string) => void;
  onView: (item: UnifiedItem) => void;
  onDelete: (item: UnifiedItem) => void;
  onEdit?: (item: UnifiedItem) => void;
  onGenerateTests?: (item: UnifiedItem) => void;
  onLinkToProject?: (item: UnifiedItem) => void;
}

const DEFAULT_COLUMNS: ColumnDef<UnifiedItem>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'title', label: 'Название', width: 'minmax(150px, 2fr)', sortable: true, visible: true, order: 1 },
  { key: 'fileType', label: 'Тип файла', width: '110px', sortable: false, visible: true, order: 2 },
  { key: 'size', label: 'Размер', width: '100px', sortable: true, visible: true, order: 3, align: 'right' },
  { key: 'date', label: 'Изменен', width: '120px', sortable: true, visible: true, order: 4, align: 'right' },
  { key: 'status', label: 'Статус', width: '110px', sortable: false, visible: true, order: 5, align: 'right' },
  { key: 'actions', label: '', width: '50px', sortable: false, visible: true, order: 6, align: 'right' },
];

const getFileTypeLabel = (item: UnifiedItem): string => {
  if (item.testModelSource) {
    return [
      'Фрагмент',
      getRequirementTypeLabel(item.requirementType),
      getRequirementPriorityLabel(item.requirementPriority),
    ].filter(Boolean).join(' · ');
  }

  if (item.type === 'page') {
    return 'Страница';
  }

  const fileName = item.fileName || item.title;
  const extension = fileName.includes('.') ? fileName.split('.').pop()?.trim() : '';

  if (extension) {
    return extension.toUpperCase();
  }

  return item.mimeType?.split('/').pop()?.toUpperCase() || 'Файл';
};

export const KnowledgeDataTable: React.FC<KnowledgeDataTableProps> = ({
  items,
  className,
  selectedIds,
  sortBy,
  sortDirection,
  isLoading,
  searchTerm,
  onSort,
  onSelectAll,
  onSelectIds,
  onSelectRow,
  onView,
  onDelete,
  onEdit,
  onGenerateTests,
  onLinkToProject,
}) => {
  const [downloadingIds, setDownloadingIds] = useState<Set<string>>(new Set());

  // Table settings hook for column visibility and order
  const {
    columns,
    isLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<UnifiedItem>('knowledge-table', DEFAULT_COLUMNS);

  // Sort state for DataTable
  const sortState: SortState = useMemo(() => ({
    field: sortBy,
    desc: sortDirection === 'desc',
  }), [sortBy, sortDirection]);

  // Handle sort
  const handleSort = useCallback((field: string) => {
    onSort(field as SortBy);
  }, [onSort]);

  // Download handler
  const handleDownload = useCallback(async (item: UnifiedItem) => {
    if (downloadingIds.has(item.id)) return;

    let content = item.content;
    const fileName = item.type === 'file'
      ? item.title
      : `${item.title.replace(/[<>"/\\|?*]/g, '_')}.txt`;

    try {
      setDownloadingIds(prev => new Set(prev).add(item.id));
      if (item.type === 'file' && !content) {
        toast.loading('Загрузка файла...', { id: 'download-file' });
        content = await api.getFileContent(item.id);
        toast.success('Файл загружен', { id: 'download-file' });
      }

      if (content) {
        const blob = new Blob([content], { type: 'text/plain' });
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = fileName;
        document.body.appendChild(link);
        link.click();
        document.body.removeChild(link);
        URL.revokeObjectURL(url);
      } else {
        toast.error('Пустой файл');
      }
    } catch (error) {
      toast.error('Ошибка скачивания файла');
      console.error(error);
    } finally {
      setDownloadingIds(prev => {
        const next = new Set(prev);
        next.delete(item.id);
        return next;
      });
    }
  }, [downloadingIds]);

  // Column renderers
  const columnsWithRenderers = useMemo((): ColumnDef<UnifiedItem>[] => {
    return columns.map(col => {
      if (col.key === 'checkbox') return col;

      return {
        ...col,
        render: (item: UnifiedItem) => {
          switch (col.key) {
            case 'title':
              return (
                <KnowledgeTitleCell
                  title={item.title}
                  onClick={() => onView(item)}
                />
              );

            case 'size':
              return <SizeCell size={item.size} />;

            case 'fileType':
              return (
                <div className={styles.tableTextMuted}>
                  {getFileTypeLabel(item)}
                </div>
              );

            case 'date':
              return (
                <div className={`${styles.dateCell} ${styles.tableTextMuted}`}>
                  {formatShortDate(item.updatedAt || item.createdAt)}
                </div>
              );

            case 'status':
              return (
                <div className={styles.cellFillEnd}>
                  <StatusBadge status={item.status} error={item.errorMessage} />
                </div>
              );

            default:
              return null;
          }
        },
      };
    });
  }, [columns, onView]);

  // Render actions menu for each row - использует атомный дизайн из components/menu
  const renderActions = useCallback((item: UnifiedItem) => {
    // Формируем пункты меню на основе типа элемента
    const menuItems: RowActionItem[] = [];

    // Редактирование - для всех типов
    if (onEdit) {
      menuItems.push({
        key: 'edit',
        label: 'Редактировать',
        icon: <Edit size={14} />,
        onClick: () => onEdit(item),
      });
    }

    // Для страниц - генерация тестов
    if (item.type === 'page' && onGenerateTests) {
      menuItems.push({
        key: 'generate-tests',
        label: 'Сгенерировать тесты',
        icon: <Play size={14} />,
        onClick: () => onGenerateTests(item),
      });
    }

    // Для файлов - привязка к проекту и генерация тестов
    if (item.type === 'file') {
      if (onLinkToProject) {
        menuItems.push({
          key: 'link-to-project',
          label: 'Привязать к проекту',
          icon: <FolderPlus size={14} />,
          onClick: () => onLinkToProject(item),
        });
      }
      if (onGenerateTests) {
        menuItems.push({
          key: 'generate-tests-file',
          label: 'Сгенерировать тесты',
          icon: <Play size={14} />,
          onClick: () => onGenerateTests(item),
        });
      }
    }

    // Скачивание
    const isDownloading = downloadingIds.has(item.id);
    menuItems.push({
      key: 'download',
      label: 'Скачать',
      icon: isDownloading ? <Loader2 size={14} className="animate-spin" /> : <Download size={14} />,
      onClick: () => handleDownload(item),
    });

    // Разделитель и удаление
    menuItems.push({ key: 'divider', label: '-', type: 'divider' });
    menuItems.push({
      key: 'delete',
      label: 'Удалить',
      icon: <Trash2 size={14} />,
      onClick: () => onDelete(item),
      variant: 'danger',
    });

    return <RowActionsMenu items={menuItems} />;
  }, [onDelete, handleDownload, onEdit, onGenerateTests, onLinkToProject, downloadingIds]);

  // Selection handlers
  const isAllSelected = items.length > 0 && selectedIds.size === items.length;
  const isIndeterminate = selectedIds.size > 0 && selectedIds.size < items.length;

  // Column settings for DataTable
  const columnSettings = {
    allColumns: columns,
    onToggleVisibility: toggleColumnVisibility,
    onMoveColumn: moveColumn,
    onReset: resetSettings,
  };

  if (!isLoaded) {
    return <div className={styles.loading}>Загрузка...</div>;
  }

  return (
    <DataTable<UnifiedItem>
      data={items}
      columns={columnsWithRenderers}
      getItemId={(item) => item.id}
      selectedIds={selectedIds}
      onSelectIds={onSelectIds}
      onSelectRow={onSelectRow}
      onSelectAll={onSelectAll}
      isAllSelected={isAllSelected}
      isIndeterminate={isIndeterminate}
      sortState={sortState}
      onSort={handleSort}
      renderActions={renderActions}
      columnSettings={columnSettings}
      isLoading={isLoading}
      emptyMessage={searchTerm ? 'Ничего не найдено' : 'База знаний пуста'}
      onEdit={onEdit}
      onDelete={onDelete}
      className={className}
    />
  );
};

export default KnowledgeDataTable;
