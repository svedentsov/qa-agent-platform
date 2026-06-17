import { ExternalLink, Loader2, MoveRight, Pencil, Plus, TextCursorInput, Trash2 } from 'lucide-react';
import type { ProjectSidebarItem } from '../../../components/project-sidebar';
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
  getOpenHref: (item: UnifiedItem) => string;
  onOpenTreeItem: (item: UnifiedItem) => void;
  onOpenRenamePageModal: (item: UnifiedItem) => void;
  onOpenMovePageModal: (item: UnifiedItem) => void;
  onCreateSubpage: (item: UnifiedItem) => void;
  onDeletePage: (item: UnifiedItem) => void;
  onEditTreeItem: (item: UnifiedItem) => void;
  onToggleTreeNodeCollapsed: (treeNodeId: string) => void;
}

export function buildKnowledgeSidebarItems({
  displayedItems,
  pageNodeIdsWithChildren,
  collapsedTreeNodeIds,
  creatingSubpageNodeId,
  deletingPageId,
  showEditActions,
  spinnerClassName,
  getOpenHref,
  onOpenTreeItem,
  onOpenRenamePageModal,
  onOpenMovePageModal,
  onCreateSubpage,
  onDeletePage,
  onEditTreeItem,
  onToggleTreeNodeCollapsed,
}: BuildKnowledgeSidebarItemsOptions): ProjectSidebarItem[] {
  return displayedItems.map((item) => {
    const hasNestedItems = item.type === 'page'
      && Boolean(item.treeNodeId && pageNodeIdsWithChildren.has(item.treeNodeId));
    const isCollapsed = Boolean(item.treeNodeId && collapsedTreeNodeIds.has(item.treeNodeId));
    const isDeletingPage = deletingPageId === item.id;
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
      showIcon: false,
      depth: item.treeDepth ?? 0,
      canHaveChildren: item.type !== 'file',
      treeToggleLabel: hasNestedItems ? (isCollapsed ? 'Показать вложения' : 'Скрыть вложения') : undefined,
      treeToggleExpanded: hasNestedItems ? !isCollapsed : undefined,
      onTreeToggle: hasNestedItems && item.treeNodeId
        ? () => onToggleTreeNodeCollapsed(item.treeNodeId!)
        : undefined,
      actions,
    };
  });
}
