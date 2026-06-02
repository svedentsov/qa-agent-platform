import { useId, useLayoutEffect, useRef, useState } from 'react';
import type { FC, RefObject } from 'react';
import { Loader2 } from 'lucide-react';
import { ProjectSidebarHeader, ProjectSidebarList } from '../molecules';
import type { ProjectSidebarProps } from '../types';
import styles from '../styles/ProjectSidebar.module.css';

const useScrollDetection = (ref: RefObject<HTMLElement>): boolean => {
  const [isScrollable, setIsScrollable] = useState(false);

  useLayoutEffect(() => {
    const element = ref.current;
    if (!element) {
      return;
    }

    const checkForScroll = () => setIsScrollable(element.scrollHeight > element.clientHeight);
    const resizeObserver = new ResizeObserver(checkForScroll);
    resizeObserver.observe(element);
    checkForScroll();

    return () => resizeObserver.disconnect();
  }, [ref]);

  return isScrollable;
};

export const ProjectSidebar: FC<ProjectSidebarProps> = ({
  title,
  items,
  activeId = null,
  isLoading = false,
  searchValue,
  onSearchChange,
  searchPlaceholder,
  searchAriaLabel,
  emptyText = 'No items.',
  emptySearchText = 'No items found.',
  createActionLabel,
  isCreating = false,
  onCreate,
  onSelect,
  onItemIntent,
  onReorder,
  onMoveItem,
  allowDropInto = false,
  filterItem,
  ariaLabel,
  className = '',
  contentRef: externalContentRef,
  onContentScroll,
}) => {
  const internalContentRef = useRef<HTMLDivElement>(null);
  const contentRef = externalContentRef ?? internalContentRef;
  const isContentScrollable = useScrollDetection(contentRef);
  const titleId = `project-sidebar-title-${useId().replace(/:/g, '')}`;

  const sidebarClasses = [
    styles.sidebar,
    isContentScrollable ? styles.isScrollable : '',
    className,
  ].filter(Boolean).join(' ');

  return (
    <aside
      className={sidebarClasses}
      aria-label={ariaLabel}
      aria-labelledby={ariaLabel ? undefined : titleId}
    >
      <ProjectSidebarHeader
        title={title}
        titleId={titleId}
        searchValue={searchValue}
        onSearchChange={onSearchChange}
        searchPlaceholder={searchPlaceholder}
        searchAriaLabel={searchAriaLabel}
        createActionLabel={createActionLabel}
        isCreating={isCreating}
        onCreate={onCreate}
      />

      <div
        ref={contentRef}
        className={`${styles.content} customScrollbar`}
        onScroll={onContentScroll}
      >
        {isLoading ? (
          <div className={styles.centered}>
            <Loader2 className={styles.spinner} size={24} aria-hidden="true" />
          </div>
        ) : (
          <ProjectSidebarList
            items={items}
            activeId={activeId}
            searchValue={searchValue}
            emptyText={emptyText}
            emptySearchText={emptySearchText}
            onSelect={onSelect}
            onItemIntent={onItemIntent}
            onReorder={onReorder}
            onMoveItem={onMoveItem}
            allowDropInto={allowDropInto}
            filterItem={filterItem}
          />
        )}
      </div>
    </aside>
  );
};
