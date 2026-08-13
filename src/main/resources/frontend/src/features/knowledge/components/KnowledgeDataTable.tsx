import React, { useMemo, useCallback, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Download, FolderInput, FolderPlus, MoveRight, RefreshCw } from 'lucide-react';
import { UnifiedItem, SortBy, SortDirection } from '../types';
import { formatShortDate } from '../utils';
import * as knowledgeApi from '../api/knowledgeApi';
import * as spaceApi from '../api/spaceApi';
import toast from 'react-hot-toast';
import {
  DataTable,
  ColumnDef,
  CHECKBOX_COLUMN_WIDTH,
  InlineEditableSelect,
  InlineEditableSelectOption,
  SortState,
} from '../../../components/table';
import type { ContextMenuItem } from '../../../components/menu';
import { KnowledgeTitleCell } from './KnowledgeTitleCell';
import { SizeCell } from './SizeCell';
import { StatusBadge } from './StatusBadge';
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
  onMoveToSpace?: (item: UnifiedItem) => void;
  onGenerateTests?: (item: UnifiedItem) => void;
  onGenerateTestsItems?: (items: UnifiedItem[]) => void;
  onLinkToProject?: (item: UnifiedItem) => void;
  onDownloadItems?: (items: UnifiedItem[]) => void;
  onReindexItems?: (items: UnifiedItem[]) => void;
  onBulkDelete?: (items: UnifiedItem[]) => void;
  allColumns: ColumnDef<UnifiedItem>[];
  areColumnSettingsLoaded: boolean;
  onMoveColumn?: (key: string, direction: 'up' | 'down') => void;
}

const DEFAULT_COLUMNS: ColumnDef<UnifiedItem>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'title', label: 'Название', width: 'minmax(150px, 2fr)', sortable: true, visible: true, order: 1 },
  { key: 'fileType', label: 'Тип файла', width: '110px', sortable: false, visible: true, order: 2 },
  { key: 'size', label: 'Размер', width: '100px', sortable: true, visible: true, order: 3, align: 'right' },
  { key: 'date', label: 'Изменен', width: '120px', sortable: true, visible: true, order: 4, align: 'right' },
  { key: 'status', label: 'Статус', width: '110px', sortable: false, visible: true, order: 5, align: 'right' },
];

const COMPACT_COLUMN_WIDTHS: Record<string, string> = {
  title: 'minmax(120px, 2fr)',
  fileType: '82px',
  size: '76px',
  date: '92px',
  status: '44px',
};

const SPACE_COLUMN: ColumnDef<UnifiedItem> = {
  key: 'space',
  label: 'Пространство',
  width: '112px',
  sortable: false,
  visible: true,
  order: 1.5,
};


export const KNOWLEDGE_COLUMNS: ColumnDef<UnifiedItem>[] = [
  ...DEFAULT_COLUMNS.flatMap((column) => {
    const compactColumn = {
      ...column,
      width: COMPACT_COLUMN_WIDTHS[column.key] ?? column.width,
    };

    return column.key === 'title' ? [compactColumn, SPACE_COLUMN] : [compactColumn];
  }),
];

const NO_SPACE_VALUE = '__NO_SPACE__';


const FILE_TYPE_OPTIONS: InlineEditableSelectOption[] = [
  { value: 'text/plain', label: 'TXT' },
  { value: 'text/markdown', label: 'MD' },
  { value: 'application/json', label: 'JSON' },
  { value: 'application/xml', label: 'XML (application)' },
  { value: 'text/xml', label: 'XML (text)' },
  { value: 'application/pdf', label: 'PDF' },
  { value: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', label: 'DOCX' },
  { value: 'application/msword', label: 'DOC' },
  { value: 'text/x-java-source', label: 'JAVA' },
  { value: 'text/yaml', label: 'YAML (text)' },
  { value: 'application/yaml', label: 'YAML (application)' },
];

const FILE_TYPE_LABEL_BY_VALUE = new Map(FILE_TYPE_OPTIONS.map((option) => [option.value, option.label]));
const FILE_TYPE_DISPLAY_LABEL_BY_VALUE = new Map([
  ['application/xml', 'XML'],
  ['text/xml', 'XML'],
  ['text/yaml', 'YAML'],
  ['application/yaml', 'YAML'],
]);

const getFileTypeLabel = (item: UnifiedItem): string => {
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

const getMimeTypeLabel = (mimeType?: string): string => {
  if (!mimeType) {
    return 'Файл';
  }

  return FILE_TYPE_DISPLAY_LABEL_BY_VALUE.get(mimeType)
    ?? FILE_TYPE_LABEL_BY_VALUE.get(mimeType)
    ?? mimeType.split('/').pop()?.replace(/[-_]+/g, ' ').trim().toUpperCase()
    ?? mimeType;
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
  onMoveToSpace,
  onGenerateTests,
  onGenerateTestsItems,
  onLinkToProject,
  onDownloadItems,
  onReindexItems,
  onBulkDelete,
  allColumns,
  areColumnSettingsLoaded,
  onMoveColumn,
}) => {
  const queryClient = useQueryClient();
  const { data: spaces = [] } = useQuery({
    queryKey: ['knowledgeSpaces'],
    queryFn: spaceApi.getSpaces,
  });

  const spaceNameById = useMemo(
    () => new Map(spaces.map((space) => [space.id, space.name])),
    [spaces]
  );

  const invalidateKnowledgeLists = useCallback(async () => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }),
      queryClient.invalidateQueries({ queryKey: ['files'] }),
      queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] }),
      queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] }),
      queryClient.invalidateQueries({ queryKey: ['space-pages'] }),
      queryClient.invalidateQueries({ queryKey: ['space-files'] }),
    ]);
  }, [queryClient]);

  const updateSpaceMutation = useMutation({
    mutationFn: ({ item, spaceId }: { item: UnifiedItem; spaceId: string | null }) => {
      if (item.type === 'page') {
        return knowledgeApi.updateKnowledgePageSpace(item.id, { spaceId });
      }

      if (item.type === 'file') {
        return knowledgeApi.updateFileSpace(item.id, { spaceId });
      }

      return Promise.resolve(null);
    },
    onSuccess: async () => {
      await invalidateKnowledgeLists();
      toast.success('Пространство обновлено');
    },
    onError: () => {
      toast.error('Не удалось обновить пространство');
    },
  });

  const updateFileTypeMutation = useMutation({
    mutationFn: ({ item, mimeType }: { item: UnifiedItem; mimeType: string }) => {
      return knowledgeApi.updateFileMimeType(item.id, { mimeType });
    },
    onSuccess: async () => {
      await invalidateKnowledgeLists();
      toast.success('Тип файла обновлен');
    },
    onError: () => {
      toast.error('Не удалось обновить тип файла');
    },
  });


  const getSpaceOptions = useCallback((item: UnifiedItem): InlineEditableSelectOption[] => {
    const availableSpaces = spaces.filter((space) => space.status === 'ACTIVE' || space.id === item.spaceId);

    return [
      { value: NO_SPACE_VALUE, label: 'Без пространства' },
      ...availableSpaces.map((space) => ({ value: space.id, label: space.name })),
    ];
  }, [spaces]);

  const getSpaceLabel = useCallback((value: string) => {
    if (value === NO_SPACE_VALUE) {
      return 'Без пространства';
    }

    return spaceNameById.get(value) ?? '—';
  }, [spaceNameById]);

  const getFileTypeOptions = useCallback((item: UnifiedItem): InlineEditableSelectOption[] => {
    if (!item.mimeType || FILE_TYPE_LABEL_BY_VALUE.has(item.mimeType)) {
      return FILE_TYPE_OPTIONS;
    }

    return [
      { value: item.mimeType, label: getFileTypeLabel(item) },
      ...FILE_TYPE_OPTIONS,
    ];
  }, []);

  const handleSpaceChange = useCallback(async (item: UnifiedItem, option: InlineEditableSelectOption) => {
    const spaceId = option.value === NO_SPACE_VALUE ? null : option.value;
    await updateSpaceMutation.mutateAsync({ item, spaceId });
  }, [updateSpaceMutation]);

  const handleFileTypeChange = useCallback(async (item: UnifiedItem, option: InlineEditableSelectOption) => {
    await updateFileTypeMutation.mutateAsync({ item, mimeType: option.value });
  }, [updateFileTypeMutation]);


  // Sort state for DataTable
  const sortState: SortState = useMemo(() => ({
    field: sortBy,
    desc: sortDirection === 'desc',
  }), [sortBy, sortDirection]);

  // Handle sort
  const handleSort = useCallback((field: string) => {
    onSort(field as SortBy);
  }, [onSort]);

  // Column renderers
  const columnsWithRenderers = useMemo((): ColumnDef<UnifiedItem>[] => {
    return allColumns.map(col => {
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

            case 'fileType': {
              if (item.type !== 'file' || !item.mimeType) {
                return (
                  <div className={styles.tableTextMuted}>
                    {getFileTypeLabel(item)}
                  </div>
                );
              }

              return (
                <InlineEditableSelect
                  value={item.mimeType}
                  options={getFileTypeOptions(item)}
                  onChange={(option) => handleFileTypeChange(item, option)}
                  renderValue={(currentValue) => (
                    <span className={styles.tableText}>
                      {getMimeTypeLabel(currentValue)}
                    </span>
                  )}
                  disabled={updateFileTypeMutation.isPending}
                  buttonHeight="auto"
                />
              );
            }

            case 'space': {
              const spaceValue = item.spaceId ?? NO_SPACE_VALUE;
              const spaceName = getSpaceLabel(spaceValue);

              if (item.type !== 'page' && item.type !== 'file') {
                return (
                  <div className={styles.descriptionText} title={spaceName}>
                    {spaceName}
                  </div>
                );
              }

              return (
                <InlineEditableSelect
                  value={spaceValue}
                  options={getSpaceOptions(item)}
                  onChange={(option) => handleSpaceChange(item, option)}
                  renderValue={(currentValue) => {
                    const currentLabel = getSpaceLabel(currentValue);
                    const textClassName = currentValue === NO_SPACE_VALUE ? styles.tableTextMuted : styles.tableText;

                    return (
                      <span className={textClassName} title={currentLabel}>
                        {currentLabel}
                      </span>
                    );
                  }}
                  disabled={updateSpaceMutation.isPending}
                  buttonHeight="auto"
                />
              );
            }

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
  }, [
    allColumns,
    getFileTypeOptions,
    getSpaceLabel,
    getSpaceOptions,
    handleFileTypeChange,
    handleSpaceChange,
    onView,
    updateFileTypeMutation.isPending,
    updateSpaceMutation.isPending,
  ]);

  const getAdditionalContextMenuItems = useCallback((
    item: UnifiedItem,
    actionItems: UnifiedItem[],
  ): ContextMenuItem[] => {
    const actionCount = actionItems.length;
    const countSuffix = actionCount > 1 ? ` (${actionCount})` : '';
    const isSingleItem = actionCount === 1;
    const singleItem = actionItems[0] ?? item;
    const menuItems: ContextMenuItem[] = [
      {
        key: 'knowledge-actions-divider',
        label: 'Действия с элементами',
        type: 'divider',
      },
    ];

    if (onDownloadItems) {
      menuItems.push({
        key: 'download',
        label: `Скачать${countSuffix}`,
        icon: <Download size={14} />,
        onClick: () => onDownloadItems(actionItems),
      });
    }

    if (onReindexItems) {
      menuItems.push({
        key: 'reindex',
        label: `Переиндексировать${countSuffix}`,
        icon: <RefreshCw size={14} />,
        onClick: () => onReindexItems(actionItems),
      });
    }

    if (isSingleItem && singleItem.type === 'page' && onMoveToSpace) {
      menuItems.push({
        key: 'move-to-space',
        label: 'Переместить в пространство',
        icon: <MoveRight size={14} />,
        onClick: () => onMoveToSpace(singleItem),
      });
    }

    if (onGenerateTestsItems || onGenerateTests) {
      menuItems.push({
        key: 'generate-tests',
        label: `Импортировать в проект${countSuffix}`,
        icon: <FolderInput size={14} />,
        onClick: () => {
          if (onGenerateTestsItems) {
            onGenerateTestsItems(actionItems);
          } else {
            actionItems.forEach(actionItem => onGenerateTests?.(actionItem));
          }
        },
      });
    }

    if (isSingleItem && singleItem.type === 'file' && onLinkToProject) {
      menuItems.push({
        key: 'link-to-project',
        label: 'Привязать к проекту',
        icon: <FolderPlus size={14} />,
        onClick: () => onLinkToProject(singleItem),
      });
    }

    return menuItems;
  }, [
    onDownloadItems,
    onGenerateTests,
    onGenerateTestsItems,
    onLinkToProject,
    onMoveToSpace,
    onReindexItems,
  ]);

  // Selection handlers
  const visibleSelectedCount = items.filter(item => selectedIds.has(item.id)).length;
  const isAllSelected = items.length > 0 && visibleSelectedCount === items.length;
  const isIndeterminate = visibleSelectedCount > 0 && visibleSelectedCount < items.length;

  if (!areColumnSettingsLoaded) {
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
      onMoveColumn={onMoveColumn}
      pagination={false}
      isLoading={isLoading}
      emptyMessage={searchTerm ? 'Ничего не найдено' : 'База знаний пуста'}
      onEdit={onEdit}
      onDelete={onDelete}
      onBulkDelete={onBulkDelete}
      getAdditionalContextMenuItems={getAdditionalContextMenuItems}
      className={className}
    />
  );
};

export default KnowledgeDataTable;

