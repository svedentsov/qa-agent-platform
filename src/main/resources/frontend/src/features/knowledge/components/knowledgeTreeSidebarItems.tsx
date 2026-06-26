import type { MouseEvent, ReactNode } from 'react';
import { ChevronRight, ExternalLink, Loader2, MoveRight, Pencil, Plus, TextCursorInput, Trash2 } from 'lucide-react';
import type { NavigationListEntry } from '../../../components/navigation-list';
import type { UnifiedItem } from '../types';
import { toSidebarId } from './knowledgeTreeSidebarModel';

interface BuildKnowledgeSidebarItemsOptions {
  displayedItems: UnifiedItem[];
  pageNodeIdsWithChildren: Set<string>;
  collapsedTreeNodeIds: Set<string>;
  creatingSubpageNodeId: string | null;
  deletingPageId: string | null;
  showEditActions: boolean;
  spinnerClassName: string;
  treeToggleClassName: string;
  treeToggleSpacerClassName: string;
  getOpenHref: (item: UnifiedItem) => string;
  onOpenTreeItem: (item: UnifiedItem) => void;
  onOpenRenamePageModal: (item: UnifiedItem) => void;
  onOpenMovePageModal: (item: UnifiedItem) => void;
  onCreateSubpage: (item: UnifiedItem) => void;
  onDeletePage: (item: UnifiedItem) => void;
  onEditTreeItem: (item: UnifiedItem) => void;
  onToggleTreeNodeCollapsed: (treeNodeId: string) => void;
}

const normalizeDescription = (value?: string | null) => {
  return value?.replace(/\s+/g, ' ').trim();
};

const getItemDescription = (item: UnifiedItem) => {
  if (item.type === 'folder') {
    return 'Раздел базы знаний';
  }

  if (item.type === 'file') {
    return normalizeDescription(item.mimeType) || 'Файл базы знаний';
  }

  return normalizeDescription(item.content) || 'Страница базы знаний';
};

const getItemTypeSearchLabel = (item: UnifiedItem) => {
  if (item.type === 'page') {
    return 'страница';
  }

  if (item.type === 'file') {
    return 'файл';
  }

  return 'раздел';
};

const buildTreeLeadingControl = ({
  item,
  hasNestedItems,
  isCollapsed,
  treeToggleClassName,
  treeToggleSpacerClassName,
  onToggleTreeNodeCollapsed,
}: {
  item: UnifiedItem;
  hasNestedItems: boolean;
  isCollapsed: boolean;
  treeToggleClassName: string;
  treeToggleSpacerClassName: string;
  onToggleTreeNodeCollapsed: (treeNodeId: string) => void;
}): ReactNode => {
  if (!item.treeNodeId) {
    return undefined;
  }

  if (!hasNestedItems) {
    return <span className={treeToggleSpacerClassName} aria-hidden="true" />;
  }

  const handleToggle = (event: MouseEvent<HTMLButtonElement>) => {
    event.preventDefault();
    event.stopPropagation();
    onToggleTreeNodeCollapsed(item.treeNodeId!);
  };

  return (
    <button
      type="button"
      className={treeToggleClassName}
      aria-label={isCollapsed ? 'Показать вложения' : 'Скрыть вложения'}
      aria-expanded={!isCollapsed}
      data-expanded={!isCollapsed ? 'true' : undefined}
      data-button-height="auto"
      data-button-width="auto"
      onClick={handleToggle}
    >
      <ChevronRight size={12} />
    </button>
  );
};

export function buildKnowledgeSidebarItems({
  displayedItems,
  pageNodeIdsWithChildren,
  collapsedTreeNodeIds,
  creatingSubpageNodeId,
  deletingPageId,
  showEditActions,
  spinnerClassName,
  treeToggleClassName,
  treeToggleSpacerClassName,
  getOpenHref,
  onOpenTreeItem,
  onOpenRenamePageModal,
  onOpenMovePageModal,
  onCreateSubpage,
  onDeletePage,
  onEditTreeItem,
  onToggleTreeNodeCollapsed,
}: BuildKnowledgeSidebarItemsOptions): NavigationListEntry[] {
  return displayedItems.map((item) => {
    const hasNestedItems = item.type === 'page'
      && Boolean(item.treeNodeId && pageNodeIdsWithChildren.has(item.treeNodeId));
    const isCollapsed = Boolean(item.treeNodeId && collapsedTreeNodeIds.has(item.treeNodeId));
    const isDeletingPage = deletingPageId === item.id;
    const description = getItemDescription(item);
    const itemActions = item.type === 'folder'
      ? []
      : [
        {
          key: 'open',
          label: 'Открыть',
          icon: <ExternalLink size={14} />,
          onClick: () => onOpenTreeItem(item),
        },
        ...(item.type === 'page'
          ? [
            {
              key: 'rename',
              label: 'Переименовать',
              icon: <TextCursorInput size={14} />,
              onClick: () => onOpenRenamePageModal(item),
            },
            {
              key: 'move-to-space',
              label: 'Переместить в пространство',
              icon: <MoveRight size={14} />,
              onClick: () => onOpenMovePageModal(item),
            },
          ]
          : []),
        {
          key: 'edit',
          label: 'Редактировать',
          icon: <Pencil size={14} />,
          onClick: () => onEditTreeItem(item),
        },
        ...(item.type === 'page'
          ? [
            {
              key: 'delete',
              label: isDeletingPage ? 'Удаление...' : 'Удалить',
              icon: isDeletingPage
                ? <Loader2 size={14} className={spinnerClassName} />
                : <Trash2 size={14} />,
              onClick: () => onDeletePage(item),
              variant: 'danger' as const,
              disabled: isDeletingPage,
            },
          ]
          : []),
      ];
    const actions = [
      ...(item.treeNodeId && item.type !== 'file'
        ? [
          {
            key: 'create-subpage',
            label: 'Создать подстраницу',
            icon: <Plus size={14} />,
            onClick: () => onCreateSubpage(item),
            disabled: creatingSubpageNodeId === item.treeNodeId,
          },
        ]
        : []),
      ...(showEditActions
        ? itemActions
        : itemActions.filter((action) => action.key === 'open' || action.key === 'rename' || action.key === 'delete')),
    ];

    return {
      id: toSidebarId(item),
      title: item.title,
      href: getOpenHref(item),
      description,
      indentLevel: item.treeDepth ?? 0,
      leadingControl: buildTreeLeadingControl({
        item,
        hasNestedItems,
        isCollapsed,
        treeToggleClassName,
        treeToggleSpacerClassName,
        onToggleTreeNodeCollapsed,
      }),
      searchText: [
        item.title,
        description,
        getItemTypeSearchLabel(item),
        item.fileName ?? '',
        item.mimeType ?? '',
        item.status ?? '',
      ].join(' '),
      actions,
    };
  });
}
