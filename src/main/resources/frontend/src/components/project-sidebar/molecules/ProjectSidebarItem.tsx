import type { CSSProperties, FC, KeyboardEvent, MouseEvent } from 'react';
import { memo, useCallback, useMemo } from 'react';
import { Archive, ChevronRight, Folder } from 'lucide-react';
import { ContextMenu } from '../../menu';
import { ItemActions } from '../../shared/molecules';
import { ProjectSidebarMetric } from '../atoms';
import type {
  ProjectSidebarItem as ProjectSidebarItemModel,
  ProjectSidebarItemIntentHandler,
  ProjectSidebarVariant,
} from '../types';
import styles from '../styles/ProjectSidebar.module.css';

interface ProjectSidebarItemProps {
  item: ProjectSidebarItemModel;
  isActive: boolean;
  isHovered?: boolean;
  onSelect: (id: string) => void;
  onItemIntent?: ProjectSidebarItemIntentHandler;
  variant?: ProjectSidebarVariant;
}

export const ProjectSidebarItem: FC<ProjectSidebarItemProps> = memo(({
  item,
  isActive,
  isHovered = false,
  onSelect,
  onItemIntent,
  variant = 'default',
}) => {
  const actions = useMemo(() => item.actions ?? [], [item.actions]);
  const showIcon = item.showIcon !== false;
  const hasIconAction = Boolean(item.onIconClick);
  const hasActionIcon = Boolean(item.actionIcon);
  const hasTreeToggle = Boolean(item.onTreeToggle);
  const hasSecondaryContent = Boolean((item.metrics && item.metrics.length > 0) || item.description);

  const itemClasses = [
    styles.item,
    isActive ? styles.active : '',
    item.archived ? styles.archived : '',
    hasSecondaryContent ? styles.hasSecondaryContent : '',
  ].filter(Boolean).join(' ');
  const itemStyle = {
    '--project-sidebar-item-depth': Math.max(0, item.depth ?? 0),
  } as CSSProperties;

  const handleClick = (event: MouseEvent<HTMLAnchorElement>) => {
    if (
      event.defaultPrevented ||
      event.button !== 0 ||
      event.metaKey ||
      event.ctrlKey ||
      event.shiftKey ||
      event.altKey
    ) {
      return;
    }

    event.preventDefault();
    onSelect(item.id);
  };

  const handleActionsMouseDown = (event: MouseEvent<HTMLDivElement>) => {
    event.preventDefault();
    event.stopPropagation();
  };

  const handleIconMouseDown = (event: MouseEvent<HTMLSpanElement>) => {
    if (!hasIconAction) {
      return;
    }

    event.preventDefault();
    event.stopPropagation();
  };

  const handleIconClick = (event: MouseEvent<HTMLSpanElement>) => {
    if (!hasIconAction) {
      return;
    }

    event.preventDefault();
    event.stopPropagation();
    item.onIconClick?.();
  };

  const handleIconKeyDown = (event: KeyboardEvent<HTMLSpanElement>) => {
    if (!hasIconAction || (event.key !== 'Enter' && event.key !== ' ')) {
      return;
    }

    event.preventDefault();
    event.stopPropagation();
    item.onIconClick?.();
  };

  const handleTreeToggleMouseDown = (event: MouseEvent<HTMLSpanElement>) => {
    event.preventDefault();
    event.stopPropagation();
  };

  const handleTreeToggleClick = (event: MouseEvent<HTMLSpanElement>) => {
    event.preventDefault();
    event.stopPropagation();
    item.onTreeToggle?.();
  };

  const handleTreeToggleKeyDown = (event: KeyboardEvent<HTMLSpanElement>) => {
    if (event.key !== 'Enter' && event.key !== ' ') {
      return;
    }

    event.preventDefault();
    event.stopPropagation();
    item.onTreeToggle?.();
  };

  const handleItemIntent = useCallback(() => {
    onItemIntent?.(item.id);
  }, [item.id, onItemIntent]);

  return (
    <ContextMenu items={actions}>
      <div
        className={itemClasses}
        style={itemStyle}
      >
        <a
          href={item.href}
          className={styles.itemLink}
          onClick={handleClick}
          onPointerEnter={handleItemIntent}
          onFocus={handleItemIntent}
          onMouseDown={handleItemIntent}
          aria-current={isActive ? 'page' : undefined}
        >
          <div className={styles.itemHeader}>
            <div className={styles.titleWrapper}>
              {showIcon && (
                <span
                  className={[
                    styles.itemIcon,
                    hasIconAction ? styles.itemIconButton : '',
                  ].filter(Boolean).join(' ')}
                  aria-hidden={hasIconAction ? undefined : true}
                  aria-label={hasIconAction ? item.iconAriaLabel : undefined}
                  aria-expanded={hasIconAction ? item.iconAriaExpanded : undefined}
                  role={hasIconAction ? 'button' : undefined}
                  tabIndex={hasIconAction ? 0 : undefined}
                  onMouseDown={handleIconMouseDown}
                  onClick={handleIconClick}
                  onKeyDown={handleIconKeyDown}
                >
                  {item.icon ?? <Folder size={16} />}
                </span>
              )}
              <span className={styles.itemTitle} title={item.title}>
                {item.title}
              </span>
              {item.archived && (
                <Archive
                  size={14}
                  className={styles.archiveIcon}
                  aria-label={item.archivedLabel ?? 'Archived'}
                />
              )}
            </div>
            {hasTreeToggle && (
              <span
                className={styles.treeToggle}
                data-expanded={item.treeToggleExpanded ? 'true' : undefined}
                aria-label={item.treeToggleLabel}
                aria-expanded={item.treeToggleExpanded}
                role="button"
                tabIndex={0}
                onMouseDown={handleTreeToggleMouseDown}
                onClick={handleTreeToggleClick}
                onKeyDown={handleTreeToggleKeyDown}
              >
                <ChevronRight size={12} />
              </span>
            )}
            {item.trailingText && (
              <span className={styles.trailingText}>{item.trailingText}</span>
            )}
          </div>

          {item.metrics && item.metrics.length > 0 && (
            <div className={styles.metrics}>
              {item.metrics.map((metric) => (
                <ProjectSidebarMetric key={metric.key} metric={metric} />
              ))}
            </div>
          )}

          {item.description && (
            <div className={styles.description}>
              {item.description}
            </div>
          )}
        </a>

        {variant !== 'docsTree' && (hasActionIcon || actions.length > 0) && (
          <div
            className={styles.actionsSlot}
            onMouseDown={handleActionsMouseDown}
          >
            {actions.length > 0 && (
              <ItemActions
                items={actions}
                isHovered={isHovered}
                className={styles.itemActions}
                idleIcon={item.actionIcon}
              />
            )}

            {actions.length === 0 && hasActionIcon && (
              <span className={styles.actionIconIndicator} aria-hidden="true">
                {item.actionIcon}
              </span>
            )}
          </div>
        )}
      </div>
    </ContextMenu>
  );
});

ProjectSidebarItem.displayName = 'ProjectSidebarItem';
