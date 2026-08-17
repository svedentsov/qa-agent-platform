import { useId, useLayoutEffect, useRef, useState } from 'react';
import type { FC, RefObject } from 'react';
import { Loader2 } from 'lucide-react';
import { StorybookScrollArea } from '../../scroll';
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
  emptyText = 'Нет элементов.',
  emptySearchText = 'Элементы не найдены.',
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
  variant = 'default',
}) => {
  const internalContentRef = useRef<HTMLDivElement>(null);
  const contentRef = externalContentRef ?? internalContentRef;
  const isContentScrollable = useScrollDetection(contentRef);
  const titleId = `project-sidebar-title-${useId().replace(/:/g, '')}`;

  const sidebarClasses = [
    styles.sidebar,
    isContentScrollable ? styles.isScrollable : '',
    variant === 'docsTree' ? styles.docsTree : '',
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

      <StorybookScrollArea
        ref={contentRef}
        rootClassName={styles.contentScrollRoot}
        className={styles.content}
        onScroll={onContentScroll}
        data-sidebar-scroll-behavior="native"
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
            variant={variant}
          />
        )}
      </StorybookScrollArea>
    </aside>
  );
};
